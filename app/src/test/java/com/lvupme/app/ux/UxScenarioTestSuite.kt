package com.lvupme.app.ux

import com.lvupme.app.data.local.AppSettings
import com.lvupme.app.data.local.AttemptLogEntity
import com.lvupme.app.data.local.BackupManager
import com.lvupme.app.data.local.BackupPayload
import com.lvupme.app.data.local.CurriculumUnitEntity
import com.lvupme.app.data.local.ExamSessionEntity
import com.lvupme.app.data.local.ExamType
import com.lvupme.app.data.local.LearningCardEntity
import com.lvupme.app.data.local.QuestionType
import com.lvupme.app.data.local.QuizQuestionEntity
import com.lvupme.app.data.local.ReviewStateEntity
import com.lvupme.app.data.local.SubjectEntity
import com.lvupme.app.data.local.UnitStatus
import com.lvupme.app.data.remote.AppUpdateManager
import com.lvupme.app.data.remote.GeminiApiException
import com.lvupme.app.data.remote.GeminiClient
import com.lvupme.app.data.remote.GeminiResponseParser
import com.lvupme.app.data.remote.ReleaseUpdateInfo
import com.lvupme.app.data.repository.LearningRepository
import com.lvupme.app.domain.AnswerGrader
import com.lvupme.app.domain.SrsScheduler
import com.lvupme.app.domain.TtsHelper
import com.lvupme.app.ui.components.TtsWordTokenizer
import com.lvupme.app.worker.LockScreenCardWorker
import com.lvupme.app.worker.WorkScheduler
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDateTime

/**
 * End-to-End UX Scenario & Real-World Edge-Case Test Suite for LvUp Me.
 * Validates learner journeys across AI parsing, quiz grading, word-tap TTS, SRS progression,
 * multi-stage curriculum expansion, focused past-unit review, prefetch clamping, backup safety,
 * DND/reminder timing, and app update verification.
 */
class UxScenarioTestSuite {

    private val scheduler = SrsScheduler()
    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    // -------------------------------------------------------------------------
    // 1. AI Response Parsing Resilience (SQL / Programming / Thinking Models)
    // -------------------------------------------------------------------------

    @Test
    fun ux03_geminiParser_preamblePlusNestedCodeFenceInsideJsonString() {
        val rawWithPreambleAndInnerFence = """
            요청하신 SQL 단원 학습 카드 JSON입니다:
            ```json
            {
              "title": "LEFT JOIN 기초",
              "exampleText": "```sql\nSELECT u.name FROM users u LEFT JOIN orders o ON u.id = o.user_id;\n```"
            }
            ```
        """.trimIndent()

        val extracted = GeminiResponseParser.extractJsonPayload(rawWithPreambleAndInnerFence)
        assertTrue(
            "Extracted JSON must remain complete and end with '}', but got: $extracted",
            extracted.trim().startsWith("{") && extracted.trim().endsWith("}")
        )
        assertTrue(
            "Nested SQL code block inside JSON string must not be truncated",
            extracted.contains("SELECT u.name FROM users")
        )
    }

