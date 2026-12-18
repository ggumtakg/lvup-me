package com.lvupme.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lvupme.app.data.local.CurriculumUnitEntity
import com.lvupme.app.data.local.LearningCardEntity
import com.lvupme.app.ui.theme.GamePillBadge
import com.lvupme.app.ui.theme.GamifiedCard
import com.lvupme.app.ui.theme.TactileButton
import com.lvupme.app.ui.theme.TactileStyle
import com.lvupme.app.ui.theme.game

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnitTheoryBottomSheet(
    unit: CurriculumUnitEntity?,
    cards: List<LearningCardEntity>?,
    errorMsg: String? = null,
    ttsEnabled: Boolean = false,
    activeSpeakKey: String? = null,
    onSpeak: (text: String, speakKey: String?) -> Unit = { _, _ -> },
    onRetry: () -> Unit = {},
    onDismiss: () -> Unit,
    primaryButtonText: String = "이론 확인 완료! 퀴즈 풀기",
    onPrimaryAction: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val g = MaterialTheme.game

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = unit?.let { "${it.orderIndex}단원 핵심 이론" } ?: "단원 핵심 이론",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (unit != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = unit.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = g.violet,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (unit.description.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = unit.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (cards != null) {
                    Spacer(Modifier.width(8.dp))
                    GamePillBadge(
                        text = "${cards.size}개 개념",
                        containerColor = g.violetSoft,
                        contentColor = g.violet
                    )
                }
            }
            if (ttsEnabled && !cards.isNullOrEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "💡 문장 속 단어를 누르면 해당 단어만 발음을 들을 수 있어요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = g.sky,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(12.dp))

            when {
                errorMsg != null -> {
                    GamifiedCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerColor = g.coralSoft,
                        borderColor = g.coral,
                        lipColor = g.coralLip
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(errorMsg, color = g.coral, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            TactileButton(
                                onClick = onRetry,
                                style = TactileStyle.CORAL,
                                height = 44.dp
                            ) {
                                Text("다시 불러오기", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }

                cards == null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = g.violet)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "단원 핵심 이론을 준비하고 있어요...",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                cards.isEmpty() -> {
                    GamifiedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                "아직 이 단원의 이론 카드가 준비되지 않았습니다.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            TactileButton(
                                onClick = onRetry,
                                style = TactileStyle.VIOLET,
                                height = 44.dp
                            ) {
                                Text("이론 카드 생성하기", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        contentPadding = PaddingValues(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(cards, key = { _, card -> "theory_${card.id}" }) { idx, card ->
                            TheoryConceptCard(
                                index = idx + 1,
                                card = card,
                                ttsEnabled = ttsEnabled,
                                activeSpeakKey = activeSpeakKey,
                                onSpeak = onSpeak
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            val canStartPrimary = !cards.isNullOrEmpty() && errorMsg == null
            if (canStartPrimary) {
                TactileButton(
                    onClick = {
                        onDismiss()
                        onPrimaryAction?.invoke()
                    },
                    style = TactileStyle.EMERALD,
                    height = 48.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = primaryButtonText,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                TactileButton(
                    onClick = onDismiss,
                    style = TactileStyle.SKY,
                    height = 46.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "닫기",
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun TheoryConceptCard(
    index: Int,
    card: LearningCardEntity,
    ttsEnabled: Boolean,
    activeSpeakKey: String?,
    onSpeak: (text: String, speakKey: String?) -> Unit
) {
    val g = MaterialTheme.game
    val speakText = card.ttsText.ifBlank { card.title }
    val cardFullKey = "theory_full_${card.id}"
    val isSpeakingFull = activeSpeakKey == cardFullKey

    GamifiedCard(
        modifier = Modifier.fillMaxWidth(),
        borderColor = if (card.isAiReinforced) g.violet.copy(alpha = 0.65f) else g.cardBorder,
        lipColor = if (card.isAiReinforced) g.violetLip.copy(alpha = 0.65f) else g.cardBorder
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(g.violetSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = index.toString().padStart(2, '0'),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = g.violet
                    )
                }
                TappableTtsText(
                    text = card.title,
                    keyPrefix = "theory_title_${card.id}",
                    ttsEnabled = ttsEnabled,
                    activeSpeakKey = activeSpeakKey,
                    onSpeakWord = { w, k -> onSpeak(w, k) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (card.isAiReinforced) {
                    GamePillBadge(
                        text = "AI 보강",
                        containerColor = g.violetSoft,
                        contentColor = g.violet,
                        icon = Icons.Default.AutoAwesome
                    )
                }
                if (ttsEnabled && speakText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSpeakingFull) g.sky else g.skySoft),
                        contentAlignment = Alignment.Center
                    ) {
                        IconButton(onClick = { onSpeak(speakText, cardFullKey) }) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "발음 듣기",
                                tint = if (isSpeakingFull) androidx.compose.ui.graphics.Color.White else g.sky,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            if (card.microSummary.isNotBlank()) {
                TappableTtsText(
                    text = card.microSummary,
                    keyPrefix = "theory_summary_${card.id}",
                    ttsEnabled = ttsEnabled,
                    activeSpeakKey = activeSpeakKey,
                    onSpeakWord = { w, k -> onSpeak(w, k) },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (card.detailExplanation.isNotBlank()) {
                TappableTtsText(
                    text = card.detailExplanation,
                    keyPrefix = "theory_detail_${card.id}",
                    ttsEnabled = ttsEnabled,
                    activeSpeakKey = activeSpeakKey,
                    onSpeakWord = { w, k -> onSpeak(w, k) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (card.exampleText.isNotBlank()) {
                val examplePrefix = "예시: "
                Surface(
                    color = g.emeraldSoft,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TappableTtsText(
                        text = "$examplePrefix${card.exampleText}",
                        keyPrefix = "theory_example_${card.id}",
                        nonTappablePrefixLength = examplePrefix.length,
                        ttsEnabled = ttsEnabled,
                        activeSpeakKey = activeSpeakKey,
                        onSpeakWord = { w, k -> onSpeak(w, k) },
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = g.emerald,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
