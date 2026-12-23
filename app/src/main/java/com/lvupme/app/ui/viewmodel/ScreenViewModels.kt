package com.lvupme.app.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lvupme.app.AppContainer
import com.lvupme.app.data.local.CurriculumUnitEntity
import com.lvupme.app.data.local.ExamSessionEntity
import com.lvupme.app.data.local.ExamType
import com.lvupme.app.data.local.ExamWrongItemDto
import com.lvupme.app.data.local.LearningCardEntity
import com.lvupme.app.data.local.QuestionType
import com.lvupme.app.data.local.UnitStatus
import com.lvupme.app.data.remote.ChatMessageDto
import com.lvupme.app.data.remote.CurriculumRevisionReplyDto
import com.lvupme.app.data.remote.LevelEvaluationDto
import com.lvupme.app.data.remote.LevelTestQuestionDto
import com.lvupme.app.data.repository.CurriculumRevisionApplyResult
import com.lvupme.app.data.repository.CurriculumRevisionSnapshot
import com.lvupme.app.data.repository.StudyAnswerOutcome
import com.lvupme.app.domain.AnswerGrader
import com.lvupme.app.domain.ScheduledQuestion
import com.lvupme.app.ui.onboarding.OnboardingProposal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private fun List<LevelTestQuestionDto>.shuffleMcChoices(): List<LevelTestQuestionDto> = map { q ->
    if (q.type == QuestionType.MULTIPLE_CHOICE && q.choices.size > 1) {
        q.copy(choices = q.choices.shuffled())
    } else q
}

fun <T : ViewModel> lvUpViewModelFactory(creator: () -> T): ViewModelProvider.Factory {
    return object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
    }
}

data class ChatUiMessage(
    val id: Long,
    val role: String,
    val content: String
)

class OnboardingChatViewModel(private val container: AppContainer) : ViewModel() {
    private var nextMsgId = 1L

    val messages = mutableStateListOf(
        ChatUiMessage(
            id = nextMsgId++,
            role = "assistant",
            content = "안녕하세요! 어떤 과목을 레벨업해 볼까요? ⚡\n예를 들어 '영어 - 비즈니스 영단어', 'SQL - JOIN과 서브쿼리'처럼 관심사를 알려주시면 대화를 통해 상세 분야를 함께 정해드릴게요!"
        )
    )

    var inputText by mutableStateOf("")
    var isLoading by mutableStateOf(false)
        private set
    var errorMsg by mutableStateOf<String?>(null)
        private set
    var failedMessage by mutableStateOf<String?>(null)
        private set

    var readyProposal by mutableStateOf<OnboardingProposal?>(null)
        private set
    var editSubject by mutableStateOf("")
    var editSubTopic by mutableStateOf("")
    var editTtsEnabled by mutableStateOf(false)
    var editTtsLocale by mutableStateOf("en-US")

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || isLoading) return
        if (failedMessage != null && messages.lastOrNull()?.role == "user") {
            messages.removeAt(messages.lastIndex)
        }
        messages.add(ChatUiMessage(id = nextMsgId++, role = "user", content = trimmed))
        inputText = ""
        errorMsg = null
        failedMessage = null
        requestReply(trimmed)
    }

    fun retryFailedMessage() {
        val last = failedMessage ?: return
        if (isLoading) return
        errorMsg = null
        failedMessage = null
        requestReply(last)
    }

    private fun requestReply(lastUserText: String) {
        isLoading = true
        viewModelScope.launch {
            runCatching {
                val history = messages.map { ChatMessageDto(role = it.role, content = it.content) }
                container.geminiClient.onboardingChat(history)
            }.onSuccess { reply ->
                messages.add(ChatUiMessage(id = nextMsgId++, role = "assistant", content = reply.assistantReply))
                if (reply.readyForLevelTest && reply.proposedSubject.isNotBlank()) {
                    editSubject = reply.proposedSubject
                    editSubTopic = reply.proposedSubTopic.ifBlank { reply.proposedSubject }
                    editTtsEnabled = reply.suggestedTtsEnabled
                    editTtsLocale = reply.suggestedTtsLocale.ifBlank { "en-US" }
                    readyProposal = OnboardingProposal(
                        subject = editSubject,
                        subTopic = editSubTopic,
                        goalSummary = reply.goalSummary,
                        ttsEnabled = editTtsEnabled,
                        ttsLocale = editTtsLocale
                    )
                } else {
                    readyProposal = null
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                errorMsg = e.message ?: "AI 응답 중 오류가 발생했습니다."
                failedMessage = lastUserText
            }
            isLoading = false
        }
    }

    fun buildConfirmedProposal(): OnboardingProposal? {
        val base = readyProposal ?: return null
        return base.copy(
            subject = editSubject.trim().ifBlank { base.subject },
            subTopic = editSubTopic.trim().ifBlank { base.subTopic },
            ttsEnabled = editTtsEnabled,
            ttsLocale = editTtsLocale.trim().ifBlank { "en-US" }
        )
    }
}

class LevelTestViewModel(
    private val container: AppContainer,
    val proposal: OnboardingProposal
) : ViewModel() {
    var isLoading by mutableStateOf(true)
        private set
    var loadingMessage by mutableStateOf("AI가 '${proposal.subject}' 수준 테스트를 만들고 있어요...")
        private set
    var errorMsg by mutableStateOf<String?>(null)
        private set

    var questions by mutableStateOf<List<LevelTestQuestionDto>>(emptyList())
        private set
    var currentIndex by mutableIntStateOf(0)
        private set
    var shortInput by mutableStateOf("")
    val answerRecords = mutableStateListOf<Triple<LevelTestQuestionDto, String, Boolean>>()

    var evaluation by mutableStateOf<LevelEvaluationDto?>(null)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var saveErrorMsg by mutableStateOf<String?>(null)
        private set
    var savedSubjectId by mutableStateOf<Long?>(null)
        private set

    init {
        loadTest()
    }

    fun loadTest() {
        isLoading = true
        errorMsg = null
        loadingMessage = "AI가 '${proposal.subject} - ${proposal.subTopic}' 수준 테스트를 출제 중입니다..."
        viewModelScope.launch {
            runCatching {
                container.geminiClient.generateLevelTest(
                    subject = proposal.subject,
                    subTopic = proposal.subTopic,
                    goalSummary = proposal.goalSummary
                )
            }.onSuccess { dto ->
                if (dto.questions.isEmpty()) {
                    errorMsg = "AI가 수준 테스트 문항을 생성하지 못했습니다. 다시 시도해 주세요."
                } else {
                    questions = dto.questions.shuffleMcChoices()
                    currentIndex = 0
                    answerRecords.clear()
                }
                isLoading = false
            }.onFailure { e ->
                if (e is CancellationException) throw e
                errorMsg = e.message ?: "수준 테스트 생성 실패"
                isLoading = false
            }
        }
    }

    fun submitAnswer(q: LevelTestQuestionDto, userAns: String) {
        if (isLoading || evaluation != null || questions.getOrNull(currentIndex) != q) return
        container.soundEffectManager.playExamTap()
        val correct = if (q.type == QuestionType.SHORT_ANSWER) {
            AnswerGrader.gradeShortAnswer(userAns, q.answerText, q.acceptedAnswers).isCorrect
        } else {
            AnswerGrader.isMultipleChoiceMatch(userAns, q.answerText, q.choices)
        }
        answerRecords.add(Triple(q, userAns, correct))
        shortInput = ""

        if (currentIndex + 1 < questions.size) {
            currentIndex++
        } else {
            evaluateAnswers()
        }
    }

    fun evaluateAnswers() {
        isLoading = true
        errorMsg = null
        loadingMessage = "수준을 진단하고 맞춤형 커리큘럼을 생성 중입니다..."
        viewModelScope.launch {
            val summary = answerRecords.mapIndexed { idx, (ques, ans, ok) ->
                "${idx + 1}. [${if (ok) "정답" else "오답"}] ${ques.prompt} (내 답: $ans / 정답: ${ques.answerText})"
            }.joinToString("\n")
            runCatching {
                container.geminiClient.evaluateLevelAndBuildCurriculum(
                    subject = proposal.subject,
                    subTopic = proposal.subTopic,
                    goalSummary = proposal.goalSummary,
                    resultsSummary = summary
                )
            }.onSuccess { eval ->
                evaluation = eval
                isLoading = false
                container.soundEffectManager.playExamResult(passed = true)
            }.onFailure { e ->
                if (e is CancellationException) throw e
                errorMsg = e.message ?: "수준 평가 중 오류가 발생했습니다."
                isLoading = false
            }
        }
    }

    fun saveCurriculumAndStart() {
        val eval = evaluation ?: return
        if (isSaving || savedSubjectId != null) return
        isSaving = true
        saveErrorMsg = null
        val correctCount = answerRecords.count { it.third }
        val total = answerRecords.size
        // Run creation on appScope so screen rotation/back doesn't corrupt partial saves
        container.appScope.launch {
            val subjectId = runCatching {
                container.learningRepository.createSubjectFromEvaluation(
                    name = proposal.subject,
                    subTopic = proposal.subTopic,
                    goalSummary = proposal.goalSummary,
                    ttsEnabled = proposal.ttsEnabled,
                    ttsLocale = proposal.ttsLocale,
                    evaluation = eval,
                    levelTestCorrect = correctCount,
                    levelTestTotal = total
                )
            }.getOrNull()
            viewModelScope.launch {
                isSaving = false
                if (subjectId != null) {
                    savedSubjectId = subjectId
                } else {
                    saveErrorMsg = "커리큘럼 저장에 실패했습니다. 다시 시도해 주세요."
                }
            }
        }
    }

    override fun onCleared() {
        container.ttsHelper.stop()
        super.onCleared()
    }
}

