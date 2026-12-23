package com.lvupme.app.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
import com.lvupme.app.ui.components.TappableTtsText
import com.lvupme.app.ui.lockscreen.LockScreenActivity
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

enum class SettingsCategory(val title: String) {
    AI_API("Gemini AI 모델 및 API 키"),
    STUDY_RULES("학습 · 복습(SRS) · 시험 규칙"),
    PREFETCH("다음 단원 미리 생성 (사전 캐싱)"),
    AUDIO_TTS("효과음 & TTS 발음"),
    LOCKSCREEN_OVERLAY("잠금화면 전용 학습 카드"),
    NOTIFICATIONS("잠금화면 지식 알림 & 리마인더"),
    THEME("화면 테마"),
    BACKUP("데이터 백업 및 복원"),
    APP_UPDATE("앱 버전 & 최신 업데이트")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    resetToRootTick: Int = 0,
    openAiSettings: Boolean = false,
    onOpenAiSettingsConsumed: () -> Unit = {},
    standaloneAiModal: Boolean = false,
    onExitStandaloneModal: () -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val g = MaterialTheme.game

    val loadedSettings by remember {
        container.settingsRepository.settingsFlow.map<AppSettings, AppSettings?> { it }
    }.collectAsState(initial = null)
    val settings = loadedSettings ?: AppSettings()
    val storedApiKey by container.settingsRepository.apiKeyFlow.collectAsState(initial = "")
    val updateManager = container.appUpdateManager
    val updateState by updateManager.uiState.collectAsState()
    val activeSpeakKey by container.ttsHelper.activeSpeakKeyFlow.collectAsState()

    var selectedCategoryName by rememberSaveable {
        mutableStateOf<String?>(if (standaloneAiModal) SettingsCategory.AI_API.name else null)
    }
    val selectedCategory = selectedCategoryName?.let { name ->
        SettingsCategory.entries.firstOrNull { it.name == name }
    }
    var lastHandledResetTick by rememberSaveable { mutableIntStateOf(resetToRootTick) }

