package com.lvupme.app.data.remote

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.lvupme.app.BuildConfig
import com.lvupme.app.data.local.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList()
)

@Serializable
data class GitHubAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
    @SerialName("content_type") val contentType: String = ""
)

data class ReleaseUpdateInfo(
    val latestVersion: String,
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkAssetName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String) : UpdateUiState
    data class Available(val info: ReleaseUpdateInfo) : UpdateUiState
    data class Downloading(
        val info: ReleaseUpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateUiState {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class ReadyToInstall(
        val info: ReleaseUpdateInfo,
        val apkFile: File,
        val needsInstallPermission: Boolean = false
    ) : UpdateUiState
    data class Error(
        val message: String,
        val fallbackInfo: ReleaseUpdateInfo? = null
    ) : UpdateUiState
}

enum class InstallLaunchResult {
    LAUNCHED_INSTALLER,
    OPENED_PERMISSION_SETTINGS,
    FAILED
}

class AppUpdateManager(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val appScope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /**
     * Enforces HTTPS and trusted GitHub/GitHubUserContent hosts on EVERY network hop
     * (including 301/302 redirect targets) before any request leaves the client.
     */
    private val trustedRedirectInterceptor = Interceptor { chain ->
        val req = chain.request()
        val host = req.url.host.lowercase(Locale.US)
        if (!req.isHttps || !isTrustedHost(host)) {
            throw IOException("보안 연결(HTTPS GitHub 호스트) 검증에 실패했습니다: ${req.url.host}")
        }
        chain.proceed(req)
    }

    private val apiClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addNetworkInterceptor(trustedRedirectInterceptor)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .addNetworkInterceptor(trustedRedirectInterceptor)
        .build()

    private val checkMutex = Mutex()
    private val checkStateLock = Any()
    private var checkInFlight = false
    private var checkPromotedToManual = false

    private val downloadMutex = Mutex()
    private val downloadTokenGen = AtomicLong(0L)

    @Volatile
    private var activeDownloadCall: Call? = null
    private var downloadJob: Job? = null

    private val startupChecked = AtomicBoolean(false)

    private val _uiState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private val _showStartupDialog = MutableStateFlow(false)
    val showStartupDialog: StateFlow<Boolean> = _showStartupDialog.asStateFlow()

    @Volatile
    private var dismissedTagThisSession: String? = null

    @Volatile
    private var pendingAutoInstallAfterPermission: Boolean = false

    val currentVersionName: String
        get() = BuildConfig.VERSION_NAME

    val currentVersionCode: Int
        get() = BuildConfig.VERSION_CODE

    fun checkForUpdatesOnStartupIfEnabled() {
        if (!startupChecked.compareAndSet(false, true)) return
        appScope.launch {
            val enabled = runCatching { settingsRepository.getSettings().autoCheckUpdatesOnLaunch }.getOrDefault(true)
            if (!enabled) return@launch
            val shouldLaunch = synchronized(checkStateLock) {
                if (checkInFlight) {
                    false
                } else {
                    checkInFlight = true
                    checkPromotedToManual = false
                    true
                }
            }
            if (!shouldLaunch) return@launch
            try {
                checkForUpdatesInternal(initialSilent = true)
            } finally {
                synchronized(checkStateLock) {
                    checkInFlight = false
                    checkPromotedToManual = false
                }
            }
        }
    }

    fun checkForUpdatesManual() {
        if (_uiState.value is UpdateUiState.Downloading) return
        val shouldLaunch = synchronized(checkStateLock) {
            if (checkInFlight) {
                // Coalesce onto the already-running startup check instead of firing a 2nd GitHub API call
                checkPromotedToManual = true
                val cur = _uiState.value
                if (cur is UpdateUiState.Idle || cur is UpdateUiState.UpToDate || cur is UpdateUiState.Error) {
                    _uiState.value = UpdateUiState.Checking
                }
                false
            } else {
                checkInFlight = true
                checkPromotedToManual = false
                if (_uiState.value !is UpdateUiState.ReadyToInstall) {
                    _uiState.value = UpdateUiState.Checking
                }
                true
            }
        }
        if (!shouldLaunch) return

        appScope.launch {
            try {
                checkForUpdatesInternal(initialSilent = false)
            } finally {
                synchronized(checkStateLock) {
                    checkInFlight = false
                    checkPromotedToManual = false
                }
            }
        }
    }

    fun dismissStartupDialog() {
        pendingAutoInstallAfterPermission = false
        val currentInfo = when (val s = _uiState.value) {
            is UpdateUiState.Available -> s.info
            is UpdateUiState.Downloading -> s.info
            is UpdateUiState.ReadyToInstall -> s.info
            is UpdateUiState.Error -> s.fallbackInfo
            else -> null
        }
        if (currentInfo != null) {
            dismissedTagThisSession = currentInfo.tagName
        }
        _showStartupDialog.value = false
    }

    fun openUpdateDialogIfAvailable() {
        val s = _uiState.value
        if (s is UpdateUiState.Available || s is UpdateUiState.Downloading || s is UpdateUiState.ReadyToInstall) {
            _showStartupDialog.value = true
        }
    }

    private fun isSilentCheck(initialSilent: Boolean): Boolean {
        if (!initialSilent) return false
        return synchronized(checkStateLock) { !checkPromotedToManual }
    }

    private suspend fun checkForUpdatesInternal(initialSilent: Boolean) = checkMutex.withLock {
        if (_uiState.value is UpdateUiState.Downloading) return@withLock
        if (!isSilentCheck(initialSilent) && _uiState.value !is UpdateUiState.ReadyToInstall) {
            _uiState.value = UpdateUiState.Checking
        }

        val result = withContext(Dispatchers.IO) {
            runCatching { fetchLatestRelease() }
        }
        val silent = isSilentCheck(initialSilent)

        result.onSuccess { release ->
            if (_uiState.value is UpdateUiState.Downloading) return@onSuccess

            val latestVer = normalizeVersion(release.tagName)
            val currentVer = normalizeVersion(currentVersionName)
            if (latestVer.isBlank() || release.draft || release.prerelease ||
                compareSemanticVersions(latestVer, currentVer) <= 0
            ) {
                if (_uiState.value !is UpdateUiState.ReadyToInstall) {
                    _uiState.value = UpdateUiState.UpToDate(currentVersionName)
                }
                return@onSuccess
            }

            val existingReady = _uiState.value as? UpdateUiState.ReadyToInstall
            if (existingReady != null && existingReady.info.tagName == release.tagName.trim() &&
                existingReady.apkFile.exists()
            ) {
                val canInstall = appContext.packageManager.canRequestPackageInstalls()
                _uiState.value = existingReady.copy(needsInstallPermission = !canInstall)
                if (!silent) {
                    _showStartupDialog.value = true
                }
                return@onSuccess
            }

            val apkAsset = release.assets.firstOrNull { asset ->
                asset.name.endsWith(".apk", ignoreCase = true) && isTrustedGithubDownloadUrl(asset.browserDownloadUrl)
            }
            val safeHtmlUrl = release.htmlUrl.takeIf { isTrustedGithubWebUrl(it) } ?: RELEASES_WEB_FALLBACK_URL
            if (apkAsset == null) {
                if (!silent) {
                    pendingAutoInstallAfterPermission = false
                    _uiState.value = UpdateUiState.Error("새 버전(${release.tagName})이 확인되었지만 설치 APK 파일을 찾지 못했습니다.")
                }
                return@onSuccess
            }

            val info = ReleaseUpdateInfo(
                latestVersion = latestVer,
                tagName = release.tagName.trim(),
                title = release.name.trim().ifBlank { "LvUp Me ${release.tagName.trim()}" },
                releaseNotes = release.body.trim(),
                apkDownloadUrl = apkAsset.browserDownloadUrl.trim(),
                apkAssetName = apkAsset.name.trim(),
                apkSizeBytes = apkAsset.size.coerceAtLeast(0L),
                htmlUrl = safeHtmlUrl
            )

            val cached = getExistingValidApkFile(info)
            if (cached != null) {
                val canInstall = appContext.packageManager.canRequestPackageInstalls()
                _uiState.value = UpdateUiState.ReadyToInstall(
                    info = info,
                    apkFile = cached,
                    needsInstallPermission = !canInstall
                )
            } else {
                _uiState.value = UpdateUiState.Available(info)
            }

            if (!silent || dismissedTagThisSession != info.tagName) {
                _showStartupDialog.value = true
            }
        }.onFailure { e ->
            if (!silent && _uiState.value !is UpdateUiState.ReadyToInstall) {
                pendingAutoInstallAfterPermission = false
                _uiState.value = UpdateUiState.Error(
                    e.message ?: "최신 버전 확인에 실패했습니다. 네트워크 연결을 확인해 주세요."
                )
            }
        }
    }

    private fun fetchLatestRelease(): GitHubReleaseDto {
        val request = Request.Builder()
            .url(LATEST_RELEASE_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "LvUpMe-Android/$currentVersionName")
            .get()
            .build()

        apiClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                if (resp.code == 403 || resp.code == 429) {
                    error("GitHub API 요청 한도를 초과했습니다. 잠시 후 다시 시도해 주세요.")
                }
                error("버전 서버 응답 오류 (HTTP ${resp.code})")
            }
            val bodyStr = resp.body?.string().orEmpty()
            if (bodyStr.isBlank()) error("버전 정보를 불러오지 못했습니다.")
            return json.decodeFromString(GitHubReleaseDto.serializer(), bodyStr)
        }
    }

    fun downloadAndInstall(activityContext: Context, info: ReleaseUpdateInfo) {
        if (_uiState.value is UpdateUiState.Downloading) return

        val existing = getExistingValidApkFile(info)
        if (existing != null) {
            val canInstall = appContext.packageManager.canRequestPackageInstalls()
            _uiState.value = UpdateUiState.ReadyToInstall(info, existing, needsInstallPermission = !canInstall)
            installDownloadedApk(activityContext, info, existing)
            return
        }

        val myToken = downloadTokenGen.incrementAndGet()
        activeDownloadCall?.cancel()
        downloadJob?.cancel()
        _uiState.value = UpdateUiState.Downloading(info, downloadedBytes = 0L, totalBytes = info.apkSizeBytes)
        downloadJob = appScope.launch(Dispatchers.IO) {
            try {
                val apkFile = downloadMutex.withLock {
                    if (downloadTokenGen.get() != myToken) throw CancellationException()
                    downloadApkWithProgress(info, myToken)
                }
                if (downloadTokenGen.get() != myToken) return@launch
                val canInstall = appContext.packageManager.canRequestPackageInstalls()
                _uiState.value = UpdateUiState.ReadyToInstall(
                    info = info,
                    apkFile = apkFile,
                    needsInstallPermission = !canInstall
                )
                withContext(Dispatchers.Main) {
                    if (downloadTokenGen.get() == myToken) {
                        installDownloadedApk(appContext, info, apkFile)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (downloadTokenGen.get() == myToken) {
                    pendingAutoInstallAfterPermission = false
                    _uiState.value = UpdateUiState.Error(
                        message = e.message ?: "APK 다운로드 중 오류가 발생했습니다.",
                        fallbackInfo = info
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadTokenGen.incrementAndGet()
        pendingAutoInstallAfterPermission = false
        activeDownloadCall?.cancel()
        activeDownloadCall = null
        downloadJob?.cancel()
        downloadJob = null
        val current = _uiState.value
        if (current is UpdateUiState.Downloading) {
            _uiState.value = UpdateUiState.Available(current.info)
        }
    }

    private suspend fun downloadApkWithProgress(info: ReleaseUpdateInfo, token: Long): File {
        if (!isTrustedGithubDownloadUrl(info.apkDownloadUrl)) {
            error("신뢰할 수 없는 다운로드 주소입니다.")
        }
        val updatesDir = File(appContext.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }
        val targetName = targetApkFileName(info)
        val finalFile = File(updatesDir, targetName)
        val partFile = File(updatesDir, "$targetName.part")

        // Remove stale old APKs or leftover .part files before downloading
        updatesDir.listFiles()?.forEach { f ->
            if (f.name != targetName) {
                runCatching { f.delete() }
            }
        }

        val req = Request.Builder()
            .url(info.apkDownloadUrl)
            .header("User-Agent", "LvUpMe-Android/$currentVersionName")
            .get()
            .build()

        val call = downloadClient.newCall(req)
        activeDownloadCall = call
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion {
            call.cancel()
        }
        var completedCleanly = false

        try {
            currentCoroutineContext().ensureActive()
            if (downloadTokenGen.get() != token) throw CancellationException()

            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("업데이트 파일 다운로드 실패 (HTTP ${resp.code})")
                }
                val finalReqHost = resp.request.url.host.lowercase(Locale.US)
                if (!resp.request.isHttps || !isTrustedHost(finalReqHost)) {
                    error("보안 연결(HTTPS) 검증에 실패했습니다.")
                }
                val body = resp.body ?: error("다운로드 응답 본문이 비어 있습니다.")
                val contentLen = body.contentLength().takeIf { it > 0L } ?: info.apkSizeBytes
                if (contentLen > MAX_APK_BYTES) {
                    error("APK 파일 크기가 허용 한도를 초과했습니다.")
                }

                var downloaded = 0L
                var lastEmitMillis = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { out ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (downloadTokenGen.get() != token) throw CancellationException()

                            val read = try {
                                input.read(buffer)
                            } catch (ioe: IOException) {
                                if (call.isCanceled() || downloadTokenGen.get() != token) {
                                    throw CancellationException("다운로드가 취소되었습니다.", ioe)
                                }
                                throw ioe
                            }
                            if (read < 0) break
                            downloaded += read
                            if (downloaded > MAX_APK_BYTES) {
                                error("다운로드 파일 크기가 허용 한도를 초과했습니다.")
                            }
                            out.write(buffer, 0, read)
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMillis >= 80L && downloadTokenGen.get() == token) {
                                lastEmitMillis = now
                                _uiState.value = UpdateUiState.Downloading(
                                    info = info,
                                    downloadedBytes = downloaded,
                                    totalBytes = contentLen
                                )
                            }
                        }
                        out.flush()
                    }
                }

                currentCoroutineContext().ensureActive()
                if (downloadTokenGen.get() != token) throw CancellationException()

                if (info.apkSizeBytes > 0L && downloaded != info.apkSizeBytes) {
                    error("다운로드된 파일 크기가 일치하지 않습니다. 다시 시도해 주세요.")
                }
                val archiveError = verifyApkArchive(partFile)
                if (archiveError != null) {
                    error(archiveError)
                }
                if (finalFile.exists()) {
                    finalFile.delete()
                }
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                completedCleanly = true
            }
            return finalFile
        } finally {
            cancelHandle.dispose()
            if (activeDownloadCall === call) {
                activeDownloadCall = null
            }
            if (!completedCleanly && partFile.exists()) {
                runCatching { partFile.delete() }
            }
        }
    }

    fun installDownloadedApk(
        context: Context,
        info: ReleaseUpdateInfo,
        apkFile: File
    ): InstallLaunchResult {
        val archiveError = if (!apkFile.exists()) "다운로드된 설치 파일을 찾을 수 없습니다." else verifyApkArchive(apkFile)
        if (archiveError != null) {
            pendingAutoInstallAfterPermission = false
            runCatching { apkFile.delete() }
            _uiState.value = UpdateUiState.Error(
                message = archiveError,
                fallbackInfo = info
            )
            return InstallLaunchResult.FAILED
        }
        val pm = appContext.packageManager
        if (!pm.canRequestPackageInstalls()) {
            pendingAutoInstallAfterPermission = true
            _uiState.value = UpdateUiState.ReadyToInstall(
                info = info,
                apkFile = apkFile,
                needsInstallPermission = true
            )
            openUnknownSourcesSettings(context)
            return InstallLaunchResult.OPENED_PERMISSION_SETTINGS
        }

        pendingAutoInstallAfterPermission = false
        return runCatching {
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            _uiState.value = UpdateUiState.ReadyToInstall(
                info = info,
                apkFile = apkFile,
                needsInstallPermission = false
            )
            InstallLaunchResult.LAUNCHED_INSTALLER
        }.getOrElse { e ->
            pendingAutoInstallAfterPermission = false
            _uiState.value = UpdateUiState.Error(
                message = "설치 화면을 열지 못했습니다: ${e.message}",
                fallbackInfo = info
            )
            InstallLaunchResult.FAILED
        }
    }

    /**
     * Called from MainActivity.onResume so returning from 'Install unknown apps' settings
     * immediately refreshes permission state and launches the waiting APK installer.
     */
    fun onHostResumed(activityContext: Context) {
        val current = _uiState.value
        if (current is UpdateUiState.ReadyToInstall) {
            val canInstall = appContext.packageManager.canRequestPackageInstalls()
            if (canInstall != !current.needsInstallPermission) {
                _uiState.value = current.copy(needsInstallPermission = !canInstall)
            }
            if (canInstall && pendingAutoInstallAfterPermission) {
                pendingAutoInstallAfterPermission = false
                installDownloadedApk(activityContext, current.info, current.apkFile)
            }
        }
    }

    fun openReleasePageInBrowser(context: Context, url: String = RELEASES_WEB_FALLBACK_URL) {
        val safeUrl = url.takeIf { isTrustedGithubWebUrl(it) } ?: RELEASES_WEB_FALLBACK_URL
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private fun openUnknownSourcesSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun getExistingValidApkFile(info: ReleaseUpdateInfo): File? {
        val file = File(File(appContext.cacheDir, UPDATES_DIR_NAME), targetApkFileName(info))
        if (!file.exists()) return null
        if (info.apkSizeBytes > 0L && file.length() != info.apkSizeBytes) return null
        if (verifyApkArchive(file) != null) return null
        return file
    }

    /**
     * Validates ZIP header, Android APK archive packageName, non-downgrade versionCode,
     * and (in Release builds) matching signing certificate SHA-256 against the installed app.
     * Returns null if valid, or a user-facing Korean error message on failure.
     */
    private fun verifyApkArchive(file: File): String? {
        if (!hasValidZipHeader(file)) {
            return "유효한 APK 파일이 아닙니다."
        }
        val pm = appContext.packageManager
        val archiveInfo = readArchivePackageInfo(pm, file.absolutePath)
            ?: return "손상되었거나 호환되지 않는 APK 파일입니다."

        if (archiveInfo.packageName != appContext.packageName) {
            return "다운로드된 APK 패키지명(${archiveInfo.packageName})이 앱과 일치하지 않습니다."
        }

        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }
        if (archiveVersionCode < currentVersionCode.toLong()) {
            return "다운로드된 APK 빌드 번호($archiveVersionCode)가 현재 버전($currentVersionCode)보다 낮습니다."
        }

        if (!BuildConfig.DEBUG) {
            val archiveDigests = extractSignatureSha256Set(archiveInfo)
            val installedInfo = runCatching { readInstalledPackageInfo(pm, appContext.packageName) }.getOrNull()
            val installedDigests = installedInfo?.let { extractSignatureSha256Set(it) }.orEmpty()
            if (archiveDigests.isEmpty() || (installedDigests.isNotEmpty() && archiveDigests.intersect(installedDigests).isEmpty())) {
                return "업데이트 APK의 서명이 현재 설치된 앱과 일치하지 않습니다."
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun readArchivePackageInfo(pm: PackageManager, archivePath: String): PackageInfo? {
        val primaryFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(primaryFlags.toLong()))
        } else {
            pm.getPackageArchiveInfo(archivePath, primaryFlags)
        }
        if (info != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.signingInfo == null) {
            // Some OEM PackageManagers require GET_SIGNATURES fallback for archive files on API 28-32
            return pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNATURES) ?: info
        }
        return info
    }

    @Suppress("DEPRECATION")
    private fun readInstalledPackageInfo(pm: PackageManager, packageName: String): PackageInfo {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSignatureSha256Set(info: PackageInfo): Set<String> {
        val rawSignatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo
            when {
                signing == null -> info.signatures ?: emptyArray()
                signing.hasMultipleSigners() -> signing.apkContentsSigners ?: emptyArray()
                else -> signing.signingCertificateHistory ?: emptyArray()
            }
        } else {
            info.signatures ?: emptyArray()
        }
        if (rawSignatures.isEmpty()) return emptySet()
        return rawSignatures.mapTo(HashSet()) { sig ->
            val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
            digest.joinToString("") { "%02x".format(it) }
        }
    }

    private fun targetApkFileName(info: ReleaseUpdateInfo): String {
        val safeVer = info.latestVersion.replace(Regex("[^0-9A-Za-z._-]"), "_")
        return "LvUpMe-v$safeVer-update.apk"
    }

    companion object {
        private const val UPDATES_DIR_NAME = "updates"
        private const val MAX_APK_BYTES = 150L * 1024L * 1024L
        const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/ggumtakg/lvup-me/releases/latest"
        const val RELEASES_WEB_FALLBACK_URL = "https://github.com/ggumtakg/lvup-me/releases/latest"

        fun normalizeVersion(raw: String): String {
            val trimmed = raw.trim().removePrefix("v").removePrefix("V")
            val core = trimmed.substringBefore('-').substringBefore('+').trim()
            return if (core.matches(Regex("\\d+(\\.\\d+)*"))) core else ""
        }

        /**
         * Compares two semantic version strings (e.g. "1.6.0" vs "1.5.1").
         * Returns > 0 if [a] is newer than [b], 0 if equal, < 0 if older.
         */
        fun compareSemanticVersions(a: String, b: String): Int {
            val na = normalizeVersion(a)
            val nb = normalizeVersion(b)
            if (na.isEmpty() && nb.isEmpty()) return 0
            if (na.isEmpty()) return -1
            if (nb.isEmpty()) return 1

            val partsA = na.split('.').map { it.toIntOrNull() ?: 0 }
            val partsB = nb.split('.').map { it.toIntOrNull() ?: 0 }
            val maxLen = maxOf(partsA.size, partsB.size)
            for (i in 0 until maxLen) {
                val va = partsA.getOrElse(i) { 0 }
                val vb = partsB.getOrElse(i) { 0 }
                if (va != vb) return va.compareTo(vb)
            }
            return 0
        }

        fun isTrustedHost(host: String): Boolean {
            val h = host.lowercase(Locale.US)
            return h == "github.com" ||
                h.endsWith(".github.com") ||
                h == "githubusercontent.com" ||
                h.endsWith(".githubusercontent.com")
        }

        fun isTrustedGithubDownloadUrl(url: String): Boolean {
            val httpUrl = url.trim().toHttpUrlOrNull() ?: return false
            if (!httpUrl.isHttps) return false
            return isTrustedHost(httpUrl.host)
        }

        fun isTrustedGithubWebUrl(url: String): Boolean {
            val httpUrl = url.trim().toHttpUrlOrNull() ?: return false
            if (!httpUrl.isHttps) return false
            val host = httpUrl.host.lowercase(Locale.US)
            return host == "github.com" || host.endsWith(".github.com")
        }

        private fun hasValidZipHeader(file: File): Boolean {
            if (!file.isFile || file.length() < 4L) return false
            return runCatching {
                val header = ByteArray(4)
                FileInputStream(file).use { fis ->
                    if (fis.read(header) != 4) return false
                }
                header[0] == 0x50.toByte() &&
                    header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() &&
                    header[3] == 0x04.toByte()
            }.getOrDefault(false)
        }

        fun formatMegabytes(bytes: Long): String {
            if (bytes <= 0L) return "0.0 MB"
            return String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
        }
    }
}
