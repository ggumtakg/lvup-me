package com.lvupme.app.data.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lvupme.app.BuildConfig
import com.lvupme.app.data.local.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
    data class Error(
        val message: String,
        val fallbackInfo: ReleaseUpdateInfo? = null
    ) : UpdateUiState
}

/**
 * Checks GitHub Releases API over HTTPS for newer official versions and delegates
 * APK downloading/installation cleanly to the user's trusted system browser.
 */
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
     * Enforces HTTPS and trusted GitHub hosts on every network hop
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

    private val checkMutex = Mutex()
    private val checkStateLock = Any()
    private var checkInFlight = false
    private var checkPromotedToManual = false

    private val startupChecked = AtomicBoolean(false)

    private val _uiState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private val _showStartupDialog = MutableStateFlow(false)
    val showStartupDialog: StateFlow<Boolean> = _showStartupDialog.asStateFlow()

    @Volatile
    private var dismissedTagThisSession: String? = null

    val currentVersionName: String
        get() = BuildConfig.VERSION_NAME

    val currentVersionCode: Int
        get() = BuildConfig.VERSION_CODE

    fun checkForUpdatesOnStartupIfEnabled() {
        if (!startupChecked.compareAndSet(false, true)) return
        appScope.launch {
            cleanupLegacyCacheDir()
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
            checkForUpdatesInternal(initialSilent = true)
        }
    }

    fun checkForUpdatesManual() {
        val shouldLaunch = synchronized(checkStateLock) {
            if (checkInFlight) {
                // Coalesce onto the already-running startup check instead of firing a 2nd GitHub API call
                checkPromotedToManual = true
                _uiState.value = UpdateUiState.Checking
                false
            } else {
                checkInFlight = true
                checkPromotedToManual = false
                _uiState.value = UpdateUiState.Checking
                true
            }
        }
        if (!shouldLaunch) return

        appScope.launch {
            checkForUpdatesInternal(initialSilent = false)
        }
    }

    fun dismissStartupDialog() {
        val currentInfo = when (val s = _uiState.value) {
            is UpdateUiState.Available -> s.info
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
        if (s is UpdateUiState.Available || (s is UpdateUiState.Error && s.fallbackInfo != null)) {
            _showStartupDialog.value = true
        }
    }

    /**
     * Opens the official GitHub Release asset URL in the user's system browser so Android's
     * trusted browser DownloadManager handles the download and user-initiated installation.
     */
    fun openApkDownloadInBrowser(context: Context, info: ReleaseUpdateInfo): Boolean {
        val targetUrl = resolveSafeBrowserDownloadUrl(info)
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            if (_uiState.value is UpdateUiState.Error) {
                _uiState.value = UpdateUiState.Available(info)
            }
            true
        }.getOrElse {
            _uiState.value = UpdateUiState.Error(
                message = "브라우저를 열 수 없습니다. 기본 브라우저 앱을 확인해 주세요.",
                fallbackInfo = info
            )
            false
        }
    }

    fun openReleasePageInBrowser(context: Context, url: String = RELEASES_WEB_FALLBACK_URL): Boolean {
        val safeUrl = url.trim().takeIf { isTrustedGithubWebUrl(it) } ?: RELEASES_WEB_FALLBACK_URL
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private suspend fun cleanupLegacyCacheDir() = withContext(Dispatchers.IO) {
        runCatching {
            val legacyDir = File(appContext.cacheDir, LEGACY_UPDATES_DIR_NAME)
            if (legacyDir.exists()) {
                legacyDir.deleteRecursively()
            }
        }
    }

    private suspend fun checkForUpdatesInternal(initialSilent: Boolean) = checkMutex.withLock {
        var committed = false
        try {
            val result = withContext(Dispatchers.IO) {
                runCatching { fetchLatestRelease() }
            }

            synchronized(checkStateLock) {
                val silent = initialSilent && !checkPromotedToManual
                checkInFlight = false
                checkPromotedToManual = false
                committed = true

                result.onSuccess { release ->
                    val latestVer = normalizeVersion(release.tagName)
                    val currentVer = normalizeVersion(currentVersionName)
                    if (latestVer.isBlank() || release.draft || release.prerelease ||
                        compareSemanticVersions(latestVer, currentVer) <= 0
                    ) {
                        _uiState.value = UpdateUiState.UpToDate(currentVersionName)
                        return@onSuccess
                    }

                    val apkAsset = release.assets.firstOrNull { asset ->
                        asset.name.endsWith(".apk", ignoreCase = true) && isTrustedGithubDownloadUrl(asset.browserDownloadUrl)
                    }
                    val safeHtmlUrl = release.htmlUrl.takeIf { isTrustedGithubWebUrl(it) } ?: RELEASES_WEB_FALLBACK_URL
                    if (apkAsset == null) {
                        if (!silent) {
                            _uiState.value = UpdateUiState.Error(
                                "새 버전(${release.tagName.trim()})이 확인되었지만 다운로드 파일을 아직 찾지 못했습니다. GitHub 릴리즈 페이지를 확인해 주세요."
                            )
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

                    _uiState.value = UpdateUiState.Available(info)
                    if (!silent || dismissedTagThisSession != info.tagName) {
                        _showStartupDialog.value = true
                    }
                }.onFailure { e ->
                    if (!silent) {
                        _uiState.value = UpdateUiState.Error(
                            e.message ?: "최신 버전 확인에 실패했습니다. 네트워크 연결을 확인해 주세요."
                        )
                    }
                }
            }
        } finally {
            if (!committed) {
                synchronized(checkStateLock) {
                    checkInFlight = false
                    checkPromotedToManual = false
                    if (_uiState.value is UpdateUiState.Checking) {
                        _uiState.value = UpdateUiState.Idle
                    }
                }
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

    companion object {
        private const val LEGACY_UPDATES_DIR_NAME = "updates"
        const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/ggumtakg/lvup-me/releases/latest"
        const val RELEASES_WEB_FALLBACK_URL = "https://github.com/ggumtakg/lvup-me/releases/latest"

        fun normalizeVersion(raw: String): String {
            val trimmed = raw.trim().removePrefix("v").removePrefix("V")
            val core = trimmed.substringBefore('-').substringBefore('+').trim()
            return if (core.matches(Regex("\\d+(\\.\\d+)*"))) core else ""
        }

        /**
         * Compares two semantic version strings (e.g. "1.7.1" vs "1.7.0").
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

        fun resolveSafeBrowserDownloadUrl(info: ReleaseUpdateInfo): String {
            return info.apkDownloadUrl.trim().takeIf { isTrustedGithubDownloadUrl(it) }
                ?: info.htmlUrl.trim().takeIf { isTrustedGithubWebUrl(it) }
                ?: RELEASES_WEB_FALLBACK_URL
        }

        fun formatMegabytes(bytes: Long): String {
            if (bytes <= 0L) return "0.0 MB"
            return String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
        }
    }
}
