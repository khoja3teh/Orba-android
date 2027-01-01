package com.orba.app.network

import com.orba.app.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class AiReplyResult(
    val replyText: String,
    val tutorTip: String? = null
)

class AiClient {
    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(50, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val thinkBlockRegex = Regex("(?is)<think>.*?</think>")

    /**
     * Streams LLM tokens in real time and invokes [onSentenceReady] the instant each complete
     * spoken sentence arrives—so TTS synthesis starts on Sentence 1 while Sentence 2 and Tutor TIP
     * are still streaming!
     */
    suspend fun streamConversationTurn(
        settings: AppSettings,
        scenarioContext: String,
        isTutorMode: Boolean,
        history: List<ChatMessage>,
        onSentenceReady: (String) -> Unit
    ): Result<AiReplyResult> = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("API Key is empty. Open Settings and add your Groq, Gemini, or OpenRouter key.")
            )
        }

        val systemPrompt = buildStreamingSystemPrompt(settings, scenarioContext, isTutorMode)
        val processor = StreamSentenceProcessor(
            isTutorMode = isTutorMode,
            onSentenceReady = onSentenceReady
        )

        return@withContext try {
            when (settings.provider) {
                AiProvider.GEMINI -> streamGemini(settings, systemPrompt, history) { delta ->
                    processor.feed(delta)
                }
                else -> streamOpenAiCompatible(settings, systemPrompt, history) { delta ->
                    processor.feed(delta)
                }
            }
            val finalResult = processor.finish()
            if (finalResult.replyText.isBlank()) {
                throw IllegalStateException("Empty response from AI.")
            }
            Result.success(finalResult)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun explainWord(
        settings: AppSettings,
        word: String,
        sentenceContext: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) {
            return@withContext Result.success("Saved word (add API key for instant meaning & Persian translation)")
        }
        val prompt = "Give a very concise explanation (max 2 lines) for the English word \"$word\" as used in: \"$sentenceContext\". Include its Persian meaning and a tiny natural example."
        val dummyHistory = listOf(ChatMessage(isUser = true, text = prompt))
        return@withContext try {
            val raw = when (settings.provider) {
                AiProvider.GEMINI -> callGeminiSingle(settings, "You are a concise English-Persian dictionary assistant.", dummyHistory)
                else -> callOpenAiSingle(settings, "You are a concise English-Persian dictionary assistant.", dummyHistory)
            }
            Result.success(stripReasoningTags(raw).trim())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testConnection(settings: AppSettings): Result<String> = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Please enter an API Key first."))
        }
        val pingHistory = listOf(ChatMessage(isUser = true, text = "Reply with only two words: Connection OK"))
        return@withContext try {
            val reply = when (settings.provider) {
                AiProvider.GEMINI -> callGeminiSingle(settings, "Be brief.", pingHistory)
                else -> callOpenAiSingle(settings, "Be brief.", pingHistory)
            }
            val clean = stripReasoningTags(reply).trim()
            Result.success("Connected! Reply: ${clean.take(60)}")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAvailableModels(settings: AppSettings): Result<List<String>> = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Enter your API Key first to load models."))
        }
        return@withContext try {
            val base = settings.effectiveBaseUrl()
            val list = mutableListOf<String>()
            if (settings.provider == AiProvider.GEMINI) {
                val url = "$base/v1beta/models?key=${settings.apiKey.trim()}"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}: ${extractErrorMessage(body)}")
                    val arr = JSONObject(body).optJSONArray("models")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val name = arr.optJSONObject(i)?.optString("name")?.removePrefix("models/").orEmpty()
                            if (name.contains("gemini", ignoreCase = true)) list.add(name)
                        }
                    }
                }
            } else {
                val url = if (base.endsWith("/v1")) "$base/models" else "$base/v1/models"
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer ${settings.apiKey.trim()}")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}: ${extractErrorMessage(body)}")
                    val arr = JSONObject(body).optJSONArray("data")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                            if (id.isNotBlank() &&
                                !id.contains("whisper", ignoreCase = true) &&
                                !id.contains("orpheus", ignoreCase = true) &&
                                !id.contains("guard", ignoreCase = true) &&
                                !id.contains("tts", ignoreCase = true)
                            ) {
                                list.add(id)
                            }
                        }
                    }
                }
            }
            Result.success(list.distinct().sorted().take(30))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun synthesizeCloudSpeech(
        settings: AppSettings,
        text: String,
        persona: PersonaId,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        val key = settings.effectiveTtsApiKey()
        if (key.isBlank()) {
            return@withContext Result.failure(IllegalStateException("TTS API key is empty."))
        }
        val base = settings.effectiveTtsBaseUrl()
        val url = if (base.endsWith("/v1")) "$base/audio/speech" else "$base/v1/audio/speech"
        val isOrpheus = settings.ttsEngine == TtsEngine.GROQ_ORPHEUS
        val format = if (isOrpheus) "wav" else "mp3"

        val cleanInput = if (isOrpheus) {
            text.replace("*", "").trim().take(210)
        } else {
            text.replace(Regex("\\[[^\\]]+\\]"), "").replace("*", "").trim().take(500)
        }
        if (cleanInput.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Nothing to speak."))
        }

        val bodyJson = JSONObject().apply {
            put("model", settings.effectiveTtsModel())
            put("input", cleanInput)
            put("voice", settings.effectiveTtsVoice(persona))
            put("response_format", format)
        }

        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $key")
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        return@withContext try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    throw IllegalStateException("TTS HTTP ${resp.code}: ${extractErrorMessage(errBody)}")
                }
                val bytes = resp.body?.bytes()
                    ?: throw IllegalStateException("Empty audio response.")
                if (bytes.size < 200) {
                    throw IllegalStateException("Audio response too small (${bytes.size} bytes).")
                }
                outputFile.writeBytes(bytes)
                Result.success(outputFile)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun transcribeWhisper(
        settings: AppSettings,
        audioFile: File
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = settings.effectiveTtsApiKey()
        if (key.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Groq API key is required for Whisper."))
        }
        val base = settings.effectiveWhisperBaseUrl()
        val url = if (base.endsWith("/v1")) "$base/audio/transcriptions" else "$base/v1/audio/transcriptions"
        val mime = if (audioFile.name.endsWith(".wav", ignoreCase = true)) "audio/wav" else "audio/mp4"

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                audioFile.name,
                audioFile.asRequestBody(mime.toMediaType())
            )
            .addFormDataPart("model", settings.whisperModel.trim().ifEmpty { "whisper-large-v3-turbo" })
            .addFormDataPart("language", "en")
            .addFormDataPart("temperature", "0")
            .addFormDataPart("response_format", "json")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $key")
            .post(multipart)
            .build()

        return@withContext try {
            client.newCall(req).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Whisper HTTP ${resp.code}: ${extractErrorMessage(respBody)}")
                }
                val text = JSONObject(respBody).optString("text").trim()
                if (text.isBlank()) {
                    throw IllegalStateException("No speech detected in recording.")
                }
                Result.success(text)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ----------------- Real-time Sentence Splitter + <think> & ---TIP--- Parser -----------------
    private class StreamSentenceProcessor(
        private val isTutorMode: Boolean,
        private val onSentenceReady: (String) -> Unit
    ) {
        private val rawAll = StringBuilder()
        private var inThink = false
        private var inTip = false
        private var scanPos = 0

        private val spokenAll = StringBuilder()
        private val pendingSpeech = StringBuilder()
        private val tipAll = StringBuilder()
        private var emittedFirstSentence = false

        fun feed(delta: String) {
            if (delta.isEmpty()) return
            rawAll.append(delta)
            processBuffer(flushAll = false)
        }

        fun finish(): AiReplyResult {
            processBuffer(flushAll = true)
            val leftover = pendingSpeech.toString().trim()
            if (leftover.isNotEmpty()) {
                pendingSpeech.clear()
                emitCleanSentence(leftover)
            }
            val finalReply = spokenAll.toString().trim()
            val finalTip = tipAll.toString()
                .removePrefix("---TIP---")
                .removePrefix("TIP:")
                .trim()
                .takeIf { isTutorMode && it.isNotBlank() }
            return AiReplyResult(replyText = finalReply, tutorTip = finalTip)
        }

        private fun processBuffer(flushAll: Boolean) {
            while (scanPos < rawAll.length) {
                if (inThink) {
                    val closeIdx = rawAll.indexOf("</think>", scanPos, ignoreCase = true)
                    if (closeIdx >= 0) {
                        scanPos = closeIdx + "</think>".length
                        inThink = false
                    } else {
                        if (flushAll) scanPos = rawAll.length
                        return
                    }
                    continue
                }

                if (inTip) {
                    tipAll.append(rawAll.substring(scanPos))
                    scanPos = rawAll.length
                    return
                }

                val remaining = rawAll.substring(scanPos)

                // Check for <think> tag opening
                val thinkStart = remaining.indexOf("<think>", ignoreCase = true)
                if (thinkStart == 0) {
                    inThink = true
                    scanPos += "<think>".length
                    continue
                }

                // Check for ---TIP--- or \nTIP: delimiter when in Tutor Mode
                var tipIdx = -1
                var tipMarkerLen = 0
                if (isTutorMode) {
                    val d1 = remaining.indexOf("---TIP---", ignoreCase = true)
                    val d2 = remaining.indexOf("\nTIP:", ignoreCase = true)
                    if (d1 >= 0 && (d2 < 0 || d1 <= d2)) {
                        tipIdx = d1
                        tipMarkerLen = "---TIP---".length
                    } else if (d2 >= 0) {
                        tipIdx = d2
                        tipMarkerLen = "\nTIP:".length
                    }
                }

                if (tipIdx >= 0 && (thinkStart < 0 || tipIdx < thinkStart)) {
                    appendSpoken(remaining.substring(0, tipIdx))
                    scanPos += tipIdx + tipMarkerLen
                    inTip = true
                    val leftover = pendingSpeech.toString().trim()
                    if (leftover.isNotEmpty()) {
                        pendingSpeech.clear()
                        emitCleanSentence(leftover)
                    }
                    continue
                }

                if (thinkStart > 0) {
                    appendSpoken(remaining.substring(0, thinkStart))
                    scanPos += thinkStart
                    inThink = true
                    continue
                }

                // Hold a small lookahead tail so split markers ("---TIP" or "<thi") aren't leaked
                val holdTail = if (flushAll) 0 else 10
                val safeLen = remaining.length - holdTail
                if (safeLen <= 0) return

                appendSpoken(remaining.substring(0, safeLen))
                scanPos += safeLen
                if (!flushAll) return
            }
        }

        private fun appendSpoken(chunk: String) {
            if (chunk.isEmpty()) return
            pendingSpeech.append(chunk)
            extractReadySentences()
        }

        private fun extractReadySentences() {
            while (true) {
                val str = pendingSpeech.toString()
                // Find first sentence-ending punctuation followed by whitespace
                var splitAt = -1
                for (i in str.indices) {
                    val c = str[i]
                    val isEndPunct = (c == '.' || c == '!' || c == '?')
                    val hasFollowSpace = (i + 1 < str.length && str[i + 1].isWhitespace())
                    // Emit fast on first sentence (>=14 chars) so voice starts almost immediately!
                    val minLen = if (!emittedFirstSentence) 14 else 22
                    if (isEndPunct && hasFollowSpace && i + 1 >= minLen) {
                        splitAt = i + 1
                        break
                    }
                    // Also allow splitting on newline if there's meaningful text
                    if (c == '\n' && i >= minLen) {
                        splitAt = i + 1
                        break
                    }
                }
                if (splitAt < 0) break

                val sentence = str.substring(0, splitAt).trim()
                pendingSpeech.delete(0, splitAt)
                if (sentence.isNotEmpty()) {
                    emitCleanSentence(sentence)
                }
            }
        }

        private fun emitCleanSentence(sentence: String) {
            val cleaned = sentence
                .removePrefix("REPLY:")
                .removePrefix("Reply:")
                .trim()
            if (cleaned.isEmpty()) return
            if (spokenAll.isNotEmpty()) spokenAll.append(" ")
            spokenAll.append(cleaned)
            emittedFirstSentence = true
            onSentenceReady(cleaned)
        }
    }

    private fun stripReasoningTags(raw: String): String {
        return raw.replace(thinkBlockRegex, "").trim()
    }

    private fun buildStreamingSystemPrompt(
        settings: AppSettings,
        scenarioContext: String,
        isTutorMode: Boolean
    ): String {
        val sb = StringBuilder()
        sb.appendLine(settings.persona.systemPersonality)
        sb.appendLine("User English level: ${settings.userLevel}.")
        if (scenarioContext.isNotBlank()) {
            sb.appendLine("Scenario context: $scenarioContext")
        }
        sb.appendLine("CONVERSATION RULES:")
        sb.appendLine("- Talk like a real human on a voice call: quick, natural, warm, and spontaneous.")
        sb.appendLine("- Keep your spoken reply to 1 or 2 short sentences (under 150 characters total). Start with a punchy short first sentence.")
        sb.appendLine("- Never use markdown, bullet points, or emojis.")
        if (settings.ttsEngine == TtsEngine.GROQ_ORPHEUS) {
            sb.appendLine("- You may sparingly use at most ONE natural vocal cue like [chuckle] or [laugh] when it fits your persona.")
        }
        if (isTutorMode) {
            sb.appendLine("- Output your spoken reply FIRST with NO prefix. Then on a new line write exactly ---TIP--- followed by 1 very short grammar/phrasing tip (or 'Great phrasing!').")
        }
        return sb.toString()
    }

    // ----------------- Streaming OpenAI-Compatible (Groq / OpenRouter / OpenAI / Worker) -----------------
    private suspend fun streamOpenAiCompatible(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>,
        onDelta: (String) -> Unit
    ) {
        val model = settings.effectiveModel().lowercase()
        val fastEffort = when {
            model.contains("qwen") -> "none"
            model.contains("gpt-oss") || model.contains("o1") || model.contains("o3") -> "low"
            else -> null
        }

        try {
            executeOpenAiStream(settings, systemPrompt, history, fastEffort, onDelta)
        } catch (e: HttpStatusException) {
            if (e.code == 400 && fastEffort != null) {
                executeOpenAiStream(settings, systemPrompt, history, null, onDelta)
            } else {
                throw e
            }
        }
    }

    private suspend fun executeOpenAiStream(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>,
        reasoningEffort: String?,
        onDelta: (String) -> Unit
    ) {
        val base = settings.effectiveBaseUrl()
        val url = if (base.endsWith("/v1")) "$base/chat/completions" else "$base/v1/chat/completions"

        val messages = JSONArray()
        messages.put(JSONObject().apply {
            put("role", "system")
            put("content", systemPrompt)
        })
        history.takeLast(10).forEach { msg ->
            messages.put(JSONObject().apply {
                put("role", if (msg.isUser) "user" else "assistant")
                put("content", msg.text)
            })
        }

        val bodyJson = JSONObject().apply {
            put("model", settings.effectiveModel())
            put("messages", messages)
            put("temperature", 0.75)
            put("max_tokens", if (reasoningEffort != null) 380 else 680)
            put("stream", true)
            if (reasoningEffort != null) {
                put("reasoning_effort", reasoningEffort)
            }
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${settings.apiKey.trim()}")
            .header("Accept", "text/event-stream")
            .post(bodyJson.toString().toRequestBody(jsonMedia))

        if (settings.provider == AiProvider.OPENROUTER) {
            reqBuilder.header("HTTP-Referer", "https://orba.local")
            reqBuilder.header("X-Title", "Orba Language Partner")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string().orEmpty()
                throw HttpStatusException(resp.code, "HTTP ${resp.code}: ${extractErrorMessage(errBody)}")
            }
            val reader = resp.body?.charStream()?.buffered()
                ?: throw IllegalStateException("Empty stream from provider.")

            reader.use { br ->
                while (true) {
                    coroutineContext.ensureActive()
                    val line = br.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val payload = line.removePrefix("data:").trim()
                    if (payload.isEmpty()) continue
                    if (payload == "[DONE]") break

                    runCatching {
                        val obj = JSONObject(payload)
                        val deltaText = obj.optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("delta")
                            ?.optString("content")
                            .orEmpty()
                        if (deltaText.isNotEmpty()) {
                            onDelta(deltaText)
                        }
                    }
                }
            }
        }
    }

    // ----------------- Streaming Gemini (SSE) -----------------
    private suspend fun streamGemini(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>,
        onDelta: (String) -> Unit
    ) {
        val model = settings.effectiveModel()
        val tryNoThink = model.contains("2.5", ignoreCase = true)
        try {
            executeGeminiStream(settings, systemPrompt, history, disableThinking = tryNoThink, onDelta = onDelta)
        } catch (e: HttpStatusException) {
            if (e.code == 400 && tryNoThink) {
                executeGeminiStream(settings, systemPrompt, history, disableThinking = false, onDelta = onDelta)
            } else {
                throw e
            }
        }
    }

    private suspend fun executeGeminiStream(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>,
        disableThinking: Boolean,
        onDelta: (String) -> Unit
    ) {
        val base = settings.effectiveBaseUrl()
        val model = settings.effectiveModel()
        val url = "$base/v1beta/models/$model:streamGenerateContent?alt=sse&key=${settings.apiKey.trim()}"

        val contents = JSONArray()
        history.takeLast(10).forEach { msg ->
            contents.put(JSONObject().apply {
                put("role", if (msg.isUser) "user" else "model")
                put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
            })
        }

        val genConfig = JSONObject().apply {
            put("temperature", 0.75)
            put("maxOutputTokens", 420)
            if (disableThinking) {
                put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            }
        }

        val bodyJson = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            })
            put("contents", contents)
            put("generationConfig", genConfig)
        }

        val req = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string().orEmpty()
                throw HttpStatusException(resp.code, "HTTP ${resp.code}: ${extractErrorMessage(errBody)}")
            }
            val reader = resp.body?.charStream()?.buffered()
                ?: throw IllegalStateException("Empty stream from Gemini.")

            reader.use { br ->
                while (true) {
                    coroutineContext.ensureActive()
                    val line = br.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val payload = line.removePrefix("data:").trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue

                    runCatching {
                        val obj = JSONObject(payload)
                        val parts = obj.optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                        if (parts != null) {
                            for (i in 0 until parts.length()) {
                                val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                                if (t.isNotEmpty()) onDelta(t)
                            }
                        }
                    }
                }
            }
        }
    }

    // ----------------- Single-Shot Calls (Test Connection & Word Dictionary) -----------------
    private fun callGeminiSingle(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>
    ): String {
        val base = settings.effectiveBaseUrl()
        val model = settings.effectiveModel()
        val url = "$base/v1beta/models/$model:generateContent?key=${settings.apiKey.trim()}"

        val contents = JSONArray()
        history.takeLast(6).forEach { msg ->
            contents.put(JSONObject().apply {
                put("role", if (msg.isUser) "user" else "model")
                put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
            })
        }

        val bodyJson = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            })
            put("contents", contents)
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.5)
                put("maxOutputTokens", 300)
            })
        }

        val req = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw HttpStatusException(resp.code, "HTTP ${resp.code}: ${extractErrorMessage(respBody)}")
            }
            val json = JSONObject(respBody)
            return json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Empty response from Gemini.")
        }
    }

    private fun callOpenAiSingle(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>
    ): String {
        val base = settings.effectiveBaseUrl()
        val url = if (base.endsWith("/v1")) "$base/chat/completions" else "$base/v1/chat/completions"

        val messages = JSONArray()
        messages.put(JSONObject().apply {
            put("role", "system")
            put("content", systemPrompt)
        })
        history.takeLast(6).forEach { msg ->
            messages.put(JSONObject().apply {
                put("role", if (msg.isUser) "user" else "assistant")
                put("content", msg.text)
            })
        }

        val bodyJson = JSONObject().apply {
            put("model", settings.effectiveModel())
            put("messages", messages)
            put("temperature", 0.5)
            put("max_tokens", 300)
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${settings.apiKey.trim()}")
            .post(bodyJson.toString().toRequestBody(jsonMedia))

        if (settings.provider == AiProvider.OPENROUTER) {
            reqBuilder.header("HTTP-Referer", "https://orba.local")
            reqBuilder.header("X-Title", "Orba Language Partner")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw HttpStatusException(resp.code, "HTTP ${resp.code}: ${extractErrorMessage(respBody)}")
            }
            val json = JSONObject(respBody)
            return json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Empty response from provider.")
        }
    }

    private class HttpStatusException(val code: Int, message: String) : IllegalStateException(message)

    private fun extractErrorMessage(raw: String): String {
        return try {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: raw.take(220)
        } catch (_: Exception) {
            raw.take(220).ifBlank { "Unknown network error" }
        }
    }
}
