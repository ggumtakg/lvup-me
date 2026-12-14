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
        assertTrue("Legacy backup without autoCheckUpdatesOnLaunch should default to true", parsed.autoCheckUpdatesOnLaunch)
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

    @Test
    fun reminderTriggeredSlightlyEarlySchedulesNextDayInsteadOfDoubleFiring() {
        // Triggered 15 seconds before 20:00 by WorkManager flex/batching
        val slightlyEarly = LocalDateTime.of(2026, 11, 23, 19, 59, 45)
        val delayFromWorkerMs = WorkScheduler.computeDelayMillisUntil(
            hour = 20,
            minute = 0,
            now = slightlyEarly,
            fromTriggeredWorker = true
        )
        // Must schedule ~24h + 15s later (>= 23h), never 60_000ms (1 min)
        assertTrue("Expected ~24h delay, got $delayFromWorkerMs", delayFromWorkerMs > 23L * 3_600_000L)

        // Manual reschedule by user at 19:50 should still schedule today (10 minutes)
        val tenMinBefore = LocalDateTime.of(2026, 11, 23, 19, 50, 0)
        val manualDelayMs = WorkScheduler.computeDelayMillisUntil(
            hour = 20,
            minute = 0,
            now = tenMinBefore,
            fromTriggeredWorker = false
        )
        assertEquals(10L * 60_000L, manualDelayMs)
    }

    @Test
    fun appUpdateSemanticVersionAndTrustedGithubUrlValidation() {
        assertEquals("1.6.0", AppUpdateManager.normalizeVersion("v1.6.0"))
        assertEquals("1.6.0", AppUpdateManager.normalizeVersion(" V1.6.0-beta1 "))
        assertEquals("", AppUpdateManager.normalizeVersion("not-a-version"))

        assertTrue(AppUpdateManager.compareSemanticVersions("v1.6.0", "1.5.0") > 0)
        assertTrue(AppUpdateManager.compareSemanticVersions("1.10.0", "1.9.9") > 0)
        assertEquals(0, AppUpdateManager.compareSemanticVersions("v1.6.0", "1.6.0"))
        assertEquals(0, AppUpdateManager.compareSemanticVersions("1.6", "1.6.0"))
        assertTrue(AppUpdateManager.compareSemanticVersions("1.5.0", "1.6.0") < 0)

        assertTrue(
            AppUpdateManager.isTrustedGithubDownloadUrl(
                "https://github.com/ggumtakg/lvup-me/releases/download/v1.6.0/LvUpMe-v1.6.0-release.apk"
            )
        )
        assertTrue(
            AppUpdateManager.isTrustedGithubDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/123/LvUpMe.apk"
            )
        )
        assertFalse(
            AppUpdateManager.isTrustedGithubDownloadUrl(
                "http://github.com/ggumtakg/lvup-me/releases/download/v1.6.0/LvUpMe.apk"
            )
        )
        assertFalse(
            AppUpdateManager.isTrustedGithubDownloadUrl(
                "https://evil-github.com/ggumtakg/lvup-me/LvUpMe.apk"
            )
        )
        assertFalse(
            AppUpdateManager.isTrustedGithubWebUrl(
                "https://evil-githubusercontent.com/releases"
            )
        )
        assertTrue(
            AppUpdateManager.isTrustedGithubWebUrl(
                "https://github.com/ggumtakg/lvup-me/releases/tag/v1.6.0"
            )
        )

        val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
        val sampleRelease = """
            {
              "tag_name": "v1.6.0",
              "name": "LvUp Me v1.6.0",
              "body": "- 최신 버전 자동/수동 업데이트 지원",
              "html_url": "https://github.com/ggumtakg/lvup-me/releases/tag/v1.6.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "LvUpMe-v1.6.0-release.apk",
                  "browser_download_url": "https://github.com/ggumtakg/lvup-me/releases/download/v1.6.0/LvUpMe-v1.6.0-release.apk",
                  "size": 19500000,
                  "content_type": "application/vnd.android.package-archive"
                }
              ]
            }
        """.trimIndent()
        val parsedRelease = json.decodeFromString<GitHubReleaseDto>(sampleRelease)
        assertEquals("v1.6.0", parsedRelease.tagName)
        assertEquals(1, parsedRelease.assets.size)
        assertEquals("LvUpMe-v1.6.0-release.apk", parsedRelease.assets.first().name)
        assertEquals("18.6 MB", AppUpdateManager.formatMegabytes(19_500_000L))
    }
}
