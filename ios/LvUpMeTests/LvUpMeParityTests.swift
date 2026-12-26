import XCTest
@testable import LvUpMe

final class LvUpMeParityTests: XCTestCase {

    // MARK: - 1. AnswerGrader Parity Tests

    func testAnswerGraderPreservesDecimalsAndCodeSyntax() {
        // Decimals must not collapse ("3.14" != "314")
        XCTAssertFalse(AnswerGrader.gradeShortAnswer(userInput: "314", expectedAnswer: "3.14", acceptedAnswers: []).isCorrect)
        XCTAssertTrue(AnswerGrader.gradeShortAnswer(userInput: "3.14", expectedAnswer: "3.14", acceptedAnswers: []).isCorrect)

        // Code brackets, parens, nullable types preserved
        XCTAssertFalse(AnswerGrader.gradeShortAnswer(userInput: "[1, 2]", expectedAnswer: "(1, 2)", acceptedAnswers: []).isCorrect)
        XCTAssertFalse(AnswerGrader.gradeShortAnswer(userInput: "run", expectedAnswer: "run()", acceptedAnswers: []).isCorrect)
        XCTAssertFalse(AnswerGrader.gradeShortAnswer(userInput: "String", expectedAnswer: "String?", acceptedAnswers: []).isCorrect)
        XCTAssertTrue(AnswerGrader.gradeShortAnswer(userInput: "`String?`", expectedAnswer: "String?", acceptedAnswers: []).isCorrect)

        // Separated digits must not merge ("1 2" != "12")
        XCTAssertFalse(AnswerGrader.gradeShortAnswer(userInput: "1 2", expectedAnswer: "12", acceptedAnswers: []).isCorrect)
    }

    func testAnswerGraderTypoToleranceAndMultipleChoice() {
        // Minor 1-char typo allowed on >=6 char natural language word
        let typoRes = AnswerGrader.gradeShortAnswer(userInput: "resiliant", expectedAnswer: "resilient", acceptedAnswers: [])
        XCTAssertTrue(typoRes.isCorrect)
        XCTAssertEqual(typoRes.confidence, 0.85, accuracy: 0.01)

        // Short code tokens must NOT match via Levenshtein
        XCTAssertFalse(AnswerGrader.gradeShortAnswer(userInput: "JOINN", expectedAnswer: "JOIN", acceptedAnswers: []).isCorrect)

        // Case-sensitive MC distractors preserved
        let choices = ["FOO", "foo", "Bar", "baz"]
        XCTAssertTrue(AnswerGrader.isMultipleChoiceMatch(selectedChoice: "foo", expectedAnswer: "foo", allChoices: choices))
        XCTAssertFalse(AnswerGrader.isMultipleChoiceMatch(selectedChoice: "FOO", expectedAnswer: "foo", allChoices: choices))
    }

    // MARK: - 2. SrsScheduler Parity Tests

