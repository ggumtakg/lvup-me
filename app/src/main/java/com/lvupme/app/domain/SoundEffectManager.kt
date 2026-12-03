package com.lvupme.app.domain

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.lvupme.app.R
import com.lvupme.app.data.local.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

enum class SoundCue {
    CORRECT,
    WRONG,
    COMBO,
    UNIT_COMPLETE,
    EXAM_PASS,
    EXAM_FAIL
}

private data class PendingCuePlay(
    val cue: SoundCue,
    val sampleId: Int,
    val requestedAtMillis: Long,
    val forcePreview: Boolean
)

/**
 * Low-latency gamified sound effect player backed by Android SoundPool.
 * Observes SettingsRepository.soundEffectsEnabled reactively so playback never blocks the Main thread.
 * Tracks SoundPool async load readiness and replays a cold-start queued cue once decoded.
 */
class SoundEffectManager(
    context: Context,
    settingsRepository: SettingsRepository,
    appScope: CoroutineScope
) {
    private val appContext = context.applicationContext
    @Volatile
    private var enabled: Boolean = false

    private val loadedSampleIds = ConcurrentHashMap.newKeySet<Int>()
    @Volatile
    private var pendingPlay: PendingCuePlay? = null

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val soundIds: Map<SoundCue, Int>

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status != 0) return@setOnLoadCompleteListener
            loadedSampleIds.add(sampleId)
            val pending = pendingPlay
            if (pending != null && pending.sampleId == sampleId) {
                pendingPlay = null
                val ageMs = System.currentTimeMillis() - pending.requestedAtMillis
                if (ageMs in 0L..1_500L && (pending.forcePreview || enabled)) {
                    playLoadedSample(pending.cue, sampleId)
                }
            }
        }

        soundIds = mapOf(
            SoundCue.CORRECT to soundPool.load(appContext, R.raw.sfx_correct, 1),
            SoundCue.WRONG to soundPool.load(appContext, R.raw.sfx_wrong, 1),
            SoundCue.COMBO to soundPool.load(appContext, R.raw.sfx_combo, 1),
            SoundCue.UNIT_COMPLETE to soundPool.load(appContext, R.raw.sfx_unit_complete, 1),
            SoundCue.EXAM_PASS to soundPool.load(appContext, R.raw.sfx_exam_pass, 1),
            SoundCue.EXAM_FAIL to soundPool.load(appContext, R.raw.sfx_exam_fail, 1)
        )

        appScope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                enabled = settings.soundEffectsEnabled
            }
        }
    }

    private fun playLoadedSample(cue: SoundCue, sampleId: Int) {
        val volume = when (cue) {
            SoundCue.WRONG -> 0.55f
            SoundCue.EXAM_FAIL -> 0.65f
            else -> 0.80f
        }
        runCatching {
            soundPool.play(sampleId, volume, volume, 1, 0, 1.0f)
        }
    }

    fun play(cue: SoundCue, forcePreview: Boolean = false) {
        if (!forcePreview && !enabled) return
        val id = soundIds[cue] ?: return
        if (id !in loadedSampleIds) {
            pendingPlay = PendingCuePlay(
                cue = cue,
                sampleId = id,
                requestedAtMillis = System.currentTimeMillis(),
                forcePreview = forcePreview
            )
            return
        }
        playLoadedSample(cue, id)
    }

    fun playCorrect(comboStreak: Int = 1) {
        play(if (comboStreak >= 3) SoundCue.COMBO else SoundCue.CORRECT)
    }

    fun playWrong() = play(SoundCue.WRONG)

    fun playUnitComplete() = play(SoundCue.UNIT_COMPLETE)

    fun playExamResult(passed: Boolean) {
        play(if (passed) SoundCue.EXAM_PASS else SoundCue.EXAM_FAIL)
    }
}