    var apiKeyInput by rememberSaveable { mutableStateOf("") }
    var apiKeyVisible by rememberSaveable { mutableStateOf(false) }
    var modelInput by rememberSaveable { mutableStateOf("") }
    var lastSyncedStoredModel by rememberSaveable { mutableStateOf<String?>(null) }
    var availableModels by remember { mutableStateOf<List<GeminiClient.GeminiModelInfo>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusTick by remember { mutableIntStateOf(0) }
    var isAiBusy by remember { mutableStateOf(false) }
    var isPrefetchBusy by remember { mutableStateOf(false) }
    var isBackupBusy by remember { mutableStateOf(false) }
    var showRestoreConfirmDialog by remember { mutableStateOf(false) }
    var showUnsavedAiDialog by remember { mutableStateOf(false) }
    var hasNotifPerm by remember { mutableStateOf(NotificationHelper.hasNotificationPermission(context)) }
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val snackbarHostState = remember { SnackbarHostState() }

    val hasUnsavedAiChanges = selectedCategory == SettingsCategory.AI_API && (
        apiKeyInput.trim() != storedApiKey.trim() ||
            (loadedSettings != null && modelInput.trim().isNotBlank() && modelInput.trim() != settings.geminiModel)
        )

    fun postStatus(msg: String) {
        statusMessage = msg
        statusTick++
    }

    fun openCategory(cat: SettingsCategory) {
        statusMessage = null
        selectedCategoryName = cat.name
    }

    fun forceExitCurrentDetail() {
        container.ttsHelper.stop()
        statusMessage = null
        if (standaloneAiModal) {
            onExitStandaloneModal()
        } else {
            selectedCategoryName = null
        }
    }

    fun returnToCategoryList() {
        if (hasUnsavedAiChanges) {
            showUnsavedAiDialog = true
        } else {
            forceExitCurrentDetail()
        }
    }

    BackHandler(enabled = selectedCategory != null) {
        returnToCategoryList()
    }

    LaunchedEffect(resetToRootTick) {
        if (resetToRootTick != lastHandledResetTick) {
            lastHandledResetTick = resetToRootTick
            returnToCategoryList()
        }
    }

    LaunchedEffect(openAiSettings) {
        if (openAiSettings) {
            openCategory(SettingsCategory.AI_API)
            onOpenAiSettingsConsumed()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            container.ttsHelper.stop()
        }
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
        container.appScope.launch {
            val previous = container.settingsRepository.getSettings()
            val updated = container.settingsRepository.updateSettings(transform)
            WorkScheduler.syncDiff(appContext, previous, updated)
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
        if (isBackupBusy) return@rememberLauncherForActivityResult
        isBackupBusy = true
        scope.launch {
            val exportJob = container.appScope.async {
                val jsonText = container.learningRepository.withExclusiveDataLock {
                    container.backupManager.exportJson()
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(jsonText.toByteArray(Charsets.UTF_8))
                    } ?: error("파일에 저장할 수 없습니다.")
                }
            }
            runCatching { exportJob.await() }
                .onSuccess { postStatus("백업 파일 저장 완료!") }
                .onFailure { postStatus("백업 실패: ${it.message}") }
            isBackupBusy = false
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (isBackupBusy) return@rememberLauncherForActivityResult
        isBackupBusy = true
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
            isBackupBusy = false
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
                navigationIcon = {
                    if (selectedCategory != null) {
                        IconButton(onClick = { returnToCategoryList() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "설정 목록으로")
                        }
                    }
                },
                title = {
                    Text(
                        text = selectedCategory?.title ?: "설정",
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    ) { innerPadding ->
        if (selectedCategory == null) {
            // Phone-style Categorized Settings Hub
            val updateAvailable = updateState is UpdateUiState.Available ||
                (updateState is UpdateUiState.Error && (updateState as UpdateUiState.Error).fallbackInfo != null)
            val updateSubtitle = when (val s = updateState) {
                is UpdateUiState.Available -> "새 버전 v${s.info.latestVersion} 업데이트 가능!"
                is UpdateUiState.Error -> if (s.fallbackInfo != null) {
                    "새 버전 v${s.fallbackInfo.latestVersion} 업데이트 가능!"
                } else {
                    "현재 v${updateManager.currentVersionName} (빌드 ${updateManager.currentVersionCode})"
                }
                is UpdateUiState.UpToDate -> "현재 v${updateManager.currentVersionName} · 최신 버전 사용 중"
                else -> "현재 v${updateManager.currentVersionName} (빌드 ${updateManager.currentVersionCode})"
            }
            val themeLabel = when (settings.themeMode) {
                "DARK" -> "다크 모드 (Aurora Peaks)"
                "LIGHT" -> "라이트 모드 (Sunny Peaks)"
                else -> "시스템 설정 따름"
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (updateAvailable) {
                    item(key = "update_notice_banner") {
                        GamifiedCard(
                            containerColor = g.goldSoft,
                            borderColor = g.gold,
                            lipColor = g.goldLip,
                            onClick = { openCategory(SettingsCategory.APP_UPDATE) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = g.gold)
                                    Column {
                                        Text(
                                            "새로운 앱 업데이트가 있습니다!",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = g.gold
                                        )
                                        Text(
                                            updateSubtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = g.gold
                                )
                            }
                        }
                    }
                }

                item(key = "group_ai_learning") {
                    CategoryGroupHeader("AI & 학습 맞춤 설정")
                }

                item(key = "cat_ai_api") {
                    SettingsCategoryRow(
                        icon = Icons.Default.AutoAwesome,
                        iconTint = g.violet,
                        iconBg = g.violetSoft,
                        title = SettingsCategory.AI_API.title,
                        subtitle = "${if (storedApiKey.isNotBlank()) "API 키 등록됨" else "API 키 미등록"} · ${settings.geminiModel}",
                        badgeText = if (storedApiKey.isBlank()) "필수" else null,
                        badgeBg = g.coralSoft,
                        badgeFg = g.coral,
                        onClick = { openCategory(SettingsCategory.AI_API) }
                    )
                }

                item(key = "cat_study_rules") {
                    SettingsCategoryRow(
                        icon = Icons.Default.Tune,
                        iconTint = g.emerald,
                        iconBg = g.emeraldSoft,
                        title = SettingsCategory.STUDY_RULES.title,
                        subtitle = "일일 목표 ${settings.dailyGoalQuestions}문제 · 복습 ${settings.newToReviewRatio}:1 · 합격 ${settings.checkpointPassPercent}%",
                        onClick = { openCategory(SettingsCategory.STUDY_RULES) }
                    )
                }

                item(key = "cat_prefetch") {
                    SettingsCategoryRow(
                        icon = Icons.Default.CloudDownload,
                        iconTint = g.sky,
                        iconBg = g.skySoft,
                        title = SettingsCategory.PREFETCH.title,
                        subtitle = "${if (settings.prefetchEnabled) "자동 켜짐" else "자동 꺼짐"} · 다음 ${settings.prefetchAheadUnitCount}단원까지 · 단원당 ${settings.prefetchBatchSize}개",
                        onClick = { openCategory(SettingsCategory.PREFETCH) }
                    )
                }

                item(key = "cat_audio_tts") {
                    SettingsCategoryRow(
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        iconTint = g.gold,
                        iconBg = g.goldSoft,
                        title = SettingsCategory.AUDIO_TTS.title,
                        subtitle = "효과음 ${if (settings.soundEffectsEnabled) "켜짐" else "꺼짐"} · 속도 ${String.format("%.1fx", settings.ttsSpeechRate)} · 단어 탭 발음",
                        onClick = { openCategory(SettingsCategory.AUDIO_TTS) }
                    )
                }

                item(key = "group_lock_notif") {
                    Spacer(Modifier.height(4.dp))
                    CategoryGroupHeader("잠금화면 & 알림")
                }

                item(key = "cat_lockscreen_overlay") {
                    SettingsCategoryRow(
                        icon = Icons.Default.ScreenLockPortrait,
                        iconTint = g.sky,
                        iconBg = g.skySoft,
                        title = SettingsCategory.LOCKSCREEN_OVERLAY.title,
                        subtitle = "${if (settings.lockScreenOverlayEnabled && canOverlay) "화면 켤 때 표시 중" else "꺼짐"} · 미니 퀴즈 ${if (settings.lockScreenShowQuiz) "켜짐" else "꺼짐"}",
                        onClick = { openCategory(SettingsCategory.LOCKSCREEN_OVERLAY) }
                    )
                }

                item(key = "cat_notifications") {
                    SettingsCategoryRow(
                        icon = Icons.Default.NotificationsActive,
                        iconTint = g.gold,
                        iconBg = g.goldSoft,
                        title = SettingsCategory.NOTIFICATIONS.title,
                        subtitle = "지식 알림 ${if (settings.lockScreenNotifEnabled) "${settings.lockScreenIntervalMinutes}분마다" else "꺼짐"} · 리마인더 ${if (settings.reminderEnabled) String.format("%02d:%02d", settings.reminderHour, settings.reminderMinute) else "꺼짐"}",
                        onClick = { openCategory(SettingsCategory.NOTIFICATIONS) }
                    )
                }

                item(key = "group_system") {
                    Spacer(Modifier.height(4.dp))
                    CategoryGroupHeader("앱 환경 & 시스템")
                }

                item(key = "cat_theme") {
                    SettingsCategoryRow(
                        icon = Icons.Default.Palette,
                        iconTint = g.violet,
                        iconBg = g.violetSoft,
                        title = SettingsCategory.THEME.title,
                        subtitle = themeLabel,
                        onClick = { openCategory(SettingsCategory.THEME) }
                    )
                }

                item(key = "cat_backup") {
                    SettingsCategoryRow(
                        icon = Icons.Default.Storage,
                        iconTint = g.emerald,
                        iconBg = g.emeraldSoft,
                        title = SettingsCategory.BACKUP.title,
                        subtitle = "과목 · 커리큘럼 · 학습 기록 JSON 내보내기 및 복원",
                        onClick = { openCategory(SettingsCategory.BACKUP) }
                    )
                }

                item(key = "cat_app_update") {
                    SettingsCategoryRow(
                        icon = Icons.Default.SystemUpdate,
                        iconTint = if (updateAvailable) g.gold else g.sky,
                        iconBg = if (updateAvailable) g.goldSoft else g.skySoft,
                        title = SettingsCategory.APP_UPDATE.title,
                        subtitle = updateSubtitle,
                        badgeText = if (updateAvailable) "NEW" else null,
                        badgeBg = g.goldSoft,
                        badgeFg = g.gold,
                        onClick = { openCategory(SettingsCategory.APP_UPDATE) }
                    )
                }
            }
        } else {
            // Focused Detail Page for the Selected Settings Category
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                statusMessage?.let { msg ->
                    item(key = "detail_status_banner") {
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

                when (selectedCategory) {
                    SettingsCategory.AI_API -> {
                        item(key = "detail_gemini_api") {
                            SettingsSection("Gemini AI 연결 설정") {
                                Text(
                                    "개인 Gemini API 키는 기기 내부 Android Keystore(AES-256-GCM)로 암호화되어 로컬에만 안전하게 보관됩니다.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = apiKeyInput,
                                    onValueChange = { apiKeyInput = it },
                                    label = { Text("Gemini API 키 (암호화 로컬 저장)") },
                                    visualTransformation = if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                                            Icon(
                                                imageVector = if (apiKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (apiKeyVisible) "API 키 숨기기" else "API 키 표시"
                                            )
                                        }
                                    },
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
                                            val rawModel = modelInput.trim().ifEmpty { settings.geminiModel }
                                            val sanitized = AppSettings.sanitizeModel(rawModel)
                                            val wasFallback = modelInput.trim().isNotEmpty() && sanitized != modelInput.trim()
                                            modelInput = sanitized
                                            lastSyncedStoredModel = sanitized
                                            val keySnapshot = apiKeyInput
                                            scope.launch {
                                                val saveJob = container.appScope.async {
                                                    container.settingsRepository.saveApiKey(keySnapshot)
                                                    val prev = container.settingsRepository.getSettings()
                                                    val updated = container.settingsRepository.updateSettings {
                                                        it.copy(geminiModel = sanitized)
                                                    }
                                                    WorkScheduler.syncDiff(appContext, prev, updated)
                                                }
                                                runCatching { saveJob.await() }
                                                    .onSuccess {
                                                        postStatus(
                                                            if (wasFallback) {
                                                                "유효하지 않은 모델명이 기본 모델($sanitized)로 보정되어 저장되었습니다."
                                                            } else {
                                                                "API 키와 모델($sanitized)이 안전하게 저장되었습니다."
                                                            }
                                                        )
                                                    }
                                                    .onFailure { e ->
                                                        postStatus("저장 실패: ${e.message}")
                                                    }
                                            }
                                        },
                                        style = TactileStyle.EMERALD,
                                        height = 44.dp,
                                        modifier = Modifier.weight(1f)
                                    ) { Text("저장", fontWeight = FontWeight.ExtraBold) }

                                    TactileButton(
                                        onClick = {
                                            if (isAiBusy) return@TactileButton
                                            isAiBusy = true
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
                                                isAiBusy = false
                                            }
                                        },
                                        enabled = !isAiBusy,
                                        style = TactileStyle.SKY,
                                        height = 44.dp,
                                        modifier = Modifier.weight(1f)
                                    ) { Text(if (isAiBusy) "확인 중..." else "연결 테스트", fontWeight = FontWeight.ExtraBold) }
                                }

                                Spacer(Modifier.height(10.dp))
                                TactileButton(
                                    onClick = {
                                        if (isAiBusy) return@TactileButton
                                        isAiBusy = true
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
                                            isAiBusy = false
                                        }
                                    },
                                    enabled = !isAiBusy,
                                    style = TactileStyle.NEUTRAL,
                                    height = 44.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        if (isAiBusy) "조회 중..." else "내 API 키로 사용 가능한 모델 불러오기",
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (availableModels.isNotEmpty()) {
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        "사용 가능한 모델 (탭하여 바로 적용)",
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
                    }

                    SettingsCategory.STUDY_RULES -> {
                        item(key = "detail_learning_rules") {
                            SettingsSection("학습 · 복습(SRS) · 시험 규칙") {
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
                    }

                    SettingsCategory.PREFETCH -> {
                        item(key = "detail_prefetch_caching") {
                            SettingsSection("다음 단원 미리 생성 (오프라인 & 0초 대기)") {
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

                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    color = g.cardBorder
                                )

                                SliderSettingRow(
                                    title = "다음 단원 미리 생성 범위 (최대 5단원)",
                                    formatLabel = { "다음 ${it.roundToInt()}단원까지" },
                                    value = settings.prefetchAheadUnitCount.toFloat(),
                                    range = 1f..5f,
                                    steps = 3,
                                    onCommit = { v ->
                                        applySettings {
                                            it.copy(
                                                prefetchAheadUnitCount = v.roundToInt().coerceIn(
                                                    AppSettings.MIN_PREFETCH_AHEAD_UNITS,
                                                    AppSettings.MAX_PREFETCH_AHEAD_UNITS
                                                )
                                            )
                                        }
                                    }
                                )
                                Surface(
                                    color = g.skySoft,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "💡 현재 진행 중인 단원 이후 최대 ${settings.prefetchAheadUnitCount}개 잠금 단원까지 미리 생성합니다. 남은 단원 수가 설정값보다 적으면 과목의 실제 최대 단원 수까지만 안전하게 생성합니다.",
                                        modifier = Modifier.padding(10.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = g.sky,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                Spacer(Modifier.height(10.dp))
                                SliderSettingRow(
                                    title = "단원당 사전 생성 카드 수",
                                    formatLabel = { "${it.roundToInt()}개" },
                                    value = settings.prefetchBatchSize.toFloat(),
                                    range = 4f..16f,
                                    steps = 5,
                                    onCommit = { v -> applySettings { it.copy(prefetchBatchSize = v.roundToInt()) } }
                                )

                                Spacer(Modifier.height(6.dp))
                                TactileButton(
                                    onClick = {
                                        if (isPrefetchBusy) return@TactileButton
                                        isPrefetchBusy = true
                                        scope.launch {
                                            postStatus(
                                                runCatching {
                                                    val summary = container.learningRepository.prefetchUpcomingForAllSubjectsDetailed()
                                                    when {
                                                        summary.targetUnitTotal == 0 ->
                                                            "미리 생성할 진행 중 단원이 없습니다 (과목이 없거나 모든 단원이 완료됨)."
                                                        summary.generatedCards == 0 ->
                                                            "설정 범위 내 ${summary.alreadyReadyUnits}개 단원의 학습 카드가 이미 모두 준비되어 있습니다!"
                                                        else ->
                                                            "사전 생성 완료: ${summary.generatedUnits}개 단원 · 새 개념 카드 ${summary.generatedCards}개 추가!"
                                                    }
                                                }.getOrElse { "사전 생성 실패: ${it.message}" }
                                            )
                                            isPrefetchBusy = false
                                        }
                                    },
                                    enabled = !isPrefetchBusy,
                                    style = TactileStyle.SKY,
                                    height = 46.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (isPrefetchBusy) {
                                            "다음 단원 카드 미리 생성 중..."
                                        } else {
                                            "지금 다음 ${settings.prefetchAheadUnitCount}단원까지 미리 생성하기"
                                        },
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    SettingsCategory.AUDIO_TTS -> {
                        item(key = "detail_sfx_tts") {
                            SettingsSection("효과음 설정") {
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
                                Spacer(Modifier.height(4.dp))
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
                            }
                        }

                        item(key = "detail_tts_voice") {
                            SettingsSection("TTS 발음 & 단어 탭 읽기") {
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

                                Surface(
                                    color = g.subtleSurface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(
                                            "💡 단어별 탭 발음 미리 체험하기 (단어를 눌러보세요)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = g.sky,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        TappableTtsText(
                                            text = "Consistency beats intensity every single day.",
                                            keyPrefix = "settings_tts_sample",
                                            ttsEnabled = true,
                                            activeSpeakKey = activeSpeakKey,
                                            onSpeakWord = { word, key ->
                                                container.ttsHelper.speak(
                                                    text = word,
                                                    localeTag = "en-US",
                                                    speechRate = settings.ttsSpeechRate,
                                                    speakKey = key
                                                )
                                            },
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                TactileButton(
                                    onClick = {
                                        container.ttsHelper.speak(
                                            text = "Consistency beats intensity every single day.",
                                            localeTag = "en-US",
                                            speechRate = settings.ttsSpeechRate,
                                            speakKey = "settings_tts_full"
                                        )
                                    },
                                    style = TactileStyle.NEUTRAL,
                                    height = 44.dp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("🔊 문장 전체 발음 테스트", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    SettingsCategory.LOCKSCREEN_OVERLAY -> {
                        item(key = "detail_lockscreen_overlay") {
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
                                Spacer(Modifier.height(6.dp))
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
                    }

                    SettingsCategory.NOTIFICATIONS -> {
                        item(key = "detail_lockscreen_notif") {
                            SettingsSection("잠금화면 지식 알림 카드") {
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
                                        hasNotifPerm = NotificationHelper.hasNotificationPermission(context)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPerm) {
                                            postStatus("먼저 알림 권한을 허용해 주세요.")
                                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            return@TactileButton
                                        }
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
                            }
                        }

                        item(key = "detail_daily_reminder") {
                            SettingsSection("일일 학습 리마인더") {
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
                    }

                    SettingsCategory.THEME -> {
                        item(key = "detail_theme_mode") {
                            SettingsSection("화면 테마 선택") {
                                Text(
                                    "앱 배경 일러스트와 카드 색상이 선택한 테마에 맞춰 홈 위젯·잠금화면까지 동기화됩니다.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        "SYSTEM" to "시스템",
                                        "DARK" to "다크",
                                        "LIGHT" to "라이트"
                                    ).forEach { (key, label) ->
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
                    }

                    SettingsCategory.BACKUP -> {
                        item(key = "detail_backup_restore") {
                            SettingsSection("로컬 데이터 백업 및 복원 (JSON)") {
                                Text(
                                    "모든 과목, 커리큘럼 단원, 학습 카드, 복습 상태(SRS), 시험 기록을 하나의 JSON 파일로 내보내거나 복원할 수 있습니다(API 키는 보안상 백업 파일에 포함되지 않습니다).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TactileButton(
                                        onClick = {
                                            if (!isBackupBusy) exportLauncher.launch("lvupme_backup.json")
                                        },
                                        enabled = !isBackupBusy,
                                        style = TactileStyle.SKY,
                                        height = 46.dp,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            if (isBackupBusy) "처리 중..." else "백업 내보내기",
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }

                                    TactileButton(
                                        onClick = {
                                            if (!isBackupBusy) showRestoreConfirmDialog = true
                                        },
                                        enabled = !isBackupBusy,
                                        style = TactileStyle.NEUTRAL,
                                        height = 46.dp,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            if (isBackupBusy) "처리 중..." else "백업 복원하기",
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SettingsCategory.APP_UPDATE -> {
                        item(key = "detail_app_update") {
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
                                        is UpdateUiState.Available -> Triple("업데이트 가능", g.goldSoft, g.gold)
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
                                                maxLines = 5,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        TactileButton(
                                            onClick = { updateManager.openApkDownloadInBrowser(context, s.info) },
                                            style = TactileStyle.EMERALD,
                                            height = 46.dp,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("공식 APK 다운로드 (브라우저)", fontWeight = FontWeight.ExtraBold)
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            "브라우저에서 다운로드가 완료되면 상단 알림의 파일을 눌러 업데이트를 설치해 주세요.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            TextButton(
                                                onClick = {
                                                    if (!updateManager.openReleasePageInBrowser(context, s.info.htmlUrl)) {
                                                        postStatus("브라우저를 열 수 없습니다. 기본 브라우저 앱을 확인해 주세요.")
                                                    }
                                                }
                                            ) {
                                                Text("GitHub 릴리즈 페이지", fontWeight = FontWeight.Bold)
                                            }
                                            TextButton(
                                                onClick = { updateManager.openUpdateDialogIfAvailable() }
                                            ) {
                                                Text("변경 내역 자세히 보기", fontWeight = FontWeight.Bold)
                                            }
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
                                                        updateManager.openApkDownloadInBrowser(context, s.fallbackInfo)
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
                                                    val ok = updateManager.openReleasePageInBrowser(
                                                        context,
                                                        s.fallbackInfo?.htmlUrl ?: AppUpdateManager.RELEASES_WEB_FALLBACK_URL
                                                    )
                                                    if (!ok) {
                                                        postStatus("브라우저를 열 수 없습니다. 기본 브라우저 앱을 확인해 주세요.")
                                                    }
                                                },
                                                style = TactileStyle.NEUTRAL,
                                                height = 42.dp,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("GitHub 열기", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        if (s.fallbackInfo != null) {
                                            TextButton(
                                                onClick = { updateManager.checkForUpdatesManual() },
                                                modifier = Modifier.align(Alignment.End)
                                            ) {
                                                Text("버전 다시 확인", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUnsavedAiDialog) {
        AlertDialog(
            onDismissRequest = { if (!isAiBusy) showUnsavedAiDialog = false },
            title = { Text("변경 사항을 저장할까요?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text("입력한 Gemini API 키 또는 모델명이 아직 저장되지 않았습니다.")
            },
            confirmButton = {
                TextButton(
                    enabled = !isAiBusy,
                    onClick = {
                        val candidateModel = modelInput.trim().ifEmpty { settings.geminiModel }
                        val sanitized = AppSettings.sanitizeModel(candidateModel)
                        modelInput = sanitized
                        lastSyncedStoredModel = sanitized
                        val keySnapshot = apiKeyInput
                        isAiBusy = true
                        scope.launch {
                            val saveJob = container.appScope.async {
                                container.settingsRepository.saveApiKey(keySnapshot)
                                val prev = container.settingsRepository.getSettings()
                                val updated = container.settingsRepository.updateSettings {
                                    it.copy(geminiModel = sanitized)
                                }
                                WorkScheduler.syncDiff(appContext, prev, updated)
                            }
                            runCatching { saveJob.await() }
                                .onSuccess {
                                    isAiBusy = false
                                    showUnsavedAiDialog = false
                                    forceExitCurrentDetail()
                                }
                                .onFailure { e ->
                                    isAiBusy = false
                                    showUnsavedAiDialog = false
                                    postStatus("저장 실패: ${e.message}")
                                }
                        }
                    }
                ) {
                    Text("저장하고 나가기", color = g.emerald, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isAiBusy,
                    onClick = {
                        showUnsavedAiDialog = false
                        apiKeyInput = storedApiKey
                        modelInput = settings.geminiModel
                        lastSyncedStoredModel = settings.geminiModel
                        forceExitCurrentDetail()
                    }
                ) {
                    Text("저장 안 함", color = g.coral, fontWeight = FontWeight.Bold)
                }
            }
        )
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
private fun CategoryGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun SettingsCategoryRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    badgeText: String? = null,
    badgeBg: Color = Color.Transparent,
    badgeFg: Color = Color.Unspecified,
    onClick: () -> Unit
) {
    GamifiedCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (badgeText != null) {
                Spacer(Modifier.width(8.dp))
                GamePillBadge(
                    text = badgeText,
                    containerColor = badgeBg,
                    contentColor = badgeFg
                )
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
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