    func testSrsScheduler5To1CycleAndUnseenMultipleChoiceFirst() {
        let scheduler = SrsScheduler()
        let settings = AppSettings(newToReviewRatio: 5, mcPercent: 70)

        let pastCard = LearningCardEntity(id: 1, subjectId: 1, unitId: 10, unitOrderIndex: 1, title: "Past", microSummary: "s", detailExplanation: "d")
        let curCard = LearningCardEntity(id: 2, subjectId: 1, unitId: 20, unitOrderIndex: 2, title: "Current", microSummary: "s", detailExplanation: "d")

        let questions = [
            QuizQuestionEntity(id: 101, subjectId: 1, unitId: 10, cardId: 1, type: QuestionType.multipleChoice, prompt: "P MC", choicesJson: #"["A","B"]"#, answerText: "A"),
            QuizQuestionEntity(id: 102, subjectId: 1, unitId: 10, cardId: 1, type: QuestionType.shortAnswer, prompt: "P SA", answerText: "A"),
            QuizQuestionEntity(id: 201, subjectId: 1, unitId: 20, cardId: 2, type: QuestionType.multipleChoice, prompt: "C MC", choicesJson: #"["A","B"]"#, answerText: "A"),
            QuizQuestionEntity(id: 202, subjectId: 1, unitId: 20, cardId: 2, type: QuestionType.shortAnswer, prompt: "C SA", answerText: "A")
        ]

        // Unseen card at sessionIndex 0 -> Current unit + MULTIPLE_CHOICE
        let q0 = scheduler.selectNextQuestion(
            activeUnitId: 20,
            activeUnitOrder: 2,
            cards: [pastCard, curCard],
            questions: questions,
            states: [:],
            settings: settings,
            sessionIndex: 0,
            recentCardIds: [],
            recentQuestionTypes: [QuestionType.multipleChoice, QuestionType.multipleChoice, QuestionType.multipleChoice]
        )
        XCTAssertEqual(q0?.card.id, 2)
        XCTAssertEqual(q0?.isFromPastReview, false)
        XCTAssertEqual(q0?.question.type, QuestionType.multipleChoice)

        // sessionIndex 5 ((5 + 1) % 6 == 0) -> Past unit review!
        let q5 = scheduler.selectNextQuestion(
            activeUnitId: 20,
            activeUnitOrder: 2,
            cards: [pastCard, curCard],
            questions: questions,
            states: [:],
            settings: settings,
            sessionIndex: 5,
            recentCardIds: [],
            recentQuestionTypes: []
        )
        XCTAssertEqual(q5?.card.id, 1)
        XCTAssertEqual(q5?.isFromPastReview, true)
    }

    func testSrsUpdateReviewStateClearsWeakOnTwoConsecutiveCorrect() {
        let scheduler = SrsScheduler()
        let initial = ReviewStateEntity(cardId: 1, subjectId: 1, unitId: 1, unitOrderIndex: 1)

        let w1 = scheduler.updateReviewState(current: initial, isCorrect: false, questionType: QuestionType.multipleChoice, weakThreshold: 2, nowMillis: 1000)
        XCTAssertFalse(w1.isWeak)
        let w2 = scheduler.updateReviewState(current: w1, isCorrect: false, questionType: QuestionType.multipleChoice, weakThreshold: 2, nowMillis: 2000)
        XCTAssertTrue(w2.isWeak)

        let c1 = scheduler.updateReviewState(current: w2, isCorrect: true, questionType: QuestionType.multipleChoice, weakThreshold: 2, nowMillis: 3000)
        XCTAssertTrue(c1.isWeak)
        let c2 = scheduler.updateReviewState(current: c1, isCorrect: true, questionType: QuestionType.shortAnswer, weakThreshold: 2, nowMillis: 4000)
        XCTAssertFalse(c2.isWeak)
        XCTAssertGreaterThanOrEqual(c2.masteryLevel, 3)
    }

    // MARK: - 3. TtsWordTokenizer & Locale Detection Parity Tests

    func testTtsWordTokenizerSeparatesEnglishFromKoreanParticlesAndCjk() {
        let spans = TtsWordTokenizer.extractWords("다음 중 'negotiate'의 뜻과 C++ 문법은?")
        let words = spans.map(\.word)
        XCTAssertEqual(words, ["다음", "중", "negotiate", "의", "뜻과", "C++", "문법은"])

        let jpSpans = TtsWordTokenizer.extractWords("コーヒーを飲む")
        XCTAssertEqual(jpSpans.map(\.word), ["コーヒー", "を", "飲", "む"])

        // Locale routing
        XCTAssertEqual(TtsManager.resolveEffectiveLocaleTag(text: "食べる (먹다)", preferredLocaleTag: "ja-JP"), "ja-JP")
        XCTAssertEqual(TtsManager.resolveEffectiveLocaleTag(text: "다음 중 '交渉'의 뜻으로 알맞은 것은?", preferredLocaleTag: "ja-JP"), "ko-KR")
        XCTAssertEqual(TtsManager.resolveEffectiveLocaleTag(text: "Let's negotiate the contract.", preferredLocaleTag: "en-US"), "en-US")
    }

    // MARK: - 4. GeminiResponseParser & MultipleChoice Resolution Tests

    func testGeminiResponseParserHandlesNestedCodeFenceAndRejectsTruncatedMaxTokens() throws {
        let rawEnvelope = #"""
        {
          "candidates": [
            {
              "finishReason": "STOP",
              "content": {
                "parts": [
                  { "text": "Thinking trace...", "thought": true },
                  { "text": "Here is the JSON:\n```json\n{\"prompt\":\"Run:\\n```sql\\nSELECT 1;\\n```\",\"answer\":\"1\"}\n```\nHope this helps!" }
                ]
              }
            }
          ]
        }
        """#
        let extracted = try GeminiResponseParser.extractResponseText(rawEnvelope)
        XCTAssertTrue(extracted.hasPrefix("{"))
        XCTAssertTrue(extracted.hasSuffix("}"))
        XCTAssertTrue(extracted.contains("SELECT 1;"))

        // MAX_TOKENS truncated JSON must throw
        let truncatedEnvelope = #"""
        {
          "candidates": [
            {
              "finishReason": "MAX_TOKENS",
              "content": {
                "parts": [
                  { "text": "{\"cards\":[{\"title\":\"Cut off" }
                ]
              }
            }
          ]
        }
        """#
        XCTAssertThrowsError(try GeminiResponseParser.extractResponseText(truncatedEnvelope))
    }

    func testResolveMultipleChoiceOptionsPreservesNumericChoicesAndLetterLabels() {
        let (ans1, ch1) = GeminiClient.resolveMultipleChoiceOptions(rawChoices: ["1.0", "2.0", "3.0", "4.0"], rawAnswer: "2")
        // Must NOT treat "2" as index 1 ("2.0") when choices are numeric literals
        XCTAssertEqual(ans1, "2")
        XCTAssertTrue(ch1.contains("2"))

        let (ans2, _) = GeminiClient.resolveMultipleChoiceOptions(
            rawChoices: ["A. LEFT JOIN", "B. INNER JOIN", "C. CROSS JOIN", "D. FULL JOIN"],
            rawAnswer: "LEFT JOIN"
        )
        XCTAssertEqual(ans2, "A. LEFT JOIN")
    }

    // MARK: - 5. Prefetch Clamping & Android v1.7.3 Backup JSON Compatibility Tests

    func testSelectTargetUnitsForPrefetchNeverExceedsMaxUnits() {
        let units = [
            CurriculumUnitEntity(id: 1, subjectId: 1, orderIndex: 1, title: "U1", description: "", status: UnitStatus.completed),
            CurriculumUnitEntity(id: 2, subjectId: 1, orderIndex: 2, title: "U2", description: "", status: UnitStatus.active),
            CurriculumUnitEntity(id: 3, subjectId: 1, orderIndex: 3, title: "U3", description: "", status: UnitStatus.locked),
            CurriculumUnitEntity(id: 4, subjectId: 1, orderIndex: 4, title: "U4", description: "", status: UnitStatus.locked)
        ]
        // Asking for 5 ahead when only 2 locked units remain -> returns [U2, U3, U4] (3 total, never invents extra)
        let selected = LearningRepository.selectTargetUnitsForPrefetch(units: units, aheadUnitCount: 5)
        XCTAssertEqual(selected.map(\.id), [2, 3, 4])

        // All completed -> returns empty
        let completedUnits = units.map { CurriculumUnitEntity(id: $0.id, subjectId: 1, orderIndex: $0.orderIndex, title: $0.title, description: "", status: UnitStatus.completed) }
        XCTAssertTrue(LearningRepository.selectTargetUnitsForPrefetch(units: completedUnits, aheadUnitCount: 3).isEmpty)
    }

    func testAndroidBackupJsonImportAndExportRoundTrip() async throws {
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("test_store_\(UUID().uuidString).json")
        let tempAutoBackupURL = FileManager.default.temporaryDirectory.appendingPathComponent("test_autobackup_\(UUID().uuidString).json")
        defer {
            try? FileManager.default.removeItem(at: tempURL)
            try? FileManager.default.removeItem(at: tempAutoBackupURL)
        }

        let db = LocalDatabase(fileURL: tempURL, autoBackupURL: tempAutoBackupURL)
        let androidBackupJson = #"""
        {
          "version": 1,
          "exportedAt": 1765000000000,
          "settings": {
            "geminiModel": "gemini-2.5-flash",
            "newToReviewRatio": 5,
            "mcPercent": 70,
            "dailyGoalQuestions": 25,
            "prefetchAheadUnitCount": 4,
            "themeMode": "DARK"
          },
          "subjects": [
            {
              "id": 7,
              "name": "비즈니스 영어",
              "subTopic": "협상 & 이메일",
              "goalSummary": "해외 거래처 실무",
              "userLevel": "중급",
              "isMainForWidget": true,
              "ttsEnabled": true,
              "ttsLocale": "en-US",
              "createdAt": 1765000000000
            }
          ],
          "units": [
            {
              "id": 11,
              "subjectId": 7,
              "orderIndex": 1,
              "title": "협상 필수 동사",
              "description": "조건 조율 표현",
              "status": "ACTIVE",
              "isPrefetched": true
            }
          ],
          "cards": [
            {
              "id": 101,
              "subjectId": 7,
              "unitId": 11,
              "unitOrderIndex": 1,
              "title": "negotiate",
              "microSummary": "조건을 협상하다",
              "detailExplanation": "계약 조건을 조율할 때 사용",
              "exampleText": "We need to negotiate the price.",
              "ttsText": "negotiate",
              "isAiReinforced": false,
              "createdAt": 1765000000000
            }
          ],
          "questions": [
            {
              "id": 501,
              "subjectId": 7,
              "unitId": 11,
              "cardId": 101,
              "type": "SHORT_ANSWER",
              "prompt": "'협상하다'를 뜻하는 영단어는?",
              "choicesJson": "[]",
              "answerText": "negotiate",
              "acceptedAnswersJson": "[\"negotiate\"]",
              "wrongReason": "정답은 negotiate입니다.",
              "isAiReinforced": false
            }
          ],
          "reviewStates": [
            {
              "cardId": 101,
              "subjectId": 7,
              "unitId": 11,
              "unitOrderIndex": 1,
              "masteryLevel": 2,
              "totalAttempts": 3,
              "wrongCount": 0,
              "consecutiveCorrect": 3
            }
          ],
          "attempts": [],
          "exams": [],
          "viewedTheoryUnitIds": [11]
        }
        """#

        let importedSettings = try await db.importBackupJson(androidBackupJson)
        XCTAssertEqual(importedSettings.dailyGoalQuestions, 25)
        XCTAssertEqual(importedSettings.prefetchAheadUnitCount, 4)
        XCTAssertEqual(importedSettings.themeMode, "DARK")

        let snap = await db.snapshot()
        XCTAssertEqual(snap.subjects.count, 1)
        XCTAssertEqual(snap.subjects.first?.name, "비즈니스 영어")
        XCTAssertEqual(snap.cards.first?.title, "negotiate")
        XCTAssertTrue(snap.viewedTheoryUnitIds.contains(11))

        let exportedJson = try await db.exportBackupJson()
        let redecoded = try JSONDecoder().decode(BackupPayload.self, from: Data(exportedJson.utf8))
        XCTAssertEqual(redecoded.version, 1)
        XCTAssertEqual(redecoded.subjects.first?.id, 7)
        XCTAssertEqual(redecoded.viewedTheoryUnitIds, [11])

        // Verify Free Sideload automatic Files-app mirror backup was written atomically
        let autoBackupData = try Data(contentsOf: tempAutoBackupURL)
        let autoPayload = try JSONDecoder().decode(BackupPayload.self, from: autoBackupData)
        XCTAssertEqual(autoPayload.subjects.first?.name, "비즈니스 영어")
    }

    func testSemanticVersionComparison() {
        XCTAssertGreaterThan(AppUpdateManager.compareSemanticVersions("v1.8.0", "1.7.3"), 0)
        XCTAssertEqual(AppUpdateManager.compareSemanticVersions("v1.7.3", "1.7.3"), 0)
        XCTAssertLessThan(AppUpdateManager.compareSemanticVersions("1.7.2", "v1.7.3"), 0)
    }
}
