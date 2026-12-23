package com.lvupme.app.data.repository

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.room.withTransaction
import com.lvupme.app.data.local.AppSettings
import com.lvupme.app.data.local.AttemptLogEntity
import com.lvupme.app.data.local.CurriculumUnitEntity
import com.lvupme.app.data.local.ExamSessionEntity
import com.lvupme.app.data.local.ExamType
import com.lvupme.app.data.local.ExamWrongItemDto
import com.lvupme.app.data.local.LearningCardEntity
import com.lvupme.app.data.local.LvUpDatabase
import com.lvupme.app.data.local.QuestionType
import com.lvupme.app.data.local.QuizQuestionEntity
import com.lvupme.app.data.local.ReviewStateEntity
import com.lvupme.app.data.local.SettingsRepository
import com.lvupme.app.data.local.SubjectEntity
import com.lvupme.app.data.local.UnitStatus
import com.lvupme.app.data.remote.CurriculumUnitDraftDto
import com.lvupme.app.data.remote.GeneratedCardDto
import com.lvupme.app.data.remote.GeminiClient
import com.lvupme.app.data.remote.LevelEvaluationDto
import com.lvupme.app.data.remote.LevelTestQuestionDto
import com.lvupme.app.domain.ScheduledQuestion
import com.lvupme.app.domain.SrsScheduler
import com.lvupme.app.notification.NotificationHelper
import com.lvupme.app.widget.LvUpWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class SubjectDashboardItem(
    val subject: SubjectEntity,
    val activeUnitTitle: String,
    val completedUnits: Int,
    val totalUnits: Int,
    val totalCards: Int,
    val weakCardsCount: Int,
    val activeUnitReadiness: Float = 0f,
    val activeUnitTotalCards: Int = 0
)

data class UnitProgressItem(
    val unit: CurriculumUnitEntity,
    val totalCards: Int,
    val practicedCards: Int,
    val weakCards: Int
) {
    val readiness: Float
        get() = if (totalCards > 0) (practicedCards.toFloat() / totalCards.toFloat()).coerceIn(0f, 1f) else 0f
}

data class WeakCardItem(
    val subjectName: String,
    val card: LearningCardEntity,
    val state: ReviewStateEntity
)

data class UnitReadiness(
    val unit: CurriculumUnitEntity?,
    val readiness: Float,
    val practicedCards: Int = 0,
    val totalCards: Int = 0,
    val allUnitsCompleted: Boolean = false,
    val isFocusUnitReview: Boolean = false,
    val focusRoundTotalCards: Int = totalCards,
    val anyCardAttempted: Boolean = false
)

data class ReinforcementEvent(
    val subjectId: Long,
    val cardId: Long
)

data class StudyAnswerOutcome(
    val reinforcementCreated: Boolean = false,
    val weakCleared: Boolean = false,
    val dailyGoalAchieved: Boolean = false,
    val todayCount: Int = 0,
    val dailyGoal: Int = 0
)

data class StudyHistorySnapshot(
    val totalAttempts: Int,
    val recentCardIds: List<Long>,
    val recentPastCardIds: List<Long>,
    val recentQuestionTypes: List<String>
)

data class CurriculumExpansionResult(
    val previousLevel: String,
    val nextLevel: String,
    val summaryMessage: String,
    val addedUnits: List<CurriculumUnitEntity>
)

data class CurriculumRevisionSnapshot(
    val subject: SubjectEntity,
    val completedUnits: List<CurriculumUnitEntity>,
    val remainingUnits: List<CurriculumUnitEntity>,
    val weakTopics: List<String>
) {
    val nextStartOrderIndex: Int
        get() = (completedUnits.maxOfOrNull { it.orderIndex } ?: 0) + 1

    val totalUnitsCount: Int
        get() = completedUnits.size + remainingUnits.size
}

data class CurriculumRevisionApplyResult(
    val preservedCompletedCount: Int,
    val previousTotalUnits: Int,
    val newTotalUnits: Int,
    val addedRemainingUnits: List<CurriculumUnitEntity>,
    val updatedLevel: String
)

data class PrefetchBatchSummary(
    val generatedUnits: Int,
    val generatedCards: Int,
    val alreadyReadyUnits: Int,
    val targetUnitTotal: Int
)

sealed interface CurriculumExpansionUiState {
    data object Idle : CurriculumExpansionUiState
    data object Loading : CurriculumExpansionUiState
    data class Success(val result: CurriculumExpansionResult) : CurriculumExpansionUiState
    data class Error(val message: String) : CurriculumExpansionUiState
}

