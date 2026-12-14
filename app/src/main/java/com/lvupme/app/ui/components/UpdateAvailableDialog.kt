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
import com.lvupme.app.ui.theme.ChunkyProgressBar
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
        is UpdateUiState.Downloading -> s.info
        is UpdateUiState.ReadyToInstall -> s.info
        is UpdateUiState.Error -> s.fallbackInfo ?: return
        else -> return
    }
    val isDownloading = state is UpdateUiState.Downloading

    Dialog(
        onDismissRequest = {
            if (!isDownloading) onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = !isDownloading,
            dismissOnClickOutside = !isDownloading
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
                    is UpdateUiState.Downloading -> {
                        val pct = (s.progress * 100).toInt()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "다운로드 중... ($pct%)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = g.sky
                            )
                            val sizeProgressText = if (s.totalBytes > 0L) {
                                "${AppUpdateManager.formatMegabytes(s.downloadedBytes)} / ${AppUpdateManager.formatMegabytes(s.totalBytes)}"
                            } else {
                                AppUpdateManager.formatMegabytes(s.downloadedBytes)
                            }
                            Text(
                                sizeProgressText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        ChunkyProgressBar(
                            progress = s.progress,
                            fillColor = g.sky,
                            height = 12.dp
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = { updateManager.cancelDownload() }) {
                            Text("다운로드 취소", color = g.coral, fontWeight = FontWeight.Bold)
                        }
                    }

                    is UpdateUiState.ReadyToInstall -> {
                        if (s.needsInstallPermission) {
                            Text(
                                text = "다운로드 완료! 기기 설정에서 '출처를 알 수 없는 앱 설치'를 한 번 허용하면 바로 설치됩니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = g.gold,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        TactileButton(
                            onClick = {
                                updateManager.installDownloadedApk(context, s.info, s.apkFile)
                            },
                            style = if (s.needsInstallPermission) TactileStyle.GOLD else TactileStyle.EMERALD,
                            height = 48.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (s.needsInstallPermission) "설치 권한 허용하고 설치하기" else "다운로드 완료 · 지금 설치하기",
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = onDismiss) {
                            Text("나중에", fontWeight = FontWeight.Bold)
                        }
                    }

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
                            onClick = { updateManager.downloadAndInstall(context, info) },
                            style = TactileStyle.SKY,
                            height = 46.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("다시 다운로드 시도", fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { updateManager.openReleasePageInBrowser(context, info.htmlUrl) }) {
                                Text("브라우저에서 다운로드", fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = onDismiss) {
                                Text("닫기", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    else -> {
                        TactileButton(
                            onClick = { updateManager.downloadAndInstall(context, info) },
                            style = TactileStyle.EMERALD,
                            height = 48.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "지금 다운로드 및 설치하기",
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = onDismiss) {
                            Text("나중에 하기", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
