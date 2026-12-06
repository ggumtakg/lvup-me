package com.lvupme.app.data.remote

import com.lvupme.app.data.local.AppSettings
import com.lvupme.app.data.local.ExamSessionEntity
import com.lvupme.app.data.local.ExamType
import com.lvupme.app.data.local.ExamWrongItemDto
import com.lvupme.app.worker.LockScreenCardWorker
import com.lvupme.app.worker.WorkScheduler
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class CoreUtilsTest {

    @Test
    fun sanitizesModelNameAndThemeModeSafely() {
        assertEquals("gemini-2.5-flash", AppSettings.sanitizeModel("gemini-2.5-flash"))
        assertEquals("gemini-3.5-flash", AppSettings.sanitizeModel("  gemini-3.5-flash "))
        assertEquals(AppSettings.DEFAULT_GEMINI_MODEL, AppSettings.sanitizeModel("../evil?key=abc"))
        assertEquals(AppSettings.DEFAULT_GEMINI_MODEL, AppSettings.sanitizeModel("   "))

        assertEquals("DARK", AppSettings.sanitizeThemeMode("DARK"))
        assertEquals("LIGHT", AppSettings.sanitizeThemeMode("LIGHT"))
        assertEquals("SYSTEM", AppSettings.sanitizeThemeMode("INVALID_THEME"))
    }

    @Test
    fun dndHoursHandleMidnightWrapAndSameHour() {
        assertTrue(LockScreenCardWorker.isWithinDnd(23, 23, 7))
        assertTrue(LockScreenCardWorker.isWithinDnd(3, 23, 7))
        assertFalse(LockScreenCardWorker.isWithinDnd(7, 23, 7))
        assertFalse(LockScreenCardWorker.isWithinDnd(14, 23, 7))
        assertFalse(LockScreenCardWorker.isWithinDnd(12, 0, 0))
        assertTrue(LockScreenCardWorker.isWithinDnd(10, 9, 12))
    }

    @Test
    fun reminderDelaySchedulesSameDayOrNextDayAccurately() {
        val morning = LocalDateTime.of(2026, 11, 23, 8, 0)
        assertEquals(12 * 60L, WorkScheduler.computeDelayMinutesUntil(20, 0, morning))

        val night = LocalDateTime.of(2026, 11, 23, 21, 0)
        assertEquals(23 * 60L, WorkScheduler.computeDelayMinutesUntil(20, 0, night))
    }

    @Test
    fun examWrongItemsSerializeAndLegacyExamBackupDeserializesCleanly() {
        val json = Json { ignoreUnknownKeys = true }
        val wrongs = listOf(
            ExamWrongItemDto(
                questionNumber = 2,
                prompt = "LEFT JOIN 결과에서 오른쪽 매칭이 없을 때 값은?",
                userAnswer = "0",
                correctAnswer = "NULL",
                explanation = "매칭되지 않는 오른쪽 컬럼은 NULL로 채워집니다."
            )
        )
        val encoded = json.encodeToString(wrongs)
        val decoded = json.decodeFromString<List<ExamWrongItemDto>>(encoded)
        assertEquals(wrongs, decoded)

        // Legacy v1.0/v1.1 ExamSessionEntity JSON without wrongItemsJson must deserialize with default "[]"
        val legacyJson = """
            {"id":1,"subjectId":1,"unitId":2,"examType":"UNIT_CHECKPOINT","totalQuestions":10,"correctCount":9,"scorePercent":90,"passed":true,"aiFeedback":"좋아요","takenAt":1700000000000}
        """.trimIndent()
        val parsed = json.decodeFromString<ExamSessionEntity>(legacyJson)
        assertEquals("[]", parsed.wrongItemsJson)
        assertEquals("ADVANCED_CHALLENGE", ExamType.ADVANCED_CHALLENGE)
    }

    @Test
    fun curriculumExpansionDtoDeserializesCleanly() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
        val payload = """
            {
              "nextLevel": "중급",
              "summaryMessage": "초중급을 모두 마쳤습니다! 이제 실전 협상과 발표 표현으로 넘어가요.",
              "units": [
                { "orderIndex": 7, "title": "실전 비즈니스 협상 표현", "description": "조건 제시와 양보 표현" },
                { "orderIndex": 8, "title": "데이터 기반 프레젠테이션", "description": "지표 요약과 추이 설명" }
              ]
            }
        """.trimIndent()
        val dto = json.decodeFromString<CurriculumExpansionDto>(payload)
        assertEquals("중급", dto.nextLevel)
        assertEquals(2, dto.units.size)
        assertEquals(7, dto.units.first().orderIndex)
        assertEquals("실전 비즈니스 협상 표현", dto.units.first().title)
    }

    @Test
    fun appSettingsSoundEffectsDefaultTrueAndLegacyJsonCompatible() {
        val json = Json { ignoreUnknownKeys = true }
        assertTrue(AppSettings().soundEffectsEnabled)

        val legacySettingsJson = """{"geminiModel":"gemini-2.5-flash","dailyGoalQuestions":20}"""
        val parsed = json.decodeFromString<AppSettings>(legacySettingsJson)
        assertTrue("Legacy backup without soundEffectsEnabled should default to true", parsed.soundEffectsEnabled)
        assertEquals(20, parsed.dailyGoalQuestions)
    }

    @Test
    fun allTenSoundCuesAndStudyAnswerOutcomeDefaultsExist() {
        assertEquals(10, com.lvupme.app.domain.SoundCue.entries.size)
        val defaultOutcome = com.lvupme.app.data.repository.StudyAnswerOutcome()
        assertFalse(defaultOutcome.weakCleared)
        assertFalse(defaultOutcome.dailyGoalAchieved)
        assertFalse(defaultOutcome.reinforcementCreated)
    }
}
