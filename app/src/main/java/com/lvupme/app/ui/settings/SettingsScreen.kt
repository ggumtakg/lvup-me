package com.lvupme.app.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lvupme.app.AppContainer
import com.lvupme.app.data.local.AppSettings
import com.lvupme.app.data.local.BackupPayload
import com.lvupme.app.data.remote.AppUpdateManager
import com.lvupme.app.data.remote.GeminiClient
import com.lvupme.app.data.remote.UpdateUiState
import com.lvupme.app.domain.SoundCue
import com.lvupme.app.lockscreen.LockScreenService
import com.lvupme.app.notification.NotificationHelper
import com.lvupme.app.ui.lockscreen.LockScreenActivity
import com.lvupme.app.ui.theme.ChunkyProgressBar
import com.lvupme.app.ui.theme.GamePillBadge
import com.lvupme.app.ui.theme.GamifiedCard
import com.lvupme.app.ui.theme.TactileButton
import com.lvupme.app.ui.theme.TactileStyle
import com.lvupme.app.ui.theme.game
import com.lvupme.app.worker.WorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val g = MaterialTheme.game

    val loadedSettings by remember {
        container.settingsRepository.settingsFlow.map<AppSettings, AppSettings?> { it }
    }.collectAsState(initial = null)
    val settings = loadedSettings ?: AppSettings()
    val storedApiKey by container.settingsRepository.apiKeyFlow.collectAsState(initial = "")
    val updateManager = container.appUpdateManager
    val updateState by updateManager.uiState.collectAsState()

    var apiKeyInput by rememberSaveable { mutableStateOf("") }
    var modelInput by rememberSaveable { mutableStateOf("") }
    var lastSyncedStoredModel by rememberSaveable { mutableStateOf<String?>(null) }
    var availableModels by remember { mutableStateOf<List<GeminiClient.GeminiModelInfo>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusTick by remember { mutableIntStateOf(0) }
    var isBusy by remember { mutableStateOf(false) }
    var showRestoreConfirmDialog by remember { mutableStateOf(false) }
    var hasNotifPerm by remember { mutableStateOf(NotificationHelper.hasNotificationPermission(context)) }
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val snackbarHostState = remember { SnackbarHostState() }

    fun postStatus(msg: String) {
        statusMessage = msg
        statusTick++
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasNotifPerm = NotificationHelper.hasNotificationPermission(context)
        canOverlay = Settings.canDrawOverlays(context)
    }

    LaunchedEffect(statusTick) {
        if (statusTick == 0) return@LaunchedEffect
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
    }

    LaunchedEffect(storedApiKey) {
        if (apiKeyInput.isBlank() && storedApiKey.isNotBlank()) {
            apiKeyInput = storedApiKey
        }
    }
    LaunchedEffect(loadedSettings?.geminiModel) {
        val storedModel = loadedSettings?.geminiModel ?: return@LaunchedEffect
        if (lastSyncedStoredModel == null) {
            lastSyncedStoredModel = storedModel
            if (modelInput.isBlank()) {
                modelInput = storedModel
            }
        } else if (storedModel != lastSyncedStoredModel) {
            lastSyncedStoredModel = storedModel
            modelInput = storedModel
        }
    }

    fun applySettings(transform: (AppSettings) -> AppSettings) {
        scope.launch {
            val previous = container.settingsRepository.getSettings()
            val updated = container.settingsRepository.updateSettings(transform)
            WorkScheduler.syncDiff(context, previous, updated)
        }
    }

    fun openOverlayPermissionSettings() {
        val overlayIntent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        runCatching { context.startActivity(overlayIntent) }
            .onFailure {
                val appInfoIntent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
                runCatching { context.startActivity(appInfoIntent) }
                    .onFailure { postStatus("설정 화면을 열 수 없습니다. 기기 설정에서 직접 허용해 주세요.") }
            }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted
        Toast.makeText(
            context,
            if (granted) "알림 권한이 허용되었습니다." else "알림 권한이 거부되었습니다.",
            Toast.LENGTH_SHORT
        ).show()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (isBusy) return@rememberLauncherForActivityResult
        isBusy = true
        scope.launch {
            runCatching {
                val jsonText = container.learningRepository.withExclusiveDataLock {
                    container.backupManager.exportJson()
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(jsonText.toByteArray(Charsets.UTF_8))
                    } ?: error("파일에 저장할 수 없습니다.")
                }
            }.onSuccess {
                postStatus("백업 파일 저장 완료!")
            }.onFailure {
                postStatus("백업 실패: ${it.message}")
            }
            isBusy = false
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (isBusy) return@rememberLauncherForActivityResult
        isBusy = true
        scope.launch {
            runCatching {
                val jsonText = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > BackupPayload.MAX_BACKUP_BYTES) {
                                error("백업 파일 크기가 제한(10MB)을 초과했습니다.")
                            }
                            out.write(buf, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    } ?: error("파일을 읽을 수 없습니다.")
                }
                        val restoreJob = container.appScope.async {
                            val restored = container.learningRepository.withExclusiveDataLock {
                                container.backupManager.importJson(jsonText)
                            }
                            container.learningRepository.clearAllCurriculumExpansionStates()
                            container.learningRepository.syncLockScreenNotification(forcePostIfEnabled = false)
                            container.learningRepository.refreshWidget()
                            WorkScheduler.syncAll(context.applicationContext, restored)
                            LockScreenService.sync(context.applicationContext, restored.lockScreenOverlayEnabled)
                        }
                        restoreJob.await()
            }.onSuccess {
                postStatus("백업 복원이 완료되었습니다!")
            }.onFailure {
                postStatus("복원 실패: ${it.message}")
            }
            isBusy = false
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                ),
                title = { Text("설정", fontWeight = FontWeight.ExtraBold) }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            statusMessage?.let { msg ->
                item(key = "status_banner") {
                    GamifiedCard(
                        containerColor = g.skySoft,
                        borderColor = g.sky,
                        lipColor = g.skyLip
                    ) {
                        Text(
                            msg,
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = g.sky
                        )
                    }
                }
            }

            // -1. App Version & In-App Update
            item(key = "app_update") {
                SettingsSection("앱 버전 & 최신 업데이트") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "현재 버전 v${updateManager.currentVersionName}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                "빌드 ${updateManager.currentVersionCode} · GitHub 공식 릴리즈 연동",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val (badgeText, badgeBg, badgeFg) = when (updateState) {
                            is UpdateUiState.UpToDate -> Triple("최신 버전", g.emeraldSoft, g.emerald)
                            is UpdateUiState.Available, is UpdateUiState.ReadyToInstall -> Triple("업데이트 가능", g.goldSoft, g.gold)
                            is UpdateUiState.Downloading -> Triple("다운로드 중", g.skySoft, g.sky)
                            is UpdateUiState.Checking -> Triple("확인 중", g.skySoft, g.sky)
                            is UpdateUiState.Error -> Triple("확인 필요", g.coralSoft, g.coral)
                            is UpdateUiState.Idle -> Triple("v${updateManager.currentVersionName}", g.subtleSurface, MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        GamePillBadge(
                            text = badgeText,
                            containerColor = badgeBg,
                            contentColor = badgeFg
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    ToggleSettingRow(
                        title = "앱 실행 시 최신 버전 자동 확인",
                        checked = settings.autoCheckUpdatesOnLaunch,
                        onCheckedChange = { c -> applySettings { it.copy(autoCheckUpdatesOnLaunch = c) } }
                    )
                    Spacer(Modifier.height(8.dp))

                    when (val s = updateState) {
                        is UpdateUiState.Idle -> {
                            TactileButton(
                                onClick = { updateManager.checkForUpdatesManual() },
                                style = TactileStyle.SKY,
                                height = 44.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("최신 버전 확인", fontWeight = FontWeight.ExtraBold)
                            }
                        }

                        is UpdateUiState.Checking -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.5.dp,
                                    color = g.sky
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "GitHub에서 최신 릴리즈를 확인하고 있어요...",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        is UpdateUiState.UpToDate -> {
                            Text(
                                "현재 최신 버전(v${s.currentVersion})을 사용 중입니다 ✨",
                                style = MaterialTheme.typography.bodySmall,
                                color = g.emerald,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(8.dp))
                            TactileButton(
                                onClick = { updateManager.checkForUpdatesManual() },
                                style = TactileStyle.NEUTRAL,
                                height = 42.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("최신 버전 다시 확인", fontWeight = FontWeight.Bold)
                            }
                        }

                        is UpdateUiState.Available -> {
                            val sizeLabel = if (s.info.apkSizeBytes > 0L) {
                                " (${AppUpdateManager.formatMegabytes(s.info.apkSizeBytes)})"
                            } else ""
                            Text(
                                "새 버전 v${s.info.latestVersion} 출시!$sizeLabel",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = g.gold
                            )
                            if (s.info.releaseNotes.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    s.info.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            TactileButton(
                                onClick = { updateManager.downloadAndInstall(context, s.info) },
                                style = TactileStyle.EMERALD,
                                height = 46.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("최신 버전 다운로드 및 설치", fontWeight = FontWeight.ExtraBold)
                            }
                            TextButton(
                                onClick = { updateManager.openUpdateDialogIfAvailable() },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text("변경 내역 자세히 보기", fontWeight = FontWeight.Bold)
                            }
                        }

                        is UpdateUiState.Downloading -> {
                            val pct = (s.progress * 100f).toInt()
                            val downStr = AppUpdateManager.formatMegabytes(s.downloadedBytes)
                            val totalStr = if (s.totalBytes > 0L) {
                                " / ${AppUpdateManager.formatMegabytes(s.totalBytes)}"
                            } else ""
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "v${s.info.latestVersion} 다운로드 중...",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = g.sky
                                )
                                Text(
                                    "$pct% ($downStr$totalStr)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = g.sky
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            ChunkyProgressBar(
                                progress = s.progress,
                                fillColor = g.sky,
                                height = 12.dp
                            )
                            Spacer(Modifier.height(10.dp))
                            TactileButton(
                                onClick = { updateManager.cancelDownload() },
                                style = TactileStyle.NEUTRAL,
                                height = 42.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("다운로드 취소", fontWeight = FontWeight.Bold)
                            }
                        }

                        is UpdateUiState.ReadyToInstall -> {
                            Text(
                                if (s.needsInstallPermission) {
                                    "v${s.info.latestVersion} 다운로드 완료! '출처를 알 수 없는 앱 설치' 권한을 허용하면 바로 설치 화면이 열립니다."
                                } else {
                                    "v${s.info.latestVersion} 다운로드 완료! 아래 버튼을 눌러 업데이트를 설치해 주세요."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (s.needsInstallPermission) g.gold else g.emerald,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(10.dp))
                            TactileButton(
                                onClick = { updateManager.installDownloadedApk(context, s.info, s.apkFile) },
                                style = if (s.needsInstallPermission) TactileStyle.GOLD else TactileStyle.EMERALD,
                                height = 46.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    if (s.needsInstallPermission) "설치 권한 허용하고 설치하기" else "지금 업데이트 설치하기",
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }

                        is UpdateUiState.Error -> {
                            Text(
                                s.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = g.coral,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TactileButton(
                                    onClick = {
                                        if (s.fallbackInfo != null) {
                                            updateManager.downloadAndInstall(context, s.fallbackInfo)
                                        } else {
                                            updateManager.checkForUpdatesManual()
                                        }
                                    },
                                    style = TactileStyle.CORAL,
                                    height = 42.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("다시 시도", fontWeight = FontWeight.ExtraBold)
                                }
                                TactileButton(
                                    onClick = {
                                        updateManager.openReleasePageInBrowser(
                                            context,
                                            s.fallbackInfo?.htmlUrl ?: AppUpdateManager.RELEASES_WEB_FALLBACK_URL
                                        )
                                    },
                                    style = TactileStyle.NEUTRAL,
                                    height = 42.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("GitHub 열기", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // 0. Theme Mode
            item(key = "theme_mode") {
                SettingsSection("화면 테마") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("SYSTEM" to "시스템", "DARK" to "다크", "LIGHT" to "라이트").forEach { (key, label) ->
                            val selected = settings.themeMode == key
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    scope.launch {
                                        val prev = container.settingsRepository.getSettings()
                                        val updated = container.settingsRepository.updateSettings { it.copy(themeMode = key) }
                                        WorkScheduler.syncDiff(context, prev, updated)
                                        container.learningRepository.refreshWidget()
                                    }
                                },
                                label = { Text(label, fontWeight = FontWeight.Bold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = g.skySoft,
                                    selectedLabelColor = g.sky
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // 1. Gemini API
            item(key = "gemini_api") {
                SettingsSection("Gemini AI 설정") {
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("Gemini API 키 (암호화 로컬 저장)") },
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(14.dp),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("Gemini 모델명") },
                        shape = RoundedCornerShape(14.dp),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TactileButton(
                            onClick = {
                                scope.launch {
                                    container.settingsRepository.saveApiKey(apiKeyInput)
                                    val sanitized = AppSettings.sanitizeModel(modelInput)
                                    modelInput = sanitized
                                    lastSyncedStoredModel = sanitized
                                    applySettings { it.copy(geminiModel = sanitized) }
                                    postStatus("API 키와 모델($sanitized)이 안전하게 저장되었습니다.")
                                }
                            },
                            style = TactileStyle.EMERALD,
                            height = 44.dp,
                            modifier = Modifier.weight(1f)
                        ) { Text("저장", fontWeight = FontWeight.ExtraBold) }

                        TactileButton(
                            onClick = {
                                if (isBusy) return@TactileButton
                                isBusy = true
                                scope.launch {
                                    val candidateKey = apiKeyInput.trim()
                                    val sanitized = AppSettings.sanitizeModel(modelInput)
                                    modelInput = sanitized
                                    runCatching {
                                        container.geminiClient.testConnection(
                                            overrideApiKey = candidateKey,
                                            overrideModel = sanitized
                                        )
                                    }.onSuccess { msg ->
                                        if (candidateKey.isNotEmpty()) {
                                            container.settingsRepository.saveApiKey(candidateKey)
                                        }
                                        lastSyncedStoredModel = sanitized
                                        container.settingsRepository.updateSettings { it.copy(geminiModel = sanitized) }
                                        postStatus(msg)
                                    }.onFailure { e ->
                                        postStatus("연결 실패: ${e.message}")
                                    }
                                    isBusy = false
                                }
                            },
                            enabled = !isBusy,
                            style = TactileStyle.SKY,
                            height = 44.dp,
                            modifier = Modifier.weight(1f)
                        ) { Text(if (isBusy) "확인 중..." else "연결 테스트", fontWeight = FontWeight.ExtraBold) }
                    }

                    Spacer(Modifier.height(10.dp))
                    TactileButton(
                        onClick = {
                            if (isBusy) return@TactileButton
                            isBusy = true
                            scope.launch {
                                val candidateKey = apiKeyInput.trim()
                                runCatching {
                                    container.geminiClient.listAvailableModels(overrideApiKey = candidateKey)
                                }
                                    .onSuccess { list ->
                                        if (candidateKey.isNotEmpty()) {
                                            container.settingsRepository.saveApiKey(candidateKey)
                                        }
                                        availableModels = list
                                        postStatus(
                                            if (list.isEmpty()) {
                                                "사용 가능한 텍스트 생성 Gemini 모델을 찾지 못했습니다."
                                            } else {
                                                "사용 가능한 모델 ${list.size}개를 불러왔습니다. 아래에서 선택하세요."
                                            }
                                        )
                                    }
                                    .onFailure { e ->
                                        postStatus(e.message ?: "모델 목록 조회 실패")
                                    }
                                isBusy = false
                            }
                        },
                        enabled = !isBusy,
                        style = TactileStyle.NEUTRAL,
                        height = 44.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (isBusy) "조회 중..." else "내 API 키로 사용 가능한 모델 불러오기",
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (availableModels.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "사용 가능한 모델 (탭하여 선택)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            availableModels.forEach { m ->
                                val selected = modelInput == m.id
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        modelInput = m.id
                                        lastSyncedStoredModel = m.id
                                        applySettings { it.copy(geminiModel = m.id) }
                                        postStatus("모델이 '${m.id}'로 변경되었습니다.")
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = g.emeraldSoft,
                                        selectedLabelColor = g.emerald
                                    ),
                                    label = { Text(m.id, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                                )
                            }
                        }
                    }
                }
            }

            // 2. Learning rules
            item(key = "learning_rules") {
                SettingsSection("학습·반복학습(SRS)·시험 규칙") {
                    SliderSettingRow(
                        title = "현재 진도 : 과거 복습 비율",
                        formatLabel = { "${it.roundToInt()} : 1" },
                        value = settings.newToReviewRatio.toFloat(),
                        range = 1f..10f,
                        steps = 8,
                        onCommit = { v -> applySettings { it.copy(newToReviewRatio = v.roundToInt()) } }
                    )
                    SliderSettingRow(
                        title = "객관식 : 주관식(≤3단어) 비율",
                        formatLabel = {
                            val mc = (it.roundToInt() / 5) * 5
                            "$mc% : ${100 - mc}%"
                        },
                        value = settings.mcPercent.toFloat(),
                        range = 50f..90f,
                        steps = 7,
                        onCommit = { v -> applySettings { it.copy(mcPercent = (v.roundToInt() / 5) * 5) } }
                    )
                    SliderSettingRow(
                        title = "일일 학습 목표",
                        formatLabel = { "${(it.roundToInt() / 5) * 5}문제" },
                        value = settings.dailyGoalQuestions.toFloat(),
                        range = 5f..60f,
                        steps = 10,
                        onCommit = { v -> applySettings { it.copy(dailyGoalQuestions = (v.roundToInt() / 5) * 5) } }
                    )
                    SliderSettingRow(
                        title = "AI 약점 보강 발동 오답 횟수",
                        formatLabel = { "${it.roundToInt()}회 오답 시" },
                        value = settings.weakWrongThreshold.toFloat(),
                        range = 1f..5f,
                        steps = 3,
                        onCommit = { v -> applySettings { it.copy(weakWrongThreshold = v.roundToInt()) } }
                    )
                    SliderSettingRow(
                        title = "단원 체크포인트 합격 기준",
                        formatLabel = { "${(it.roundToInt() / 5) * 5}%" },
                        value = settings.checkpointPassPercent.toFloat(),
                        range = 60f..100f,
                        steps = 7,
                        onCommit = { v -> applySettings { it.copy(checkpointPassPercent = (v.roundToInt() / 5) * 5) } }
                    )
                }
            }

            // 3. Prefetch Caching
            item(key = "prefetch_caching") {
                SettingsSection("사전 생성 캐싱 (오프라인 & 0초 대기)") {
                    ToggleSettingRow(
                        title = "백그라운드 자동 사전 생성",
                        checked = settings.prefetchEnabled,
                        onCheckedChange = { c -> applySettings { it.copy(prefetchEnabled = c) } }
                    )
                    ToggleSettingRow(
                        title = "Wi-Fi 연결 시에만 사전 생성",
                        checked = settings.prefetchWifiOnly,
                        onCheckedChange = { c -> applySettings { it.copy(prefetchWifiOnly = c) } }
                    )
                    SliderSettingRow(
                        title = "단원당 사전 생성 카드 수",
                        formatLabel = { "${it.roundToInt()}개" },
                        value = settings.prefetchBatchSize.toFloat(),
                        range = 4f..16f,
                        steps = 5,
                        onCommit = { v -> applySettings { it.copy(prefetchBatchSize = v.roundToInt()) } }
                    )
                    TactileButton(
                        onClick = {
                            if (isBusy) return@TactileButton
                            isBusy = true
                            scope.launch {
                                postStatus(
                                    runCatching {
                                        val count = container.learningRepository.prefetchUpcomingForAllSubjects()
                                        "사전 생성 완료: 새 개념 카드 ${count}개 추가"
                                    }.getOrElse { "사전 생성 실패: ${it.message}" }
                                )
                                isBusy = false
                            }
                        },
                        enabled = !isBusy,
                        style = TactileStyle.NEUTRAL,
                        height = 44.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isBusy) "생성 중..." else "지금 모든 과목 다음 단원 미리 생성", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 4. Lock Screen Dedicated Card Screen (Widget-style Overlay)
            item(key = "lockscreen_overlay") {
                SettingsSection("잠금화면 전용 학습 카드 (위젯 스타일)") {
                    if (!canOverlay) {
                        Text(
                            "화면을 켤 때마다 잠금화면에 학습 카드를 직접 표시하려면 '다른 앱 위에 표시' 권한을 한 번 허용해 주세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        TactileButton(
                            onClick = { openOverlayPermissionSettings() },
                            style = TactileStyle.GOLD,
                            height = 44.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("다른 앱 위에 표시 권한 허용하기", fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPerm) {
                        Text(
                            "Android 13 이상에서는 잠금화면 대기 서비스 유지를 위해 알림 권한 허용도 권장됩니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                    }

                    ToggleSettingRow(
                        title = "화면 켤 때 잠금화면 학습 카드 표시",
                        checked = settings.lockScreenOverlayEnabled && canOverlay,
                        onCheckedChange = { enabled ->
                            canOverlay = Settings.canDrawOverlays(context)
                            if (enabled && !canOverlay) {
                                postStatus("먼저 위의 '다른 앱 위에 표시 권한 허용하기'를 켜주세요.")
                                openOverlayPermissionSettings()
                            } else {
                                scope.launch {
                                    val prev = container.settingsRepository.getSettings()
                                    val updated = container.settingsRepository.updateSettings {
                                        it.copy(lockScreenOverlayEnabled = enabled)
                                    }
                                    WorkScheduler.syncDiff(context, prev, updated)
                                    val ok = LockScreenService.sync(context, enabled)
                                    postStatus(
                                        when {
                                            enabled && ok -> "잠금화면 학습 카드가 활성화되었습니다! 화면을 껐다 켜보세요."
                                            enabled && !ok -> "잠금화면 서비스 시작이 제한되었습니다. 앱을 다시 연 뒤 시도해 주세요."
                                            else -> "잠금화면 학습 카드가 비활성화되었습니다."
                                        }
                                    )
                                }
                            }
                        }
                    )
                    ToggleSettingRow(
                        title = "잠금화면 카드에서 바로 미니 퀴즈 풀기",
                        checked = settings.lockScreenShowQuiz,
                        onCheckedChange = { c -> applySettings { it.copy(lockScreenShowQuiz = c) } }
                    )
                    Spacer(Modifier.height(4.dp))
                    TactileButton(
                        onClick = {
                            context.startActivity(Intent(context, LockScreenActivity::class.java))
                        },
                        style = TactileStyle.SKY,
                        height = 44.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("잠금화면 학습 카드 지금 미리보기", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }

            // 5. Lock Screen Notification Card & Reminder Notifications
            item(key = "lockscreen_notif_reminder") {
                SettingsSection("잠금화면 지식 알림 & 학습 리마인더") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPerm) {
                        TactileButton(
                            onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            style = TactileStyle.GOLD,
                            height = 44.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("알림 권한 허용하기 (잠금화면 카드·리마인더 필수)", fontWeight = FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    ToggleSettingRow(
                        title = "잠금화면 지식 알림 카드 활성화",
                        checked = settings.lockScreenNotifEnabled,
                        onCheckedChange = { c ->
                            scope.launch {
                                val prev = container.settingsRepository.getSettings()
                                val updated = container.settingsRepository.updateSettings {
                                    it.copy(lockScreenNotifEnabled = c)
                                }
                                WorkScheduler.syncDiff(context, prev, updated)
                                container.learningRepository.syncLockScreenNotification(forcePostIfEnabled = c)
                            }
                        }
                    )
                    ToggleSettingRow(
                        title = "잠금화면 카드 상시 고정 (스와이프 방지)",
                        checked = settings.lockScreenOngoing,
                        onCheckedChange = { c ->
                            scope.launch {
                                val prev = container.settingsRepository.getSettings()
                                val updated = container.settingsRepository.updateSettings {
                                    it.copy(lockScreenOngoing = c)
                                }
                                WorkScheduler.syncDiff(context, prev, updated)
                                container.learningRepository.syncLockScreenNotification(
                                    forcePostIfEnabled = updated.lockScreenNotifEnabled && c
                                )
                            }
                        }
                    )
                    SliderSettingRow(
                        title = "잠금화면 카드 노출 주기",
                        formatLabel = { "${it.roundToInt()}분마다" },
                        value = settings.lockScreenIntervalMinutes.toFloat(),
                        range = 15f..180f,
                        steps = 10,
                        onCommit = { v -> applySettings { it.copy(lockScreenIntervalMinutes = v.roundToInt()) } }
                    )
                    SliderSettingRow(
                        title = "방해금지 시작 시각",
                        formatLabel = { "${it.roundToInt()}시" },
                        value = settings.dndStartHour.toFloat(),
                        range = 0f..23f,
                        steps = 22,
                        onCommit = { v -> applySettings { it.copy(dndStartHour = v.roundToInt()) } }
                    )
                    SliderSettingRow(
                        title = "방해금지 종료 시각",
                        formatLabel = { "${it.roundToInt()}시" },
                        value = settings.dndEndHour.toFloat(),
                        range = 0f..23f,
                        steps = 22,
                        onCommit = { v -> applySettings { it.copy(dndEndHour = v.roundToInt()) } }
                    )
                    TactileButton(
                        onClick = {
                            scope.launch {
                                val cardTriple = container.learningRepository.getMainWidgetCard(advanceIndex = false)
                                if (cardTriple == null) {
                                    postStatus("표시할 메인 과목 카드가 없습니다. 과목을 먼저 추가해 주세요.")
                                } else {
                                    val (sub, _, card) = cardTriple
                                    NotificationHelper.showLockScreenCard(
                                        context = context,
                                        subjectId = sub.id,
                                        subjectName = sub.name,
                                        cardId = card.id,
                                        cardTitle = card.title,
                                        microSummary = card.microSummary,
                                        exampleText = card.exampleText,
                                        ongoing = settings.lockScreenOngoing,
                                        silentUpdate = false
                                    )
                                    postStatus("잠금화면 알림 카드를 지금 발송했습니다!")
                                }
                            }
                        },
                        style = TactileStyle.NEUTRAL,
                        height = 44.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("지금 잠금화면 알림 테스트 발송", fontWeight = FontWeight.Bold)
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = g.cardBorder
                    )

                    ToggleSettingRow(
                        title = "매일 학습 리마인더 알림",
                        checked = settings.reminderEnabled,
                        onCheckedChange = { c -> applySettings { it.copy(reminderEnabled = c) } }
                    )
                    SliderSettingRow(
                        title = "리마인더 알림 시(Hour)",
                        formatLabel = { String.format("%02d시", it.roundToInt()) },
                        value = settings.reminderHour.toFloat(),
                        range = 6f..23f,
                        steps = 16,
                        onCommit = { v -> applySettings { it.copy(reminderHour = v.roundToInt()) } }
                    )
                    SliderSettingRow(
                        title = "리마인더 알림 분(Minute)",
                        formatLabel = { String.format("%02d분", (it.roundToInt() / 15) * 15) },
                        value = settings.reminderMinute.toFloat(),
                        range = 0f..45f,
                        steps = 2,
                        onCommit = { v -> applySettings { it.copy(reminderMinute = (v.roundToInt() / 15) * 15) } }
                    )
                }
            }

            // 6. Sound Effects & TTS Settings
            item(key = "sfx_tts") {
                SettingsSection("효과음 & TTS 발음 설정") {
                    ToggleSettingRow(
                        title = "학습·성취 효과음 켜기 (정답·약점 극복·일일 퀘스트·시험)",
                        checked = settings.soundEffectsEnabled,
                        onCheckedChange = { c ->
                            applySettings { it.copy(soundEffectsEnabled = c) }
                            if (c) {
                                container.soundEffectManager.play(SoundCue.CORRECT, forcePreview = true)
                            }
                        }
                    )
                    TactileButton(
                        onClick = {
                            container.soundEffectManager.play(SoundCue.EXAM_PERFECT, forcePreview = true)
                        },
                        style = TactileStyle.NEUTRAL,
                        height = 42.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🎵 축하 효과음 미리 듣기", fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = g.cardBorder
                    )
                    ToggleSettingRow(
                        title = "카드 표시 시 자동 발음 재생",
                        checked = settings.ttsAutoPlayDefault,
                        onCheckedChange = { c -> applySettings { it.copy(ttsAutoPlayDefault = c) } }
                    )
                    SliderSettingRow(
                        title = "TTS 읽기 속도",
                        formatLabel = { String.format("%.1fx", it) },
                        value = settings.ttsSpeechRate,
                        range = 0.5f..1.8f,
                        steps = 12,
                        onCommit = { v -> applySettings { it.copy(ttsSpeechRate = v) } }
                    )
                    TactileButton(
                        onClick = {
                            container.ttsHelper.speak("Consistency beats intensity.", "en-US", settings.ttsSpeechRate)
                        },
                        style = TactileStyle.NEUTRAL,
                        height = 44.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🔊 영어 TTS 발음 테스트", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 7. Local SQLite JSON Backup / Restore
            item(key = "backup_restore") {
                SettingsSection("로컬 데이터 백업 및 복원 (JSON)") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TactileButton(
                            onClick = {
                                if (!isBusy) exportLauncher.launch("lvupme_backup.json")
                            },
                            enabled = !isBusy,
                            style = TactileStyle.SKY,
                            height = 44.dp,
                            modifier = Modifier.weight(1f)
                        ) { Text("백업 내보내기", fontWeight = FontWeight.ExtraBold) }

                        TactileButton(
                            onClick = {
                                if (!isBusy) showRestoreConfirmDialog = true
                            },
                            enabled = !isBusy,
                            style = TactileStyle.NEUTRAL,
                            height = 44.dp,
                            modifier = Modifier.weight(1f)
                        ) { Text("백업 복원하기", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }

    if (showRestoreConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirmDialog = false },
            title = { Text("백업에서 복원할까요?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text("백업 파일을 불러오면 현재 기기의 모든 과목과 학습·시험 기록이 백업 파일 내용으로 완전히 덮어씌워집니다. 계속할까요?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRestoreConfirmDialog = false
                        importLauncher.launch(arrayOf("application/json"))
                    }
                ) {
                    Text("복원 파일 선택", color = g.coral, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirmDialog = false }) {
                    Text("취소", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    GamifiedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val g = MaterialTheme.game
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = g.emerald,
                uncheckedTrackColor = g.trackBg
            )
        )
    }
}

/**
 * Smooth slider that holds local drag state and only persists to DataStore/WorkManager on drag finish.
 */
@Composable
private fun SliderSettingRow(
    title: String,
    formatLabel: (Float) -> String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onCommit: (Float) -> Unit
) {
    val g = MaterialTheme.game
    var localValue by remember(value) { mutableFloatStateOf(value.coerceIn(range.start, range.endInclusive)) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(formatLabel(localValue), fontWeight = FontWeight.ExtraBold, color = g.sky)
        }
        Slider(
            value = localValue,
            onValueChange = { localValue = it },
            onValueChangeFinished = { onCommit(localValue) },
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = g.sky,
                activeTrackColor = g.sky,
                inactiveTrackColor = g.trackBg,
                activeTickColor = Color.White.copy(alpha = 0.5f),
                inactiveTickColor = g.cardBorder
            )
        )
    }
}