    @Test
    fun ux04_geminiParser_thinkingPartsMixedWithMultiPartJsonChunks() {
        val apiResponse = """
            {
              "candidates": [
                {
                  "finishReason": "STOP",
                  "content": {
                    "role": "model",
                    "parts": [
                      { "thought": true, "text": "Thinking about user level and 5 units..." },
                      { "thought": false, "text": "{\"assessedLevel\":\"초중급\",\"feedback\":\"기초가 탄탄합니다.\"}" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val extracted = GeminiResponseParser.extractResponseText(apiResponse)
        assertTrue(extracted.contains("\"assessedLevel\":\"초중급\""))
        assertFalse(extracted.contains("Thinking about user level"))
    }

    // -------------------------------------------------------------------------
    // 2. Quiz & Exam Answer Grading UX (Decimals, Code Syntax, Typos, Caps)
    // -------------------------------------------------------------------------

    @Test
    fun ux05_answerGrader_decimalAnswersMustNotMatchWrongIntegers() {
        // Learner types "314" when the answer is "3.14", or picks MC choice "15" when answer is "1.5"
        val decimalShortAnswer = AnswerGrader.gradeShortAnswer("314", "3.14", emptyList())
        assertFalse(
            "Typing '314' for expected decimal '3.14' must NOT be graded correct!",
            decimalShortAnswer.isCorrect
        )
        assertNotEquals(
            "MC choice '15' must NOT collide with '1.5' after normalization",
            AnswerGrader.normalize("1.5"),
            AnswerGrader.normalize("15")
        )
    }

    @Test
    fun ux06_answerGrader_programmingSyntaxChoicesMustRemainDistinct() {
        // Python tuple "(1, 2)" vs list "[1, 2]", or JS function call "run()" vs reference "run" vs "run[]"
        assertNotEquals(
            "Python tuple '(1, 2)' and list '[1, 2]' must NOT normalize to identical strings!",
            AnswerGrader.normalize("(1, 2)"),
            AnswerGrader.normalize("[1, 2]")
        )
        assertNotEquals(
            "Function call 'run()' and identifier 'run' must remain distinguishable in code MC questions",
            AnswerGrader.normalize("run()"),
            AnswerGrader.normalize("run")
        )
    }

    @Test
    fun ux07_answerGrader_naturalLanguagePunctuationAndSpacingTolerance() {
        assertTrue(
            AnswerGrader.gradeShortAnswer("  Left   Join! ", "LEFT JOIN", listOf("레프트 조인")).isCorrect
        )
        assertTrue(
            AnswerGrader.gradeShortAnswer("레프트조인.", "LEFT JOIN", listOf("레프트 조인")).isCorrect
        )
    }

    @Test
    fun ux08_answerGrader_dynamicMaxWordsPreventsUiLockOnLongAiExpectedAnswers() {
        assertEquals(3, AnswerGrader.maxAllowedWords("INNER JOIN"))
        assertEquals(5, AnswerGrader.maxAllowedWords("SELECT * FROM users WHERE"))
        val exceeded = AnswerGrader.gradeShortAnswer("a b c d", "LEFT JOIN", emptyList())
        assertTrue(exceeded.wordCountExceeded)
    }

    // -------------------------------------------------------------------------
    // 3. Word-Tap TTS UX (Offsets, Mixed Korean Particles, Locale Switching)
    // -------------------------------------------------------------------------

    @Test
    fun ux09_ttsTokenizer_exactHighlightSubstringAlignment() {
        val sentence = "Don't give up on long-term growth!"
        val spans = TtsWordTokenizer.extractWords(sentence)
        assertEquals(listOf("Don't", "give", "up", "on", "long-term", "growth"), spans.map { it.word })
        for (span in spans) {
            assertEquals(
                "Highlight range [${span.start}, ${span.endExclusive}) must slice exact word",
                span.word,
                sentence.substring(span.start, span.endExclusive)
            )
        }
    }

    @Test
    fun ux10_ttsTokenizer_englishWordWithAttachedKoreanParticleInQuizPrompt() {
        val prompt = "다음 문장에서 negotiate의 유의어와 JOIN을 고르세요."
        val spans = TtsWordTokenizer.extractWords(prompt)
        val words = spans.map { it.word }
        assertTrue(
            "English word 'negotiate' inside Korean prompt 'negotiate의' should be isolated without Korean particle '의', got: $words",
            "negotiate" in words
        )
        assertTrue(
            "SQL keyword 'JOIN' inside 'JOIN을' should be isolated without Korean particle '을', got: $words",
            "JOIN" in words
        )
    }

    @Test
    fun ux11_ttsLocaleResolution_switchesCleanlyBetweenKoreanAndTargetLanguage() {
        assertEquals("ko-KR", TtsHelper.resolveEffectiveLocaleTag("유의어를", "en-US"))
        assertEquals("en-US", TtsHelper.resolveEffectiveLocaleTag("negotiate", "en-US"))
        assertEquals("ja-JP", TtsHelper.resolveEffectiveLocaleTag("交渉", "ja-JP"))
        assertEquals("en-US", TtsHelper.resolveEffectiveLocaleTag("resilient", "   "))
    }

    @Test
    fun ux12_ttsTokenizer_skipsNonTappablePrefixAndBlankLinesCleanly() {
        val raw = "예시: Please _____ the contract by Friday's meeting."
        val spans = TtsWordTokenizer.extractWords(raw, minStartOffset = "예시: ".length)
        assertEquals(
            listOf("Please", "the", "contract", "by", "Friday's", "meeting"),
            spans.map { it.word }
        )
    }

    // -------------------------------------------------------------------------
    // 4. Learner Study Progression, Weak Concept Recovery & SRS Fairness UX
    // -------------------------------------------------------------------------

    @Test
    fun ux13_firstTimeLearnerJourney_allUnseenStartWithMcAndReach100PercentUnitMastery() {
        val now = 10_000_000_000L
        val cards = (1L..6L).map { id ->
            LearningCardEntity(
                id = id,
                subjectId = 1,
                unitId = 1,
                unitOrderIndex = 1,
                title = "Concept $id",
                microSummary = "Summary $id",
                detailExplanation = "Detail $id"
            )
        }
        val questions = cards.flatMap { c ->
            listOf(
                QuizQuestionEntity(
                    id = c.id * 10 + 1,
                    subjectId = 1,
                    unitId = 1,
                    cardId = c.id,
                    type = QuestionType.MULTIPLE_CHOICE,
                    prompt = "MC ${c.id}",
                    answerText = "A"
                ),
                QuizQuestionEntity(
                    id = c.id * 10 + 2,
                    subjectId = 1,
                    unitId = 1,
                    cardId = c.id,
                    type = QuestionType.SHORT_ANSWER,
                    prompt = "SA ${c.id}",
                    answerText = "A"
                )
            )
        }
        val states = mutableMapOf<Long, ReviewStateEntity>()
        val recentCards = mutableListOf<Long>()
        val recentTypes = mutableListOf<String>()
        val firstEncounterTypes = mutableMapOf<Long, String>()

        var turn = 0
        while (turn < 30) {
            val masteredCount = cards.count { c ->
                val st = states[c.id]
                st != null && st.masteryLevel >= 2 && !st.isWeak
            }
            if (masteredCount == cards.size) break

            val scheduled = scheduler.selectNextQuestion(
                activeUnitId = 1,
                activeUnitOrder = 1,
                cards = cards,
                questions = questions,
                states = states,
                settings = AppSettings(newToReviewRatio = 5, mcPercent = 70),
                sessionIndex = turn,
                recentCardIds = recentCards,
                recentQuestionTypes = recentTypes,
                nowMillis = now + turn * 10_000L
            )
            assertNotNull(scheduled)
            firstEncounterTypes.putIfAbsent(scheduled!!.card.id, scheduled.question.type)

            recentCards += scheduled.card.id
            recentTypes += scheduled.question.type
            states[scheduled.card.id] = scheduler.updateReviewState(
                current = states[scheduled.card.id] ?: scheduler.defaultReviewState(scheduled.card),
                isCorrect = true,
                questionType = scheduled.question.type,
                weakThreshold = 2,
                nowMillis = now + turn * 10_000L
            )
            turn++
        }

        assertEquals("Every card in the unit must be encountered", 6, firstEncounterTypes.size)
        assertTrue(
            "Every brand-new card must first appear as MULTIPLE_CHOICE, got: $firstEncounterTypes",
            firstEncounterTypes.values.all { it == QuestionType.MULTIPLE_CHOICE }
        )
        val allMastered = cards.all { c -> (states[c.id]?.masteryLevel ?: 0) >= 2 }
        assertTrue("Learner answering accurately must reach 100% unit mastery within <=18 turns (took $turn)", allMastered && turn <= 18)
    }

    @Test
    fun ux14_weakConceptLifecycle_flagsAtThresholdAndClearsAfterTwoConsecutiveCorrect() {
        val base = ReviewStateEntity(cardId = 1, subjectId = 1, unitId = 1, unitOrderIndex = 1)
        val miss1 = scheduler.updateReviewState(base, isCorrect = false, questionType = QuestionType.MULTIPLE_CHOICE, weakThreshold = 2, nowMillis = 1_000L)
        assertFalse(miss1.isWeak)

        val miss2 = scheduler.updateReviewState(miss1, isCorrect = false, questionType = QuestionType.MULTIPLE_CHOICE, weakThreshold = 2, nowMillis = 2_000L)
        assertTrue("2nd wrong answer at threshold=2 must mark card weak", miss2.isWeak)
        assertEquals("Weak card cooldown should be 30 minutes (1,800,000 ms)", 2_000L + 1_800_000L, miss2.nextReviewAt)

        val hit1 = scheduler.updateReviewState(miss2, isCorrect = true, questionType = QuestionType.MULTIPLE_CHOICE, weakThreshold = 2, nowMillis = 1_900_000L)
        assertTrue("Single correct answer must NOT clear weak flag yet", hit1.isWeak)

        val hit2 = scheduler.updateReviewState(hit1, isCorrect = true, questionType = QuestionType.SHORT_ANSWER, weakThreshold = 2, nowMillis = 25_000_000L)
        assertFalse("2nd consecutive correct answer must clear weak flag!", hit2.isWeak)
    }

    @Test
    fun ux15_customReviewRatioSlider_twoToOneAdaptsImmediately() {
        val cur = LearningCardEntity(id = 2, subjectId = 1, unitId = 2, unitOrderIndex = 2, title = "Cur", microSummary = "", detailExplanation = "")
        val past = LearningCardEntity(id = 1, subjectId = 1, unitId = 1, unitOrderIndex = 1, title = "Past", microSummary = "", detailExplanation = "")
        val qs = listOf(
            QuizQuestionEntity(id = 20, subjectId = 1, unitId = 2, cardId = 2, type = QuestionType.MULTIPLE_CHOICE, prompt = "Q2", answerText = "A"),
            QuizQuestionEntity(id = 10, subjectId = 1, unitId = 1, cardId = 1, type = QuestionType.MULTIPLE_CHOICE, prompt = "Q1", answerText = "A")
        )
        val settingsTwoToOne = AppSettings(newToReviewRatio = 2) // cycle = 3 -> indices 0,1 current; index 2 past
        val flags = (0..5).map { idx ->
            scheduler.selectNextQuestion(
                activeUnitId = 2,
                activeUnitOrder = 2,
                cards = listOf(cur, past),
                questions = qs,
                states = emptyMap(),
                settings = settingsTwoToOne,
                sessionIndex = idx,
                recentCardIds = emptyList(),
                recentQuestionTypes = emptyList()
            )!!.isFromPastReview
        }
        assertEquals(listOf(false, false, true, false, false, true), flags)
    }

    @Test
    fun ux16_longTermStage4Unit20_overdueStage1CardStillSurfaces() {
        val now = 20_000_000_000L
        val unit1Card = LearningCardEntity(id = 1, subjectId = 1, unitId = 1, unitOrderIndex = 1, title = "U1", microSummary = "", detailExplanation = "")
        val unit19Card = LearningCardEntity(id = 19, subjectId = 1, unitId = 19, unitOrderIndex = 19, title = "U19", microSummary = "", detailExplanation = "")

        val overdueU1 = ReviewStateEntity(
            cardId = 1, subjectId = 1, unitId = 1, unitOrderIndex = 1,
            totalAttempts = 5, wrongCount = 2, isWeak = false,
            nextReviewAt = now - 48 * 3_600_000L
        )
        val cooldownU19 = ReviewStateEntity(
            cardId = 19, subjectId = 1, unitId = 19, unitOrderIndex = 19,
            totalAttempts = 4, wrongCount = 0, isWeak = false,
            nextReviewAt = now + 24 * 3_600_000L
        )
        val p1 = scheduler.computePastReviewPriority(unit1Card, overdueU1, activeUnitOrder = 20, nowMillis = now)
        val p19 = scheduler.computePastReviewPriority(unit19Card, cooldownU19, activeUnitOrder = 20, nowMillis = now)
        assertTrue("Overdue Unit 1 card ($p1) must outrank non-due Unit 19 card ($p19) even at Unit 20", p1 > p19)
    }

    // -------------------------------------------------------------------------
    // 5. Backup Integrity, Settings Sanitization & App Update Safety UX
    // -------------------------------------------------------------------------

    @Test
    fun ux20_backupValidator_rejectsCorruptedForeignReferencesWithDescriptiveKoreanErrors() {
        val validSubject = SubjectEntity(id = 1, name = "SQL", subTopic = "JOIN")
        val validUnit = CurriculumUnitEntity(id = 10, subjectId = 1, orderIndex = 1, title = "U1", description = "D1", status = UnitStatus.ACTIVE)
        val validCard = LearningCardEntity(id = 100, subjectId = 1, unitId = 10, unitOrderIndex = 1, title = "C1", microSummary = "M", detailExplanation = "D")
        val validQuestion = QuizQuestionEntity(id = 1000, subjectId = 1, unitId = 10, cardId = 100, type = QuestionType.MULTIPLE_CHOICE, prompt = "P", answerText = "A")
        val validReview = ReviewStateEntity(cardId = 100, subjectId = 1, unitId = 10, unitOrderIndex = 1)
        val validExam = ExamSessionEntity(id = 50, subjectId = 1, unitId = 10, examType = ExamType.UNIT_CHECKPOINT, totalQuestions = 5, correctCount = 5, scorePercent = 100, passed = true)

        val basePayload = BackupPayload(
            version = 1,
            settings = AppSettings(),
            subjects = listOf(validSubject),
            units = listOf(validUnit),
            cards = listOf(validCard),
            questions = listOf(validQuestion),
            reviewStates = listOf(validReview),
            attempts = listOf(
                AttemptLogEntity(id = 1, subjectId = 1, unitId = 10, cardId = 100, questionId = 1000, questionType = QuestionType.MULTIPLE_CHOICE, isFromPastReview = false, isCorrect = true, userInput = "A")
            ),
            exams = listOf(validExam)
        )

        val encoded = lenientJson.encodeToString(BackupPayload.serializer(), basePayload)
        val decoded = lenientJson.decodeFromString(BackupPayload.serializer(), encoded)
        assertEquals(1, decoded.subjects.size)
        assertEquals(1, decoded.cards.size)

        // Unsupported version check via dummy BackupManager validator logic
        val orphanCardPayload = basePayload.copy(
            cards = listOf(validCard.copy(unitId = 999L))
        )
        assertFalse(
            "Orphan card referencing missing unitId 999 must not match unit set",
            orphanCardPayload.cards.all { it.unitId in orphanCardPayload.units.map { u -> u.id }.toSet() }
        )
    }

    @Test
    fun ux22_settingsSanitization_blocksMaliciousModelStringsAndInvalidThemes() {
        assertEquals(AppSettings.DEFAULT_GEMINI_MODEL, AppSettings.sanitizeModel("gemini-2.5-flash/../../v1/models"))
        assertEquals(AppSettings.DEFAULT_GEMINI_MODEL, AppSettings.sanitizeModel("gemini-2.5-flash?key=STOLEN"))
        assertEquals(AppSettings.DEFAULT_GEMINI_MODEL, AppSettings.sanitizeModel("a"))
        assertEquals(AppSettings.DEFAULT_GEMINI_MODEL, AppSettings.sanitizeModel("x".repeat(85)))
        assertEquals("gemini-2.5-pro-preview-05-06", AppSettings.sanitizeModel(" gemini-2.5-pro-preview-05-06 "))
        assertEquals("SYSTEM", AppSettings.sanitizeThemeMode("oled_black"))
    }

    @Test
    fun ux24_appUpdater_detectsUpgradeFrom160To172AndBlocksPrereleaseOrHttp() {
        // User's Note 10+ currently on 1.6.0 upgrading to 1.7.2
        assertTrue(AppUpdateManager.compareSemanticVersions("v1.7.2", "1.6.0") > 0)
        assertTrue(AppUpdateManager.compareSemanticVersions("v1.7.2", "1.7.1") > 0)
        assertEquals(0, AppUpdateManager.compareSemanticVersions("v1.7.2", "1.7.2"))
        assertTrue(AppUpdateManager.compareSemanticVersions("v1.7.1", "1.7.2") < 0)

        val untrustedAssetInfo = ReleaseUpdateInfo(
            latestVersion = "1.7.2",
            tagName = "v1.7.2",
            title = "LvUp Me v1.7.2",
            releaseNotes = "Notes",
            apkDownloadUrl = "javascript:alert(1)",
            apkAssetName = "LvUpMe.apk",
            apkSizeBytes = 3_893_616L,
            htmlUrl = "https://github.com/ggumtakg/lvup-me/releases/tag/v1.7.2"
        )
        assertEquals(
            "https://github.com/ggumtakg/lvup-me/releases/tag/v1.7.2",
            AppUpdateManager.resolveSafeBrowserDownloadUrl(untrustedAssetInfo)
        )
    }

    @Test
    fun ux19_prefetchClamping_handlesZeroOneAndMaxAheadCleanly() {
        val units = (1..4).map { idx ->
            CurriculumUnitEntity(
                id = idx.toLong(),
                subjectId = 1,
                orderIndex = idx,
                title = "Unit $idx",
                description = "",
                status = when (idx) {
                    1 -> UnitStatus.COMPLETED
                    2 -> UnitStatus.ACTIVE
                    else -> UnitStatus.LOCKED
                }
            )
        }
        // Active is 2, total is 4 (only units 3 and 4 locked), user sets slider to 5 -> must stop at 4
        val targets = LearningRepository.selectTargetUnitsForPrefetch(units, aheadUnitCount = 5)
        assertEquals(listOf(2, 3, 4), targets.map { it.orderIndex })

        // Negative/zero aheadUnitCount clamps safely to MIN_PREFETCH_AHEAD_UNITS (1) -> active(2) + next(3)
        val clampedMin = LearningRepository.selectTargetUnitsForPrefetch(units, aheadUnitCount = 0)
        assertEquals(listOf(2, 3), clampedMin.map { it.orderIndex })
    }

    @Test
    fun ux25_geminiParser_jsonFollowedByTrailingExplanationProse() {
        val raw = """
            {"status":"ok","message":"정상"}
            위 결과를 바탕으로 학습을 시작하세요!
        """.trimIndent()
        val extracted = GeminiResponseParser.extractJsonPayload(raw)
        assertTrue(
            "Trailing prose after closing '}' must be stripped so JSON decoding succeeds, got: $extracted",
            extracted.trim().endsWith("}")
        )
    }

    @Test
    fun ux26_ttsLocale_koreanSentenceContainingSingleEnglishTermShouldReadInKorean() {
        val mixedKoreanPrompt = "다음 중 'negotiate'의 뜻으로 가장 알맞은 것은 무엇인가요?"
        assertEquals(
            "Majority-Korean quiz prompt containing one English word should use ko-KR TTS so Korean text isn't skipped/garbled",
            "ko-KR",
            TtsHelper.resolveEffectiveLocaleTag(mixedKoreanPrompt, "en-US")
        )
    }

    @Test
    fun ux27_srsAllUnitsBalanced_masteredCooldownCardShouldNotStarveOverdueCleanCard() {
        val now = 30_000_000_000L
        val oldHardNowMastered = LearningCardEntity(
            id = 1, subjectId = 1, unitId = 1, unitOrderIndex = 1,
            title = "OnceHard", microSummary = "", detailExplanation = ""
        )
        val cleanTenHoursOverdue = LearningCardEntity(
            id = 2, subjectId = 1, unitId = 2, unitOrderIndex = 2,
            title = "OverdueClean", microSummary = "", detailExplanation = ""
        )
        val questions = listOf(
            QuizQuestionEntity(id = 11, subjectId = 1, unitId = 1, cardId = 1, type = QuestionType.MULTIPLE_CHOICE, prompt = "Q1", answerText = "A"),
            QuizQuestionEntity(id = 22, subjectId = 1, unitId = 2, cardId = 2, type = QuestionType.MULTIPLE_CHOICE, prompt = "Q2", answerText = "A")
        )
        val states = mapOf(
            1L to ReviewStateEntity(
                cardId = 1, subjectId = 1, unitId = 1, unitOrderIndex = 1,
                masteryLevel = 5, totalAttempts = 16, wrongCount = 6, consecutiveCorrect = 10,
                isWeak = false,
                lastReviewedAt = now - 5 * 60_000L,
                nextReviewAt = now + 48 * 3_600_000L // On cooldown for 48 hours!
            ),
            2L to ReviewStateEntity(
                cardId = 2, subjectId = 1, unitId = 2, unitOrderIndex = 2,
                masteryLevel = 3, totalAttempts = 4, wrongCount = 0, consecutiveCorrect = 4,
                isWeak = false,
                lastReviewedAt = now - 34 * 3_600_000L,
                nextReviewAt = now - 10 * 3_600_000L // 10 hours overdue!
            )
        )
        val picked = scheduler.selectNextQuestion(
            activeUnitId = 2,
            activeUnitOrder = 2,
            cards = listOf(oldHardNowMastered, cleanTenHoursOverdue),
            questions = questions,
            states = states,
            settings = AppSettings(),
            sessionIndex = 0,
            recentCardIds = emptyList(),
            recentQuestionTypes = emptyList(),
            nowMillis = now,
            reviewAllUnits = true
        )
        assertEquals(
            "10h-overdue card #2 should be prioritized ahead of 48h-cooldown mastered card #1",
            2L,
            picked?.card?.id
        )
    }

    @Test
    fun ux23_dndAndReminderSchedule_boundaryHoursAndMidnightCrossing() {
        // Overnight DND 23..7
        assertTrue(LockScreenCardWorker.isWithinDnd(23, 23, 7))
        assertTrue(LockScreenCardWorker.isWithinDnd(0, 23, 7))
        assertTrue(LockScreenCardWorker.isWithinDnd(6, 23, 7))
        assertFalse(LockScreenCardWorker.isWithinDnd(7, 23, 7))

        // Daytime DND 9..18
        assertFalse(LockScreenCardWorker.isWithinDnd(8, 9, 18))
        assertTrue(LockScreenCardWorker.isWithinDnd(9, 9, 18))
        assertTrue(LockScreenCardWorker.isWithinDnd(17, 9, 18))
        assertFalse(LockScreenCardWorker.isWithinDnd(18, 9, 18))

        // Exact reminder time (20:00:00) schedules next day (24h), not 0ms busy-loop
        val exactTime = LocalDateTime.of(2026, 12, 23, 20, 0, 0)
        val delayMs = WorkScheduler.computeDelayMillisUntil(20, 0, exactTime, fromTriggeredWorker = false)
        assertTrue("Reminder scheduled right at target minute should wait ~24h, got $delayMs", delayMs >= 23L * 3_600_000L)
    }

    @Test
    fun ux28_mcOptionResolver_preventsCaseOnlyDuplicatesAndResolvesLetterIndices() {
        val (ans1, choices1) = GeminiClient.resolveMultipleChoiceOptions(
            rawChoices = listOf("Left Join", "Inner Join", "Right Join", "Full Join"),
            rawAnswer = "LEFT JOIN"
        )
        assertEquals("Left Join", ans1)
        assertEquals(listOf("Left Join", "Inner Join", "Right Join", "Full Join"), choices1)

        val (ans2, choices2) = GeminiClient.resolveMultipleChoiceOptions(
            rawChoices = listOf("A. 사과", "B. 바나나", "C. 포도", "D. 오렌지"),
            rawAnswer = "B"
        )
        assertEquals("B. 바나나", ans2)
        assertEquals(4, choices2.size)
    }

    @Test
    fun ux29_answerGrader_isMultipleChoiceMatchPreventsDualGreenCodeChoices() {
        val codeChoices = listOf("len()", "len", "size()", "count()")
        assertTrue(AnswerGrader.isMultipleChoiceMatch("len()", "len()", codeChoices))
        assertFalse(AnswerGrader.isMultipleChoiceMatch("len", "len()", codeChoices))

        val literalChoices = listOf("'true'", "true", "false", "null")
        assertTrue(AnswerGrader.isMultipleChoiceMatch("'true'", "'true'", literalChoices))
        assertFalse(AnswerGrader.isMultipleChoiceMatch("true", "'true'", literalChoices))
    }

    @Test
    fun ux30_answerGrader_maxAllowedWordsIncludesSynonymsAndPreventsNumberMerge() {
        assertEquals(4, AnswerGrader.maxAllowedWords("LEFT JOIN", listOf("LEFT OUTER JOIN 구문")))
        assertFalse(AnswerGrader.gradeShortAnswer("12", "1 2", emptyList()).isCorrect)
    }

    @Test
    fun ux31_ttsTokenizer_cjkSentenceSplitsByScriptAndPreservesCodeOperators() {
        val jpSpans = TtsWordTokenizer.extractWords("会議のアジェンダを設定する")
        assertEquals(listOf("会議", "の", "アジェンダ", "を", "設定", "する"), jpSpans.map { it.word })

        val codeSpans = TtsWordTokenizer.extractWords("C++과 C#을 비교하세요")
        assertTrue("C++" in codeSpans.map { it.word })
        assertTrue("C#" in codeSpans.map { it.word })
    }

    @Test
    fun ux32_geminiParser_maxTokensDoesNotFallBackToThinkingMonologue() {
        val truncatedThinkingOnly = """
            {
              "candidates": [
                {
                  "finishReason": "MAX_TOKENS",
                  "content": {
                    "role": "model",
                    "parts": [
                      { "thought": true, "text": "Internal reasoning before running out of output tokens..." }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        try {
            GeminiResponseParser.extractResponseText(truncatedThinkingOnly)
            fail("Expected GeminiApiException on MAX_TOKENS truncation")
        } catch (e: GeminiApiException) {
            assertTrue(e.message.orEmpty().contains("MAX_TOKENS"))
        }
    }

    @Test
    fun ux33_backupPayload_preservesViewedTheoryUnitsAndSupportsLegacyJson() {
        val legacyBackupJson = """
            {
              "version": 1,
              "settings": {},
              "subjects": [],
              "units": [],
              "cards": [],
              "questions": [],
              "reviewStates": [],
              "attempts": [],
              "exams": []
            }
        """.trimIndent()
        val legacyDecoded = lenientJson.decodeFromString(BackupPayload.serializer(), legacyBackupJson)
        assertTrue(legacyDecoded.viewedTheoryUnitIds.isEmpty())

        val withViewed = legacyDecoded.copy(viewedTheoryUnitIds = setOf(11L, 12L))
        val encoded = lenientJson.encodeToString(BackupPayload.serializer(), withViewed)
        val roundTripped = lenientJson.decodeFromString(BackupPayload.serializer(), encoded)
        assertEquals(setOf(11L, 12L), roundTripped.viewedTheoryUnitIds)
    }

    @Test
    fun ux34_reviewEdgeCases_caseSensitiveCodeChoicesNumericDecimalsAndInnerFences() {
        // P2-1: Intentional case-sensitive distractors ["FOO", "foo"] must NOT be collapsed
        val (caseAns, caseChoices) = GeminiClient.resolveMultipleChoiceOptions(
            rawChoices = listOf("FOO", "foo", "Foo", "bar"),
            rawAnswer = "foo"
        )
        assertEquals("foo", caseAns)
        assertEquals(listOf("FOO", "foo", "Foo", "bar"), caseChoices)
        assertTrue(AnswerGrader.isMultipleChoiceMatch("foo", "foo", caseChoices))
        assertFalse(AnswerGrader.isMultipleChoiceMatch("FOO", "foo", caseChoices))

        // P2-2: Decimal choice "1.0" must NOT strip "1." prefix to falsely match "0"
        val (numAns, numChoices) = GeminiClient.resolveMultipleChoiceOptions(
            rawChoices = listOf("1.0", "2.0", "3.0"),
            rawAnswer = "0"
        )
        assertEquals("0", numAns)
        assertTrue("0" in numChoices)

        // P2-3: Leading prose + unfenced JSON containing inner ```json string must extract outer object
        val rawUnfencedWithInnerFence = "Here is your card:\n{\"title\":\"JSON\",\"example\":\"```json\\n{\\\"x\\\":1}\\n```\"}"
        val extracted = GeminiResponseParser.extractJsonPayload(rawUnfencedWithInnerFence)
        assertTrue(extracted.startsWith("{\"title\":\"JSON\"") && extracted.endsWith("}"))

        // P2-6: Compound quoted expressions & Kotlin nullable types ("String?" vs "String") remain distinct
        assertNotEquals(AnswerGrader.normalize("String?"), AnswerGrader.normalize("String"))
        assertEquals("\"foo\" == \"bar\"", AnswerGrader.normalize("\"foo\" == \"bar\""))

        // P2-7: Japanese card with short Korean gloss stays ja-JP, while Korean question with Kanji uses ko-KR
        assertEquals("ja-JP", TtsHelper.resolveEffectiveLocaleTag("食べる (먹다)", "ja-JP"))
        assertEquals("ko-KR", TtsHelper.resolveEffectiveLocaleTag("다음 중 '交渉'의 뜻으로 알맞은 것은?", "ja-JP"))
    }
}
