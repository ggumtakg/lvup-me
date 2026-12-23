package com.lvupme.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lvupme.app.data.local.ExamWrongItemDto
import com.lvupme.app.ui.theme.GamePillBadge
import com.lvupme.app.ui.theme.GamifiedCard
import com.lvupme.app.ui.theme.TactileButton
import com.lvupme.app.ui.theme.TactileStyle
import com.lvupme.app.ui.theme.game

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamWrongAnswersBottomSheet(
    title: String,
    wrongItems: List<ExamWrongItemDto>,
    ttsEnabled: Boolean = false,
    activeSpeakKey: String? = null,
    onSpeakWord: (String, String) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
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
                        text = "틀린 문제 오답 노트",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (title.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                GamePillBadge(
                    text = "${wrongItems.size}문제",
                    containerColor = g.coralSoft,
                    contentColor = g.coral
                )
            }

            Spacer(Modifier.height(12.dp))

            if (wrongItems.isEmpty()) {
                GamifiedCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = g.emeraldSoft,
                    borderColor = g.emerald,
                    lipColor = g.emeraldLip
                ) {
                    Text(
                        text = "틀린 문제가 없습니다! 완벽해요 🎉",
                        modifier = Modifier.padding(16.dp),
                        color = g.emerald,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(
                        items = wrongItems,
                        key = { idx, item -> "wrong_${idx}_${item.questionNumber}" }
                    ) { idx, item ->
                        GamifiedCard(
                            modifier = Modifier.fillMaxWidth(),
                            borderColor = g.coral.copy(alpha = 0.55f),
                            lipColor = g.coralLip.copy(alpha = 0.55f)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GamePillBadge(
                                        text = "Q${item.questionNumber}",
                                        containerColor = g.coralSoft,
                                        contentColor = g.coral
                                    )
                                    TappableTtsText(
                                        text = item.prompt,
                                        keyPrefix = "wrong_prompt_${idx}_${item.questionNumber}",
                                        ttsEnabled = ttsEnabled,
                                        activeSpeakKey = activeSpeakKey,
                                        onSpeakWord = onSpeakWord,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                Surface(
                                    color = g.coralSoft,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = null,
                                            tint = g.coral
                                        )
                                        Text(
                                            text = "내 답: ${item.userAnswer.ifBlank { "(미입력)" }}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = g.coral
                                        )
                                    }
                                }

                                Surface(
                                    color = g.emeraldSoft,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = g.emerald
                                        )
                                        val ansPrefix = "정답: "
                                        TappableTtsText(
                                            text = "$ansPrefix${item.correctAnswer}",
                                            keyPrefix = "wrong_ans_${idx}_${item.questionNumber}",
                                            nonTappablePrefixLength = ansPrefix.length,
                                            ttsEnabled = ttsEnabled,
                                            activeSpeakKey = activeSpeakKey,
                                            onSpeakWord = onSpeakWord,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = g.emerald
                                        )
                                    }
                                }

                                val reason = item.explanation.ifBlank {
                                    "정답 '${item.correctAnswer}' 개념을 다시 확인해 보세요."
                                }
                                Surface(
                                    color = g.subtleSurface,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Lightbulb,
                                            contentDescription = null,
                                            tint = g.gold
                                        )
                                        Text(
                                            text = reason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            TactileButton(
                onClick = onDismiss,
                style = TactileStyle.SKY,
                height = 46.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("확인 완료", fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}
