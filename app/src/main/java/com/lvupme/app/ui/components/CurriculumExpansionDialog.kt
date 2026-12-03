package com.lvupme.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lvupme.app.AppContainer
import com.lvupme.app.data.repository.CurriculumExpansionResult
import com.lvupme.app.data.repository.CurriculumExpansionUiState
import com.lvupme.app.ui.theme.GamePillBadge
import com.lvupme.app.ui.theme.GamifiedCard
import com.lvupme.app.ui.theme.TactileButton
import com.lvupme.app.ui.theme.TactileStyle
import com.lvupme.app.ui.theme.game

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CurriculumExpansionDialog(
    container: AppContainer,
    subjectId: Long,
    subjectName: String,
    currentLevel: String,
    completedUnitsCount: Int,
    onDismiss: (didExpand: Boolean) -> Unit,
    onExpandedAndStart: (CurriculumExpansionResult) -> Unit
) {
    val g = MaterialTheme.game
    val repo = container.learningRepository
    val uiState by remember(subjectId) {
        repo.observeCurriculumExpansionState(subjectId)
    }.collectAsState(initial = CurriculumExpansionUiState.Idle)
    var playedSuccessSound by rememberSaveable(subjectId) { mutableStateOf(false) }

    LaunchedEffect(uiState) {
        when (uiState) {
            is CurriculumExpansionUiState.Success -> {
                if (!playedSuccessSound) {
                    playedSuccessSound = true
                    container.soundEffectManager.playExamResult(passed = true)
                }
            }
            is CurriculumExpansionUiState.Loading, is CurriculumExpansionUiState.Idle -> {
                playedSuccessSound = false
            }
            else -> Unit
        }
    }

    val isExpanding = uiState is CurriculumExpansionUiState.Loading

    val dismissSafely: (Boolean) -> Unit = { didExpand ->
        if (!isExpanding) {
            repo.clearCurriculumExpansionState(subjectId)
            onDismiss(didExpand)
        }
    }

    Dialog(
        onDismissRequest = { dismissSafely(uiState is CurriculumExpansionUiState.Success) },
        properties = DialogProperties(
            dismissOnBackPress = !isExpanding,
            dismissOnClickOutside = !isExpanding
        )
    ) {
        GamifiedCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surface,
            borderColor = when (uiState) {
                is CurriculumExpansionUiState.Error -> g.coral
                is CurriculumExpansionUiState.Success -> g.emerald
                else -> g.gold
            },
            lipColor = when (uiState) {
                is CurriculumExpansionUiState.Error -> g.coralLip
                is CurriculumExpansionUiState.Success -> g.emeraldLip
                else -> g.goldLip
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (val state = uiState) {
                    is CurriculumExpansionUiState.Loading -> {
                        Spacer(Modifier.height(8.dp))
                        CircularProgressIndicator(color = g.gold)
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "다음 단계 커리큘럼 설계 중...",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "AI가 '${subjectName}'의 기존 완료 단원과 취약점을 분석해 다음 수준 단원과 첫 단원 카드를 준비하고 있어요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    is CurriculumExpansionUiState.Success -> {
                        val result = state.result
                        val firstNewUnit = result.addedUnits.firstOrNull()
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(g.emeraldSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.EmojiEvents,
                                contentDescription = null,
                                tint = g.emerald,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        val levelBadgeText = if (result.previousLevel != result.nextLevel) {
                            "${result.previousLevel} → ${result.nextLevel}"
                        } else {
                            "${result.nextLevel} · +${result.addedUnits.size}단원"
                        }
                        GamePillBadge(
                            text = levelBadgeText,
                            containerColor = g.emeraldSoft,
                            contentColor = g.emerald
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "다음 단계 확장 완료! 🎉",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = result.summaryMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(12.dp))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            result.addedUnits.forEach { u ->
                                Surface(
                                    color = g.subtleSurface,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        Text(
                                            text = "${u.orderIndex}단원 · ${u.title}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (u.description.isNotBlank()) {
                                            Text(
                                                text = u.description,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        TactileButton(
                            onClick = {
                                repo.clearCurriculumExpansionState(subjectId)
                                onExpandedAndStart(result)
                            },
                            style = TactileStyle.EMERALD,
                            height = 48.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = firstNewUnit?.let { "${it.orderIndex}단원 학습 시작하기" } ?: "다음 단계 학습 시작하기",
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { dismissSafely(true) }) {
                            Text("나중에 하기", fontWeight = FontWeight.Bold)
                        }
                    }

                    is CurriculumExpansionUiState.Error -> {
                        Text(
                            text = "커리큘럼 확장 실패",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = g.coral
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        TactileButton(
                            onClick = { repo.startCurriculumExpansion(container.appScope, subjectId) },
                            style = TactileStyle.CORAL,
                            height = 46.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "다시 시도",
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { dismissSafely(false) }) {
                            Text("닫기", fontWeight = FontWeight.Bold)
                        }
                    }

                    is CurriculumExpansionUiState.Idle -> {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(g.goldSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = g.gold,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "다음 단계로 확장할까요?",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            GamePillBadge(
                                text = "현재 $currentLevel",
                                containerColor = g.violetSoft,
                                contentColor = g.violet
                            )
                            if (completedUnitsCount > 0) {
                                GamePillBadge(
                                    text = "${completedUnitsCount}단원 완료",
                                    containerColor = g.emeraldSoft,
                                    contentColor = g.emerald
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "완료한 단원과 취약 기록을 이어받아 AI가 중복 없는 다음 수준의 새 단원 5~6개를 생성하고 레벨을 한 단계 올립니다.\n이전 단원들은 5:1 복습과 단원 목록에 그대로 유지됩니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(18.dp))
                        TactileButton(
                            onClick = { repo.startCurriculumExpansion(container.appScope, subjectId) },
                            style = TactileStyle.GOLD,
                            height = 48.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "다음 단계 커리큘럼 생성하기",
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { dismissSafely(false) }) {
                            Text("취소", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
