package com.lvupme.app.domain

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class TtsHelper(context: Context) {
    private val appContext = context.applicationContext
    private val helperScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tts: TextToSpeech? = null

    @Volatile
    private var isReady = false

    @Volatile
    private var isInitializing = false

    private var shutdownRequested = false

    private data class PendingSpeech(
        val text: String,
        val localeTag: String,
        val speechRate: Float,
        val speakKey: String?,
        val utteranceId: String
    )

    @Volatile
    private var pendingSpeech: PendingSpeech? = null

    private val utteranceSeq = AtomicLong(0L)

    @Volatile
    private var currentUtteranceId: String? = null

    @Volatile
    private var currentSpeakKey: String? = null

    private var watchdogJob: Job? = null
    private var initWatchdogJob: Job? = null

    private val _activeSpeakKey = MutableStateFlow<String?>(null)
    val activeSpeakKeyFlow: StateFlow<String?> = _activeSpeakKey.asStateFlow()

    @Synchronized
    private fun ensureInitializedLocked() {
        if (tts != null || isInitializing) return
        shutdownRequested = false
        isInitializing = true
        var initFailedSynchronously = false
        var initSucceededSynchronously = false
        var syncPendingToPlay: PendingSpeech? = null
        var createdEngine: TextToSpeech? = null

        scheduleInitWatchdogLocked()

        createdEngine = try {
            TextToSpeech(appContext) { status ->
                var asyncPendingToPlay: PendingSpeech? = null
                synchronized(this@TtsHelper) {
                    initWatchdogJob?.cancel()
                    initWatchdogJob = null
                    isInitializing = false
                    val ok = (status == TextToSpeech.SUCCESS) && !shutdownRequested
                    isReady = ok
                    val pending = if (ok) pendingSpeech else null
                    pendingSpeech = null
                    if (ok) {
                        val engineRef = createdEngine
                        if (engineRef != null) {
                            attachProgressListener(engineRef)
                            asyncPendingToPlay = pending
                        } else {
                            // OnInitListener fired synchronously inside TextToSpeech constructor
                            initSucceededSynchronously = true
                            syncPendingToPlay = pending
                        }
                    } else {
                        initFailedSynchronously = true
                        clearActiveHighlightLocked()
                        runCatching { createdEngine?.shutdown() }
                        if (tts === createdEngine) {
                            tts = null
                        }
                    }
                }
                if (asyncPendingToPlay != null) {
                    speakInternal(asyncPendingToPlay!!)
                }
            }
        } catch (_: Exception) {
            initFailedSynchronously = true
            pendingSpeech = null
            clearActiveHighlightLocked()
            null
        }

        if (createdEngine == null || initFailedSynchronously || shutdownRequested) {
            initWatchdogJob?.cancel()
            initWatchdogJob = null
            isInitializing = false
            isReady = false
            runCatching { createdEngine?.shutdown() }
            tts = null
        } else {
            tts = createdEngine
            if (initSucceededSynchronously) {
                attachProgressListener(createdEngine)
                syncPendingToPlay?.let { speakInternal(it) }
            }
        }
    }

    private fun scheduleInitWatchdogLocked() {
        initWatchdogJob?.cancel()
        initWatchdogJob = helperScope.launch {
            delay(15_000L)
            synchronized(this@TtsHelper) {
                if (isInitializing && !isReady) {
                    isInitializing = false
                    pendingSpeech = null
                    clearActiveHighlightLocked()
                    runCatching { tts?.shutdown() }
                    tts = null
                }
            }
        }
    }

    private fun attachProgressListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                synchronized(this@TtsHelper) {
                    if (utteranceId != null && utteranceId == currentUtteranceId) {
                        _activeSpeakKey.value = currentSpeakKey
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                clearIfCurrent(utteranceId)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                clearIfCurrent(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                clearIfCurrent(utteranceId)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                clearIfCurrent(utteranceId)
            }
        })
    }

    private fun clearIfCurrent(utteranceId: String?) {
        if (utteranceId == null) return
        synchronized(this) {
            if (utteranceId == currentUtteranceId) {
                clearActiveHighlightLocked()
            }
        }
    }

    private fun clearActiveHighlightLocked() {
        watchdogJob?.cancel()
        watchdogJob = null
        currentUtteranceId = null
        currentSpeakKey = null
        _activeSpeakKey.value = null
    }

    private fun scheduleWatchdogLocked(utteranceId: String, textLength: Int) {
        watchdogJob?.cancel()
        val timeoutMs = (6_000L + textLength.coerceAtLeast(1) * 140L).coerceAtMost(35_000L)
        watchdogJob = helperScope.launch {
            delay(timeoutMs)
            clearIfCurrent(utteranceId)
        }
    }

    fun speak(
        text: String,
        localeTag: String = "en-US",
        speechRate: Float = 1.0f,
        speakKey: String? = null
    ) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val uId = "lvup_tts_${utteranceSeq.incrementAndGet()}"
        val req = PendingSpeech(
            text = cleaned,
            localeTag = localeTag,
            speechRate = speechRate,
            speakKey = speakKey,
            utteranceId = uId
        )
        synchronized(this) {
            watchdogJob?.cancel()
            watchdogJob = null
            currentUtteranceId = uId
            currentSpeakKey = speakKey
            _activeSpeakKey.value = speakKey
            if (!isReady) {
                pendingSpeech = req
                ensureInitializedLocked()
                return
            }
        }
        speakInternal(req)
    }

    /**
     * Executes language configuration and QUEUE_FLUSH speech atomically under lock so
     * concurrent stop()/speak() calls never interleave or leave stale highlights stuck.
     */
    @Synchronized
    private fun speakInternal(req: PendingSpeech) {
        if (currentUtteranceId != req.utteranceId) return
        val engine = tts ?: run {
            clearActiveHighlightLocked()
            return
        }

        val effectiveTag = resolveEffectiveLocaleTag(req.text, req.localeTag)
        val requestedLocale = Locale.forLanguageTag(effectiveTag)
        val langResult = engine.setLanguage(requestedLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            val fallback = engine.setLanguage(Locale.US)
            if (fallback == TextToSpeech.LANG_MISSING_DATA || fallback == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            }
        }
        engine.setSpeechRate(req.speechRate.coerceIn(0.5f, 2.0f))
        scheduleWatchdogLocked(req.utteranceId, req.text.length)
        val result = engine.speak(req.text, TextToSpeech.QUEUE_FLUSH, null, req.utteranceId)
        if (result == TextToSpeech.ERROR) {
            clearActiveHighlightLocked()
        }
    }

    @Synchronized
    fun stop() {
        pendingSpeech = null
        clearActiveHighlightLocked()
        runCatching { tts?.stop() }
    }

    @Synchronized
    fun shutdown() {
        shutdownRequested = true
        initWatchdogJob?.cancel()
        initWatchdogJob = null
        pendingSpeech = null
        clearActiveHighlightLocked()
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        isReady = false
        isInitializing = false
    }

    companion object {
        private val HANGUL_REGEX = Regex("[\\uAC00-\\uD7A3\\u3131-\\u318E]")
        private val CJK_KANA_KANJI_REGEX = Regex("[\\u3040-\\u30FF\\u4E00-\\u9FFF]")

        /**
         * Selects Korean TTS when Hangul is present (Korean TTS reads both Hangul and embedded English fluently),
         * while preserving CJK target voices (ja-JP / zh-CN) when Kana/Kanji outweighs short Korean glosses
         * (e.g. "食べる (먹다)" stays ja-JP, whereas "다음 중 '交渉'의 뜻으로 알맞은 것은?" uses ko-KR).
         */
        fun resolveEffectiveLocaleTag(text: String, preferredLocaleTag: String): String {
            val base = preferredLocaleTag.trim().ifBlank { "en-US" }
            val hangulCount = HANGUL_REGEX.findAll(text).count()
            if (hangulCount == 0) return base
            val cjkCount = CJK_KANA_KANJI_REGEX.findAll(text).count()
            if (cjkCount > 0 && hangulCount < cjkCount * 2 && !base.startsWith("ko", ignoreCase = true)) {
                return base
            }
            return "ko-KR"
        }
    }
}
