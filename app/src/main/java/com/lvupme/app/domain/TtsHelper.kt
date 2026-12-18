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

    private val _activeSpeakKey = MutableStateFlow<String?>(null)
    val activeSpeakKeyFlow: StateFlow<String?> = _activeSpeakKey.asStateFlow()

    @Synchronized
    private fun ensureInitialized() {
        if (tts != null || isInitializing) return
        shutdownRequested = false
        isInitializing = true
        var initFailedSynchronously = false
        var createdEngine: TextToSpeech? = null
        createdEngine = TextToSpeech(appContext) { status ->
            val ok: Boolean
            val pending: PendingSpeech?
            synchronized(this@TtsHelper) {
                isInitializing = false
                ok = (status == TextToSpeech.SUCCESS) && !shutdownRequested
                isReady = ok
                pending = if (ok) pendingSpeech else null
                pendingSpeech = null
                if (ok) {
                    createdEngine?.let { attachProgressListener(it) }
                } else {
                    initFailedSynchronously = true
                    clearActiveHighlightLocked()
                    runCatching { createdEngine?.shutdown() }
                    if (tts === createdEngine) {
                        tts = null
                    }
                }
            }
            if (ok && pending != null) {
                speakInternal(pending)
            }
        }
        if (initFailedSynchronously || shutdownRequested) {
            runCatching { createdEngine.shutdown() }
            tts = null
        } else {
            tts = createdEngine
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
            currentUtteranceId = uId
            currentSpeakKey = speakKey
            _activeSpeakKey.value = speakKey
            scheduleWatchdogLocked(uId, cleaned.length)
            if (!isReady) {
                pendingSpeech = req
                ensureInitialized()
                return
            }
        }
        speakInternal(req)
    }

    private fun speakInternal(req: PendingSpeech) {
        val engine = synchronized(this) {
            if (currentUtteranceId != req.utteranceId) return
            tts
        } ?: run {
            clearIfCurrent(req.utteranceId)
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
        val result = engine.speak(req.text, TextToSpeech.QUEUE_FLUSH, null, req.utteranceId)
        if (result == TextToSpeech.ERROR) {
            clearIfCurrent(req.utteranceId)
        }
    }

    fun stop() {
        synchronized(this) {
            pendingSpeech = null
            clearActiveHighlightLocked()
            runCatching { tts?.stop() }
        }
    }

    @Synchronized
    fun shutdown() {
        shutdownRequested = true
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
        private val NON_HANGUL_LETTER_REGEX = Regex("[A-Za-z\\u3040-\\u30FF\\u4E00-\\u9FFF\\u00C0-\\u024F]")

        /**
         * Uses Korean locale automatically when a tapped word consists strictly of Hangul
         * (e.g. Korean instructions inside an English quiz prompt), while preserving the
         * subject's configured foreign locale (en-US, ja-JP, zh-CN, etc.) for target words/sentences.
         */
        fun resolveEffectiveLocaleTag(text: String, preferredLocaleTag: String): String {
            val base = preferredLocaleTag.trim().ifBlank { "en-US" }
            if (HANGUL_REGEX.containsMatchIn(text) && !NON_HANGUL_LETTER_REGEX.containsMatchIn(text)) {
                return "ko-KR"
            }
            return base
        }
    }
}
