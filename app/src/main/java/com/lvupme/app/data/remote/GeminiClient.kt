package com.lvupme.app.data.remote

import com.lvupme.app.data.local.AppSettings
import com.lvupme.app.data.local.QuestionType
import com.lvupme.app.data.local.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

class GeminiApiException(
    message: String,
    val httpCode: Int? = null,
    val isRetryable: Boolean = false,
    cause: Throwable? = null
) : Exception(message, cause)

class GeminiClient(
    private val settingsRepository: SettingsRepository
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Serializable
    private data class GeminiRequest(
        val systemInstruction: ContentObj? = null,
        val contents: List<ContentObj>,
        val generationConfig: GenerationConfigObj = GenerationConfigObj()
    )

    @Serializable
    private data class ContentObj(
        val role: String? = null,
        val parts: List<PartObj>
    )

    @Serializable
    private data class PartObj(
        val text: String? = null,
        val thought: Boolean = false
    )

    @Serializable
    private data class GenerationConfigObj(
        val temperature: Double = 0.4,
        val responseMimeType: String = "application/json"
    )

    @Serializable
    private data class GeminiResponse(
        val candidates: List<CandidateObj>? = null,
        val error: GeminiErrorObj? = null
    )

    @Serializable
    private data class CandidateObj(
        val content: ContentObj? = null,
        val finishReason: String? = null
    )

    @Serializable
    private data class GeminiErrorObj(
        val code: Int? = null,
        val message: String? = null
    )

    @Serializable
    private data class PingDto(
        val status: String = "ok",
        val message: String = ""
    )

    @Serializable
    data class GeminiModelInfo(
        val id: String,
        val displayName: String,
        val description: String = ""
    )

    @Serializable
    private data class ModelsListResponse(
        val models: List<RawModelItem>? = null,
        val error: GeminiErrorObj? = null
    )

    @Serializable
    private data class RawModelItem(
        val name: String = "",
        val displayName: String = "",
        val description: String = "",
        val supportedGenerationMethods: List<String> = emptyList()
    )

    internal fun extractResponseText(responseText: String): String =
        GeminiResponseParser.extractResponseText(responseText)

    internal fun extractJsonPayload(raw: String): String =
        GeminiResponseParser.extractJsonPayload(raw)

    private suspend fun executeWithRetry(request: Request, maxRetries: Int = 2): String {
        var lastException: Exception? = null
        for (attempt in 0..maxRetries) {
            currentCoroutineContext().ensureActive()
            val call = httpClient.newCall(request)
            val cancelHandle = currentCoroutineContext().job.invokeOnCompletion {
                call.cancel()
            }
            try {
                call.execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        return text
                    }
                    val parsedErr = runCatching {
                        json.decodeFromString<GeminiResponse>(text).error?.message
                    }.getOrNull()
                    val retryable = response.code == 429 || response.code in 500..599
                    val ex = GeminiApiException(
                        message = "Gemini API 오류 (${response.code}): ${parsedErr ?: text.take(200)}",
                        httpCode = response.code,
                        isRetryable = retryable
                    )
                    if (!retryable || attempt == maxRetries) throw ex
                    lastException = ex
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GeminiApiException) {
                if (!e.isRetryable || attempt == maxRetries) throw e
                lastException = e
            } catch (e: SocketTimeoutException) {
                if (!currentCoroutineContext().job.isActive) {
                    throw CancellationException("AI 요청이 취소되었습니다.", e)
                }
                val ex = GeminiApiException(
                    message = "AI 서버 응답 시간이 초과되었습니다. 잠시 후 다시 시도해 주세요.",
                    isRetryable = true,
                    cause = e
                )
                // Avoid stacking 3x60s (=180s) timeouts; retry a read timeout at most once
                if (attempt >= 1 || attempt == maxRetries) throw ex
                lastException = ex
            } catch (e: IOException) {
                if (call.isCanceled() || !currentCoroutineContext().job.isActive) {
                    throw CancellationException("AI 요청이 취소되었습니다.", e)
                }
                val ex = GeminiApiException(
                    message = "네트워크 연결에 실패했습니다. 인터넷 상태를 확인해 주세요.",
                    isRetryable = true,
                    cause = e
                )
                if (attempt == maxRetries) throw ex
                lastException = ex
            } finally {
                cancelHandle.dispose()
            }
            delay(800L * (1L shl attempt))
        }
        throw lastException ?: GeminiApiException("알 수 없는 네트워크 오류")
    }

    private suspend inline fun <reified T> requestJson(
        systemPrompt: String,
        contents: List<ContentObj>,
        temperature: Double = 0.4,
        overrideApiKey: String? = null,
        overrideModel: String? = null
    ): T = withContext(Dispatchers.IO) {
        val apiKey = if (overrideApiKey != null) overrideApiKey.trim() else settingsRepository.getApiKey()
        if (apiKey.isBlank()) {
            throw GeminiApiException("Gemini API 키가 설정되지 않았습니다. 설정 탭에서 API 키를 입력해 주세요.", httpCode = 401)
        }
        val model = AppSettings.sanitizeModel(overrideModel ?: settingsRepository.getSettings().geminiModel)
        val url = "https://generativelanguage.googleapis.com".toHttpUrl()
            .newBuilder()
            .addPathSegment("v1beta")
            .addPathSegment("models")
            .addPathSegment("$model:generateContent")
            .build()

        val bodyObj = GeminiRequest(
            systemInstruction = ContentObj(parts = listOf(PartObj(text = systemPrompt))),
            contents = contents,
            generationConfig = GenerationConfigObj(
                temperature = temperature,
                responseMimeType = "application/json"
            )
        )
        val requestBody = json.encodeToString(bodyObj)
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .post(requestBody)
            .build()

        val responseText = executeWithRetry(request)
        val cleaned = extractResponseText(responseText)
        try {
            json.decodeFromString<T>(cleaned)
        } catch (e: Exception) {
            throw GeminiApiException("AI JSON 응답 파싱 실패: ${e.message}", cause = e)
        }
    }

    private suspend inline fun <reified T> requestJson(
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.4,
        overrideApiKey: String? = null,
        overrideModel: String? = null
    ): T = requestJson(
        systemPrompt = systemPrompt,
        contents = listOf(ContentObj(role = "user", parts = listOf(PartObj(text = userPrompt)))),
        temperature = temperature,
        overrideApiKey = overrideApiKey,
        overrideModel = overrideModel
    )

    suspend fun listAvailableModels(overrideApiKey: String? = null): List<GeminiModelInfo> = withContext(Dispatchers.IO) {
        val apiKey = if (overrideApiKey != null) overrideApiKey.trim() else settingsRepository.getApiKey()
        if (apiKey.isBlank()) {
            throw GeminiApiException("먼저 Gemini API 키를 입력해 주세요.", httpCode = 401)
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models".toHttpUrl()
            .newBuilder()
            .addQueryParameter("pageSize", "100")
            .build()

        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .get()
            .build()

        val responseText = executeWithRetry(request, maxRetries = 1)
        val parsed = try {
            json.decodeFromString<ModelsListResponse>(responseText)
        } catch (e: Exception) {
            throw GeminiApiException("모델 목록 응답 파싱 실패: ${e.message}", cause = e)
        }
        parsed.models.orEmpty()
            .filter { item ->
                val id = item.name.removePrefix("models/")
                "generateContent" in item.supportedGenerationMethods &&
                    id.startsWith("gemini") &&
                    !id.contains("embedding") &&
                    !id.contains("tts") &&
                    !id.contains("image") &&
                    !id.contains("audio") &&
                    !id.contains("robotics")
            }
            .map { item ->
                val id = item.name.removePrefix("models/")
                GeminiModelInfo(
                    id = id,
                    displayName = item.displayName.ifBlank { id },
                    description = item.description
                )
            }
            .sortedWith(
                compareByDescending<GeminiModelInfo> { it.id.contains("flash") }
                    .thenByDescending { it.id }
            )
    }

    suspend fun testConnection(overrideApiKey: String? = null, overrideModel: String? = null): String {
        val res = requestJson<PingDto>(
            systemPrompt = "Return valid JSON {\"status\":\"ok\",\"message\":\"연결 성공\"}",
            userPrompt = "Ping",
            overrideApiKey = overrideApiKey,
            overrideModel = overrideModel
        )
        return res.message.ifBlank { "Gemini API 연결 성공!" }
    }

    suspend fun onboardingChat(history: List<ChatMessageDto>): OnboardingReplyDto {
        val system = """
            당신은 개인 맞춤 모바일 학습 앱 'LvUp Me'의 친절하고 명쾌한 학습 설계 AI 튜터입니다.
            사용자와 짧은 한국어 대화를 통해 1) 배우고 싶은 과목(예: 영어, SQL, 파이썬, 경제학 등), 2) 구체적인 상세 분야/목표(예: 비즈니스 영단어, SQL JOIN과 서브쿼리 등)를 확정하세요.
            보통 2~3턴 안에 구체화되면 readyForLevelTest=true로 설정하고 proposedSubject, proposedSubTopic, goalSummary를 채우세요.
            어학 과목(영어, 일본어, 중국어 등)이면 suggestedTtsEnabled=true 및 적절한 BCP-47 locale(예: en-US, ja-JP, zh-CN)을 제안하세요.
            반드시 아래 JSON 스키마만 출력하세요:
            {
              "assistantReply": "한국어 응답",
              "readyForLevelTest": false,
              "proposedSubject": "",
              "proposedSubTopic": "",
              "goalSummary": "",
              "suggestedTtsEnabled": false,
              "suggestedTtsLocale": "en-US"
            }
        """.trimIndent()

        // Use official multi-turn Gemini contents roles to avoid prompt injection
        val contents = history.map { msg ->
            ContentObj(
                role = if (msg.role == "user") "user" else "model",
                parts = listOf(PartObj(text = msg.content))
            )
        }
        return requestJson(systemPrompt = system, contents = contents, temperature = 0.6)
    }

    private fun normalizeQuestions(questions: List<LevelTestQuestionDto>): List<LevelTestQuestionDto> {
        return questions
            .filter { it.prompt.isNotBlank() && it.answerText.isNotBlank() }
            .mapIndexed { idx, q ->
                val rawAns = q.answerText.trim()
                val rawChoices = q.choices.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                val resolvedAnsAndChoices = if (q.type != QuestionType.SHORT_ANSWER && rawChoices.isNotEmpty()) {
                    resolveMultipleChoiceOptions(rawChoices, rawAns)
                } else {
                    rawAns to emptyList()
                }
                val finalAns = resolvedAnsAndChoices.first
                val finalChoices = resolvedAnsAndChoices.second
                val cleanType = if (q.type == QuestionType.SHORT_ANSWER || finalChoices.size < 2) {
                    QuestionType.SHORT_ANSWER
                } else {
                    QuestionType.MULTIPLE_CHOICE
                }

                q.copy(
                    id = if (q.id > 0) q.id else idx + 1,
                    type = cleanType,
                    prompt = q.prompt.trim(),
                    choices = if (cleanType == QuestionType.MULTIPLE_CHOICE) finalChoices else emptyList(),
                    answerText = finalAns,
                    acceptedAnswers = (q.acceptedAnswers + finalAns + rawAns)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                )
            }
    }

    companion object {
        private val LETTER_ONLY_MAP = mapOf("A" to 0, "B" to 1, "C" to 2, "D" to 3)
        private val DIGIT_INDEX_MAP = mapOf("1" to 0, "2" to 1, "3" to 2, "4" to 3)
        private val NUMERIC_LITERAL_REGEX = Regex("^-?\\d+(?:[.,]\\d+)?$")

        /**
         * Reconciles AI-generated MC choices against [rawAnswer] while preserving intentional
         * case-sensitive distractors (e.g. ["FOO", "foo"]) and numeric choices (e.g. ["1.0", "2.0"]).
         */
        fun resolveMultipleChoiceOptions(rawChoices: List<String>, rawAnswer: String): Pair<String, List<String>> {
            val ans = rawAnswer.trim()
            val exactDistinct = rawChoices.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (exactDistinct.isEmpty()) return ans to emptyList()

            // 1a. Exact match already in choices
            if (ans in exactDistinct) {
                return ans to exactDistinct
            }

            // 1b. Case-insensitive match ONLY when unambiguous (single matching choice, so ["FOO", "foo"] isn't collapsed)
            val caseMatches = exactDistinct.filter { it.equals(ans, ignoreCase = true) }
            if (caseMatches.size == 1) {
                return caseMatches.first() to exactDistinct
            }

            // 2a. Letter index ("A".."D") when choices themselves are not single letters
            val normalizedKey = ans.uppercase().removeSuffix(".").removeSuffix(")")
            val letterIdx = LETTER_ONLY_MAP[normalizedKey]
            if (letterIdx != null && letterIdx in exactDistinct.indices && exactDistinct.all { it.length > 1 }) {
                return exactDistinct[letterIdx] to exactDistinct
            }

            // 2b. Numeric index ("1".."4") ONLY when choices are non-numeric prose/phrases
            val digitIdx = DIGIT_INDEX_MAP[normalizedKey]
            if (digitIdx != null &&
                digitIdx in exactDistinct.indices &&
                exactDistinct.none { NUMERIC_LITERAL_REGEX.matches(it) }
            ) {
                return exactDistinct[digitIdx] to exactDistinct
            }

            // 3. Choice has leading label with mandatory whitespace (e.g. "A. LEFT JOIN" vs "LEFT JOIN", never "1.0")
            val strippedPrefixMatch = exactDistinct.firstOrNull { choice ->
                val stripped = choice.replace(Regex("^[A-Da-d1-4][.)]\\s+"), "")
                stripped != choice && stripped.equals(ans, ignoreCase = true)
            }
            if (strippedPrefixMatch != null) {
                return strippedPrefixMatch to exactDistinct
            }

            // 4. Answer genuinely missing from choices -> include answer alongside up to 3 distractors
            val merged = (exactDistinct.take(3) + ans).distinct()
            return ans to merged
        }
    }

    suspend fun generateLevelTest(subject: String, subTopic: String, goalSummary: String): LevelTestDto {
        val system = """
            당신은 '$subject - $subTopic' 분야의 수준 진단 출제 위원입니다.
            사용자의 현재 수준을 정확히 파악할 수 있도록 기초~중급~심화 난이도를 고르게 섞어 총 6문제를 출제하세요.
            규칙:
            - 객관식(MULTIPLE_CHOICE) 4문제 + 단답형 주관식(SHORT_ANSWER) 2문제.
            - 객관식 choices는 정확히 4개, answerText는 choices 중 하나와 완전히 일치.
            - 주관식 answerText는 반드시 3단어 이내(최대 3단어)로 제한하고, acceptedAnswers에 띄어쓰기/동의어/대소문자 변형을 포함.
            - 한국어로 설명하되 원어/코드/문법 용어는 정확히 표기.
            JSON 스키마:
            {
              "introMessage": "수준 테스트 안내 한 줄",
              "questions": [
                {
                  "id": 1,
                  "type": "MULTIPLE_CHOICE",
                  "prompt": "질문",
                  "choices": ["보기1","보기2","보기3","보기4"],
                  "answerText": "보기1",
                  "acceptedAnswers": ["보기1"],
                  "explanation": "간결한 해설"
                }
              ]
            }
        """.trimIndent()
        val raw = requestJson<LevelTestDto>(
            systemPrompt = system,
            userPrompt = "과목: $subject\n상세 분야: $subTopic\n학습 목표: $goalSummary"
        )
        return raw.copy(questions = normalizeQuestions(raw.questions))
    }

    suspend fun evaluateLevelAndBuildCurriculum(
        subject: String,
        subTopic: String,
        goalSummary: String,
        resultsSummary: String
    ): LevelEvaluationDto {
        val system = """
            당신은 '$subject - $subTopic' 전문 AI 튜터입니다.
            사용자의 수준 테스트 결과를 분석해 수준(예: 입문, 초급, 초중급, 중급, 중상급, 고급)을 판정하고,
            모바일 고반복 학습에 적합한 5~7개 단원의 체계적인 단계별 커리큘럼을 생성하세요.
            JSON 스키마:
            {
              "assessedLevel": "초중급",
              "feedback": "강점과 보완점을 포함한 2~3문장 진단 피드백",
              "units": [
                { "orderIndex": 1, "title": "단원 제목", "description": "이 단원에서 익힐 핵심 내용 한 줄" }
              ]
            }
        """.trimIndent()
        return requestJson(
            systemPrompt = system,
            userPrompt = "과목: $subject\n상세: $subTopic\n목표: $goalSummary\n테스트 결과:\n$resultsSummary"
        )
    }

    suspend fun generateNextStageCurriculum(
        subject: String,
        subTopic: String,
        goalSummary: String,
        currentLevel: String,
        completedUnitTitles: List<String>,
        weakTopics: List<String>,
        startOrderIndex: Int,
        unitCount: Int = 5
    ): CurriculumExpansionDto {
        val completedText = completedUnitTitles.joinToString("\n") { "- $it" }.ifBlank { "없음" }
        val weakText = weakTopics.take(10).joinToString(", ").ifBlank { "없음" }
        val system = """
            당신은 '$subject - $subTopic' 전문 AI 커리큘럼 설계자입니다.
            사용자가 현재 수준('$currentLevel')의 모든 단원을 성공적으로 완료했습니다!
            이제 이전 단원들과 절대 중복되지 않는 **다음 상위 단계의 심화 커리큘럼 ${unitCount}~${unitCount + 1}개 단원**을 이어서 설계하세요.
            규칙:
            1. nextLevel은 현재 수준('$currentLevel')보다 자연스럽게 한 단계 높은 수준명을 제시하세요(예: 입문→초급→초중급→중급→중상급→고급→마스터→실무 심화). 이미 고급/마스터라면 '마스터 심화' 또는 '실무 마스터'처럼 한 단계 더 발전된 명칭을 사용하세요.
            2. orderIndex는 반드시 ${startOrderIndex}부터 1씩 증가시켜 부여하세요.
            3. 이미 완료한 단원 주제와 겹치지 않는 새로운 심화·실전·확장 주제를 다루되, 취약 개념이 있다면 초반 단원에 자연스럽게 보강 관점을 녹여주세요.
            4. summaryMessage는 레벨업을 축하하고 새 단계에서 무엇을 배우게 될지 1~2문장으로 격려하세요.
            JSON 스키마:
            {
              "nextLevel": "중급",
              "summaryMessage": "축하와 다음 단계 학습 방향 안내 1~2문장",
              "units": [
                { "orderIndex": $startOrderIndex, "title": "새 단원 제목", "description": "이 단원에서 익힐 핵심 내용 한 줄" }
              ]
            }
        """.trimIndent()
        return requestJson(
            systemPrompt = system,
            userPrompt = "과목: $subject ($subTopic)\n학습 목표: $goalSummary\n현재 수준: $currentLevel\n완료한 기존 단원:\n$completedText\n취약 개념: $weakText",
            temperature = 0.5
        )
    }

    suspend fun curriculumRevisionChat(
        subjectName: String,
        currentSubTopic: String,
        currentGoalSummary: String,
        currentLevel: String,
        completedUnitTitles: List<String>,
        remainingUnitTitles: List<String>,
        weakTopics: List<String>,
        startOrderIndex: Int,
        history: List<ChatMessageDto>
    ): CurriculumRevisionReplyDto {
        val completedText = completedUnitTitles.joinToString("\n") { "- $it" }.ifBlank { "없음 (아직 완료한 단원 없음)" }
        val remainingText = remainingUnitTitles.joinToString("\n") { "- $it" }.ifBlank { "없음 (기존 단원을 모두 완료하여 새 단원 추가 가능)" }
        val weakText = weakTopics.take(10).joinToString(", ").ifBlank { "없음" }
        val system = """
            당신은 모바일 학습 앱 'LvUp Me'의 전문 AI 커리큘럼 재설계 튜터입니다.
            사용자와 한국어로 대화하며 '$subjectName' 과목의 **남은 미완료 단원들(${startOrderIndex}단원부터)**을 사용자의 요청에 맞게 수정·재구성하세요.

            [현재 과목 상태]
            - 과목명: $subjectName
            - 현재 상세 분야: $currentSubTopic
            - 현재 학습 목표: $currentGoalSummary
            - 현재 수준: $currentLevel
            - 이미 완료한 단원 (절대 삭제/변경되지 않고 그대로 보존됨):
            $completedText
            - 현재 남은 미완료 단원 (${startOrderIndex}단원부터 재구성 대상):
            $remainingText
            - 학습자의 취약 개념: $weakText

            [핵심 설계 규칙]
            1. 이미 완료한 단원들은 기기에 그대로 유지됩니다. 따라서 remainingUnits에는 반드시 **${startOrderIndex}단원부터 시작하는 남은 단원들만** 넣으세요(orderIndex는 ${startOrderIndex}부터 1씩 순차 증가).
            2. **최대 단원 수 유연 확장 가능**: 기존 남은 단원 수(${remainingUnitTitles.size}개)에 제한받지 마세요! 사용자가 단원을 더 세분화하거나 추가 주제를 원하거나, 학습 목표 달성을 위해 더 많은 단원이 적합하다고 판단되면 **남은 단원 수를 자유롭게 늘려(예: 5~15개까지) 전체 커리큘럼 최대 단원 수를 확장**할 수 있습니다(반대로 핵심 압축을 요청하면 줄일 수도 있음).
            3. 이미 완료한 단원 제목과 중복되지 않도록 구성하세요.
            4. 사용자의 요청이 구체적이면 첫 응답부터 즉시 readyToApply=true로 설정하고 완성도 높은 remainingUnits 초안을 함께 제시하세요. 요청이 모호할 때만 readyToApply=false로 짧게 질문하세요. 이후 사용자가 추가 수정을 요청하면 피드백을 반영해 remainingUnits를 다시 갱신하세요.
            5. 상세 분야나 난이도 변경 요청이 있으면 updatedSubTopic, updatedGoalSummary, updatedLevel에 반영하고, 별도 변경이 없으면 현재 값을 유지하세요.

            반드시 아래 JSON 스키마만 출력하세요:
            {
              "assistantReply": "친절한 한국어 안내 및 개편 포인트 설명",
              "readyToApply": true,
              "updatedSubTopic": "$currentSubTopic",
              "updatedGoalSummary": "$currentGoalSummary",
              "updatedLevel": "$currentLevel",
              "changeSummary": "이번 커리큘럼 재구성 핵심 요약 한 줄",
              "remainingUnits": [
                { "orderIndex": $startOrderIndex, "title": "새 단원 제목", "description": "이 단원에서 익힐 핵심 내용 한 줄" }
              ]
            }
        """.trimIndent()

        val contents = history.map { msg ->
            ContentObj(
                role = if (msg.role == "user") "user" else "model",
                parts = listOf(PartObj(text = msg.content))
            )
        }
        return requestJson(systemPrompt = system, contents = contents, temperature = 0.55)
    }

    suspend fun generateUnitContentBatch(
        subject: String,
        subTopic: String,
        userLevel: String,
        unitTitle: String,
        unitDescription: String,
        count: Int,
        existingTitles: List<String> = emptyList()
    ): UnitContentBatchDto {
        val avoid = if (existingTitles.isEmpty()) "없음" else existingTitles.joinToString(", ")
        val system = """
            당신은 모바일 저용량·고반복 마이크로 러닝 콘텐츠 제작자입니다.
            주어진 단원에 대해 정확히 ${count}개의 핵심 개념(마이크로 레슨 카드)과 각 개념별 퀴즈 2종(객관식 1 + 3단어 이하 주관식 1)을 생성하세요.
            핵심 규칙:
            1. microSummary는 홈 위젯/잠금화면에서 한눈에 읽히도록 1~2줄(70자 이내)로 핵심만 압축.
            2. detailExplanation은 개념의 이유와 활용법을 명확히 2~4줄 설명.
            3. exampleText는 짧은 실전 예문 또는 짧은 코드/쿼리 예시(예: 영어 예문, SQL JOIN 쿼리).
            4. ttsText는 발음을 들려줄 원문 단어/짧은 문장 (어학 과목이 아니면 비워도 됨).
            5. multipleChoice: AI 질문 + 4개 정답 카드(choices) + 정확한 answerText + 오답 시 보여줄 간결한 wrongReason.
            6. shortAnswer: 개념 설명/해석의 빈칸 채우기 또는 설명을 보고 용어/단어 맞추기.
               **answerText는 반드시 최대 3단어 이내**로 제한! acceptedAnswers에 동의어/한영 변형 2~5개 포함.
            7. 이미 생성된 주제($avoid)와 중복되지 않게 출제.
            JSON 스키마:
            {
              "cards": [
                {
                  "title": "핵심 개념 제목 (예: resilient / LEFT JOIN)",
                  "microSummary": "위젯용 한눈에 보는 핵심 요약",
                  "detailExplanation": "자세한 설명",
                  "exampleText": "짧은 예시",
                  "ttsText": "발음용 텍스트",
                  "multipleChoice": {
                    "type": "MULTIPLE_CHOICE",
                    "prompt": "질문",
                    "choices": ["A","B","C","D"],
                    "answerText": "A",
                    "acceptedAnswers": ["A"],
                    "wrongReason": "오답 시 표시할 정답 이유"
                  },
                  "shortAnswer": {
                    "type": "SHORT_ANSWER",
                    "prompt": "3단어 이내 빈칸 또는 용어 질문",
                    "choices": [],
                    "answerText": "정답(최대 3단어)",
                    "acceptedAnswers": ["정답", "유사표현"],
                    "wrongReason": "오답 시 표시할 정답 이유"
                  }
                }
              ]
            }
        """.trimIndent()
        return requestJson(
            systemPrompt = system,
            userPrompt = "과목: $subject ($subTopic)\n학습자 수준: $userLevel\n단원: $unitTitle\n단원 설명: $unitDescription",
            temperature = 0.5
        )
    }

    suspend fun generateReinforcementCard(
        subject: String,
        subTopic: String,
        userLevel: String,
        originalTitle: String,
        originalSummary: String,
        wrongCount: Int
    ): ReinforceCardDto {
        val system = """
            사용자가 '$originalTitle' 개념을 ${wrongCount}회 틀렸습니다.
            단순 문장 암기가 아니라 진짜 이해를 돕기 위해, **완전히 새로운 예문·더 쉬운 비유·다른 각도의 질문**으로 보강 카드와 객관식/3단어 이하 주관식 문제를 1세트 생성하세요.
            shortAnswer의 answerText는 반드시 3단어 이내여야 합니다.
            JSON 스키마:
            {
              "title": "$originalTitle (약점 보강)",
              "microSummary": "더 직관적인 한 줄 요약",
              "detailExplanation": "쉬운 비유와 헷갈리기 쉬운 포인트 설명",
              "exampleText": "새로운 예문/예시",
              "ttsText": "",
              "multipleChoice": {
                "type": "MULTIPLE_CHOICE",
                "prompt": "다른 각도의 객관식 질문",
                "choices": ["A","B","C","D"],
                "answerText": "A",
                "acceptedAnswers": ["A"],
                "wrongReason": "정답 이유"
              },
              "shortAnswer": {
                "type": "SHORT_ANSWER",
                "prompt": "3단어 이내 주관식 질문",
                "choices": [],
                "answerText": "정답",
                "acceptedAnswers": ["정답"],
                "wrongReason": "정답 이유"
              }
            }
        """.trimIndent()
        return requestJson(
            systemPrompt = system,
            userPrompt = "과목: $subject ($subTopic), 수준: $userLevel\n원래 개념: $originalTitle\n원래 요약: $originalSummary",
            temperature = 0.6
        )
    }

    suspend fun gradeShortAnswer(
        subject: String,
        prompt: String,
        expectedAnswer: String,
        userAnswer: String
    ): AiGradeDto {
        val system = """
            당신은 '$subject' 채점 튜터입니다.
            사용자의 짧은 주관식 답안이 의미상 정답인지 관대하되 정확하게 판정하고, 1~2문장으로 핵심 이유를 한국어로 설명하세요.
            JSON 스키마: { "isCorrect": true, "explanation": "채점 이유" }
        """.trimIndent()
        return requestJson(
            systemPrompt = system,
            userPrompt = "문제: $prompt\n모범 답안: $expectedAnswer\n사용자 답안: $userAnswer",
            temperature = 0.2
        )
    }

    suspend fun generateMockExam(
        subject: String,
        subTopic: String,
        userLevel: String,
        coveredConcepts: List<String>,
        questionCount: Int = 10
    ): MockExamDto {
        val conceptsText = coveredConcepts.take(40).joinToString(", ")
        val mcCount = (questionCount * 7) / 10
        val saCount = questionCount - mcCount
        val system = """
            '$subject - $subTopic' ($userLevel 수준)의 종합 모의시험을 총 ${questionCount}문제 출제하세요.
            객관식(MULTIPLE_CHOICE) ${mcCount}문제 + 3단어 이내 주관식(SHORT_ANSWER) ${saCount}문제 비율을 지키세요.
            학습한 개념들을 우선 반영하되 실전 응용력을 검증하세요.
            JSON 스키마:
            {
              "title": "AI 종합 모의시험",
              "questions": [
                {
                  "id": 1,
                  "type": "MULTIPLE_CHOICE",
                  "prompt": "질문",
                  "choices": ["A","B","C","D"],
                  "answerText": "A",
                  "acceptedAnswers": ["A"],
                  "explanation": "해설"
                }
              ]
            }
        """.trimIndent()
        val raw = requestJson<MockExamDto>(
            systemPrompt = system,
            userPrompt = "다룬 핵심 개념 목록: $conceptsText",
            temperature = 0.5
        )
        return raw.copy(questions = normalizeQuestions(raw.questions))
    }

    suspend fun generateAdvancedChallengeExam(
        subject: String,
        subTopic: String,
        userLevel: String,
        unitTitle: String?,
        coveredConcepts: List<String>,
        questionCount: Int = 8
    ): MockExamDto {
        val conceptsText = coveredConcepts.take(40).joinToString(", ")
        val mcCount = (questionCount * 7) / 10
        val saCount = questionCount - mcCount
        val scopeLabel = if (!unitTitle.isNullOrBlank()) "'$unitTitle' 단원 중심" else "학습한 전체 범위"
        val system = """
            당신은 '$subject - $subTopic' ($userLevel 수준)의 심화 응용 출제 전문가입니다.
            단순 암기가 아니라 실전 시나리오 판단, 유사 개념 뉘앙스 구별, 함정/예외 상황 분석, 복수 개념의 결합 응용력을 검증하는 **심화 응용문제** 총 ${questionCount}문제를 출제하세요.
            규칙:
            - 객관식(MULTIPLE_CHOICE) ${mcCount}문제 + 3단어 이내 단답형 주관식(SHORT_ANSWER) ${saCount}문제.
            - 객관식 choices는 정확히 4개이며 매력적인 오답 보기를 포함하고, answerText는 choices 중 하나와 완전히 일치.
            - 주관식 answerText는 반드시 3단어 이내(최대 3단어)로 제한하고, acceptedAnswers에 허용 가능한 변형 표현을 포함.
            - 모든 문항의 explanation에 왜 정답이고 왜 다른 보기가 오답인지 핵심 포인트를 1~2문장으로 명확히 한국어 작성.
            JSON 스키마:
            {
              "title": "AI 심화 응용문제 풀이",
              "questions": [
                {
                  "id": 1,
                  "type": "MULTIPLE_CHOICE",
                  "prompt": "실전 상황·응용 질문",
                  "choices": ["A","B","C","D"],
                  "answerText": "A",
                  "acceptedAnswers": ["A"],
                  "explanation": "핵심 해설"
                }
              ]
            }
        """.trimIndent()
        val raw = requestJson<MockExamDto>(
            systemPrompt = system,
            userPrompt = "출제 범위: $scopeLabel\n기반 개념 목록: $conceptsText",
            temperature = 0.6
        )
        return raw.copy(questions = normalizeQuestions(raw.questions))
    }

    suspend fun generateExamFeedback(
        subject: String,
        examTitle: String,
        scorePercent: Int,
        wrongItemsSummary: String
    ): ExamFeedbackDto {
        val system = """
            시험 결과를 분석해 간결한 한국어 피드백을 JSON으로 반환하세요.
            nextActionTip은 반드시 이 앱에 실제로 존재하는 기능(단원 이론 공부, 단원 학습, 과거 단원 복습, 단원 체크포인트 시험, AI 종합 모의시험, AI 심화 응용문제 풀이, 다음 단계 커리큘럼 확장) 중 가장 적합한 다음 행동을 1줄로 추천하세요.
            JSON 스키마:
            {
              "summary": "전반적 성취 요약 (2문장)",
              "weakTopics": ["보강이 필요한 개념1", "개념2"],
              "nextActionTip": "다음 학습 추천 한 줄"
            }
        """.trimIndent()
        return requestJson(
            systemPrompt = system,
            userPrompt = "과목: $subject\n시험: $examTitle\n점수: ${scorePercent}%\n틀린 문항:\n$wrongItemsSummary",
            temperature = 0.4
        )
    }
}
