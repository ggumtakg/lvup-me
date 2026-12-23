package com.lvupme.app.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lvupme.app.AppContainer
import com.lvupme.app.data.local.AppSettings
import com.lvupme.app.data.local.ExamType
import com.lvupme.app.data.local.ExamWrongItemDto
import com.lvupme.app.ui.components.ExamWrongAnswersBottomSheet
import com.lvupme.app.ui.theme.ChunkyProgressBar
import com.lvupme.app.ui.theme.GamePillBadge
import com.lvupme.app.ui.theme.GamifiedCard
import com.lvupme.app.ui.theme.game
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(
    container: AppContainer,
    onPracticeWeakCard: (subjectId: Long, cardId: Long) -> Unit,
    onOpenStudy: (subjectId: Long) -> Unit = {}
) {
    val repo = container.learningRepository
    val g = MaterialTheme.game
    val todayCount by repo.observeTodayCount().collectAsState(initial = 0)
    val streakDays by repo.observeStreakDays().collectAsState(initial = 0)
    val recentAccuracy by repo.observeRecentAccuracy().collectAsState(initial = 0 to 0)
    val dashboards by repo.observeSubjectDashboards().collectAsState(initial = emptyList())
    val allUnits by repo.observeAllUnits().collectAsState(initial = emptyList())
    val weakCards by repo.observeWeakCards().collectAsState(initial = emptyList())
    val allExams by repo.observeAllExams().collectAsState(initial = emptyList())
    val settings by container.settingsRepository.settingsFlow.collectAsState(initial = AppSettings())
    val activeSpeakKey by container.ttsHelper.activeSpeakKeyFlow.collectAsState()
    var wrongSheetData by remember { mutableStateOf<Triple<Long, String, List<ExamWrongItemDto>>?>(null) }
    var selectedWeakSubjectId by rememberSaveable { mutableStateOf<Long?>(null) }

    val subjectById = remember(dashboards) {
        dashboards.associate { it.subject.id to it.subject }
    }
    val subjectNameById = remember(dashboards) {
        dashboards.associate { it.subject.id to it.subject.name }
    }
    val unitById = remember(allUnits) {
        allUnits.associateBy { it.id }
    }
    val dateFormatter = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }

    val weakSubjectOptions = remember(weakCards) {
        weakCards.map { it.card.subjectId to it.subjectName }.distinctBy { it.first }
    }
    val effectiveSelectedWeakSubject = if (selectedWeakSubjectId != null && weakSubjectOptions.any { it.first == selectedWeakSubjectId }) {
        selectedWeakSubjectId
    } else null
    val filteredWeakCards = remember(weakCards, effectiveSelectedWeakSubject) {
        if (effectiveSelectedWeakSubject == null) weakCards
        else weakCards.filter { it.card.subjectId == effectiveSelectedWeakSubject }
    }
    val accuracyPct = if (recentAccuracy.second > 0) {
        (recentAccuracy.first * 100) / recentAccuracy.second
    } else null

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
                title = { Text("학습 통계 & 취약점", fontWeight = FontWeight.ExtraBold) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GamifiedCard(
                        modifier = Modifier.weight(1f),
                        containerColor = g.skySoft,
                        borderColor = g.sky,
                        lipColor = g.skyLip
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(g.sky.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Bolt, null, tint = g.sky, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "$todayCount/${settings.dailyGoalQuestions}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                            Text("오늘 학습량", style = MaterialTheme.typography.labelSmall, color = g.sky, fontWeight = FontWeight.Bold)
                        }
                    }
                    GamifiedCard(
                        modifier = Modifier.weight(1f),
                        containerColor = g.goldSoft,
                        borderColor = g.gold,
                        lipColor = g.goldLip
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(g.gold.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.LocalFireDepartment, null, tint = g.gold, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "${streakDays}일",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                            Text("연속 학습일", style = MaterialTheme.typography.labelSmall, color = g.gold, fontWeight = FontWeight.Bold)
                        }
                    }
                    GamifiedCard(
                        modifier = Modifier.weight(1f),
                        containerColor = g.emeraldSoft,
                        borderColor = g.emerald,
                        lipColor = g.emeraldLip
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(g.emerald.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.CheckCircle, null, tint = g.emerald, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                accuracyPct?.let { "${it}%" } ?: "-",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                            Text("최근 정답률", style = MaterialTheme.typography.labelSmall, color = g.emerald, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                Text("과목별 진도율 (탭하여 바로 학습)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
            }

            if (dashboards.isEmpty()) {
                item {
                    GamifiedCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "아직 등록된 과목이 없습니다.",
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(dashboards, key = { "subject_${it.subject.id}" }) { item ->
                    val ratio = if (item.totalUnits > 0) item.completedUnits.toFloat() / item.totalUnits else 0f
                    val activeUnitPct = (item.activeUnitReadiness * 100).toInt()
                    GamifiedCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenStudy(item.subject.id) }
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    item.subject.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                GamePillBadge(
                                    text = "${(ratio * 100).toInt()}% (${item.completedUnits}/${item.totalUnits})",
                                    containerColor = g.emeraldSoft,
                                    contentColor = g.emerald
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            ChunkyProgressBar(progress = ratio, fillColor = g.emerald, height = 10.dp)
                            Spacer(Modifier.height(8.dp))
                            val subLine = buildString {
                                append("${item.subject.subTopic} · 수준 ${item.subject.userLevel}")
                                if (item.activeUnitTotalCards > 0) {
                                    append(" · 현재 단원 ${activeUnitPct}%")
                                }
                                append(" · 취약 ${item.weakCardsCount}개")
                            }
                            Text(
                                subLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "취약 개념 (${filteredWeakCards.size}개 · 탭하여 집중 복습)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (weakSubjectOptions.size >= 2) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = effectiveSelectedWeakSubject == null,
                                onClick = { selectedWeakSubjectId = null },
                                label = { Text("전체 (${weakCards.size})", fontWeight = FontWeight.Bold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = g.coralSoft,
                                    selectedLabelColor = g.coral
                                )
                            )
                            weakSubjectOptions.forEach { (sId, sName) ->
                                val subWeakCnt = weakCards.count { it.card.subjectId == sId }
                                FilterChip(
                                    selected = effectiveSelectedWeakSubject == sId,
                                    onClick = { selectedWeakSubjectId = sId },
                                    label = { Text("$sName ($subWeakCnt)", fontWeight = FontWeight.Bold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = g.coralSoft,
                                        selectedLabelColor = g.coral
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (filteredWeakCards.isEmpty()) {
                item {
                    GamifiedCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = g.emeraldSoft,
                        borderColor = g.emerald.copy(alpha = 0.5f),
                        lipColor = g.emeraldLip.copy(alpha = 0.5f)
                    ) {
                        Text(
                            "현재 취약 개념이 없어요! 완벽한 페이스예요 ✨",
                            modifier = Modifier.padding(16.dp),
                            color = g.emerald,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                items(filteredWeakCards.take(50), key = { "weak_${it.card.id}" }) { weak ->
                    GamifiedCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = g.coral.copy(alpha = 0.55f),
                        lipColor = g.coralLip.copy(alpha = 0.55f),
                        onClick = { onPracticeWeakCard(weak.card.subjectId, weak.card.id) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "[${weak.subjectName}] ${weak.card.title}",
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    weak.card.microSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            GamePillBadge(
                                text = "오답 ${weak.state.wrongCount}회",
                                containerColor = g.coralSoft,
                                contentColor = g.coral
                            )
                        }
                    }
                }
            }

            if (allExams.isNotEmpty()) {
                item {
                    Text("최근 시험 이력", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                }
                items(allExams.take(15), key = { "exam_${it.id}" }) { exam ->
                    val examWrongs = remember(exam.id, exam.wrongItemsJson) {
                        repo.parseExamWrongItems(exam.wrongItemsJson)
                    }
                    val typeLabel = when (exam.examType) {
                        ExamType.LEVEL_TEST -> "수준 테스트"
                        ExamType.UNIT_CHECKPOINT -> "단원 체크포인트"
                        ExamType.ADVANCED_CHALLENGE -> "AI 심화 응용문제"
                        else -> "AI 모의시험"
                    }
                    val subName = subjectNameById[exam.subjectId]
                    val examUnit = exam.unitId?.let { unitById[it] }
                    val titleLine = buildString {
                        if (!subName.isNullOrBlank()) append("[$subName] ")
                        append(typeLabel)
                        if (examUnit != null) append(" · ${examUnit.orderIndex}단원")
                    }
                    GamifiedCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = if (examWrongs.isNotEmpty()) {
                            { wrongSheetData = Triple(exam.subjectId, "$titleLine (${exam.scorePercent}점)", examWrongs) }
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
                                Text(
                                    titleLine,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${exam.correctCount}/${exam.totalQuestions} 문항 · ${dateFormatter.format(Date(exam.takenAt))}",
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
                                            wrongSheetData = Triple(exam.subjectId, "$titleLine (${exam.scorePercent}점)", examWrongs)
                                        }
                                    )
                                }
                                val isPerfectExam = exam.passed && exam.scorePercent >= 100 && exam.totalQuestions > 0
                                GamePillBadge(
                                    text = when {
                                        isPerfectExam -> "👑 100점 만점"
                                        exam.passed -> "${exam.scorePercent}점 (통과)"
                                        else -> "${exam.scorePercent}점 (미달)"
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

    wrongSheetData?.let { (examSubjectId, sheetTitle, items) ->
        val examSubject = subjectById[examSubjectId]
        ExamWrongAnswersBottomSheet(
            title = sheetTitle,
            wrongItems = items,
            ttsEnabled = examSubject?.ttsEnabled == true,
            activeSpeakKey = activeSpeakKey,
            onSpeakWord = { word, key ->
                container.ttsHelper.speak(
                    text = word,
                    localeTag = examSubject?.ttsLocale ?: "en-US",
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
}