class LearningRepository(
    private val context: Context,
    private val db: LvUpDatabase,
    val settingsRepository: SettingsRepository,
    val geminiClient: GeminiClient
) {
    private val scheduler = SrsScheduler()
    private val json = Json { ignoreUnknownKeys = true }
    private val prefetchMutex = Mutex()
    private val expansionMutex = Mutex()
    private val dataEpoch = AtomicLong(0L)
    private val expansionStates = MutableStateFlow<Map<Long, CurriculumExpansionUiState>>(emptyMap())
    private val inFlightReinforcementEpochs = ConcurrentHashMap<Long, Long>()
    private val _reinforcementEvents = MutableSharedFlow<ReinforcementEvent>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val reinforcementEvents: SharedFlow<ReinforcementEvent> = _reinforcementEvents.asSharedFlow()

    private fun isCardMasteredForUnit(state: ReviewStateEntity?): Boolean =
        state != null && state.masteryLevel >= 2 && !state.isWeak

    private fun coreUsableCards(
        unitCards: List<LearningCardEntity>,
        questionCardIds: Set<Long>
    ): List<LearningCardEntity> {
        val usable = unitCards.filter { it.id in questionCardIds }
        val core = usable.filter { !it.isAiReinforced }
        return core.ifEmpty { usable }
    }

    fun observeCurriculumExpansionState(subjectId: Long): Flow<CurriculumExpansionUiState> =
        expansionStates.map { it[subjectId] ?: CurriculumExpansionUiState.Idle }

    fun getCurriculumExpansionState(subjectId: Long): CurriculumExpansionUiState =
        expansionStates.value[subjectId] ?: CurriculumExpansionUiState.Idle

    fun clearCurriculumExpansionState(subjectId: Long) {
        expansionStates.update { map ->
            if (map[subjectId] is CurriculumExpansionUiState.Loading) map else map - subjectId
        }
    }

    fun clearAllCurriculumExpansionStates() {
        dataEpoch.incrementAndGet()
        inFlightReinforcementEpochs.clear()
        expansionStates.value = emptyMap()
    }

    suspend fun <T> withExclusiveDataLock(block: suspend () -> T): T =
        expansionMutex.withLock {
            prefetchMutex.withLock {
                dataEpoch.incrementAndGet()
                block()
            }
        }

    /**
     * Launches curriculum expansion on appScope so screen rotation or dialog dismissal never
     * cancels the transaction or loses the result. Duplicate triggers while Loading/Success are ignored.
     */
    fun startCurriculumExpansion(appScope: CoroutineScope, subjectId: Long) {
        var shouldStart = false
        expansionStates.update { map ->
            val current = map[subjectId]
            if (current is CurriculumExpansionUiState.Loading || current is CurriculumExpansionUiState.Success) {
                map
            } else {
                shouldStart = true
                map + (subjectId to CurriculumExpansionUiState.Loading)
            }
        }
        if (!shouldStart) return

        appScope.launch {
            runCatching {
                expandCurriculumToNextStage(subjectId)
            }.onSuccess { result ->
                if (db.subjectDao().getById(subjectId) != null) {
                    expansionStates.update { it + (subjectId to CurriculumExpansionUiState.Success(result)) }
                } else {
                    expansionStates.update { it - subjectId }
                }
            }.onFailure { e ->
                if (db.subjectDao().getById(subjectId) != null) {
                    expansionStates.update {
                        it + (subjectId to CurriculumExpansionUiState.Error(
                            e.message ?: "다음 단계 커리큘럼 생성에 실패했습니다."
                        ))
                    }
                } else {
                    expansionStates.update { it - subjectId }
                }
            }
        }
    }

    fun observeSubjects(): Flow<List<SubjectEntity>> = db.subjectDao().observeAll()

    fun observeSubject(subjectId: Long): Flow<SubjectEntity?> = db.subjectDao().observeById(subjectId)

    fun observeUnits(subjectId: Long): Flow<List<CurriculumUnitEntity>> =
        db.curriculumDao().observeUnits(subjectId)

    fun observeAllUnits(): Flow<List<CurriculumUnitEntity>> = db.curriculumDao().observeAll()

    fun observeExams(subjectId: Long): Flow<List<ExamSessionEntity>> =
        db.examDao().observeBySubject(subjectId)

    fun observeAllExams(): Flow<List<ExamSessionEntity>> = db.examDao().observeAll()

    fun observeRecentAccuracy(): Flow<Pair<Int, Int>> = db.attemptDao().observeRecent(500).map { list ->
        list.count { it.isCorrect } to list.size
    }

    private fun dateChangeFlow(): Flow<LocalDate> = flow {
        while (true) {
            val today = LocalDate.now()
            emit(today)
            val nextMidnight = today.plusDays(1).atStartOfDay()
            val waitMs = Duration.between(LocalDateTime.now(), nextMidnight)
                .toMillis()
                .coerceIn(1_000L, 24 * 3_600_000L)
            delay(waitMs + 500L)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeTodayCount(): Flow<Int> = dateChangeFlow().flatMapLatest { today ->
        val startOfDay = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        db.attemptDao().observeCountSince(startOfDay)
    }

    fun observeStreakDays(): Flow<Int> = combine(
        dateChangeFlow(),
        db.attemptDao().observeDistinctStudyDates()
    ) { today, dateStrings ->
        if (dateStrings.isEmpty()) return@combine 0
        val days = dateStrings.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()
        var streak = 0
        var cursor = today
        if (cursor !in days) {
            cursor = cursor.minusDays(1)
        }
        while (cursor in days) {
            streak++
            cursor = cursor.minusDays(1)
        }
        streak
    }

    fun observeSubjectDashboards(): Flow<List<SubjectDashboardItem>> {
        return combine(
            db.subjectDao().observeAll(),
            db.curriculumDao().observeAll(),
            db.cardDao().observeAll(),
            db.quizDao().observeAll(),
            db.reviewDao().observeAll()
        ) { subjects, allUnits, allCards, allQuestions, allStates ->
            val unitsBySubject = allUnits.groupBy { it.subjectId }
            val cardsBySubject = allCards.groupBy { it.subjectId }
            val questionCardIds = allQuestions.mapTo(HashSet()) { it.cardId }
            val statesBySubject = allStates.groupBy { it.subjectId }

            subjects.map { subject ->
                val units = unitsBySubject[subject.id].orEmpty()
                val activeUnit = units.firstOrNull { it.status == UnitStatus.ACTIVE }
                    ?: units.lastOrNull()
                val cards = cardsBySubject[subject.id].orEmpty()
                val states = statesBySubject[subject.id].orEmpty()
                val statesByCard = states.associateBy { it.cardId }
                val allDone = units.isNotEmpty() && units.all { it.status == UnitStatus.COMPLETED }
                val activeUsableCards = if (activeUnit != null && !allDone) {
                    coreUsableCards(cards.filter { it.unitId == activeUnit.id }, questionCardIds)
                } else emptyList()
                val activeReadiness = if (activeUsableCards.isNotEmpty()) {
                    activeUsableCards.count { isCardMasteredForUnit(statesByCard[it.id]) }.toFloat() /
                        activeUsableCards.size.toFloat()
                } else 0f
                SubjectDashboardItem(
                    subject = subject,
                    activeUnitTitle = when {
                        allDone -> "모든 단원 완료 🎉"
                        activeUnit != null -> activeUnit.title
                        else -> "준비 중"
                    },
                    completedUnits = units.count { it.status == UnitStatus.COMPLETED },
                    totalUnits = units.size,
                    totalCards = cards.size,
                    weakCardsCount = states.count { it.isWeak },
                    activeUnitReadiness = activeReadiness,
                    activeUnitTotalCards = activeUsableCards.size
                )
            }
        }
    }

    fun observeUnitProgressList(subjectId: Long): Flow<List<UnitProgressItem>> {
        return combine(
            db.curriculumDao().observeUnits(subjectId),
            db.cardDao().observeBySubject(subjectId),
            db.quizDao().observeBySubject(subjectId),
            db.reviewDao().observeBySubject(subjectId)
        ) { units, cards, questions, states ->
            val cardsByUnit = cards.groupBy { it.unitId }
            val questionCardIds = questions.mapTo(HashSet()) { it.cardId }
            val statesByCard = states.associateBy { it.cardId }
            units.map { unit ->
                val allUnitCards = cardsByUnit[unit.id].orEmpty()
                val coreCards = coreUsableCards(allUnitCards, questionCardIds)
                val unitStates = allUnitCards.mapNotNull { statesByCard[it.id] }
                UnitProgressItem(
                    unit = unit,
                    totalCards = coreCards.size,
                    practicedCards = coreCards.count { isCardMasteredForUnit(statesByCard[it.id]) },
                    weakCards = unitStates.count { it.isWeak }
                )
            }
        }
    }

    suspend fun getUnitById(unitId: Long): CurriculumUnitEntity? = db.curriculumDao().getById(unitId)

    /**
     * Loads theory cards for a given unlocked unit (or the current active unit if unitId is null),
     * auto-prefetching cards from Gemini if the unit has not been populated yet.
     */
    suspend fun getUnitTheory(
        subjectId: Long,
        unitId: Long? = null
    ): Pair<CurriculumUnitEntity?, List<LearningCardEntity>> {
        val units = db.curriculumDao().getUnits(subjectId)
        if (units.isEmpty()) return null to emptyList()
        val targetUnit = unitId?.let { id ->
            units.firstOrNull { it.id == id && it.status != UnitStatus.LOCKED }
        } ?: units.firstOrNull { it.status == UnitStatus.ACTIVE }
            ?: units.lastOrNull()
            ?: return null to emptyList()

        var cards = db.cardDao().getByUnit(targetUnit.id)
        if (cards.isEmpty() && targetUnit.status != UnitStatus.LOCKED) {
            ensureUnitPrefetched(subjectId, targetUnit.id)
            cards = db.cardDao().getByUnit(targetUnit.id)
        }
        // Core curriculum cards first, followed by AI weakness reinforcement cards
        val ordered = cards.sortedWith(compareBy<LearningCardEntity> { it.isAiReinforced }.thenBy { it.id })
        if (ordered.isNotEmpty()) {
            settingsRepository.markTheoryUnitViewed(targetUnit.id)
        }
        return targetUnit to ordered
    }

    fun parseExamWrongItems(rawJson: String): List<ExamWrongItemDto> {
        if (rawJson.isBlank() || rawJson == "[]") return emptyList()
        return runCatching { json.decodeFromString<List<ExamWrongItemDto>>(rawJson) }.getOrDefault(emptyList())
    }

    fun observeWeakCards(): Flow<List<WeakCardItem>> {
        return db.reviewDao().observeWeakCardsJoined().map { rows ->
            rows.map { row ->
                WeakCardItem(
                    subjectName = row.subjectName,
                    card = row.card,
                    state = row.state
                )
            }
        }
    }

    suspend fun getRecentSessionHistory(subjectId: Long): StudyHistorySnapshot {
        val total = db.attemptDao().getCountBySubject(subjectId)
        val recentDesc = db.attemptDao().getRecentBySubject(subjectId, limit = 30)
        val recentAsc = recentDesc.reversed()
        return StudyHistorySnapshot(
            totalAttempts = total,
            recentCardIds = recentAsc.map { it.cardId },
            recentPastCardIds = recentAsc.filter { it.isFromPastReview }.map { it.cardId },
            recentQuestionTypes = recentAsc.map { it.questionType }
        )
    }

    suspend fun createSubjectFromEvaluation(
        name: String,
        subTopic: String,
        goalSummary: String,
        ttsEnabled: Boolean,
        ttsLocale: String,
        evaluation: LevelEvaluationDto,
        levelTestCorrect: Int,
        levelTestTotal: Int
    ): Long = withContext(NonCancellable) {
        val existingSubjects = db.subjectDao().getAll()
        val shouldBeMain = existingSubjects.isEmpty()

        val subjectId = db.withTransaction {
            val sId = db.subjectDao().insert(
                SubjectEntity(
                    name = name,
                    subTopic = subTopic,
                    goalSummary = goalSummary,
                    userLevel = evaluation.assessedLevel,
                    isMainForWidget = shouldBeMain,
                    ttsEnabled = ttsEnabled,
                    ttsLocale = ttsLocale
                )
            )
            val rawUnits = evaluation.units.ifEmpty {
                listOf(
                    com.lvupme.app.data.remote.CurriculumUnitDraftDto(
                        orderIndex = 1,
                        title = "$subTopic 기초 핵심",
                        description = "$name $subTopic 핵심 개념 입문"
                    )
                )
            }
            val unitsToInsert = rawUnits.sortedBy { it.orderIndex }.mapIndexed { idx, u ->
                CurriculumUnitEntity(
                    subjectId = sId,
                    orderIndex = idx + 1,
                    title = u.title,
                    description = u.description,
                    status = if (idx == 0) UnitStatus.ACTIVE else UnitStatus.LOCKED,
                    isPrefetched = false
                )
            }
            db.curriculumDao().insertAll(unitsToInsert)
            val scorePct = if (levelTestTotal > 0) (levelTestCorrect * 100) / levelTestTotal else 0
            db.examDao().insert(
                ExamSessionEntity(
                    subjectId = sId,
                    examType = ExamType.LEVEL_TEST,
                    totalQuestions = levelTestTotal,
                    correctCount = levelTestCorrect,
                    scorePercent = scorePct,
                    passed = true,
                    aiFeedback = evaluation.feedback
                )
            )
            sId
        }

        runCatching { ensureActiveUnitPrefetched(subjectId) }
        refreshWidget()
        subjectId
    }

    /**
     * Expands a completed subject's curriculum by generating a new next-stage batch of units
     * (5-6 units), promoting SubjectEntity.userLevel, activating the first newly added unit,
     * and prefetching its initial learning cards.
     */
    suspend fun expandCurriculumToNextStage(subjectId: Long): CurriculumExpansionResult =
        expansionMutex.withLock {
            val subject = db.subjectDao().getById(subjectId)
                ?: error("과목을 찾을 수 없습니다.")
            val existingUnits = db.curriculumDao().getUnits(subjectId)
            require(existingUnits.isNotEmpty() && existingUnits.all { it.status == UnitStatus.COMPLETED }) {
                "모든 기존 단원을 완료한 뒤에 다음 단계로 확장할 수 있습니다."
            }

            val completedTitles = existingUnits.map { "${it.orderIndex}단원: ${it.title}" }
            val cardsById = db.cardDao().getBySubject(subjectId).associateBy { it.id }
            val weakTopics = db.reviewDao().getBySubject(subjectId)
                .filter { it.isWeak }
                .sortedByDescending { it.wrongCount }
                .mapNotNull { cardsById[it.cardId]?.title }
                .distinct()
                .take(10)

            val nextStartOrder = (existingUnits.maxOfOrNull { it.orderIndex } ?: 0) + 1
            val dto = geminiClient.generateNextStageCurriculum(
                subject = subject.name,
                subTopic = subject.subTopic,
                goalSummary = subject.goalSummary,
                currentLevel = subject.userLevel,
                completedUnitTitles = completedTitles,
                weakTopics = weakTopics,
                startOrderIndex = nextStartOrder,
                unitCount = 5
            )
            val existingTitleSet = existingUnits.mapTo(HashSet()) { it.title.trim().lowercase() }
            val cleanUnits = dto.units
                .filter { it.title.isNotBlank() }
                .sortedBy { it.orderIndex }
                .distinctBy { it.title.trim().lowercase() }
                .filterNot { it.title.trim().lowercase() in existingTitleSet }
                .take(6)
            require(cleanUnits.isNotEmpty()) {
                "AI가 기존 단원과 중복되지 않는 새 단원을 생성하지 못했습니다. 다시 시도해 주세요."
            }

            val nextLevel = dto.nextLevel.trim().ifBlank { subject.userLevel }
            val (prevLevel, addedUnits) = withContext(NonCancellable) {
                db.withTransaction {
                    // Re-fetch latest SubjectEntity & units inside transaction so concurrent updates are preserved
                    val latestSubject = db.subjectDao().getById(subjectId)
                        ?: error("과목을 찾을 수 없습니다.")
                    val currentUnits = db.curriculumDao().getUnits(subjectId)
                    require(currentUnits.isNotEmpty() && currentUnits.all { it.status == UnitStatus.COMPLETED }) {
                        "이미 진행 중인 단원이 있습니다."
                    }
                    val startOrder = (currentUnits.maxOfOrNull { it.orderIndex } ?: 0) + 1
                    val entities = cleanUnits.mapIndexed { idx, draft ->
                        CurriculumUnitEntity(
                            subjectId = subjectId,
                            orderIndex = startOrder + idx,
                            title = draft.title.trim(),
                            description = draft.description.trim(),
                            status = if (idx == 0) UnitStatus.ACTIVE else UnitStatus.LOCKED,
                            isPrefetched = false
                        )
                    }
                    val insertedIds = db.curriculumDao().insertAll(entities)
                    if (nextLevel != latestSubject.userLevel) {
                        db.subjectDao().update(latestSubject.copy(userLevel = nextLevel))
                    }
                    latestSubject.userLevel to entities.zip(insertedIds) { entity, id -> entity.copy(id = id) }
                }
            }

            runCatching { ensureActiveUnitPrefetched(subjectId) }
            refreshWidget()

            CurriculumExpansionResult(
                previousLevel = prevLevel,
                nextLevel = nextLevel,
                summaryMessage = dto.summaryMessage.trim().ifBlank {
                    "축하합니다! ${nextLevel} 단계의 새 단원 ${addedUnits.size}개가 열렸습니다."
                },
                addedUnits = addedUnits
            )
        }

    suspend fun getCurriculumRevisionSnapshot(subjectId: Long): CurriculumRevisionSnapshot? {
        val subject = db.subjectDao().getById(subjectId) ?: return null
        val units = db.curriculumDao().getUnits(subjectId).sortedBy { it.orderIndex }
        val completed = units.filter { it.status == UnitStatus.COMPLETED }
        val remaining = units.filter { it.status != UnitStatus.COMPLETED }
        val cardsById = db.cardDao().getBySubject(subjectId).associateBy { it.id }
        val weakTopics = db.reviewDao().getBySubject(subjectId)
            .filter { it.isWeak }
            .sortedByDescending { it.wrongCount }
            .mapNotNull { cardsById[it.cardId]?.title }
            .distinct()
            .take(10)
        return CurriculumRevisionSnapshot(
            subject = subject,
            completedUnits = completed,
            remainingUnits = remaining,
            weakTopics = weakTopics
        )
    }

    /**
     * Preserves all COMPLETED units (and their learning cards, quiz questions, and SRS review states)
     * while replacing only the remaining uncompleted units with [draftRemainingUnits] starting right after
     * the last completed unit. Supports increasing (or decreasing) total unit count dynamically.
     */
    suspend fun applyRevisedRemainingCurriculum(
        subjectId: Long,
        updatedSubTopic: String,
        updatedGoalSummary: String,
        updatedLevel: String,
        draftRemainingUnits: List<CurriculumUnitDraftDto>
    ): CurriculumRevisionApplyResult = expansionMutex.withLock {
        val rawClean = draftRemainingUnits
            .filter { it.title.isNotBlank() }
            .sortedBy { it.orderIndex }
            .distinctBy { it.title.trim().lowercase() }
            .take(MAX_REVISED_REMAINING_UNITS)
        require(rawClean.isNotEmpty()) {
            "적용할 새 단원이 없습니다. AI와 대화를 통해 재구성할 단원을 먼저 생성해 주세요."
        }

        var removedUnitIds: List<Long> = emptyList()
        val applyResult = prefetchMutex.withLock {
            dataEpoch.incrementAndGet()
            withContext(NonCancellable) {
                db.withTransaction {
                    val latestSubject = db.subjectDao().getById(subjectId)
                        ?: error("과목을 찾을 수 없습니다.")
                    val currentUnits = db.curriculumDao().getUnits(subjectId).sortedBy { it.orderIndex }
                    val completedUnits = currentUnits.filter { it.status == UnitStatus.COMPLETED }
                    removedUnitIds = currentUnits.filter { it.status != UnitStatus.COMPLETED }.map { it.id }
                    val completedTitleSet = completedUnits.mapTo(HashSet()) { it.title.trim().lowercase() }

                    val deduplicated = rawClean
                        .filterNot { it.title.trim().lowercase() in completedTitleSet }
                        .ifEmpty {
                            rawClean.map { draft ->
                                draft.copy(title = "${draft.title.trim()} (심화)")
                            }
                        }

                    // Ensure completed units (and denormalized card/review unitOrderIndex) stay contiguous 1..K
                    completedUnits.forEachIndexed { idx, compUnit ->
                        val expectedOrder = idx + 1
                        if (compUnit.orderIndex != expectedOrder) {
                            db.curriculumDao().updateUnitOrderIndex(compUnit.id, expectedOrder)
                            db.cardDao().updateUnitOrderIndexByUnit(compUnit.id, expectedOrder)
                            db.reviewDao().updateUnitOrderIndexByUnit(compUnit.id, expectedOrder)
                        }
                    }

                    val startOrder = completedUnits.size + 1
                    db.curriculumDao().deleteUncompletedBySubject(subjectId)

                    val newEntities = deduplicated.mapIndexed { idx, draft ->
                        CurriculumUnitEntity(
                            subjectId = subjectId,
                            orderIndex = startOrder + idx,
                            title = draft.title.trim(),
                            description = draft.description.trim(),
                            status = if (idx == 0) UnitStatus.ACTIVE else UnitStatus.LOCKED,
                            isPrefetched = false
                        )
                    }
                    val insertedIds = db.curriculumDao().insertAll(newEntities)
                    val insertedEntities = newEntities.zip(insertedIds) { entity, id -> entity.copy(id = id) }

                    val nextSubTopic = updatedSubTopic.trim().ifBlank { latestSubject.subTopic }
                    val nextGoal = updatedGoalSummary.trim().ifBlank { latestSubject.goalSummary }
                    val nextLevel = updatedLevel.trim().ifBlank { latestSubject.userLevel }
                    if (nextSubTopic != latestSubject.subTopic ||
                        nextGoal != latestSubject.goalSummary ||
                        nextLevel != latestSubject.userLevel
                    ) {
                        db.subjectDao().update(
                            latestSubject.copy(
                                subTopic = nextSubTopic,
                                goalSummary = nextGoal,
                                userLevel = nextLevel
                            )
                        )
                    }

                    CurriculumRevisionApplyResult(
                        preservedCompletedCount = completedUnits.size,
                        previousTotalUnits = currentUnits.size,
                        newTotalUnits = completedUnits.size + insertedEntities.size,
                        addedRemainingUnits = insertedEntities,
                        updatedLevel = nextLevel
                    )
                }
            }
        }

        if (removedUnitIds.isNotEmpty()) {
            settingsRepository.removeViewedTheoryUnits(removedUnitIds)
        }
        clearCurriculumExpansionState(subjectId)
        runCatching { ensureActiveUnitPrefetched(subjectId) }
        syncLockScreenNotification(forcePostIfEnabled = false)
        refreshWidget()
        applyResult
    }

    suspend fun setMainWidgetSubject(subjectId: Long) {
        db.subjectDao().setMainWidgetSubject(subjectId)
        settingsRepository.updateSettings { it.copy(widgetCardIndex = 0) }
        syncLockScreenNotification(forcePostIfEnabled = false)
        refreshWidget()
    }

    suspend fun updateSubjectTts(subjectId: Long, enabled: Boolean, locale: String) {
        db.subjectDao().updateSubjectTts(subjectId, enabled, locale)
    }

    suspend fun deleteSubject(subject: SubjectEntity) {
        dataEpoch.incrementAndGet()
        expansionStates.update { it - subject.id }
        var deletedUnitIds: List<Long> = emptyList()
        val remainingEmpty = db.withTransaction {
            deletedUnitIds = db.curriculumDao().getUnits(subject.id).map { it.id }
            db.attemptDao().deleteBySubject(subject.id)
            db.subjectDao().delete(subject)
            val remaining = db.subjectDao().getAll()
            if (remaining.isNotEmpty() && remaining.none { it.isMainForWidget }) {
                db.subjectDao().setMainWidgetSubject(remaining.first().id)
            }
            remaining.isEmpty()
        }
        if (deletedUnitIds.isNotEmpty()) {
            settingsRepository.removeViewedTheoryUnits(deletedUnitIds)
        }
        expansionStates.update { it - subject.id }
        if (remainingEmpty) {
            NotificationHelper.cancelLockScreenCard(context)
        } else {
            syncLockScreenNotification(forcePostIfEnabled = false)
        }
        refreshWidget()
    }

    suspend fun ensureActiveUnitPrefetched(subjectId: Long): Int = prefetchMutex.withLock {
        val activeUnit = db.curriculumDao().getActiveUnit(subjectId) ?: return@withLock 0
        prefetchUnitLocked(subjectId, activeUnit)
    }

    suspend fun ensureUnitPrefetched(subjectId: Long, unitId: Long): Int = prefetchMutex.withLock {
        val unit = db.curriculumDao().getById(unitId) ?: return@withLock 0
        if (unit.subjectId != subjectId || unit.status == UnitStatus.LOCKED) return@withLock 0
        prefetchUnitLocked(subjectId, unit)
    }

    private suspend fun prefetchUnitLocked(subjectId: Long, unit: CurriculumUnitEntity): Int {
        val subject = db.subjectDao().getById(subjectId) ?: return 0
        val existingCards = db.cardDao().getByUnit(unit.id)
        if (unit.isPrefetched && existingCards.isNotEmpty()) return existingCards.size

        val subjectExistingTitles = db.cardDao().getBySubject(subjectId)
            .filter { !it.isAiReinforced }
            .takeLast(60)
            .map { it.title }
        val batchSize = settingsRepository.getSettings().prefetchBatchSize
        val batch = geminiClient.generateUnitContentBatch(
            subject = subject.name,
            subTopic = subject.subTopic,
            userLevel = subject.userLevel,
            unitTitle = unit.title,
            unitDescription = unit.description,
            count = batchSize,
            existingTitles = subjectExistingTitles
        )

        val savedCount = saveGeneratedCards(subject.id, unit, batch.cards)
        if (savedCount == 0) return 0
        db.curriculumDao().markUnitPrefetched(unit.id)
        refreshWidget()
        return savedCount
    }

    suspend fun prefetchUpcomingForAllSubjectsDetailed(): PrefetchBatchSummary = prefetchMutex.withLock {
        var generatedUnits = 0
        var generatedCards = 0
        var alreadyReadyUnits = 0
        var targetUnitTotal = 0
        val subjects = db.subjectDao().getAll()
        val settings = settingsRepository.getSettings()
        val batchSize = settings.prefetchBatchSize
        val aheadUnitCount = settings.prefetchAheadUnitCount

        for (subject in subjects) {
            val units = db.curriculumDao().getUnits(subject.id)
            val targetUnits = selectTargetUnitsForPrefetch(units, aheadUnitCount)
            targetUnitTotal += targetUnits.size

            for (unit in targetUnits) {
                val latestUnit = db.curriculumDao().getById(unit.id) ?: continue
                if (latestUnit.status == UnitStatus.COMPLETED) continue
                val existing = db.cardDao().getByUnit(latestUnit.id)
                if (existing.isNotEmpty() && (latestUnit.isPrefetched || existing.size >= batchSize)) {
                    if (!latestUnit.isPrefetched) {
                        db.curriculumDao().markUnitPrefetched(latestUnit.id)
                    }
                    alreadyReadyUnits++
                    continue
                }
                val subjectExistingTitles = db.cardDao().getBySubject(subject.id)
                    .filter { !it.isAiReinforced }
                    .takeLast(80)
                    .map { it.title }
                val batch = geminiClient.generateUnitContentBatch(
                    subject = subject.name,
                    subTopic = subject.subTopic,
                    userLevel = subject.userLevel,
                    unitTitle = latestUnit.title,
                    unitDescription = latestUnit.description,
                    count = batchSize,
                    existingTitles = subjectExistingTitles
                )
                val saved = saveGeneratedCards(subject.id, latestUnit, batch.cards)
                if (saved > 0) {
                    db.curriculumDao().markUnitPrefetched(latestUnit.id)
                    generatedUnits++
                    generatedCards += saved
                }
            }
        }
        if (generatedCards > 0) refreshWidget()
        PrefetchBatchSummary(
            generatedUnits = generatedUnits,
            generatedCards = generatedCards,
            alreadyReadyUnits = alreadyReadyUnits,
            targetUnitTotal = targetUnitTotal
        )
    }

    suspend fun prefetchUpcomingForAllSubjects(): Int =
        prefetchUpcomingForAllSubjectsDetailed().generatedCards

    private fun hasCompleteQuestion(dto: GeneratedCardDto): Boolean {
        val mcResolved = if (dto.multipleChoice.answerText.isNotBlank() && dto.multipleChoice.prompt.isNotBlank()) {
            GeminiClient.resolveMultipleChoiceOptions(dto.multipleChoice.choices, dto.multipleChoice.answerText).second
        } else emptyList()
        val hasMc = mcResolved.size >= 2
        val hasSa = dto.shortAnswer.answerText.isNotBlank() && dto.shortAnswer.prompt.isNotBlank()
        return dto.title.isNotBlank() && (hasMc || hasSa)
    }

    private suspend fun saveGeneratedCards(
        subjectId: Long,
        unit: CurriculumUnitEntity,
        cards: List<GeneratedCardDto>
    ): Int {
        val validCards = cards.filter { hasCompleteQuestion(it) }
        if (validCards.isEmpty()) return 0
        var savedCount = 0
        db.withTransaction {
            val latestUnit = db.curriculumDao().getById(unit.id) ?: return@withTransaction
            if (latestUnit.subjectId != subjectId) return@withTransaction
            for (dto in validCards) {
                val cardId = db.cardDao().insert(
                    LearningCardEntity(
                        subjectId = subjectId,
                        unitId = latestUnit.id,
                        unitOrderIndex = latestUnit.orderIndex,
                        title = dto.title.trim(),
                        microSummary = dto.microSummary.trim(),
                        detailExplanation = dto.detailExplanation.trim(),
                        exampleText = dto.exampleText.trim(),
                        ttsText = dto.ttsText.trim(),
                        isAiReinforced = false
                    )
                )
                db.reviewDao().upsert(
                    ReviewStateEntity(
                        cardId = cardId,
                        subjectId = subjectId,
                        unitId = latestUnit.id,
                        unitOrderIndex = latestUnit.orderIndex
                    )
                )
                val questionsToInsert = mutableListOf<QuizQuestionEntity>()
                val rawMcAnswer = dto.multipleChoice.answerText.trim()
                if (rawMcAnswer.isNotEmpty() && dto.multipleChoice.prompt.isNotBlank()) {
                    val (resolvedMcAnswer, mcChoices) = GeminiClient.resolveMultipleChoiceOptions(
                        dto.multipleChoice.choices,
                        rawMcAnswer
                    )
                    if (mcChoices.size >= 2) {
                        questionsToInsert += QuizQuestionEntity(
                            subjectId = subjectId,
                            unitId = latestUnit.id,
                            cardId = cardId,
                            type = QuestionType.MULTIPLE_CHOICE,
                            prompt = dto.multipleChoice.prompt.trim(),
                            choicesJson = json.encodeToString(mcChoices),
                            answerText = resolvedMcAnswer,
                            acceptedAnswersJson = json.encodeToString(
                                (dto.multipleChoice.acceptedAnswers + resolvedMcAnswer + rawMcAnswer)
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .distinct()
                            ),
                            wrongReason = dto.multipleChoice.wrongReason.trim()
                        )
                    }
                }
                val saAnswer = dto.shortAnswer.answerText.trim()
                if (saAnswer.isNotEmpty() && dto.shortAnswer.prompt.isNotBlank()) {
                    questionsToInsert += QuizQuestionEntity(
                        subjectId = subjectId,
                        unitId = latestUnit.id,
                        cardId = cardId,
                        type = QuestionType.SHORT_ANSWER,
                        prompt = dto.shortAnswer.prompt.trim(),
                        choicesJson = "[]",
                        answerText = saAnswer,
                        acceptedAnswersJson = json.encodeToString(
                            (dto.shortAnswer.acceptedAnswers + saAnswer).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                        ),
                        wrongReason = dto.shortAnswer.wrongReason.trim()
                    )
                }
                if (questionsToInsert.isNotEmpty()) {
                    db.quizDao().insertAll(questionsToInsert)
                }
                savedCount++
            }
        }
        return savedCount
    }

    suspend fun nextStudyQuestion(
        subjectId: Long,
        sessionIndex: Int,
        recentCardIds: List<Long>,
        recentQuestionTypes: List<String>,
        recentPastCardIds: List<Long> = emptyList(),
        pinnedCardId: Long? = null,
        focusUnitId: Long? = null,
        sessionCoveredCardIds: Set<Long> = emptySet()
    ): ScheduledQuestion? {
        val units = db.curriculumDao().getUnits(subjectId)
        if (units.isEmpty()) return null

        val allDone = units.all { it.status == UnitStatus.COMPLETED }
        val focusedUnit = focusUnitId?.let { id ->
            units.firstOrNull { it.id == id && it.status != UnitStatus.LOCKED }
        }
        val activeUnit = focusedUnit
            ?: units.firstOrNull { it.status == UnitStatus.ACTIVE }
            ?: units.lastOrNull()
            ?: return null

        val cards = db.cardDao().getBySubject(subjectId)
        val questions = db.quizDao().getBySubject(subjectId)
        val states = db.reviewDao().getBySubject(subjectId).associateBy { it.cardId }

        val settings = settingsRepository.getSettings()
        if (pinnedCardId != null) {
            val card = cards.firstOrNull { it.id == pinnedCardId }
            val cardQs = questions.filter { it.cardId == pinnedCardId }
            if (card != null && cardQs.isNotEmpty()) {
                val state = states[card.id] ?: scheduler.defaultReviewState(card)
                val q = scheduler.pickQuestionType(cardQs, state, settings, recentQuestionTypes)
                return ScheduledQuestion(
                    card = card,
                    question = q,
                    reviewState = state,
                    isFromPastReview = card.unitId != activeUnit.id
                )
            }
        }

        val isFocusUnitOnly = focusedUnit != null && focusedUnit.status == UnitStatus.COMPLETED
        val isReviewAll = focusedUnit == null && allDone

        return scheduler.selectNextQuestion(
            activeUnitId = activeUnit.id,
            activeUnitOrder = activeUnit.orderIndex,
            cards = cards,
            questions = questions,
            states = states,
            settings = settings,
            sessionIndex = sessionIndex,
            recentCardIds = recentCardIds,
            recentQuestionTypes = recentQuestionTypes,
            recentPastCardIds = recentPastCardIds,
            focusUnitOnly = isFocusUnitOnly,
            reviewAllUnits = isReviewAll,
            sessionCoveredCardIds = sessionCoveredCardIds
        )
    }

    /**
     * Records a finalized quiz answer inside NonCancellable DB transaction,
     * and triggers AI weakness reinforcement asynchronously when backgroundScope is supplied
     * (never chaining reinforcement on already AI-reinforced cards).
     */
    suspend fun recordStudyAnswer(
        scheduled: ScheduledQuestion,
        isCorrect: Boolean,
        userInput: String,
        backgroundScope: CoroutineScope? = null
    ): StudyAnswerOutcome {
        val settings = settingsRepository.getSettings()
        val latestState = db.reviewDao().getByCard(scheduled.card.id) ?: scheduled.reviewState
        val updatedState = scheduler.updateReviewState(
            current = latestState,
            isCorrect = isCorrect,
            questionType = scheduled.question.type,
            weakThreshold = settings.weakWrongThreshold
        )
        val weakCleared = latestState.isWeak && !updatedState.isWeak

        val today = LocalDate.now()
        val startOfDayMillis = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val todayCount = withContext(NonCancellable) {
            db.withTransaction {
                db.reviewDao().upsert(updatedState)
                db.attemptDao().insert(
                    AttemptLogEntity(
                        subjectId = scheduled.card.subjectId,
                        unitId = scheduled.card.unitId,
                        cardId = scheduled.card.id,
                        questionId = scheduled.question.id,
                        questionType = scheduled.question.type,
                        isFromPastReview = scheduled.isFromPastReview,
                        isCorrect = isCorrect,
                        userInput = userInput
                    )
                )
                db.attemptDao().getCountSince(startOfDayMillis)
            }
        }

        val dailyGoalAchieved = if (settings.dailyGoalQuestions > 0 && todayCount >= settings.dailyGoalQuestions) {
            settingsRepository.markDailyGoalCelebratedIfFirstToday(today.toString())
        } else {
            false
        }

        val shouldReinforce = !scheduled.card.isAiReinforced &&
            !isCorrect &&
            updatedState.isWeak &&
            !updatedState.reinforcementGenerated

        var reinforcementCreated = false
        if (shouldReinforce) {
            if (backgroundScope != null) {
                backgroundScope.launch {
                    val created = runCatching {
                        generateAndAttachReinforcement(scheduled.card, updatedState)
                    }.getOrDefault(false)
                    if (created) {
                        _reinforcementEvents.tryEmit(
                            ReinforcementEvent(
                                subjectId = scheduled.card.subjectId,
                                cardId = scheduled.card.id
                            )
                        )
                    }
                }
            } else {
                reinforcementCreated = runCatching {
                    generateAndAttachReinforcement(scheduled.card, updatedState)
                }.getOrDefault(false)
                if (reinforcementCreated) {
                    _reinforcementEvents.tryEmit(
                        ReinforcementEvent(
                            subjectId = scheduled.card.subjectId,
                            cardId = scheduled.card.id
                        )
                    )
                }
            }
        }
        return StudyAnswerOutcome(
            reinforcementCreated = reinforcementCreated,
            weakCleared = weakCleared,
            dailyGoalAchieved = dailyGoalAchieved,
            todayCount = todayCount,
            dailyGoal = settings.dailyGoalQuestions
        )
    }

    private suspend fun generateAndAttachReinforcement(
        card: LearningCardEntity,
        state: ReviewStateEntity
    ): Boolean {
        if (card.isAiReinforced) return false
        val startEpoch = dataEpoch.get()
        if (inFlightReinforcementEpochs.putIfAbsent(card.id, startEpoch) != null) return false
        return try {
            val preCheck = db.reviewDao().getByCard(card.id)
            if (preCheck?.reinforcementGenerated == true) return false

            val subject = db.subjectDao().getById(card.subjectId) ?: return false
            val dto = geminiClient.generateReinforcementCard(
                subject = subject.name,
                subTopic = subject.subTopic,
                userLevel = subject.userLevel,
                originalTitle = card.title,
                originalSummary = card.microSummary,
                wrongCount = state.wrongCount
            )
            if (dto.title.isBlank()) return false

            val rawMcAns = dto.multipleChoice.answerText.trim()
            val (mcAns, mcChoices) = if (rawMcAns.isNotEmpty() && dto.multipleChoice.prompt.isNotBlank()) {
                GeminiClient.resolveMultipleChoiceOptions(dto.multipleChoice.choices, rawMcAns)
            } else "" to emptyList()
            val hasMc = mcChoices.size >= 2 && mcAns.isNotEmpty()
            val saAns = dto.shortAnswer.answerText.trim()
            val hasSa = saAns.isNotEmpty() && dto.shortAnswer.prompt.isNotBlank()
            if (!hasMc && !hasSa) return false

            withContext(NonCancellable) {
                db.withTransaction {
                    if (dataEpoch.get() != startEpoch) return@withTransaction false
                    val storedCard = db.cardDao().getById(card.id)
                    if (storedCard == null ||
                        storedCard.subjectId != card.subjectId ||
                        storedCard.unitId != card.unitId ||
                        storedCard.title != card.title
                    ) {
                        return@withTransaction false
                    }
                    val latest = db.reviewDao().getByCard(card.id) ?: state
                    if (latest.reinforcementGenerated) return@withTransaction false

                    val newCardId = db.cardDao().insert(
                        LearningCardEntity(
                            subjectId = storedCard.subjectId,
                            unitId = storedCard.unitId,
                            unitOrderIndex = storedCard.unitOrderIndex,
                            title = dto.title.trim(),
                            microSummary = dto.microSummary.trim(),
                            detailExplanation = dto.detailExplanation.trim(),
                            exampleText = dto.exampleText.trim(),
                            ttsText = dto.ttsText.ifBlank { storedCard.ttsText }.trim(),
                            isAiReinforced = true
                        )
                    )
                    db.reviewDao().upsert(
                        ReviewStateEntity(
                            cardId = newCardId,
                            subjectId = storedCard.subjectId,
                            unitId = storedCard.unitId,
                            unitOrderIndex = storedCard.unitOrderIndex
                        )
                    )
                    val reinforcementQs = buildList {
                        if (hasMc) {
                            add(
                                QuizQuestionEntity(
                                    subjectId = card.subjectId,
                                    unitId = card.unitId,
                                    cardId = newCardId,
                                    type = QuestionType.MULTIPLE_CHOICE,
                                    prompt = dto.multipleChoice.prompt.trim(),
                                    choicesJson = json.encodeToString(mcChoices),
                                    answerText = mcAns,
                                    acceptedAnswersJson = json.encodeToString(
                                        (dto.multipleChoice.acceptedAnswers + mcAns).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                                    ),
                                    wrongReason = dto.multipleChoice.wrongReason.trim(),
                                    isAiReinforced = true
                                )
                            )
                        }
                        if (hasSa) {
                            add(
                                QuizQuestionEntity(
                                    subjectId = card.subjectId,
                                    unitId = card.unitId,
                                    cardId = newCardId,
                                    type = QuestionType.SHORT_ANSWER,
                                    prompt = dto.shortAnswer.prompt.trim(),
                                    choicesJson = "[]",
                                    answerText = saAns,
                                    acceptedAnswersJson = json.encodeToString(
                                        (dto.shortAnswer.acceptedAnswers + saAns).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                                    ),
                                    wrongReason = dto.shortAnswer.wrongReason.trim(),
                                    isAiReinforced = true
                                )
                            )
                        }
                    }
                    db.quizDao().insertAll(reinforcementQs)
                    db.reviewDao().upsert(latest.copy(reinforcementGenerated = true))
                    true
                }
            }
        } finally {
            inFlightReinforcementEpochs.remove(card.id, startEpoch)
        }
    }

    suspend fun getUnitReadiness(subjectId: Long, targetUnitId: Long? = null): UnitReadiness {
        val units = db.curriculumDao().getUnits(subjectId)
        if (units.isEmpty()) return UnitReadiness(null, 0f, allUnitsCompleted = false)

        val allDone = units.all { it.status == UnitStatus.COMPLETED }

        if (targetUnitId != null) {
            val targetUnit = units.firstOrNull { it.id == targetUnitId && it.status != UnitStatus.LOCKED }
            if (targetUnit != null) {
                val unitCards = db.cardDao().getByUnit(targetUnit.id)
                val questionCardIds = db.quizDao().getByUnit(targetUnit.id).mapTo(HashSet()) { it.cardId }
                val isCompletedFocus = targetUnit.status == UnitStatus.COMPLETED
                val usableCards = unitCards.filter { it.id in questionCardIds }
                val coreCards = coreUsableCards(unitCards, questionCardIds)
                val statesByCard = db.reviewDao().getByUnit(subjectId, targetUnit.id).associateBy { it.cardId }
                val total = coreCards.size
                val practiced = coreCards.count { isCardMasteredForUnit(statesByCard[it.id]) }
                val attempted = coreCards.any { (statesByCard[it.id]?.totalAttempts ?: 0) > 0 }
                val ratio = if (total > 0) practiced.toFloat() / total.toFloat() else 0f
                return UnitReadiness(
                    unit = targetUnit,
                    readiness = ratio,
                    practicedCards = practiced,
                    totalCards = total,
                    allUnitsCompleted = allDone,
                    isFocusUnitReview = isCompletedFocus,
                    focusRoundTotalCards = if (isCompletedFocus) usableCards.size else total,
                    anyCardAttempted = attempted
                )
            }
        }

        val activeUnit = units.firstOrNull { it.status == UnitStatus.ACTIVE }
        if (activeUnit == null) {
            val allCards = db.cardDao().getBySubject(subjectId)
            return UnitReadiness(
                unit = units.lastOrNull(),
                readiness = if (allDone) 1f else 0f,
                practicedCards = if (allDone) allCards.size else 0,
                totalCards = allCards.size,
                allUnitsCompleted = allDone,
                isFocusUnitReview = false,
                anyCardAttempted = allDone
            )
        }

        val unitCards = db.cardDao().getByUnit(activeUnit.id)
        val questionCardIds = db.quizDao().getByUnit(activeUnit.id).mapTo(HashSet()) { it.cardId }
        val coreCards = coreUsableCards(unitCards, questionCardIds)
        val statesByCard = db.reviewDao().getByUnit(subjectId, activeUnit.id).associateBy { it.cardId }
        if (coreCards.isEmpty()) {
            return UnitReadiness(activeUnit, 0f, practicedCards = 0, totalCards = 0, allUnitsCompleted = false)
        }
        val practiced = coreCards.count { isCardMasteredForUnit(statesByCard[it.id]) }
        val attempted = coreCards.any { (statesByCard[it.id]?.totalAttempts ?: 0) > 0 }
        return UnitReadiness(
            unit = activeUnit,
            readiness = practiced.toFloat() / coreCards.size.toFloat(),
            practicedCards = practiced,
            totalCards = coreCards.size,
            allUnitsCompleted = false,
            isFocusUnitReview = false,
            anyCardAttempted = attempted
        )
    }

    suspend fun buildUnitCheckpointQuestions(subjectId: Long, unitId: Long): List<LevelTestQuestionDto> {
        val unitQuestions = db.quizDao().getByUnit(unitId)
        val targetTotal = minOf(10, unitQuestions.size)
        if (targetTotal == 0) return emptyList()

        val questionsByCard = unitQuestions.groupBy { it.cardId }
        val statesByCard = db.reviewDao().getByUnit(subjectId, unitId).associateBy { it.cardId }

        // Prioritize weak/high-wrong cards first, then shuffle the remaining cards so every card gets at most 1 question first
        val weakCardIds = questionsByCard.keys
            .filter { id ->
                val s = statesByCard[id]
                s != null && (s.isWeak || s.wrongCount > 0)
            }
            .sortedByDescending { statesByCard[it]?.wrongCount ?: 0 }
        val otherCardIds = (questionsByCard.keys - weakCardIds.toSet()).shuffled()
        val orderedCardIds = (weakCardIds + otherCardIds).take(targetTotal)

        val targetSa = targetTotal - (targetTotal * 7) / 10
        val saEligibleCards = orderedCardIds.filter { cid ->
            questionsByCard[cid].orEmpty().any { it.type == QuestionType.SHORT_ANSWER }
        }.shuffled()
        val saCardSet = saEligibleCards.take(targetSa).toSet()

        val picked = mutableListOf<QuizQuestionEntity>()
        val pickedQuestionIds = HashSet<Long>()
        for (cid in orderedCardIds) {
            val qs = questionsByCard[cid].orEmpty()
            val preferredType = if (cid in saCardSet) QuestionType.SHORT_ANSWER else QuestionType.MULTIPLE_CHOICE
            val chosen = qs.firstOrNull { it.type == preferredType } ?: qs.firstOrNull() ?: continue
            picked += chosen
            pickedQuestionIds += chosen.id
        }

        // Only backfill a 2nd question from the same card if distinct cards < targetTotal
        if (picked.size < targetTotal) {
            val remaining = unitQuestions.filter { it.id !in pickedQuestionIds }.shuffled()
            picked.addAll(remaining.take(targetTotal - picked.size))
        }

        return picked.shuffled().mapIndexed { idx, q ->
            val choices = runCatching { json.decodeFromString<List<String>>(q.choicesJson) }
                .getOrDefault(emptyList())
                .let { if (q.type == QuestionType.MULTIPLE_CHOICE) it.shuffled() else it }
            LevelTestQuestionDto(
                id = idx + 1,
                type = q.type,
                prompt = q.prompt,
                choices = choices,
                answerText = q.answerText,
                acceptedAnswers = runCatching { json.decodeFromString<List<String>>(q.acceptedAnswersJson) }.getOrDefault(emptyList()),
                explanation = q.wrongReason,
                cardId = q.cardId,
                questionId = q.id
            )
        }
    }

    private suspend fun sampleBalancedUnlockedConcepts(
        subject: SubjectEntity,
        units: List<CurriculumUnitEntity>,
        maxCount: Int = 40
    ): List<String> {
        val unlockedUnits = units.filter { it.status != UnitStatus.LOCKED }
        val unlockedUnitIds = unlockedUnits.mapTo(HashSet()) { it.id }
        val allUnlockedCards = db.cardDao().getBySubject(subject.id)
            .filter { it.unitId in unlockedUnitIds }
        if (allUnlockedCards.isEmpty()) {
            return listOf("${subject.name} - ${subject.subTopic}")
        }
        val baseCards = allUnlockedCards.filter { !it.isAiReinforced }.ifEmpty { allUnlockedCards }
        val statesByCard = db.reviewDao().getBySubject(subject.id).associateBy { it.cardId }

        val selected = LinkedHashMap<Long, LearningCardEntity>()
        fun addUpTo(cards: List<LearningCardEntity>, limit: Int) {
            var added = 0
            for (c in cards) {
                if (selected.size >= maxCount || added >= limit) break
                if (selected.putIfAbsent(c.id, c) == null) added++
            }
        }

        // 1) ~50% from active + latest 2 unlocked units (most recent stage)
        val recentUnitIds = unlockedUnits.sortedByDescending { it.orderIndex }.take(3).mapTo(HashSet()) { it.id }
        val recentCards = baseCards.filter { it.unitId in recentUnitIds }.shuffled()
        addUpTo(recentCards, maxCount / 2)

        // 2) ~25% from weak or frequently missed unlocked cards across all unlocked units
        val weakCards = baseCards
            .filter { c ->
                val s = statesByCard[c.id]
                s != null && (s.isWeak || s.wrongCount > 0)
            }
            .sortedByDescending { statesByCard[it.id]?.wrongCount ?: 0 }
        addUpTo(weakCards, maxCount / 4)

        // 3) Remainder round-robin across all unlocked units so Stage 1..N are evenly represented
        val byUnitQueues = unlockedUnits.map { u ->
            ArrayDeque(baseCards.filter { it.unitId == u.id && it.id !in selected }.shuffled())
        }
        var progressed = true
        while (selected.size < maxCount && progressed) {
            progressed = false
            for (q in byUnitQueues) {
                if (selected.size >= maxCount) break
                val next = q.removeFirstOrNull() ?: continue
                selected[next.id] = next
                progressed = true
            }
        }

        return selected.values.map { "${it.title}: ${it.microSummary}" }
    }

    suspend fun generateMockExamQuestions(subjectId: Long): Pair<String, List<LevelTestQuestionDto>> {
        val subject = db.subjectDao().getById(subjectId)
            ?: error("과목을 찾을 수 없습니다.")
        val units = db.curriculumDao().getUnits(subjectId)
        val concepts = sampleBalancedUnlockedConcepts(subject, units, maxCount = 40)
        val mock = geminiClient.generateMockExam(
            subject = subject.name,
            subTopic = subject.subTopic,
            userLevel = subject.userLevel,
            coveredConcepts = concepts,
            questionCount = 10
        )
        return mock.title to mock.questions
    }

    suspend fun generateAdvancedChallengeQuestions(
        subjectId: Long,
        unitId: Long? = null,
        fullScope: Boolean = false
    ): Pair<String, List<LevelTestQuestionDto>> {
        val subject = db.subjectDao().getById(subjectId)
            ?: error("과목을 찾을 수 없습니다.")
        val units = db.curriculumDao().getUnits(subjectId)
        val targetUnit = if (fullScope) {
            null
        } else {
            unitId?.let { id ->
                units.firstOrNull { it.id == id && it.status != UnitStatus.LOCKED }
            } ?: units.firstOrNull { it.status == UnitStatus.ACTIVE }
                ?: units.lastOrNull { it.status != UnitStatus.LOCKED }
        }

        var unitCards = if (targetUnit != null) db.cardDao().getByUnit(targetUnit.id) else emptyList()
        if (targetUnit != null && unitCards.isEmpty() && targetUnit.status != UnitStatus.LOCKED) {
            runCatching { ensureUnitPrefetched(subjectId, targetUnit.id) }
            unitCards = db.cardDao().getByUnit(targetUnit.id)
        }
        val concepts = if (unitCards.isNotEmpty()) {
            unitCards.filter { !it.isAiReinforced }.ifEmpty { unitCards }
                .map { "${it.title}: ${it.microSummary}" }
        } else {
            sampleBalancedUnlockedConcepts(subject, units, maxCount = 40)
        }

        val advanced = geminiClient.generateAdvancedChallengeExam(
            subject = subject.name,
            subTopic = subject.subTopic,
            userLevel = subject.userLevel,
            unitTitle = targetUnit?.let { "${it.orderIndex}단원 ${it.title}" },
            coveredConcepts = concepts,
            questionCount = 8
        )
        val customTitle = advanced.title.trim().takeIf { it.isNotEmpty() && it != "AI 종합 모의시험" }
        val title = targetUnit?.let { "${it.orderIndex}단원 AI 심화 응용문제" }
            ?: customTitle
            ?: "AI 심화 응용문제 풀이"
        return title to advanced.questions
    }

    /**
     * Re-checks borderline short-answer exam misses in parallel using Gemini semantic grading
     * before finalizing score, minimizing wait time on multi-question exams.
     */
    suspend fun recheckAmbiguousExamAnswers(
        subjectId: Long,
        wrongItems: List<ExamWrongItemDto>,
        ambiguousQuestionNumbers: Set<Int>
    ): Pair<Int, List<ExamWrongItemDto>> = coroutineScope {
        if (ambiguousQuestionNumbers.isEmpty() || wrongItems.isEmpty()) return@coroutineScope 0 to wrongItems
        val subject = db.subjectDao().getById(subjectId) ?: return@coroutineScope 0 to wrongItems

        val outcomes = wrongItems.map { item ->
            async {
                if (item.questionNumber in ambiguousQuestionNumbers && item.userAnswer.isNotBlank()) {
                    val aiGrade = try {
                        geminiClient.gradeShortAnswer(
                            subject = subject.name,
                            prompt = item.prompt,
                            expectedAnswer = item.correctAnswer,
                            userAnswer = item.userAnswer
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        null
                    }
                    when {
                        aiGrade?.isCorrect == true -> null // promoted to correct!
                        aiGrade != null && aiGrade.explanation.isNotBlank() -> item.copy(explanation = aiGrade.explanation)
                        else -> item
                    }
                } else {
                    item
                }
            }
        }.awaitAll()

        val remaining = outcomes.filterNotNull()
        val extraCorrect = wrongItems.size - remaining.size
        extraCorrect to remaining
    }

    data class CheckpointQuestionOutcome(
        val cardId: Long,
        val questionId: Long,
        val questionType: String,
        val userInput: String,
        val isCorrect: Boolean
    )

    suspend fun completeExam(
        subjectId: Long,
        unitId: Long?,
        examType: String,
        totalQuestions: Int,
        correctCount: Int,
        wrongItems: List<ExamWrongItemDto>,
        checkpointOutcomes: List<CheckpointQuestionOutcome> = emptyList(),
        backgroundScope: CoroutineScope? = null
    ): ExamSessionEntity = withContext(NonCancellable) {
        val settings = settingsRepository.getSettings()
        val scorePercent = if (totalQuestions > 0) (correctCount * 100) / totalQuestions else 0
        val passed = scorePercent >= settings.checkpointPassPercent

        val wrongPrompts = wrongItems.map { w ->
            "Q${w.questionNumber}. ${w.prompt} (정답: ${w.correctAnswer}, 내 답: ${w.userAnswer})"
        }
        val examLabel = when (examType) {
            ExamType.UNIT_CHECKPOINT -> "단원 체크포인트 시험"
            ExamType.ADVANCED_CHALLENGE -> "AI 심화 응용문제 풀이"
            else -> "AI 종합 모의시험"
        }

        val subject = db.subjectDao().getById(subjectId)
        val aiFeedback = runCatching {
            if (subject != null) {
                val fb = geminiClient.generateExamFeedback(
                    subject = subject.name,
                    examTitle = examLabel,
                    scorePercent = scorePercent,
                    wrongItemsSummary = wrongPrompts.ifEmpty { listOf("없음 (전 문항 정답)") }.joinToString("\n")
                )
                buildString {
                    append(fb.summary)
                    if (fb.weakTopics.isNotEmpty()) {
                        append("\n\n보강 필요: ")
                        append(fb.weakTopics.joinToString(", "))
                    }
                    if (fb.nextActionTip.isNotBlank()) {
                        append("\n\n추천 행동: ")
                        append(fb.nextActionTip)
                    }
                }
            } else ""
        }.getOrElse {
            if (passed) "합격 기준(${settings.checkpointPassPercent}%)을 통과했습니다! 다음 단계로 진행하세요."
            else "합격 기준(${settings.checkpointPassPercent}%)에 조금 못 미쳤습니다. 틀린 문제를 확인하고 복습한 뒤 재응시해 주세요."
        }

        val encodedWrongItems = runCatching { json.encodeToString(wrongItems) }.getOrDefault("[]")

        val session = ExamSessionEntity(
            subjectId = subjectId,
            unitId = unitId,
            examType = examType,
            totalQuestions = totalQuestions,
            correctCount = correctCount,
            scorePercent = scorePercent,
            passed = passed,
            aiFeedback = aiFeedback,
            wrongItemsJson = encodedWrongItems
        )

        db.withTransaction {
            db.examDao().insert(session)
            // Reflect unit checkpoint answers into SRS review_states & attempt_logs so missed exam cards
            // are flagged weak for review and exam questions count toward daily quest & streak!
            if (examType == ExamType.UNIT_CHECKPOINT && checkpointOutcomes.isNotEmpty()) {
                val cardsById = db.cardDao().getBySubject(subjectId).associateBy { it.id }
                for (item in checkpointOutcomes) {
                    val card = cardsById[item.cardId] ?: continue
                    val prev = db.reviewDao().getByCard(card.id) ?: scheduler.defaultReviewState(card)
                    val updated = scheduler.updateReviewState(
                        current = prev,
                        isCorrect = item.isCorrect,
                        questionType = item.questionType,
                        weakThreshold = settings.weakWrongThreshold
                    )
                    db.reviewDao().upsert(updated)
                    db.attemptDao().insert(
                        AttemptLogEntity(
                            subjectId = subjectId,
                            unitId = card.unitId,
                            cardId = card.id,
                            questionId = item.questionId,
                            questionType = item.questionType,
                            isFromPastReview = unitId != null && card.unitId != unitId,
                            isCorrect = item.isCorrect,
                            userInput = item.userInput
                        )
                    )
                }
            }
            if (examType == ExamType.UNIT_CHECKPOINT && passed && unitId != null) {
                val units = db.curriculumDao().getUnits(subjectId)
                val current = units.firstOrNull { it.id == unitId }
                if (current != null && current.status == UnitStatus.ACTIVE) {
                    db.curriculumDao().update(current.copy(status = UnitStatus.COMPLETED))
                    val next = units.firstOrNull { it.orderIndex == current.orderIndex + 1 }
                    if (next != null && next.status == UnitStatus.LOCKED) {
                        db.curriculumDao().update(next.copy(status = UnitStatus.ACTIVE))
                    }
                }
            }
        }

        if (examType == ExamType.UNIT_CHECKPOINT && passed) {
            if (backgroundScope != null) {
                backgroundScope.launch {
                    runCatching { ensureActiveUnitPrefetched(subjectId) }
                }
            } else {
                runCatching { ensureActiveUnitPrefetched(subjectId) }
            }
        }
        refreshWidget()
        session
    }

    private fun computeWidgetCard(
        mainSubject: SubjectEntity,
        units: List<CurriculumUnitEntity>,
        cards: List<LearningCardEntity>,
        statesByCard: Map<Long, ReviewStateEntity>,
        widgetCardIndex: Int,
        advanceIndex: Boolean = false
    ): Pair<Int, Triple<SubjectEntity, CurriculumUnitEntity?, LearningCardEntity>>? {
        val allDone = units.isNotEmpty() && units.all { it.status == UnitStatus.COMPLETED }
        val unlockedUnitIds = units.filter { it.status != UnitStatus.LOCKED }.mapTo(HashSet()) { it.id }
        val activeUnit = units.firstOrNull { it.status == UnitStatus.ACTIVE } ?: units.lastOrNull()

        val cardPool = if (allDone) {
            cards.filter { it.unitId in unlockedUnitIds }
                .sortedWith(compareBy<LearningCardEntity> { it.unitOrderIndex }.thenBy { it.id })
        } else if (activeUnit != null) {
            cards.filter { it.unitId == activeUnit.id }.ifEmpty {
                cards.filter { it.unitId in unlockedUnitIds }
            }
        } else {
            cards.filter { it.unitId in unlockedUnitIds }
        }
        if (cardPool.isEmpty()) return null

        val idx = if (advanceIndex) {
            ((widgetCardIndex + 1) % cardPool.size + cardPool.size) % cardPool.size
        } else {
            ((widgetCardIndex % cardPool.size) + cardPool.size) % cardPool.size
        }
        val chosenCard = cardPool[idx]
        val displayUnit = units.firstOrNull { it.id == chosenCard.unitId } ?: activeUnit
        return cardPool.size to Triple(mainSubject, displayUnit, chosenCard)
    }

    fun observeMainWidgetState(): Flow<Pair<Triple<SubjectEntity, CurriculumUnitEntity?, LearningCardEntity>?, com.lvupme.app.data.local.AppSettings>> {
        return combine(
            db.subjectDao().observeAll(),
            db.curriculumDao().observeAll(),
            db.cardDao().observeAll(),
            db.reviewDao().observeAll(),
            settingsRepository.settingsFlow
        ) { subjects, allUnits, allCards, allStates, settings ->
            val mainSubject = subjects.firstOrNull { it.isMainForWidget } ?: subjects.firstOrNull()
            val triple = if (mainSubject == null) {
                null
            } else {
                val units = allUnits.filter { it.subjectId == mainSubject.id }
                val cards = allCards.filter { it.subjectId == mainSubject.id }
                val states = allStates.filter { it.subjectId == mainSubject.id }.associateBy { it.cardId }
                computeWidgetCard(
                    mainSubject = mainSubject,
                    units = units,
                    cards = cards,
                    statesByCard = states,
                    widgetCardIndex = settings.widgetCardIndex
                )?.second
            }
            triple to settings
        }
    }

    suspend fun getMainWidgetCard(advanceIndex: Boolean = false): Triple<SubjectEntity, CurriculumUnitEntity?, LearningCardEntity>? {
        val mainSubject = db.subjectDao().getMainWidgetSubject()
            ?: db.subjectDao().getAll().firstOrNull()
            ?: return null
        val units = db.curriculumDao().getUnits(mainSubject.id)
        val cards = db.cardDao().getBySubject(mainSubject.id)
        val states = db.reviewDao().getBySubject(mainSubject.id).associateBy { it.cardId }
        val currentSettings = settingsRepository.getSettings()
        val initialComputed = computeWidgetCard(
            mainSubject = mainSubject,
            units = units,
            cards = cards,
            statesByCard = states,
            widgetCardIndex = currentSettings.widgetCardIndex
        ) ?: return null

        if (!advanceIndex) return initialComputed.second

        val newIdx = settingsRepository.advanceWidgetCardIndex(initialComputed.first)
        return computeWidgetCard(
            mainSubject = mainSubject,
            units = units,
            cards = cards,
            statesByCard = states,
            widgetCardIndex = newIdx
        )?.second
    }

    suspend fun syncLockScreenNotification(forcePostIfEnabled: Boolean = false) {
        val settings = settingsRepository.getSettings()
        if (!settings.lockScreenNotifEnabled) {
            NotificationHelper.cancelLockScreenCard(context)
            return
        }
        val isActive = NotificationHelper.isLockScreenCardActive(context)
        if (!forcePostIfEnabled && !isActive) return
        val triple = getMainWidgetCard(advanceIndex = false)
        if (triple == null) {
            NotificationHelper.cancelLockScreenCard(context)
            return
        }
        val (subject, _, card) = triple
        NotificationHelper.showLockScreenCard(
            context = context,
            subjectId = subject.id,
            subjectName = subject.name,
            cardId = card.id,
            cardTitle = card.title,
            microSummary = card.microSummary,
            exampleText = card.exampleText,
            ongoing = settings.lockScreenOngoing,
            silentUpdate = true
        )
    }

    suspend fun refreshWidget() {
        runCatching { LvUpWidget().updateAll(context) }
    }

    companion object {
        const val MAX_REVISED_REMAINING_UNITS = 15

        /**
         * Selects the currently ACTIVE unit plus up to [aheadUnitCount] (clamped 1..5) subsequent LOCKED units.
         * Strictly bounded by actual existing units in [units] so prefetch never exceeds the subject's maximum unit count,
         * and returns emptyList() when all units are already COMPLETED.
         */
        fun selectTargetUnitsForPrefetch(
            units: List<CurriculumUnitEntity>,
            aheadUnitCount: Int
        ): List<CurriculumUnitEntity> {
            if (units.isEmpty()) return emptyList()
            val sorted = units.sortedBy { it.orderIndex }
            val active = sorted.firstOrNull { it.status == UnitStatus.ACTIVE } ?: return emptyList()
            val safeAhead = aheadUnitCount.coerceIn(
                AppSettings.MIN_PREFETCH_AHEAD_UNITS,
                AppSettings.MAX_PREFETCH_AHEAD_UNITS
            )
            val upcomingLocked = sorted
                .filter { it.orderIndex > active.orderIndex && it.status == UnitStatus.LOCKED }
                .take(safeAhead)
            return listOf(active) + upcomingLocked
        }
    }
}
