package com.example.ai

import com.example.data.JarvisLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

data class GeminiModelInfo(
    val id: String,
    val displayName: String
)

sealed interface GeminiError {
    data object NoApiKey : GeminiError
    data object Unauthorized : GeminiError // 401/403
    data object RateLimited : GeminiError  // 429
    data object NoInternet : GeminiError
    data object Timeout : GeminiError
    data class Http(val code: Int, val message: String) : GeminiError
}

sealed interface GeminiTurnEvent {
    data class Sentence(val text: String) : GeminiTurnEvent
    data class PartialText(val fullTextSoFar: String) : GeminiTurnEvent
    data class Complete(
        val fullText: String,
        val modelUsed: String,
        val grounded: Boolean
    ) : GeminiTurnEvent
    data class Error(val error: GeminiError) : GeminiTurnEvent
}

data class ConversationTurn(
    val role: String, // "user" or "model"
    val parts: JSONArray
)

/**
 * Pure OkHttp Gemini REST SSE client:
 * - Sends API key ONLY in `x-goog-api-key` header (never in URL, never logged).
 * - Base URL: https://generativelanguage.googleapis.com/v1beta/
 * - Loads model list from `/models`, falls back gracefully on 404.
 * - Uses low thinking level for low latency (strips field if a model rejects it).
 * - Preserves model's exact previous `parts` (including `thoughtSignature`) on functionResponse turns.
 * - Supports Google Search grounding; falls back cleanly to separate grounded `web_search` request
 *   if combining `google_search` and `functionDeclarations` is rejected.
 * - 15 s timeout + 1 retry on transient failures.
 */
class GeminiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedModels: List<GeminiModelInfo> = emptyList()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchModels(apiKey: String): Result<List<GeminiModelInfo>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalArgumentException("Missing API key"))
        val req = Request.Builder()
            .url("${BASE_URL}models")
            .header("x-goog-api-key", apiKey)
            .get()
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException("HTTP ${resp.code}"))
                }
                val json = JSONObject(body)
                val arr = json.optJSONArray("models") ?: JSONArray()
                val models = mutableListOf<GeminiModelInfo>()
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val rawName = m.optString("name") // e.g. "models/gemini-2.5-flash"
                    val id = rawName.removePrefix("models/")
                    if (!id.startsWith("gemini-")) continue
                    val methods = m.optJSONArray("supportedGenerationMethods")
                    var supportsGen = false
                    if (methods != null) {
                        for (j in 0 until methods.length()) {
                            if (methods.optString(j) == "generateContent") {
                                supportsGen = true
                                break
                            }
                        }
                    }
                    if (!supportsGen) continue
                    val display = m.optString("displayName").ifBlank { id }
                    models.add(GeminiModelInfo(id = id, displayName = display))
                }
                cachedModels = models
                Result.success(models)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testApiKey(apiKey: String, preferredModel: String): Result<String> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext Result.failure(IllegalArgumentException("Empty key"))
            val modelsRes = fetchModels(apiKey)
            if (modelsRes.isSuccess) {
                val list = modelsRes.getOrNull().orEmpty()
                val chosen = list.firstOrNull { it.id == preferredModel }?.id
                    ?: list.firstOrNull { it.id.contains("flash-lite") }?.id
                    ?: list.firstOrNull { it.id.contains("flash") }?.id
                    ?: list.firstOrNull()?.id
                return@withContext Result.success(chosen ?: preferredModel)
            }

            // Fallback: try a minimal generateContent request if models listing is restricted
            val payload = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", "Say OK.")))
                }))
            }
            val req = Request.Builder()
                .url("${BASE_URL}models/$preferredModel:generateContent")
                .header("x-goog-api-key", apiKey)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            try {
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) Result.success(preferredModel)
                    else Result.failure(IOException("HTTP ${resp.code}"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun streamConversation(
        apiKey: String,
        preferredModel: String,
        language: JarvisLanguage,
        historyTurns: List<ConversationTurn>,
        toolExecutor: suspend (name: String, args: JSONObject) -> JSONObject,
        onEvent: suspend (GeminiTurnEvent) -> Unit
    ) = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            onEvent(GeminiTurnEvent.Error(GeminiError.NoApiKey))
            return@withContext
        }

        val modelCandidates = buildModelFallbackList(preferredModel)
        var modelIdx = 0
        var activeModel = modelCandidates[modelIdx]
        var useCombinedGrounding = true
        var includeThinkingConfig = true

        // Keep last 10 turns as context
        val workingContents = JSONArray().apply {
            historyTurns.takeLast(10).forEach { turn ->
                put(JSONObject().apply {
                    put("role", turn.role)
                    put("parts", turn.parts)
                })
            }
        }

        val fullReplyBuilder = StringBuilder()
        var wasGrounded = false
        var toolRounds = 0

        while (toolRounds < 4) {
            val requestBody = buildRequestJson(
                language = language,
                contents = workingContents,
                includeFunctions = true,
                includeGoogleSearch = useCombinedGrounding,
                includeThinkingConfig = includeThinkingConfig
            )

            val result = executeStreamWithRetry(
                apiKey = apiKey,
                modelId = activeModel,
                bodyJson = requestBody,
                onTextDelta = { chunk ->
                    // Handled at sentence boundary below inside callback
                },
                onSentenceReady = { sentence ->
                    onEvent(GeminiTurnEvent.Sentence(sentence))
                },
                onAccumulated = { soFar ->
                    onEvent(GeminiTurnEvent.PartialText((fullReplyBuilder.toString() + soFar).trim()))
                }
            )

            when (result) {
                is StreamOutcome.Error -> {
                    val err = result.error
                    if (err is GeminiError.Http) {
                        when {
                            // 404: fall back to next available model from models endpoint
                            err.code == 404 -> {
                                if (cachedModels.isEmpty()) {
                                    fetchModels(apiKey)
                                    val refreshed = buildModelFallbackList(preferredModel)
                                    val next = refreshed.firstOrNull { it != activeModel && !modelCandidates.take(modelIdx + 1).contains(it) }
                                    if (next != null) {
                                        activeModel = next
                                        modelIdx++
                                        continue
                                    }
                                }
                                if (modelIdx + 1 < modelCandidates.size) {
                                    modelIdx++
                                    activeModel = modelCandidates[modelIdx]
                                    continue
                                }
                            }
                            // 400: try removing combined google_search or thinkingConfig if rejected
                            err.code == 400 && useCombinedGrounding -> {
                                useCombinedGrounding = false
                                continue
                            }
                            err.code == 400 && includeThinkingConfig -> {
                                includeThinkingConfig = false
                                continue
                            }
                        }
                    }
                    onEvent(GeminiTurnEvent.Error(err))
                    return@withContext
                }

                is StreamOutcome.Success -> {
                    if (result.grounded) wasGrounded = true
                    if (result.functionCalls.isEmpty()) {
                        fullReplyBuilder.append(result.text)
                        val finalText = fullReplyBuilder.toString().trim()
                        onEvent(GeminiTurnEvent.Complete(finalText, activeModel, wasGrounded))
                        return@withContext
                    }

                    // Preserve model's EXACT previous parts (including thoughtSignature!)
                    workingContents.put(JSONObject().apply {
                        put("role", "model")
                        put("parts", result.rawModelParts)
                    })

                    val responseParts = JSONArray()
                    for (call in result.functionCalls) {
                        val toolResult = if (call.name == "web_search") {
                            wasGrounded = true
                            val query = call.args.optString("query")
                            runGroundedSearchQuery(apiKey, activeModel, language, query)
                        } else {
                            toolExecutor(call.name, call.args)
                        }
                        responseParts.put(JSONObject().apply {
                            put("functionResponse", JSONObject().apply {
                                put("name", call.name)
                                put("response", toolResult)
                            })
                        })
                    }

                    workingContents.put(JSONObject().apply {
                        put("role", "user")
                        put("parts", responseParts)
                    })
                    toolRounds++
                }
            }
        }

        onEvent(GeminiTurnEvent.Complete(fullReplyBuilder.toString().trim(), activeModel, wasGrounded))
    }

    /**
     * Separate grounded request invoked through the `web_search` function when combined
     * Google Search + function calling is rejected by the API.
     */
    private suspend fun runGroundedSearchQuery(
        apiKey: String,
        modelId: String,
        language: JarvisLanguage,
        query: String
    ): JSONObject = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext JSONObject().put("error", "Empty search query")
        val body = buildRequestJson(
            language = language,
            contents = JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", query)))
            }),
            includeFunctions = false,
            includeGoogleSearch = true,
            includeThinkingConfig = true
        )
        val req = Request.Builder()
            .url("${BASE_URL}models/$modelId:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        return@withContext try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext JSONObject().put("error", "Search failed (HTTP ${resp.code})")
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val candidate = json.optJSONArray("candidates")?.optJSONObject(0)
                val parts = candidate?.optJSONObject("content")?.optJSONArray("parts")
                val text = buildString {
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                            if (t.isNotEmpty()) append(t)
                        }
                    }
                }.trim()
                JSONObject().put("result", text.ifBlank { "No live search result found." })
            }
        } catch (_: Exception) {
            JSONObject().put("error", "Network error during web search")
        }
    }

    private data class ParsedFunctionCall(val name: String, val args: JSONObject)

    private sealed interface StreamOutcome {
        data class Success(
            val text: String,
            val rawModelParts: JSONArray,
            val functionCalls: List<ParsedFunctionCall>,
            val grounded: Boolean
        ) : StreamOutcome

        data class Error(val error: GeminiError) : StreamOutcome
    }

    private suspend fun executeStreamWithRetry(
        apiKey: String,
        modelId: String,
        bodyJson: JSONObject,
        onTextDelta: suspend (String) -> Unit,
        onSentenceReady: suspend (String) -> Unit,
        onAccumulated: suspend (String) -> Unit
    ): StreamOutcome {
        var attempt = 0
        while (attempt < 2) {
            val outcome = executeStreamOnce(
                apiKey = apiKey,
                modelId = modelId,
                bodyJson = bodyJson,
                onTextDelta = onTextDelta,
                onSentenceReady = onSentenceReady,
                onAccumulated = onAccumulated
            )
            if (outcome is StreamOutcome.Success) return outcome
            val err = (outcome as StreamOutcome.Error).error
            val retryable = err is GeminiError.Timeout || (err is GeminiError.Http && err.code >= 500)
            if (!retryable || attempt == 1) return outcome
            attempt++
        }
        return StreamOutcome.Error(GeminiError.Timeout)
    }

    private suspend fun executeStreamOnce(
        apiKey: String,
        modelId: String,
        bodyJson: JSONObject,
        onTextDelta: suspend (String) -> Unit,
        onSentenceReady: suspend (String) -> Unit,
        onAccumulated: suspend (String) -> Unit
    ): StreamOutcome {
        val url = "${BASE_URL}models/$modelId:streamGenerateContent?alt=sse"
        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .header("Accept", "text/event-stream")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string().orEmpty().take(240)
                    return StreamOutcome.Error(
                        when (resp.code) {
                            401, 403 -> GeminiError.Unauthorized
                            429 -> GeminiError.RateLimited
                            else -> GeminiError.Http(resp.code, errText)
                        }
                    )
                }

                val source = resp.body?.source()
                    ?: return StreamOutcome.Error(GeminiError.Http(500, "Empty stream"))

                val accumulatedText = StringBuilder()
                val sentenceBuffer = StringBuilder()
                val rawModelParts = JSONArray()
                val functionCalls = mutableListOf<ParsedFunctionCall>()
                var grounded = false

                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue

                    val chunkJson = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val candidates = chunkJson.optJSONArray("candidates") ?: continue
                    val first = candidates.optJSONObject(0) ?: continue

                    if (first.has("groundingMetadata")) grounded = true

                    val content = first.optJSONObject("content") ?: continue
                    val parts = content.optJSONArray("parts") ?: continue

                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        // Keep exact part object verbatim (preserves thoughtSignature!)
                        rawModelParts.put(JSONObject(part.toString()))

                        if (part.has("functionCall")) {
                            val fc = part.optJSONObject("functionCall") ?: continue
                            val name = fc.optString("name")
                            val args = fc.optJSONObject("args") ?: JSONObject()
                            if (name.isNotBlank()) {
                                functionCalls.add(ParsedFunctionCall(name, args))
                            }
                        } else if (part.optBoolean("thought", false)) {
                            // Never speak internal reasoning thoughts
                            continue
                        } else if (part.has("text")) {
                            val delta = part.optString("text")
                            if (delta.isNotEmpty()) {
                                onTextDelta(delta)
                                accumulatedText.append(delta)
                                sentenceBuffer.append(delta)
                                onAccumulated(accumulatedText.toString())

                                // Emit complete sentences immediately for ultra-fast TTS startup
                                val flushed = drainCompleteSentences(sentenceBuffer)
                                for (s in flushed) {
                                    onSentenceReady(s)
                                }
                            }
                        }
                    }
                }

                // Emit any remaining trailing text as the last spoken sentence
                val tail = sentenceBuffer.toString().trim()
                if (tail.isNotEmpty() && functionCalls.isEmpty()) {
                    onSentenceReady(tail)
                }

                StreamOutcome.Success(
                    text = accumulatedText.toString(),
                    rawModelParts = rawModelParts,
                    functionCalls = functionCalls,
                    grounded = grounded
                )
            }
        } catch (_: UnknownHostException) {
            StreamOutcome.Error(GeminiError.NoInternet)
        } catch (_: SocketTimeoutException) {
            StreamOutcome.Error(GeminiError.Timeout)
        } catch (e: IOException) {
            StreamOutcome.Error(
                if (e.message?.contains("timeout", ignoreCase = true) == true) GeminiError.Timeout
                else GeminiError.NoInternet
            )
        }
    }

    private fun buildRequestJson(
        language: JarvisLanguage,
        contents: JSONArray,
        includeFunctions: Boolean,
        includeGoogleSearch: Boolean,
        includeThinkingConfig: Boolean
    ): JSONObject {
        val systemText = buildString {
            append(
                "You are JARVIS, a fast, polite voice assistant. Reply in the selected language in 1–3 short spoken sentences unless the user asks for detail. No markdown or emojis. If you are not sure, say so. Never invent facts or claim an action happened unless the tool confirms it."
            )
            append("\nSelected reply language: ${language.englishName} (${language.bcp47}). ")
            append("Always respond in ${language.nativeName} / ${language.englishName} script matching the selected language. Understand mixed Telugu-English and Hindi-English speech.")
        }

        return JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemText)))
            })
            put("contents", contents)

            val tools = JSONArray()
            if (includeFunctions) {
                tools.put(JSONObject().put("functionDeclarations", GeminiTools.buildFunctionDeclarations()))
            }
            if (includeGoogleSearch) {
                tools.put(JSONObject().put("google_search", JSONObject()))
            }
            if (tools.length() > 0) {
                put("tools", tools)
            }

            if (includeThinkingConfig) {
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.5)
                    put("thinkingConfig", JSONObject().apply {
                        put("thinkingLevel", "low")
                    })
                })
            } else {
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.5)
                })
            }
        }
    }

    private fun buildModelFallbackList(preferred: String): List<String> {
        val defaults = listOf(
            preferred,
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash",
            "gemini-2.5-flash-lite",
            "gemini-2.5-flash"
        )
        val fromApi = cachedModels
            .sortedByDescending { it.id.contains("flash-lite") || it.id.contains("flash") }
            .map { it.id }
        return (defaults + fromApi).distinct()
    }

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/"

        /**
         * Splits complete sentences out of a streaming buffer (supports English `.!?` and Devanagari `।`).
         */
        fun drainCompleteSentences(buffer: StringBuilder): List<String> {
            val result = mutableListOf<String>()
            val regex = Regex("(.+?[.!?।])(?:\\s+|$)")
            while (true) {
                val match = regex.find(buffer) ?: break
                if (match.range.first != 0) break
                val sentence = match.groupValues[1].trim()
                if (sentence.length >= 2) {
                    result.add(sentence)
                }
                buffer.delete(0, match.range.last + 1)
            }
            return result
        }
    }
}
