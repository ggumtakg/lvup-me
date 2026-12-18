package com.lvupme.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lvupme.app.data.remote.AppUpdateManager
import com.lvupme.app.data.remote.ReleaseUpdateInfo
import com.lvupme.app.data.remote.UpdateUiState
import com.lvupme.app.ui.theme.GamePillBadge
import com.lvupme.app.ui.theme.GamifiedCard
import com.lvupme.app.ui.theme.TactileButton
import com.lvupme.app.ui.theme.TactileStyle
import com.lvupme.app.ui.theme.game

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateAvailableDialog(
    updateManager: AppUpdateManager,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val g = MaterialTheme.game
    val state by updateManager.uiState.collectAsState()

    val info: ReleaseUpdateInfo = when (val s = state) {
        is UpdateUiState.Available -> s.info
        is UpdateUiState.Error -> s.fallbackInfo ?: return
        else -> return
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        GamifiedCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surface,
            borderColor = if (state is UpdateUiState.Error) g.coral else g.sky,
            lipColor = if (state is UpdateUiState.Error) g.coralLip else g.skyLip
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(g.skySoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = g.sky,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GamePillBadge(
                        text = "v${updateManager.currentVersionName} → v${info.latestVersion}",
                        containerColor = g.emeraldSoft,
                        contentColor = g.emerald
                    )
                    if (info.apkSizeBytes > 0L) {
                        GamePillBadge(
                            text = AppUpdateManager.formatMegabytes(info.apkSizeBytes),
                            containerColor = g.skySoft,
                            contentColor = g.sky
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = "새 버전 업데이트가 있어요! 🚀",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                if (info.title.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = info.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = g.sky,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }

                if (info.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        color = g.subtleSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = info.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                when (val s = state) {
                    is UpdateUiState.Error -> {
                        Text(
                            text = s.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = g.coral,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(10.dp))
                        TactileButton(
                            onClick = {
                                if (updateManager.openApkDownloadInBrowser(context, info)) {
                                    onDismiss()
                                }
                            },
                            style = TactileStyle.SKY,
                            height = 46.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("다시 브라우저로 다운로드", fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { updateManager.openReleasePageInBrowser(context, info.htmlUrl) }) {
                                Text("릴리즈 페이지 보기", fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = onDismiss) {
                                Text("닫기", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    else -> {
                        TactileButton(
                            onClick = {
                                if (updateManager.openApkDownloadInBrowser(context, info)) {
                                    onDismiss()
                                }
                            },
                            style = TactileStyle.EMERALD,
                            height = 48.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "공식 APK 다운로드 (브라우저)",
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "브라우저에서 다운로드가 완료되면 상단 알림의 파일을 눌러 업데이트를 설치해 주세요.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { updateManager.openReleasePageInBrowser(context, info.htmlUrl) }) {
                                Text("릴리즈 페이지 보기", fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = onDismiss) {
                                Text("나중에 하기", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
