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
import java.util.concurrent.atomic.AtomicReference

enum class SoundCue {
    CORRECT,
    WRONG,
    COMBO,
    UNIT_COMPLETE,
    EXAM_PASS,
    EXAM_FAIL,
    DAILY_GOAL,
    WEAK_CLEARED,
    EXAM_PERFECT,
    EXAM_TAP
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
    private var enabled: Boolean = true

    private val loadedSampleIds = ConcurrentHashMap.newKeySet<Int>()
    private val pendingPlay = AtomicReference<PendingCuePlay?>(null)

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
            val pending = pendingPlay.get()
            if (pending != null && pending.sampleId == sampleId && pendingPlay.compareAndSet(pending, null)) {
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
            SoundCue.EXAM_FAIL to soundPool.load(appContext, R.raw.sfx_exam_fail, 1),
            SoundCue.DAILY_GOAL to soundPool.load(appContext, R.raw.sfx_daily_goal, 1),
            SoundCue.WEAK_CLEARED to soundPool.load(appContext, R.raw.sfx_weak_cleared, 1),
            SoundCue.EXAM_PERFECT to soundPool.load(appContext, R.raw.sfx_exam_perfect, 1),
            SoundCue.EXAM_TAP to soundPool.load(appContext, R.raw.sfx_exam_tap, 1)
        )

        appScope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                enabled = settings.soundEffectsEnabled
            }
        }
    }

    private fun playLoadedSample(cue: SoundCue, sampleId: Int) {
        val volume = when (cue) {
            SoundCue.EXAM_TAP -> 0.42f
            SoundCue.WRONG -> 0.55f
            SoundCue.EXAM_FAIL -> 0.65f
            SoundCue.EXAM_PERFECT -> 0.85f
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
            pendingPlay.set(
                PendingCuePlay(
                    cue = cue,
                    sampleId = id,
                    requestedAtMillis = System.currentTimeMillis(),
                    forcePreview = forcePreview
                )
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

    fun playDailyGoal() = play(SoundCue.DAILY_GOAL)

    fun playWeakCleared() = play(SoundCue.WEAK_CLEARED)

    fun playExamPerfect() = play(SoundCue.EXAM_PERFECT)

    fun playExamTap() = play(SoundCue.EXAM_TAP)

    fun playExamResult(passed: Boolean, scorePercent: Int = 0) {
        when {
            passed && scorePercent >= 100 -> play(SoundCue.EXAM_PERFECT)
            passed -> play(SoundCue.EXAM_PASS)
            else -> play(SoundCue.EXAM_FAIL)
        }
    }
}