private data class PendingStudyCommit(
    val scheduled: ScheduledQuestion,
    val isCorrect: Boolean,
    val userInput: String
)

class StudyViewModel(
    private val container: AppContainer,
    val subjectId: Long,
    initialPinnedCardId: Long?,
    initialFocusUnitId: Long? = null,
    initialContinueAfterComplete: Boolean = false
) : ViewModel() {
    private val repo = container.learningRepository
    private val json = Json { ignoreUnknownKeys = true }

    var focusUnitId by mutableStateOf(initialFocusUnitId)
        private set
    var isPastUnitReviewMode by mutableStateOf(false)
        private set

    var activeUnit by mutableStateOf<CurriculumUnitEntity?>(null)
        private set
    var unitReadiness by mutableStateOf(0f)
        private set
    var unitPracticedCount by mutableIntStateOf(0)
        private set
    var unitTotalCards by mutableIntStateOf(0)
        private set
    var anyActiveUnitCardAttempted by mutableStateOf(false)
        private set
    var allUnitsCompleted by mutableStateOf(false)
        private set

    // 100% completion gate for active unit (방식 A)
    var showUnitCompleteGate by mutableStateOf(false)
        private set
    var continueAfterUnitComplete by mutableStateOf(initialContinueAfterComplete)
        private set
    private var hadUnfinishedActiveUnitInSession = false

    // Focused single-round review state for completed past units (방식 1)
    private val reviewRoundCoveredIds = mutableSetOf<Long>()
    var reviewRoundTargetTotal by mutableIntStateOf(0)
        private set
    var reviewRoundCompletedCount by mutableIntStateOf(0)
        private set
    var reviewRoundCorrectCount by mutableIntStateOf(0)
        private set
    var showPastReviewCompleteGate by mutableStateOf(false)
        private set

    val effectiveReviewRoundTotal: Int
        get() = if (reviewRoundTargetTotal > 0) reviewRoundTargetTotal else unitTotalCards

    val isReadyToFinishActiveUnit: Boolean
        get() = !isPastUnitReviewMode &&
            !allUnitsCompleted &&
            unitTotalCards > 0 &&
            unitReadiness >= 1f &&
            !continueAfterUnitComplete

    val isReadyToFinishPastReviewRound: Boolean
        get() = isPastUnitReviewMode &&
            effectiveReviewRoundTotal > 0 &&
            reviewRoundCompletedCount >= effectiveReviewRoundTotal

    var isLoading by mutableStateOf(true)
        private set
    var errorMsg by mutableStateOf<String?>(null)
        private set

    var currentScheduled by mutableStateOf<ScheduledQuestion?>(null)
        private set
    var comboStreak by mutableIntStateOf(0)
        private set
    private var comboBeforeAnswer = 0

    private var historyLoaded = false
    private var sessionIndex = 0
    private val recentCardIds = mutableListOf<Long>()
    private val recentPastCardIds = mutableListOf<Long>()
    private val recentTypes = mutableListOf<String>()
    private var nextPinnedCardId: Long? = initialPinnedCardId

    var showLessonCard by mutableStateOf(false)
    var shortInput by mutableStateOf("")
    var selectedChoice by mutableStateOf<String?>(null)
        private set
    var answered by mutableStateOf(false)
        private set
    var isCorrect by mutableStateOf(false)
        private set
    var feedbackReason by mutableStateOf("")
        private set
    var offerAiRecheck by mutableStateOf(false)
        private set
    var isAiRechecking by mutableStateOf(false)
        private set
    var reinforcementCreated by mutableStateOf(false)
        private set
    var backgroundReinforcementNotice by mutableStateOf(false)
        private set
    var weakConceptCleared by mutableStateOf(false)
        private set
    var dailyGoalAchievedBanner by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var shuffledChoices by mutableStateOf<List<String>>(emptyList())
        private set

    // Pre-study / on-demand unit theory sheet state
    var showTheorySheet by mutableStateOf(false)
        private set
    var theoryUnit by mutableStateOf<CurriculumUnitEntity?>(null)
        private set
    var theoryCards by mutableStateOf<List<LearningCardEntity>?>(null)
        private set
    var theoryError by mutableStateOf<String?>(null)
        private set
    private var viewedTheoryUnitIds by mutableStateOf<Set<Long>>(emptySet())
    private var theoryRequestedUnitId: Long? = null
    private var theoryToken = 0L
    private var theoryJob: Job? = null

    val shouldSuggestPreStudyTheory: Boolean
        get() {
            val u = activeUnit ?: return false
            return !isPastUnitReviewMode &&
                !allUnitsCompleted &&
                !showUnitCompleteGate &&
                !anyActiveUnitCardAttempted &&
                unitPracticedCount == 0 &&
                u.id !in viewedTheoryUnitIds
        }

    private var pendingCommit: PendingStudyCommit? = null
    private var activeCommitDeferred: Deferred<Pair<StudyAnswerOutcome, com.lvupme.app.data.repository.UnitReadiness>>? = null
    private var recheckJob: Job? = null
    private var loadJob: Job? = null
    private var questionToken = 0L
    private var modeToken = 0L
    private var lastAppliedPinnedId: Long? = initialPinnedCardId
    private var lastAppliedFocusUnitId: Long? = initialFocusUnitId
    private var lastAppliedExtraPractice: Boolean = initialContinueAfterComplete
    private var observedInitialUnits = false

    init {
        observeCurriculumUnitChanges()
        observeViewedTheoryUnits()
        observeReinforcementEvents()
        loadNextQuestion(prefetchIfMissing = false)
    }

    private fun observeViewedTheoryUnits() {
        viewModelScope.launch {
            container.settingsRepository.viewedTheoryUnitIdsFlow.collect { ids ->
                viewedTheoryUnitIds = ids
            }
        }
    }

    private fun observeReinforcementEvents() {
        viewModelScope.launch {
            repo.reinforcementEvents.collect { event ->
                if (event.subjectId == subjectId) {
                    if (answered && currentScheduled?.card?.id == event.cardId) {
                        reinforcementCreated = true
                    } else {
                        backgroundReinforcementNotice = true
                    }
                }
            }
        }
    }

    /**
     * Reactively tracks Room unit status updates (e.g., passing a checkpoint exam on ExamScreen
     * even if the user navigates back before completeExam finishes).
     */
    private fun observeCurriculumUnitChanges() {
        viewModelScope.launch {
            repo.observeUnits(subjectId).collect { units ->
                if (units.isEmpty()) return@collect
                val allDone = units.all { it.status == UnitStatus.COMPLETED }
                val latestActive = units.firstOrNull { it.status == UnitStatus.ACTIVE }
                if (!observedInitialUnits) {
                    observedInitialUnits = true
                    return@collect
                }
                val completionChanged = allDone != allUnitsCompleted
                allUnitsCompleted = allDone

                if (!isPastUnitReviewMode && !isLoading) {
                    val activeUnitChanged = latestActive != null && latestActive.id != activeUnit?.id
                    val activeUnitJustPrefetched = latestActive != null &&
                        latestActive.id == activeUnit?.id &&
                        latestActive.isPrefetched &&
                        unitTotalCards == 0 &&
                        !answered
                    if (activeUnitChanged || completionChanged || activeUnitJustPrefetched) {
                        modeToken++
                        continueAfterUnitComplete = false
                        showUnitCompleteGate = false
                        historyLoaded = false
                        loadNextQuestion(prefetchIfMissing = false, autoSpeak = false)
                    }
                }
            }
        }
    }

    private fun resetReviewRoundState() {
        reviewRoundCoveredIds.clear()
        reviewRoundTargetTotal = 0
        reviewRoundCompletedCount = 0
        reviewRoundCorrectCount = 0
        showPastReviewCompleteGate = false
    }

    private fun cancelInFlightRecheck() {
        recheckJob?.cancel()
        recheckJob = null
        isAiRechecking = false
    }

    fun applyPinnedCard(cardId: Long?) {
        if (cardId == null || cardId <= 0L) return
        if (cardId == lastAppliedPinnedId) return
        if (currentScheduled?.card?.id == cardId && !answered) {
            lastAppliedPinnedId = cardId
            return
        }
        cancelInFlightRecheck()
        lastAppliedPinnedId = cardId
        modeToken++
        focusUnitId = null
        resetReviewRoundState()
        showUnitCompleteGate = false
        continueAfterUnitComplete = false
        nextPinnedCardId = cardId
        loadNextQuestion(prefetchIfMissing = false)
    }

    fun applyFocusUnitArg(unitId: Long?) {
        if (unitId == lastAppliedFocusUnitId) return
        lastAppliedFocusUnitId = unitId
        switchToUnit(unitId)
    }

    fun switchToUnit(unitId: Long?) {
        cancelInFlightRecheck()
        modeToken++
        lastAppliedFocusUnitId = unitId
        focusUnitId = unitId
        resetReviewRoundState()
        showUnitCompleteGate = false
        continueAfterUnitComplete = false
        nextPinnedCardId = null
        historyLoaded = false
        recentCardIds.clear()
        recentPastCardIds.clear()
        recentTypes.clear()
        loadNextQuestion(prefetchIfMissing = false)
    }

    fun applyExtraPracticeArg(extra: Boolean) {
        if (extra == lastAppliedExtraPractice) return
        lastAppliedExtraPractice = extra
        if (!extra || continueAfterUnitComplete) return
        continueAfterUnitComplete = true
        if (showUnitCompleteGate) {
            showUnitCompleteGate = false
            loadNextQuestion(prefetchIfMissing = false)
        }
    }

    fun dismissBackgroundReinforcementNotice() {
        backgroundReinforcementNotice = false
    }

    fun dismissDailyGoalBanner() {
        dailyGoalAchievedBanner = null
    }

    fun continueExtraPracticeAfterUnitComplete() {
        continueAfterUnitComplete = true
        showUnitCompleteGate = false
        loadNextQuestion(prefetchIfMissing = false)
    }

    fun restartPastReviewRound() {
        resetReviewRoundState()
        recentCardIds.clear()
        loadNextQuestion(prefetchIfMissing = false)
    }

    /**
     * Immediately flushes any deferred short-answer commit on appScope before navigating away
     * (e.g., to ExamScreen while StudyScreen stays on the back stack).
     */
    fun flushPendingCommit() {
        cancelInFlightRecheck()
        val pending = pendingCommit ?: return
        pendingCommit = null
        offerAiRecheck = false
        val targetUnitSnapshot = focusUnitId
        val qSnap = questionToken
        val modeSnap = modeToken
        val deferred = container.appScope.async {
            val outcome = repo.recordStudyAnswer(
                pending.scheduled,
                pending.isCorrect,
                pending.userInput,
                backgroundScope = container.appScope
            )
            val readiness = repo.getUnitReadiness(subjectId, targetUnitId = targetUnitSnapshot)
            outcome to readiness
        }
        activeCommitDeferred = deferred
        viewModelScope.launch {
            val (outcome, readiness) = runCatching { deferred.await() }.getOrNull() ?: return@launch
            if (activeCommitDeferred === deferred) activeCommitDeferred = null
            handleAnswerOutcome(outcome, qSnap, alreadyPlayedWeakCleared = false)
            if (modeSnap == modeToken) {
                applyReadiness(readiness)
            }
        }
    }

    fun skipCurrentCard() {
        val current = currentScheduled ?: return
        if (answered || isLoading) return
        recentCardIds.add(current.card.id)
        if (current.isFromPastReview) {
            recentPastCardIds.add(current.card.id)
        }
        loadNextQuestion(prefetchIfMissing = false)
    }

    fun toggleLessonCard() {
        showLessonCard = !showLessonCard
    }

    fun openUnitTheory(targetUnitId: Long? = activeUnit?.id) {
        theoryJob?.cancel()
        val myToken = ++theoryToken
        val requestedId = targetUnitId ?: activeUnit?.id
        theoryRequestedUnitId = requestedId
        showTheorySheet = true
        theoryUnit = null
        theoryCards = null
        theoryError = null
        theoryJob = viewModelScope.launch {
            try {
                val (unit, cards) = repo.getUnitTheory(subjectId, requestedId)
                if (myToken != theoryToken) return@launch
                theoryUnit = unit
                theoryCards = cards
                if (unit != null) {
                    if (cards.isNotEmpty()) {
                        if (currentScheduled == null && !isLoading && !showUnitCompleteGate && !showPastReviewCompleteGate) {
                            loadNextQuestion(prefetchIfMissing = false, autoSpeak = false)
                        } else if (unit.id == activeUnit?.id && unitTotalCards == 0) {
                            val readiness = repo.getUnitReadiness(subjectId, targetUnitId = focusUnitId)
                            applyReadiness(readiness)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (myToken != theoryToken) return@launch
                theoryError = e.message ?: "단원 이론을 불러오지 못했습니다."
            }
        }
    }

    fun retryUnitTheory() {
        openUnitTheory(theoryRequestedUnitId)
    }

    fun dismissUnitTheory() {
        theoryToken++
        theoryJob?.cancel()
        theoryJob = null
        showTheorySheet = false
        container.ttsHelper.stop()
    }

    private fun applyReadiness(readiness: com.lvupme.app.data.repository.UnitReadiness) {
        val unitChanged = readiness.unit?.id != activeUnit?.id
        activeUnit = readiness.unit
        unitReadiness = readiness.readiness
        unitPracticedCount = readiness.practicedCards
        unitTotalCards = readiness.totalCards
        anyActiveUnitCardAttempted = readiness.anyCardAttempted
        allUnitsCompleted = readiness.allUnitsCompleted
        isPastUnitReviewMode = readiness.isFocusUnitReview
        if (unitChanged) {
            hadUnfinishedActiveUnitInSession = false
        }
        if (!readiness.isFocusUnitReview && !readiness.allUnitsCompleted && readiness.totalCards > 0 && readiness.readiness < 1f) {
            hadUnfinishedActiveUnitInSession = true
        }
        if (focusUnitId != null && (!readiness.isFocusUnitReview || readiness.unit?.id != focusUnitId)) {
            focusUnitId = null
        }
        if (readiness.isFocusUnitReview && reviewRoundTargetTotal == 0 && readiness.focusRoundTotalCards > 0) {
            reviewRoundTargetTotal = readiness.focusRoundTotalCards
        }
    }

    private fun handleAnswerOutcome(
        outcome: StudyAnswerOutcome,
        qSnap: Long,
        alreadyPlayedWeakCleared: Boolean
    ) {
        if (qSnap == questionToken) {
            if (outcome.reinforcementCreated) {
                reinforcementCreated = true
            }
            if (outcome.weakCleared) {
                weakConceptCleared = true
                if (!alreadyPlayedWeakCleared) {
                    container.soundEffectManager.playWeakCleared()
                }
            }
        }
        if (outcome.dailyGoalAchieved) {
            dailyGoalAchievedBanner = outcome.todayCount to outcome.dailyGoal
            viewModelScope.launch {
                delay(340L)
                container.soundEffectManager.playDailyGoal()
            }
        }
    }

    /**
     * Commits deferred study result on appScope (IO) and updates Compose state strictly on Main (viewModelScope).
     */
    private suspend fun ensurePendingCommitted(alreadyPlayedWeakCleared: Boolean = false) {
        val pending = pendingCommit ?: return
        pendingCommit = null
        val targetUnitSnapshot = focusUnitId
        val modeSnap = modeToken
        val qSnap = questionToken
        val deferred = container.appScope.async {
            val outcome = repo.recordStudyAnswer(
                pending.scheduled,
                pending.isCorrect,
                pending.userInput,
                backgroundScope = container.appScope
            )
            val readiness = repo.getUnitReadiness(subjectId, targetUnitId = targetUnitSnapshot)
            outcome to readiness
        }
        activeCommitDeferred = deferred
        val (outcome, readiness) = deferred.await()
        if (activeCommitDeferred === deferred) activeCommitDeferred = null
        handleAnswerOutcome(outcome, qSnap, alreadyPlayedWeakCleared = alreadyPlayedWeakCleared)
        if (modeSnap == modeToken) {
            applyReadiness(readiness)
        }
    }

    fun loadNextQuestion(prefetchIfMissing: Boolean = false, autoSpeak: Boolean = true) {
        cancelInFlightRecheck()
        loadJob?.cancel()
        val myQuestionToken = ++questionToken
        val myModeToken = modeToken
        loadJob = viewModelScope.launch {
            // Show loading immediately before awaiting any pending DB/AI reinforcement commit
            isLoading = true
            errorMsg = null
            answered = false
            selectedChoice = null
            shortInput = ""
            feedbackReason = ""
            offerAiRecheck = false
            reinforcementCreated = false
            weakConceptCleared = false
            backgroundReinforcementNotice = false
            showLessonCard = false

            // Ensure any deferred/in-flight answer commit finishes BEFORE selecting next card
            ensurePendingCommitted()
            activeCommitDeferred?.let { deferred ->
                runCatching { deferred.await() }
                if (activeCommitDeferred === deferred) activeCommitDeferred = null
            }

            if (myQuestionToken != questionToken || myModeToken != modeToken) return@launch

            runCatching {
                if (!historyLoaded) {
                    val snap = repo.getRecentSessionHistory(subjectId)
                    sessionIndex = snap.totalAttempts
                    recentCardIds.clear()
                    recentCardIds.addAll(snap.recentCardIds)
                    recentPastCardIds.clear()
                    recentPastCardIds.addAll(snap.recentPastCardIds)
                    recentTypes.clear()
                    recentTypes.addAll(snap.recentQuestionTypes)
                    historyLoaded = true
                }

                val targetUnit = focusUnitId
                if (prefetchIfMissing) {
                    if (targetUnit != null) {
                        repo.ensureUnitPrefetched(subjectId, targetUnit)
                    } else {
                        repo.ensureActiveUnitPrefetched(subjectId)
                    }
                }

                var readiness = repo.getUnitReadiness(subjectId, targetUnitId = targetUnit)
                applyReadiness(readiness)

                val pinnedNow = nextPinnedCardId

                // Self-recover if active unit has 0 cards (e.g., transient prefetch failure during expansion)
                if (!isPastUnitReviewMode && !allUnitsCompleted && unitTotalCards == 0 && pinnedNow == null) {
                    runCatching { repo.ensureActiveUnitPrefetched(subjectId) }
                    readiness = repo.getUnitReadiness(subjectId, targetUnitId = targetUnit)
                    applyReadiness(readiness)
                }

                val roundTarget = effectiveReviewRoundTotal

                // Gate 1: Focused past-unit review round completed (snapshot target prevents mid-round shift)
                if (isPastUnitReviewMode && roundTarget > 0 && reviewRoundCompletedCount >= roundTarget && pinnedNow == null) {
                    val wasAlreadyGated = showPastReviewCompleteGate
                    showPastReviewCompleteGate = true
                    showUnitCompleteGate = false
                    currentScheduled = null
                    if (!wasAlreadyGated) {
                        container.soundEffectManager.playUnitComplete()
                    }
                    return@runCatching null to true
                }

                // Gate 2: Active unit reached 100% readiness (방식 A)
                if (!isPastUnitReviewMode &&
                    !allUnitsCompleted &&
                    unitTotalCards > 0 &&
                    unitReadiness >= 1f &&
                    !continueAfterUnitComplete &&
                    pinnedNow == null
                ) {
                    val wasAlreadyGated = showUnitCompleteGate
                    showUnitCompleteGate = true
                    showPastReviewCompleteGate = false
                    currentScheduled = null
                    if (!wasAlreadyGated && hadUnfinishedActiveUnitInSession) {
                        hadUnfinishedActiveUnitInSession = false
                        container.soundEffectManager.playUnitComplete()
                    }
                    return@runCatching null to true
                }

                showUnitCompleteGate = false
                showPastReviewCompleteGate = false

                val effectiveFocusId = if (isPastUnitReviewMode) focusUnitId else null
                val coveredSnapshot = if (isPastUnitReviewMode) reviewRoundCoveredIds.toSet() else emptySet()

                var next = repo.nextStudyQuestion(
                    subjectId = subjectId,
                    sessionIndex = sessionIndex,
                    recentCardIds = recentCardIds,
                    recentQuestionTypes = recentTypes,
                    recentPastCardIds = recentPastCardIds,
                    pinnedCardId = pinnedNow,
                    focusUnitId = effectiveFocusId,
                    sessionCoveredCardIds = coveredSnapshot
                )
                if (next == null) {
                    if (effectiveFocusId != null) {
                        repo.ensureUnitPrefetched(subjectId, effectiveFocusId)
                    } else {
                        repo.ensureActiveUnitPrefetched(subjectId)
                    }
                    readiness = repo.getUnitReadiness(subjectId, targetUnitId = focusUnitId)
                    applyReadiness(readiness)
                    next = repo.nextStudyQuestion(
                        subjectId = subjectId,
                        sessionIndex = sessionIndex,
                        recentCardIds = recentCardIds,
                        recentQuestionTypes = recentTypes,
                        recentPastCardIds = recentPastCardIds,
                        pinnedCardId = pinnedNow,
                        focusUnitId = if (isPastUnitReviewMode) focusUnitId else null,
                        sessionCoveredCardIds = if (isPastUnitReviewMode) reviewRoundCoveredIds.toSet() else emptySet()
                    )
                }
                nextPinnedCardId = null
                if (pinnedNow == null) {
                    lastAppliedPinnedId = null
                }
                next to false
            }.onSuccess { (next, gated) ->
                if (myQuestionToken != questionToken || myModeToken != modeToken) return@onSuccess
                if (gated) {
                    isLoading = false
                    return@onSuccess
                }
                currentScheduled = next
                if (next != null) {
                    val choices = runCatching {
                        json.decodeFromString<List<String>>(next.question.choicesJson)
                    }.getOrDefault(emptyList())
                    shuffledChoices = choices.shuffled()

                    val sub = container.database.subjectDao().getById(subjectId)
                    val settings = container.settingsRepository.getSettings()
                    val speakText = next.card.ttsText.ifBlank { next.card.title }
                    if (autoSpeak && sub != null && sub.ttsEnabled && settings.ttsAutoPlayDefault && speakText.isNotBlank()) {
                        container.ttsHelper.speak(
                            text = speakText,
                            localeTag = sub.ttsLocale,
                            speechRate = settings.ttsSpeechRate,
                            speakKey = "study_full_${next.card.id}"
                        )
                    }
                } else {
                    errorMsg = "표시할 학습 카드가 없습니다. 상단 새로고침 버튼으로 카드를 생성해 주세요."
                }
                isLoading = false
            }.onFailure { e ->
                if (myQuestionToken != questionToken || myModeToken != modeToken) return@onFailure
                errorMsg = e.message ?: "학습 카드를 불러오지 못했습니다."
                isLoading = false
            }
        }
    }

    fun submitMultipleChoice(choice: String) {
        val scheduled = currentScheduled ?: return
        if (answered) return
        selectedChoice = choice
        val correct = AnswerGrader.isMultipleChoiceMatch(choice, scheduled.question.answerText, shuffledChoices)
        val reason = scheduled.question.wrongReason.ifBlank { scheduled.card.microSummary }
        recordUiAndCommit(scheduled, correct, choice, reason, deferDbCommit = false)
    }

    fun submitShortAnswer() {
        val scheduled = currentScheduled ?: return
        if (answered || shortInput.isBlank()) return
        val accepted = runCatching {
            json.decodeFromString<List<String>>(scheduled.question.acceptedAnswersJson)
        }.getOrDefault(emptyList())
        val local = AnswerGrader.gradeShortAnswer(shortInput, scheduled.question.answerText, accepted)
        val reason = scheduled.question.wrongReason.ifBlank { scheduled.card.microSummary }
        val canRecheck = !local.isCorrect && local.shouldOfferAiRecheck
        offerAiRecheck = canRecheck
        // Defer DB commit while AI semantic recheck is offered so a successful recheck saves TRUE cleanly
        recordUiAndCommit(scheduled, local.isCorrect, shortInput, reason, deferDbCommit = canRecheck)
    }

    private fun recordUiAndCommit(
        scheduled: ScheduledQuestion,
        correct: Boolean,
        userInput: String,
        reason: String,
        deferDbCommit: Boolean
    ) {
        answered = true
        isCorrect = correct
        reinforcementCreated = false
        weakConceptCleared = false
        comboBeforeAnswer = comboStreak
        comboStreak = if (correct) comboStreak + 1 else 0
        feedbackReason = reason
        showLessonCard = true
        val predictedWeakCleared = correct &&
            scheduled.reviewState.isWeak &&
            (scheduled.reviewState.consecutiveCorrect + 1) >= 2
        when {
            predictedWeakCleared -> container.soundEffectManager.playWeakCleared()
            correct -> container.soundEffectManager.playCorrect(comboStreak)
            else -> container.soundEffectManager.playWrong()
        }
        sessionIndex++
        recentCardIds.add(scheduled.card.id)
        if (scheduled.isFromPastReview) {
            recentPastCardIds.add(scheduled.card.id)
        }
        recentTypes.add(scheduled.question.type)

        if (isPastUnitReviewMode && scheduled.card.unitId == focusUnitId) {
            if (reviewRoundCoveredIds.add(scheduled.card.id)) {
                reviewRoundCompletedCount = reviewRoundCoveredIds.size
                if (correct) {
                    reviewRoundCorrectCount++
                }
            }
        }

        if (deferDbCommit) {
            pendingCommit = PendingStudyCommit(scheduled, correct, userInput)
        } else {
            pendingCommit = null
            val targetUnitSnapshot = focusUnitId
            val modeSnap = modeToken
            val qSnap = questionToken
            val deferred = container.appScope.async {
                val outcome = repo.recordStudyAnswer(
                    scheduled,
                    correct,
                    userInput,
                    backgroundScope = container.appScope
                )
                val readiness = repo.getUnitReadiness(subjectId, targetUnitId = targetUnitSnapshot)
                outcome to readiness
            }
            activeCommitDeferred = deferred
            viewModelScope.launch {
                val (outcome, readiness) = runCatching { deferred.await() }.getOrNull() ?: return@launch
                if (activeCommitDeferred === deferred) activeCommitDeferred = null
                handleAnswerOutcome(outcome, qSnap, alreadyPlayedWeakCleared = predictedWeakCleared)
                if (modeSnap == modeToken) {
                    applyReadiness(readiness)
                }
            }
        }
    }

    fun requestAiRecheck(subjectName: String) {
        val scheduled = currentScheduled ?: return
        if (isAiRechecking || !offerAiRecheck) return
        isAiRechecking = true
        val inputSnapshot = shortInput
        val myQuestionToken = questionToken
        val myModeToken = modeToken

        recheckJob?.cancel()
        recheckJob = viewModelScope.launch {
            runCatching {
                container.geminiClient.gradeShortAnswer(
                    subject = subjectName,
                    prompt = scheduled.question.prompt,
                    expectedAnswer = scheduled.question.answerText,
                    userAnswer = inputSnapshot
                )
            }.onSuccess { aiGrade ->
                if (myQuestionToken != questionToken || myModeToken != modeToken) return@onSuccess
                val wasWrong = !isCorrect
                isCorrect = aiGrade.isCorrect
                feedbackReason = aiGrade.explanation
                offerAiRecheck = false
                val predictedWeakCleared = aiGrade.isCorrect &&
                    scheduled.reviewState.isWeak &&
                    (scheduled.reviewState.consecutiveCorrect + 1) >= 2
                if (aiGrade.isCorrect) {
                    comboStreak = comboBeforeAnswer + 1
                    if (wasWrong) {
                        if (predictedWeakCleared) {
                            container.soundEffectManager.playWeakCleared()
                        } else {
                            container.soundEffectManager.playCorrect(comboStreak)
                        }
                    }
                    if (wasWrong && isPastUnitReviewMode && scheduled.card.unitId == focusUnitId) {
                        reviewRoundCorrectCount++
                    }
                }
                // Now commit the FINAL authoritative AI grade to Room DB
                pendingCommit = PendingStudyCommit(scheduled, aiGrade.isCorrect, inputSnapshot)
                ensurePendingCommitted(alreadyPlayedWeakCleared = wasWrong && predictedWeakCleared)
            }.onFailure { e ->
                if (e is CancellationException) throw e
                if (myQuestionToken != questionToken || myModeToken != modeToken) return@onFailure
                val baseReason = feedbackReason
                    .lineSequence()
                    .filterNot { it.trim().startsWith("(AI 재채점 오류:") }
                    .joinToString("\n")
                    .trim()
                val errSuffix = "(AI 재채점 오류: ${e.message})"
                feedbackReason = if (baseReason.isBlank()) errSuffix else "$baseReason\n$errSuffix"
            }
            if (myQuestionToken == questionToken) {
                isAiRechecking = false
            }
        }
    }

    override fun onCleared() {
        cancelInFlightRecheck()
        container.ttsHelper.stop()
        // Flush any deferred pending commit on appScope so leaving the screen never drops the attempt
        val pending = pendingCommit
        pendingCommit = null
        if (pending != null) {
            container.appScope.launch {
                val outcome = runCatching {
                    repo.recordStudyAnswer(
                        pending.scheduled,
                        pending.isCorrect,
                        pending.userInput,
                        backgroundScope = container.appScope
                    )
                }.getOrNull()
                if (outcome?.dailyGoalAchieved == true) {
                    container.soundEffectManager.playDailyGoal()
                }
            }
        }
        super.onCleared()
    }
}

private data class ExamCompletionOutcome(
    val result: ExamSessionEntity,
    val readiness: com.lvupme.app.data.repository.UnitReadiness,
    val nextTargetId: Long?,
    val finalWrongs: List<ExamWrongItemDto>
)

class ExamViewModel(
    private val container: AppContainer,
    val subjectId: Long,
    initialUnitId: Long? = null
) : ViewModel() {
    private val repo = container.learningRepository

    var targetUnitId by mutableStateOf(initialUnitId)
        private set
    var activeUnit by mutableStateOf<CurriculumUnitEntity?>(null)
        private set
    var unitReadiness by mutableStateOf(0f)
        private set
    var unitTotalCards by mutableIntStateOf(0)
        private set
    var allUnitsCompleted by mutableStateOf(false)
        private set
    var isRetakeCompletedUnit by mutableStateOf(false)
        private set
    var lastExamWasRetake by mutableStateOf(false)
        private set

    var isLoading by mutableStateOf(false)
        private set
    var loadingStageText by mutableStateOf("시험을 준비하고 있어요...")
        private set
    var errorMsg by mutableStateOf<String?>(null)
        private set

    var activeExamType by mutableStateOf<String?>(null)
        private set
    var activeExamTitle by mutableStateOf("")
        private set
    var questions by mutableStateOf<List<LevelTestQuestionDto>>(emptyList())
        private set
    var currentIndex by mutableIntStateOf(0)
        private set
    var shortInput by mutableStateOf("")
    var correctCount by mutableIntStateOf(0)
        private set
    val wrongItems = mutableStateListOf<ExamWrongItemDto>()
    private val ambiguousWrongQuestionNumbers = mutableSetOf<Int>()
    private val rawQuestionRecords = mutableListOf<Triple<LevelTestQuestionDto, String, Boolean>>()
    var finishedResult by mutableStateOf<ExamSessionEntity?>(null)
        private set
    var lastWrongItems by mutableStateOf<List<ExamWrongItemDto>>(emptyList())
        private set
    var lastExamTitle by mutableStateOf("")
        private set
    var lastExamUnitId by mutableStateOf<Long?>(null)
        private set

    private var activeChallengeUnitId: Long? = null
    private var unitInfoJob: Job? = null
    private var loadExamJob: Job? = null
    private var observedInitialUnits = false

    init {
        refreshUnitInfo()
        observeCurriculumUnitChanges()
    }

    fun cancelPreExamLoading() {
        if (activeExamType != null) return
        loadExamJob?.cancel()
        loadExamJob = null
        isLoading = false
        errorMsg = null
    }

    fun cancelActiveExam() {
        if (isLoading) return
        container.ttsHelper.stop()
        activeExamType = null
        activeExamTitle = ""
        questions = emptyList()
        currentIndex = 0
        shortInput = ""
        correctCount = 0
        wrongItems.clear()
        ambiguousWrongQuestionNumbers.clear()
        rawQuestionRecords.clear()
        activeChallengeUnitId = null
        errorMsg = null
    }

    override fun onCleared() {
        container.ttsHelper.stop()
        super.onCleared()
    }

    private fun observeCurriculumUnitChanges() {
        viewModelScope.launch {
            repo.observeUnits(subjectId).collect { units ->
                if (units.isEmpty()) return@collect
                if (!observedInitialUnits) {
                    observedInitialUnits = true
                    return@collect
                }
                if (activeExamType == null && !isLoading) {
                    val allDone = units.all { it.status == UnitStatus.COMPLETED }
                    val latestActive = units.firstOrNull { it.status == UnitStatus.ACTIVE }
                    if (allDone != allUnitsCompleted || (targetUnitId == null && latestActive?.id != activeUnit?.id)) {
                        if (!allDone && allUnitsCompleted) {
                            // Curriculum expanded to next stage while ExamScreen was active/rotated
                            targetUnitId = null
                            finishedResult = null
                        }
                        refreshUnitInfo()
                    }
                }
            }
        }
    }

    fun selectExamUnit(unitId: Long?) {
        if (isLoading || activeExamType != null) return
        targetUnitId = unitId
        finishedResult = null
        lastWrongItems = emptyList()
        errorMsg = null
        refreshUnitInfo()
    }

    fun refreshUnitInfo() {
        unitInfoJob?.cancel()
        val requested = targetUnitId
        unitInfoJob = viewModelScope.launch {
            val readiness = repo.getUnitReadiness(subjectId, targetUnitId = requested)
            activeUnit = readiness.unit
            unitReadiness = readiness.readiness
            unitTotalCards = readiness.totalCards
            allUnitsCompleted = readiness.allUnitsCompleted
            isRetakeCompletedUnit = readiness.unit?.status == UnitStatus.COMPLETED
            if (requested != null && readiness.unit?.id != requested) {
                targetUnitId = null
            }
        }
    }

    fun startCheckpointExam() {
        if (isLoading || activeExamType != null) return
        val unit = activeUnit ?: return
        if (unit.status == UnitStatus.LOCKED) {
            errorMsg = "잠긴 단원은 시험에 응시할 수 없습니다."
            return
        }
        unitInfoJob?.cancel()
        loadingStageText = "단원 체크포인트 시험을 구성하고 있어요..."
        isLoading = true
        errorMsg = null
        finishedResult = null
        lastWrongItems = emptyList()
        wrongItems.clear()
        ambiguousWrongQuestionNumbers.clear()
        rawQuestionRecords.clear()
        correctCount = 0
        currentIndex = 0
        shortInput = ""
        activeChallengeUnitId = null
        loadExamJob?.cancel()
        loadExamJob = viewModelScope.launch {
            runCatching {
                repo.ensureUnitPrefetched(subjectId, unit.id)
                repo.buildUnitCheckpointQuestions(subjectId, unit.id)
            }.onSuccess { qs ->
                if (qs.isEmpty()) {
                    errorMsg = "출제할 단원 문제가 아직 없습니다."
                } else {
                    activeExamType = ExamType.UNIT_CHECKPOINT
                    activeExamTitle = if (unit.status == UnitStatus.COMPLETED) {
                        "${unit.orderIndex}단원 복습 시험"
                    } else {
                        "${unit.orderIndex}단원 체크포인트 시험"
                    }
                    questions = qs.shuffleMcChoices()
                }
                isLoading = false
            }.onFailure { e ->
                if (e is CancellationException) throw e
                errorMsg = e.message ?: "단원 시험 생성 실패"
                isLoading = false
            }
        }
    }

    fun startMockExam() {
        if (isLoading || activeExamType != null) return
        unitInfoJob?.cancel()
        loadingStageText = "AI가 실전 종합 모의시험 10문제를 출제하고 있어요..."
        isLoading = true
        errorMsg = null
        finishedResult = null
        lastWrongItems = emptyList()
        wrongItems.clear()
        ambiguousWrongQuestionNumbers.clear()
        rawQuestionRecords.clear()
        correctCount = 0
        currentIndex = 0
        shortInput = ""
        activeChallengeUnitId = null
        loadExamJob?.cancel()
        loadExamJob = viewModelScope.launch {
            runCatching {
                repo.generateMockExamQuestions(subjectId)
            }.onSuccess { (title, qs) ->
                if (qs.isEmpty()) {
                    errorMsg = "AI가 모의시험 문항을 생성하지 못했습니다. 다시 시도해 주세요."
                } else {
                    activeExamType = ExamType.MOCK_EXAM
                    activeExamTitle = title
                    questions = qs.shuffleMcChoices()
                }
                isLoading = false
            }.onFailure { e ->
                if (e is CancellationException) throw e
                errorMsg = e.message ?: "AI 모의시험 생성 실패"
                isLoading = false
            }
        }
    }

    fun startAdvancedChallenge(unitId: Long? = null, fullScope: Boolean = false) {
        if (isLoading || activeExamType != null) return
        unitInfoJob?.cancel()
        val resolvedUnitId = if (fullScope) null else (unitId ?: activeUnit?.id ?: targetUnitId)
        loadingStageText = "AI가 심화 응용문제 8문제를 출제하고 있어요..."
        isLoading = true
        errorMsg = null
        finishedResult = null
        lastWrongItems = emptyList()
        wrongItems.clear()
        ambiguousWrongQuestionNumbers.clear()
        rawQuestionRecords.clear()
        correctCount = 0
        currentIndex = 0
        shortInput = ""
        activeChallengeUnitId = resolvedUnitId
        loadExamJob?.cancel()
        loadExamJob = viewModelScope.launch {
            runCatching {
                repo.generateAdvancedChallengeQuestions(subjectId, resolvedUnitId, fullScope = fullScope)
            }.onSuccess { (title, qs) ->
                if (qs.isEmpty()) {
                    errorMsg = "AI가 심화 응용문제를 생성하지 못했습니다. 다시 시도해 주세요."
                } else {
                    activeExamType = ExamType.ADVANCED_CHALLENGE
                    activeExamTitle = title
                    questions = qs.shuffleMcChoices()
                }
                isLoading = false
            }.onFailure { e ->
                if (e is CancellationException) throw e
                errorMsg = e.message ?: "AI 심화 응용문제 생성 실패"
                isLoading = false
            }
        }
    }

    fun submitExamAnswer(q: LevelTestQuestionDto, userAns: String) {
        if (isLoading || activeExamType == null || questions.isEmpty() || questions.getOrNull(currentIndex) != q) return
        container.soundEffectManager.playExamTap()
        val ok: Boolean
        var offerAiRecheck = false
        if (q.type == QuestionType.SHORT_ANSWER) {
            val local = AnswerGrader.gradeShortAnswer(userAns, q.answerText, q.acceptedAnswers)
            ok = local.isCorrect
            offerAiRecheck = !local.isCorrect && local.shouldOfferAiRecheck
        } else {
            ok = AnswerGrader.isMultipleChoiceMatch(userAns, q.answerText, q.choices)
        }
        rawQuestionRecords.add(Triple(q, userAns.trim(), ok))
        if (ok) {
            correctCount++
        } else {
            val qNum = currentIndex + 1
            if (offerAiRecheck) {
                ambiguousWrongQuestionNumbers.add(qNum)
            }
            wrongItems.add(
                ExamWrongItemDto(
                    questionNumber = qNum,
                    prompt = q.prompt,
                    userAnswer = userAns.trim(),
                    correctAnswer = q.answerText,
                    explanation = q.explanation
                )
            )
        }
        shortInput = ""

        if (currentIndex + 1 < questions.size) {
            currentIndex++
        } else {
            val type = activeExamType ?: ExamType.MOCK_EXAM
            val titleSnapshot = activeExamTitle
            val examUnit = activeUnit
            val unitId = when (type) {
                ExamType.UNIT_CHECKPOINT -> examUnit?.id
                ExamType.ADVANCED_CHALLENGE -> activeChallengeUnitId
                else -> null
            }
            val wasRetake = type == ExamType.UNIT_CHECKPOINT && examUnit?.status == UnitStatus.COMPLETED
            val totalQs = questions.size
            val baseCorrect = correctCount
            val wrongCopy = wrongItems.toList()
            val ambiguousCopy = ambiguousWrongQuestionNumbers.toSet()
            val rawRecordsCopy = rawQuestionRecords.toList()
            loadingStageText = if (ambiguousCopy.isNotEmpty()) {
                "주관식 답안 AI 의미 재채점 및 성취 분석 중..."
            } else {
                "시험 결과를 채점하고 AI 피드백을 작성하고 있어요..."
            }
            isLoading = true
            // Complete & persist exam on appScope so rotation/back never drops results or unit unlock
            container.appScope.launch {
                val outcome = runCatching {
                    val (extraCorrect, finalWrongs) = repo.recheckAmbiguousExamAnswers(
                        subjectId = subjectId,
                        wrongItems = wrongCopy,
                        ambiguousQuestionNumbers = ambiguousCopy
                    )
                    val remainingWrongNums = finalWrongs.mapTo(HashSet()) { it.questionNumber }
                    val checkpointOutcomes = if (type == ExamType.UNIT_CHECKPOINT) {
                        rawRecordsCopy.mapIndexedNotNull { idx, (ques, ansText, localOk) ->
                            if (ques.cardId <= 0L) null
                            else {
                                val qNumber = idx + 1
                                val finalOk = localOk || (qNumber !in remainingWrongNums)
                                com.lvupme.app.data.repository.LearningRepository.CheckpointQuestionOutcome(
                                    cardId = ques.cardId,
                                    questionId = ques.questionId,
                                    questionType = ques.type,
                                    userInput = ansText,
                                    isCorrect = finalOk
                                )
                            }
                        }
                    } else emptyList()
                    val finalCorrect = (baseCorrect + extraCorrect).coerceAtMost(totalQs)
                    val result = repo.completeExam(
                        subjectId = subjectId,
                        unitId = unitId,
                        examType = type,
                        totalQuestions = totalQs,
                        correctCount = finalCorrect,
                        wrongItems = finalWrongs,
                        checkpointOutcomes = checkpointOutcomes,
                        backgroundScope = container.appScope
                    )
                    // If an active unit passed checkpoint, advance to the newly unlocked active unit (targetUnitId = null).
                    // If retaking a past completed unit or running advanced challenge, preserve current targetUnitId.
                    val nextTargetId = when {
                        type == ExamType.UNIT_CHECKPOINT && !wasRetake && result.passed -> null
                        wasRetake -> unitId
                        else -> targetUnitId
                    }
                    val readiness = repo.getUnitReadiness(subjectId, targetUnitId = nextTargetId)
                    ExamCompletionOutcome(result, readiness, nextTargetId, finalWrongs)
                }
                viewModelScope.launch {
                    outcome.onSuccess { (result, readiness, nextTargetId, finalWrongs) ->
                        finishedResult = result
                        lastWrongItems = finalWrongs
                        lastExamTitle = titleSnapshot
                        lastExamUnitId = unitId
                        lastExamWasRetake = wasRetake
                        activeExamType = null
                        questions = emptyList()
                        ambiguousWrongQuestionNumbers.clear()
                        targetUnitId = nextTargetId
                        activeUnit = readiness.unit
                        unitReadiness = readiness.readiness
                        unitTotalCards = readiness.totalCards
                        allUnitsCompleted = readiness.allUnitsCompleted
                        isRetakeCompletedUnit = readiness.unit?.status == UnitStatus.COMPLETED
                        container.soundEffectManager.playExamResult(result.passed, result.scorePercent)
                    }.onFailure { e ->
                        errorMsg = e.message ?: "시험 결과 저장 중 오류가 발생했습니다."
                        activeExamType = null
                        questions = emptyList()
                        ambiguousWrongQuestionNumbers.clear()
                    }
                    isLoading = false
                }
            }
        }
    }
}

class CurriculumRevisionViewModel(
    private val container: AppContainer,
    val subjectId: Long
) : ViewModel() {
    private val repo = container.learningRepository
    private var nextMsgId = 1L

    var snapshot by mutableStateOf<CurriculumRevisionSnapshot?>(null)
        private set
    var isInitializing by mutableStateOf(true)
        private set

    val messages = mutableStateListOf<ChatUiMessage>()
    var inputText by mutableStateOf("")
    var isChatLoading by mutableStateOf(false)
        private set
    var errorMsg by mutableStateOf<String?>(null)
        private set
    var failedMessage by mutableStateOf<String?>(null)
        private set

    var pendingProposal by mutableStateOf<CurriculumRevisionReplyDto?>(null)
        private set
    var editSubTopic by mutableStateOf("")
    var editLevel by mutableStateOf("")

    var isApplying by mutableStateOf(false)
        private set
    var applyErrorMsg by mutableStateOf<String?>(null)
        private set
    var appliedResult by mutableStateOf<CurriculumRevisionApplyResult?>(null)
        private set

    init {
        loadInitialSnapshot()
    }

    private fun loadInitialSnapshot() {
        viewModelScope.launch {
            val snap = runCatching { repo.getCurriculumRevisionSnapshot(subjectId) }.getOrNull()
            snapshot = snap
            isInitializing = false
            if (snap == null) {
                errorMsg = "과목 정보를 찾을 수 없습니다."
                return@launch
            }
            if (messages.isEmpty()) {
                val compCount = snap.completedUnits.size
                val remCount = snap.remainingUnits.size
                val intro = if (remCount > 0) {
                    "안녕하세요! '${snap.subject.name} (${snap.subject.subTopic} · ${snap.subject.userLevel})' 커리큘럼 수정을 도와드릴게요 ⚡\n" +
                        "이미 완료한 ${compCount}개 단원은 그대로 보존하고, ${snap.nextStartOrderIndex}단원부터 남은 ${remCount}개 단원을 원하는 주제·난이도로 다시 짜거나 전체 단원 수를 더 늘릴 수도 있어요. 어떻게 바꿔볼까요?"
                } else {
                    "안녕하세요! '${snap.subject.name} (${snap.subject.subTopic})'의 기존 ${compCount}개 단원을 모두 완료하셨네요 🎉\n" +
                        "기존 완료 단원은 모두 유지한 채 ${snap.nextStartOrderIndex}단원부터 이어질 새 커리큘럼 주제나 원하는 단원 수를 자유롭게 말씀해 주세요!"
                }
                messages.add(ChatUiMessage(id = nextMsgId++, role = "assistant", content = intro))
            }
        }
    }

    fun sendMessage(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() || isChatLoading || isApplying) return
        if (failedMessage != null && messages.lastOrNull()?.role == "user") {
            messages.removeAt(messages.lastIndex)
        }
        messages.add(ChatUiMessage(id = nextMsgId++, role = "user", content = trimmed))
        inputText = ""
        errorMsg = null
        failedMessage = null
        requestRevisionReply(trimmed)
    }

    fun retryFailedMessage() {
        val last = failedMessage ?: return
        if (isChatLoading || isApplying) return
        errorMsg = null
        failedMessage = null
        requestRevisionReply(last)
    }

    private fun requestRevisionReply(lastUserText: String) {
        isChatLoading = true
        viewModelScope.launch {
            runCatching {
                val latestSnap = repo.getCurriculumRevisionSnapshot(subjectId)
                    ?: error("과목 정보를 불러오지 못했습니다.")
                snapshot = latestSnap
                val completedTitles = latestSnap.completedUnits.map {
                    "${it.orderIndex}단원: ${it.title} (${it.description})"
                }
                val remainingTitles = latestSnap.remainingUnits.map {
                    val tag = if (it.status == UnitStatus.ACTIVE) "진행 중" else "잠금"
                    "${it.orderIndex}단원 [$tag]: ${it.title} (${it.description})"
                }
                val history = messages.map { ChatMessageDto(role = it.role, content = it.content) }
                container.geminiClient.curriculumRevisionChat(
                    subjectName = latestSnap.subject.name,
                    currentSubTopic = latestSnap.subject.subTopic,
                    currentGoalSummary = latestSnap.subject.goalSummary,
                    currentLevel = latestSnap.subject.userLevel,
                    completedUnitTitles = completedTitles,
                    remainingUnitTitles = remainingTitles,
                    weakTopics = latestSnap.weakTopics,
                    startOrderIndex = latestSnap.nextStartOrderIndex,
                    history = history
                )
            }.onSuccess { reply ->
                if (reply.assistantReply.isNotBlank()) {
                    messages.add(ChatUiMessage(id = nextMsgId++, role = "assistant", content = reply.assistantReply))
                }
                val validUnits = reply.remainingUnits.filter { it.title.isNotBlank() }
                if (reply.readyToApply && validUnits.isNotEmpty()) {
                    val baseSubject = snapshot?.subject
                    editSubTopic = reply.updatedSubTopic.trim().ifBlank { baseSubject?.subTopic.orEmpty() }
                    editLevel = reply.updatedLevel.trim().ifBlank { baseSubject?.userLevel.orEmpty() }
                    pendingProposal = reply.copy(remainingUnits = validUnits)
                } else {
                    pendingProposal = null
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                errorMsg = e.message ?: "AI 커리큘럼 재설계 응답 중 오류가 발생했습니다."
                failedMessage = lastUserText
            }
            isChatLoading = false
        }
    }

    fun applyRevision() {
        val proposal = pendingProposal ?: return
        if (isApplying || appliedResult != null) return
        isApplying = true
        applyErrorMsg = null
        val targetSubTopic = editSubTopic.trim()
        val targetLevel = editLevel.trim()
        val targetGoal = proposal.updatedGoalSummary.trim()
        val unitsToApply = proposal.remainingUnits

        container.appScope.launch {
            val outcome = runCatching {
                repo.applyRevisedRemainingCurriculum(
                    subjectId = subjectId,
                    updatedSubTopic = targetSubTopic,
                    updatedGoalSummary = targetGoal,
                    updatedLevel = targetLevel,
                    draftRemainingUnits = unitsToApply
                )
            }
            viewModelScope.launch {
                isApplying = false
                outcome.onSuccess { res ->
                    container.soundEffectManager.playExamResult(passed = true)
                    appliedResult = res
                }.onFailure { e ->
                    applyErrorMsg = e.message ?: "커리큘럼 재생성에 실패했습니다. 다시 시도해 주세요."
                }
            }
        }
    }
}
