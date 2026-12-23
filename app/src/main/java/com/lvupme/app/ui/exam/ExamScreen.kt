package com.lvupme.app.ui.exam

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lvupme.app.AppContainer
import com.lvupme.app.data.local.AppSettings
import com.lvupme.app.data.local.ExamType
import com.lvupme.app.data.local.ExamWrongItemDto
import com.lvupme.app.data.local.QuestionType
import com.lvupme.app.data.local.UnitStatus
import com.lvupme.app.domain.AnswerGrader
import com.lvupme.app.ui.components.CurriculumExpansionDialog
import com.lvupme.app.ui.components.CurriculumUnitsBottomSheet
import com.lvupme.app.ui.components.ExamWrongAnswersBottomSheet
import com.lvupme.app.ui.components.TappableTtsText
import com.lvupme.app.ui.theme.ChoiceTileCard
import com.lvupme.app.ui.theme.ChoiceVisualState
import com.lvupme.app.ui.theme.ChunkyProgressBar
import com.lvupme.app.ui.theme.GamePillBadge
import com.lvupme.app.ui.theme.GamifiedCard
import com.lvupme.app.ui.theme.TactileButton
import com.lvupme.app.ui.theme.TactileStyle
import com.lvupme.app.ui.theme.game
import com.lvupme.app.ui.viewmodel.ExamViewModel
import com.lvupme.app.ui.viewmodel.lvUpViewModelFactory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamScreen(
    container: AppContainer,
    subjectId: Long,
    initialUnitId: Long? = null,
    onBack: () -> Unit,
    onGoStudy: (subjectId: Long, unitId: Long?, extraPractice: Boolean) -> Unit,
    onEditCurriculum: (subjectId: Long) -> Unit = {}
) {
    val vm: ExamViewModel = viewModel(
        key = "exam_${subjectId}_${initialUnitId ?: 0L}",
        factory = lvUpViewModelFactory { ExamViewModel(container, subjectId, initialUnitId) }
    )
    val g = MaterialTheme.game

    val subject by container.learningRepository.observeSubject(subjectId).collectAsState(initial = null)
    val unitProgressList by remember(subjectId) {
        container.learningRepository.observeUnitProgressList(subjectId)
    }.collectAsState(initial = null)
    val pastExams by container.learningRepository.observeExams(subjectId).collectAsState(initial = emptyList())
    val settings by container.settingsRepository.settingsFlow.collectAsState(initial = AppSettings())
    val activeSpeakKey by container.ttsHelper.activeSpeakKeyFlow.collectAsState()
    var showUnitsSheet by rememberSaveable { mutableStateOf(false) }
    var showExpansionDialog by rememberSaveable { mutableStateOf(false) }
    var wrongSheetData by remember { mutableStateOf<Pair<String, List<ExamWrongItemDto>>?>(null) }
    var showExitExamDialog by rememberSaveable { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val dateFormatter = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(vm.activeExamType, vm.currentIndex, vm.finishedResult?.id) {
        scrollState.scrollTo(0)
    }
    val unitMap = remember(unitProgressList) {
        unitProgressList.orEmpty().associate { it.unit.id to it.unit }
    }

    val isGradingFinal = vm.isLoading && vm.activeExamType != null
    val handleBackPress: () -> Unit = {
        when {
            isGradingFinal -> Unit // Do not interrupt in-flight exam grading/saving
            vm.isLoading && vm.activeExamType == null -> {
                vm.cancelPreExamLoading()
                onBack()
            }
            vm.activeExamType != null && vm.questions.isNotEmpty() -> showExitExamDialog = true
            else -> onBack()
        }
    }

    BackHandler(enabled = vm.isLoading || (vm.activeExamType != null && vm.questions.isNotEmpty())) {
        handleBackPress()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                ),
                title = {
                    Text(
                        "시험 · ${subject?.name ?: ""}",
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = handleBackPress, enabled = !isGradingFinal) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .padding(16.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when {
                vm.isLoading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = g.sky)
                        Spacer(Modifier.height(14.dp))
                        Text(vm.loadingStageText, fontWeight = FontWeight.Bold)
                    }
                }

                vm.activeExamType != null && vm.questions.isNotEmpty() -> {
                    val q = vm.questions[vm.currentIndex.coerceIn(0, vm.questions.lastIndex)]
                    val letters = listOf("A", "B", "C", "D")
                    val maxWords = AnswerGrader.maxAllowedWords(q.answerText, q.acceptedAnswers)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = vm.activeExamTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        GamePillBadge(
                            text = "${vm.currentIndex + 1} / ${vm.questions.size}",
                            containerColor = g.skySoft,
                            contentColor = g.sky
                        )
                    }
                    ChunkyProgressBar(
                        progress = (vm.currentIndex + 1).toFloat() / vm.questions.size.toFloat(),
                        fillColor = g.sky,
                        height = 12.dp
                    )

                    GamifiedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GamePillBadge(
                                    text = if (q.type == QuestionType.SHORT_ANSWER) "주관식 (최대 ${maxWords}단어)" else "객관식",
                                    containerColor = if (q.type == QuestionType.SHORT_ANSWER) g.violetSoft else g.skySoft,
                                    contentColor = if (q.type == QuestionType.SHORT_ANSWER) g.violet else g.sky
                                )
                                if (subject?.ttsEnabled == true && q.prompt.isNotBlank()) {
                                    val fullPromptKey = "exam_prompt_full_${vm.currentIndex}"
                                    IconButton(
                                        onClick = {
                                            container.ttsHelper.speak(
                                                q.prompt,
                                                subject?.ttsLocale ?: "en-US",
                                                settings.ttsSpeechRate,
                                                speakKey = fullPromptKey
                                            )
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = "문제 듣기",
                                            tint = g.sky,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            val examTtsEnabled = subject?.ttsEnabled == true
                            TappableTtsText(
                                text = q.prompt,
                                keyPrefix = "exam_prompt_${vm.currentIndex}",
                                ttsEnabled = examTtsEnabled,
                                activeSpeakKey = activeSpeakKey,
                                onSpeakWord = { word, key ->
                                    container.ttsHelper.speak(
                                        text = word,
                                        localeTag = subject?.ttsLocale ?: "en-US",
                                        speechRate = settings.ttsSpeechRate,
                                        speakKey = key
                                    )
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            if (examTtsEnabled) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "💡 단어를 탭하면 개별 발음을 들을 수 있어요.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = g.sky,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (q.type == QuestionType.MULTIPLE_CHOICE && q.choices.isNotEmpty()) {
                        val examTtsEnabled = subject?.ttsEnabled == true
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            q.choices.forEachIndexed { idx, choice ->
                                val choiceKey = "exam_choice_${vm.currentIndex}_$idx"
                                ChoiceTileCard(
                                    letter = letters.getOrElse(idx) { "${idx + 1}" },
                                    text = choice,
                                    state = ChoiceVisualState.IDLE,
                                    enabled = true,
                                    onClick = {
                                        container.ttsHelper.stop()
                                        vm.submitExamAnswer(q, choice)
                                    },
                                    onSpeakChoice = if (examTtsEnabled) {
                                        {
                                            container.ttsHelper.speak(
                                                text = choice,
                                                localeTag = subject?.ttsLocale ?: "en-US",
                                                speechRate = settings.ttsSpeechRate,
                                                speakKey = choiceKey
                                            )
                                        }
                                    } else null,
                                    isSpeakingChoice = activeSpeakKey == choiceKey
                                )
                            }
                        }
                    } else {
                        val words = AnswerGrader.countWords(vm.shortInput)
                        GamifiedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                OutlinedTextField(
                                    value = vm.shortInput,
                                    onValueChange = { vm.shortInput = it },
                                    label = { Text("정답 입력 (최대 ${maxWords}단어)") },
                                    supportingText = {
                                        Text(
                                            "$words / $maxWords 단어",
                                            color = if (words > maxWords) g.coral else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            if (vm.shortInput.isNotBlank() && words <= maxWords) {
                                                container.ttsHelper.stop()
                                                vm.submitExamAnswer(q, vm.shortInput)
                                            }
                                        }
                                    )
                                )
                                Spacer(Modifier.height(10.dp))
                                TactileButton(
                                    onClick = {
                                        container.ttsHelper.stop()
                                        vm.submitExamAnswer(q, vm.shortInput)
                                    },
                                    enabled = vm.shortInput.isNotBlank() && words <= maxWords,
                                    style = TactileStyle.EMERALD,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("제출", fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }

                else -> {
                    vm.errorMsg?.let {
                        GamifiedCard(
                            containerColor = g.coralSoft,
                            borderColor = g.coral,
                            lipColor = g.coralLip
                        ) {
                            Text(it, modifier = Modifier.padding(14.dp), color = g.coral, fontWeight = FontWeight.Bold)
                        }
                    }

                    vm.finishedResult?.let { res ->
                        val isPerfect = res.passed && res.scorePercent >= 100 && res.totalQuestions > 0
                        val resultWrongs = remember(res.id, res.wrongItemsJson, vm.lastWrongItems) {
                            vm.lastWrongItems.ifEmpty {
                                container.learningRepository.parseExamWrongItems(res.wrongItemsJson)
                            }
                        }
                        val cardContainer = when {
                            isPerfect -> g.goldSoft
                            res.passed -> g.emeraldSoft
                            else -> g.coralSoft
                        }
                        val cardAccent = when {
                            isPerfect -> g.gold
                            res.passed -> g.emerald
                            else -> g.coral
                        }
                        val cardLip = when {
                            isPerfect -> g.goldLip
                            res.passed -> g.emeraldLip
                            else -> g.coralLip
                        }
                        GamifiedCard(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = cardContainer,
                            borderColor = cardAccent,
                            lipColor = cardLip
                        ) {
                            Column(Modifier.padding(18.dp)) {
                                if (isPerfect) {
                                    GamePillBadge(
                                        text = "👑 PERFECT CLEAR · 전 문항 정답!",
                                        containerColor = g.gold,
                                        contentColor = Color(0xFF2E1B00)
                                    )
                                    Spacer(Modifier.height(8.dp))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.EmojiEvents,
                                        contentDescription = null,
                                        tint = cardAccent,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        when {
                                            isPerfect -> "완벽한 만점 합격! (100점) ✨"
                                            res.passed -> "시험 합격! (${res.scorePercent}점)"
                                            else -> "재도전 필요 (${res.scorePercent}점)"
                                        },
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = cardAccent
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text("정답 ${res.correctCount} / ${res.totalQuestions}", fontWeight = FontWeight.Bold)
                                if (res.aiFeedback.isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(res.aiFeedback, style = MaterialTheme.typography.bodyMedium)
                                }

                                if (resultWrongs.isNotEmpty()) {
                                    Spacer(Modifier.height(12.dp))
                                    TactileButton(
                                        onClick = {
                                            val title = vm.lastExamTitle.ifBlank { "시험 결과" }
                                            wrongSheetData = title to resultWrongs
                                        },
                                        style = TactileStyle.CORAL,
                                        height = 46.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "틀린 문제 확인하기 (${resultWrongs.size}문제)",
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }

                                if (res.passed && vm.allUnitsCompleted) {
                                    Spacer(Modifier.height(10.dp))
                                    TactileButton(
                                        onClick = { showExpansionDialog = true },
                                        style = TactileStyle.VIOLET,
                                        height = 46.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "다음 단계 커리큘럼 확장하기",
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (res.passed && res.examType != ExamType.ADVANCED_CHALLENGE) {
                                    Spacer(Modifier.height(10.dp))
                                    TactileButton(
                                        onClick = {
                                            val isMock = res.examType == ExamType.MOCK_EXAM
                                            vm.startAdvancedChallenge(
                                                unitId = if (isMock) null else (vm.lastExamUnitId ?: vm.activeUnit?.id),
                                                fullScope = isMock
                                            )
                                        },
                                        style = TactileStyle.GOLD,
                                        height = 46.dp,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.LocalFireDepartment, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("심화 응용문제 도전하기", fontWeight = FontWeight.ExtraBold)
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                TactileButton(
                                    onClick = {
                                        val keepCompletedUnit = vm.lastExamWasRetake ||
                                            (res.examType == ExamType.ADVANCED_CHALLENGE && vm.isRetakeCompletedUnit)
                                        val targetUnitForStudy = if (keepCompletedUnit) vm.activeUnit?.id else null
                                        val extraPractice = !res.passed &&
                                            !keepCompletedUnit &&
                                            res.examType == ExamType.UNIT_CHECKPOINT &&
                                            vm.unitReadiness >= 1f
                                        onGoStudy(subjectId, targetUnitForStudy, extraPractice)
                                    },
                                    style = if (res.passed) TactileStyle.EMERALD else TactileStyle.SKY,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val label = when {
                                        res.examType == ExamType.ADVANCED_CHALLENGE -> "학습으로 돌아가기 →"
                                        res.examType == ExamType.MOCK_EXAM && vm.allUnitsCompleted -> "전체 커리큘럼 복습 계속하기 →"
                                        res.examType == ExamType.MOCK_EXAM -> "이어서 단원 학습하기 →"
                                        vm.lastExamWasRetake && res.passed -> "이 단원 다시 복습하기 →"
                                        vm.lastExamWasRetake -> "이 단원 취약 개념 복습하기 →"
                                        res.passed && vm.allUnitsCompleted -> "전체 커리큘럼 완료! 복습 계속하기 →"
                                        res.passed -> "다음 단원 학습하기 →"
                                        else -> "취약 개념 복습하러 가기 →"
                                    }
                                    Text(label, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }

                    GamifiedCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = if (vm.isRetakeCompletedUnit) g.violet.copy(alpha = 0.65f) else g.emerald.copy(alpha = 0.65f),
                        lipColor = if (vm.isRetakeCompletedUnit) g.violetLip.copy(alpha = 0.65f) else g.emeraldLip.copy(alpha = 0.65f)
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (vm.isRetakeCompletedUnit) g.violetSoft else g.emeraldSoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Flag,
                                        contentDescription = null,
                                        tint = if (vm.isRetakeCompletedUnit) g.violet else g.emerald
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        if (vm.isRetakeCompletedUnit) "과거 단원 복습 시험" else "단원 체크포인트 시험",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        when {
                                            vm.allUnitsCompleted -> "모든 단원 완료 🎉 원하는 단원 재응시 가능"
                                            vm.isRetakeCompletedUnit -> "완료된 단원 재응시 (기존 진도 유지)"
                                            else -> "합격 기준 ${settings.checkpointPassPercent}% 통과 시 다음 단원 해금"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (vm.isRetakeCompletedUnit) g.violet else g.emerald,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                GamePillBadge(
                                    text = "단원 변경",
                                    containerColor = g.skySoft,
                                    contentColor = g.sky,
                                    icon = Icons.Default.FormatListNumbered,
                                    onClick = { showUnitsSheet = true }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = vm.activeUnit?.let { "대상 단원: ${it.orderIndex}단원 · ${it.title}" } ?: "대상 단원: 없음",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (vm.unitTotalCards > 0) {
                                Spacer(Modifier.height(8.dp))
                                val readinessPct = (vm.unitReadiness * 100).toInt()
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GamePillBadge(
                                        text = "숙달도 ${readinessPct}%",
                                        containerColor = if (vm.unitReadiness >= 0.75f) g.emeraldSoft else g.goldSoft,
                                        contentColor = if (vm.unitReadiness >= 0.75f) g.emerald else g.gold
                                    )
                                    if (!vm.isRetakeCompletedUnit && vm.unitReadiness < 0.75f) {
                                        Text(
                                            text = "학습 75% 이상 후 응시 추천",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = g.gold,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            TactileButton(
                                onClick = { vm.startCheckpointExam() },
                                enabled = vm.activeUnit != null,
                                style = if (vm.isRetakeCompletedUnit) TactileStyle.VIOLET else TactileStyle.EMERALD,
                                height = 46.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    if (vm.isRetakeCompletedUnit) "선택 단원 시험 재응시" else "단원 시험 응시하기",
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    GamifiedCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = g.violet.copy(alpha = 0.65f),
                        lipColor = g.violetLip.copy(alpha = 0.65f)
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(g.violetSoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = g.violet)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("AI 종합 모의시험", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                                    Text(
                                        "언제든 실전 10문제 즉시 출제",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = g.violet,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "지금까지 학습한 내용을 바탕으로 AI가 실전 모의시험 10문제를 생성하고 취약 영역 리포트를 제공합니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(14.dp))
                            TactileButton(
                                onClick = { vm.startMockExam() },
                                style = TactileStyle.VIOLET,
                                height = 46.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("AI 종합 모의시험 시작", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }

                    GamifiedCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = g.gold.copy(alpha = 0.7f),
                        lipColor = g.goldLip.copy(alpha = 0.7f)
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(g.goldSoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.LocalFireDepartment, contentDescription = null, tint = g.gold)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("AI 심화 응용문제 풀이", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                                    Text(
                                        "실전 상황 판단 · 함정 비교 · 복합 응용 8문제",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = g.gold,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = vm.activeUnit?.let {
                                    "대상 범위: ${it.orderIndex}단원 · ${it.title} (단순 암기를 넘어 실전 응용력을 점검합니다)"
                                } ?: "배운 개념을 바탕으로 실전 응용 심화 8문제를 출제합니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(14.dp))
                            TactileButton(
                                onClick = { vm.startAdvancedChallenge(unitId = vm.activeUnit?.id) },
                                enabled = vm.activeUnit != null || vm.targetUnitId == null,
                                style = TactileStyle.GOLD,
                                height = 46.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("심화 응용문제 도전하기", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }

                    if (pastExams.isNotEmpty()) {
                        Text("최근 시험 기록", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                        pastExams.take(10).forEach { exam ->
                            val examWrongs = remember(exam.id, exam.wrongItemsJson) {
                                container.learningRepository.parseExamWrongItems(exam.wrongItemsJson)
                            }
                            val label = when (exam.examType) {
                                ExamType.LEVEL_TEST -> "수준 테스트"
                                ExamType.UNIT_CHECKPOINT -> "단원 체크포인트"
                                ExamType.ADVANCED_CHALLENGE -> "AI 심화 응용문제"
                                else -> "AI 모의시험"
                            }
                            GamifiedCard(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = if (examWrongs.isNotEmpty()) {
                                    { wrongSheetData = "$label (${exam.scorePercent}점)" to examWrongs }
                                } else null
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        val examUnit = exam.unitId?.let { unitMap[it] }
                                        val titleLine = if (examUnit != null) {
                                            "$label · ${examUnit.orderIndex}단원"
                                        } else label
                                        Text(
                                            titleLine,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${exam.correctCount}/${exam.totalQuestions} 문항 (${exam.scorePercent}%) · ${dateFormatter.format(Date(exam.takenAt))}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (examWrongs.isNotEmpty()) {
                                            GamePillBadge(
                                                text = "오답 ${examWrongs.size}",
                                                containerColor = g.coralSoft,
                                                contentColor = g.coral,
                                                onClick = {
                                                    wrongSheetData = "$label (${exam.scorePercent}점)" to examWrongs
                                                }
                                            )
                                        }
                                        val isPerfectExam = exam.passed && exam.scorePercent >= 100 && exam.totalQuestions > 0
                                        GamePillBadge(
                                            text = when {
                                                isPerfectExam -> "👑 만점"
                                                exam.passed -> "통과"
                                                else -> "미달"
                                            },
                                            containerColor = when {
                                                isPerfectExam -> g.goldSoft
                                                exam.passed -> g.emeraldSoft
                                                else -> g.coralSoft
                                            },
                                            contentColor = when {
                                                isPerfectExam -> g.gold
                                                exam.passed -> g.emerald
                                                else -> g.coral
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    wrongSheetData?.let { (sheetTitle, items) ->
        ExamWrongAnswersBottomSheet(
            title = sheetTitle,
            wrongItems = items,
            ttsEnabled = subject?.ttsEnabled == true,
            activeSpeakKey = activeSpeakKey,
            onSpeakWord = { word, key ->
                container.ttsHelper.speak(
                    text = word,
                    localeTag = subject?.ttsLocale ?: "en-US",
                    speechRate = settings.ttsSpeechRate,
                    speakKey = key
                )
            },
            onDismiss = {
                container.ttsHelper.stop()
                wrongSheetData = null
            }
        )
    }

    if (showUnitsSheet) {
        CurriculumUnitsBottomSheet(
            subjectName = subject?.name ?: "시험",
            units = unitProgressList,
            currentFocusUnitId = vm.activeUnit?.id,
            focusedBadgeLabel = "선택됨",
            onDismiss = { showUnitsSheet = false },
            onStudyUnit = { unitId, isPastCompleted ->
                onGoStudy(subjectId, if (isPastCompleted) unitId else null, false)
            },
            onExamUnit = { unitId ->
                vm.selectExamUnit(unitId)
            },
            onExpandCurriculum = { showExpansionDialog = true },
            onEditCurriculumWithAi = {
                container.ttsHelper.stop()
                onEditCurriculum(subjectId)
            },
            onReturnToActiveProgress = if (vm.isRetakeCompletedUnit && !vm.allUnitsCompleted) {
                { vm.selectExamUnit(null) }
            } else null
        )
    }

    if (showExpansionDialog) {
        val currentSubject = subject
        val completedCount = unitProgressList?.count { it.unit.status == UnitStatus.COMPLETED } ?: 0
        if (currentSubject != null) {
            CurriculumExpansionDialog(
                container = container,
                subjectId = currentSubject.id,
                subjectName = currentSubject.name,
                currentLevel = currentSubject.userLevel,
                completedUnitsCount = completedCount,
                onDismiss = { didExpand ->
                    showExpansionDialog = false
                    if (didExpand) {
                        vm.selectExamUnit(null)
                    }
                },
                onExpandedAndStart = {
                    showExpansionDialog = false
                    onGoStudy(subjectId, null, false)
                }
            )
        }
    }

    if (showExitExamDialog) {
        AlertDialog(
            onDismissRequest = { showExitExamDialog = false },
            title = { Text("진행 중인 시험을 종료할까요?", fontWeight = FontWeight.ExtraBold) },
            text = { Text("지금 나가면 현재까지 입력한 시험 답안은 저장되지 않습니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitExamDialog = false
                        vm.cancelActiveExam()
                    }
                ) {
                    Text("시험 종료", color = g.coral, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitExamDialog = false }) {
                    Text("계속 풀기", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
