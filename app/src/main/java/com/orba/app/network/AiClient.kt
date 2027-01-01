package com.orba.app.network

import com.orba.app.model.*
import kotlinx.coroutines.Dispatchers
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

data class AiReplyResult(
    val replyText: String,
    val tutorTip: String? = null
)

class AiClient {
    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val thinkBlockRegex = Regex("(?is)<think>.*?</think>")

    suspend fun sendConversationTurn(
        settings: AppSettings,
        scenarioContext: String,
        isTutorMode: Boolean,
        history: List<ChatMessage>
    ): Result<AiReplyResult> = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("API Key is empty. Open Settings and add your Groq, Gemini, or OpenRouter key.")
            )
        }

        val systemPrompt = buildSystemPrompt(settings, scenarioContext, isTutorMode)

        return@withContext try {
            val raw = when (settings.provider) {
                AiProvider.GEMINI -> callGemini(settings, systemPrompt, history)
                else -> callOpenAiCompatible(settings, systemPrompt, history)
            }
            val noThink = stripReasoningTags(raw)
            Result.success(parseTutorAwareResponse(noThink, isTutorMode))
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
                AiProvider.GEMINI -> callGemini(settings, "You are a concise English-Persian dictionary assistant.", dummyHistory)
                else -> callOpenAiCompatible(settings, "You are a concise English-Persian dictionary assistant.", dummyHistory)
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
                AiProvider.GEMINI -> callGemini(settings, "Be brief.", pingHistory)
                else -> callOpenAiCompatible(settings, "Be brief.", pingHistory)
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
            text.replace("*", "").trim().take(220)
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

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                audioFile.name,
                audioFile.asRequestBody("audio/mp4".toMediaType())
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

    private fun stripReasoningTags(raw: String): String {
        return raw.replace(thinkBlockRegex, "").trim()
    }

    private fun buildSystemPrompt(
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
        sb.appendLine("IMPORTANT RULES:")
        sb.appendLine("- Respond immediately without overthinking. Never use markdown, bullet lists, or emojis.")
        sb.appendLine("- Keep spoken replies super crisp and natural: 1 to 2 short sentences (under 155 characters) for instant voice playback.")
        if (settings.ttsEngine == TtsEngine.GROQ_ORPHEUS) {
            sb.appendLine("- Optionally include at most ONE short vocal tag like [chuckle] or [laugh] when it truly fits your persona.")
        }
        if (isTutorMode) {
            sb.appendLine("- Format output in exactly two lines:")
            sb.appendLine("REPLY: <your in-character spoken reply>")
            sb.appendLine("TIP: <1 short grammar/phrasing tip if needed, or 'Great phrasing!'>")
        }
        return sb.toString()
    }

    private fun parseTutorAwareResponse(raw: String, isTutorMode: Boolean): AiReplyResult {
        val cleaned = raw.trim()
        if (!isTutorMode) return AiReplyResult(replyText = cleaned, tutorTip = null)

        val replyRegex = Regex("(?is)REPLY:\\s*(.*?)(?=\\n\\s*TIP:|\\z)")
        val tipRegex = Regex("(?is)TIP:\\s*(.*)")

        val replyMatch = replyRegex.find(cleaned)?.groupValues?.get(1)?.trim()
        val tipMatch = tipRegex.find(cleaned)?.groupValues?.get(1)?.trim()

        return if (!replyMatch.isNullOrBlank()) {
            AiReplyResult(
                replyText = replyMatch,
                tutorTip = tipMatch?.takeIf { it.isNotBlank() }
            )
        } else {
            AiReplyResult(replyText = cleaned, tutorTip = null)
        }
    }

    private fun callGemini(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>
    ): String {
        val model = settings.effectiveModel()
        val tryNoThink = model.contains("2.5", ignoreCase = true)
        return try {
            executeGeminiRequest(settings, systemPrompt, history, disableThinking = tryNoThink)
        } catch (e: HttpStatusException) {
            if (e.code == 400 && tryNoThink) {
                executeGeminiRequest(settings, systemPrompt, history, disableThinking = false)
            } else {
                throw e
            }
        }
    }

    private fun executeGeminiRequest(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>,
        disableThinking: Boolean
    ): String {
        val base = settings.effectiveBaseUrl()
        val model = settings.effectiveModel()
        val url = "$base/v1beta/models/$model:generateContent?key=${settings.apiKey.trim()}"

        val contents = JSONArray()
        history.takeLast(10).forEach { msg ->
            contents.put(JSONObject().apply {
                put("role", if (msg.isUser) "user" else "model")
                put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
            })
        }

        val genConfig = JSONObject().apply {
            put("temperature", 0.75)
            put("maxOutputTokens", 450)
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
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = extractErrorMessage(respBody)
                throw HttpStatusException(resp.code, "HTTP ${resp.code}: $msg")
            }
            val json = JSONObject(respBody)
            val candidates = json.optJSONArray("candidates")
            val text = candidates?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
            if (text.isNullOrBlank()) {
                throw IllegalStateException("Empty response from Gemini.")
            }
            return text
        }
    }

    private fun callOpenAiCompatible(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>
    ): String {
        val model = settings.effectiveModel().lowercase()
        val fastEffort = when {
            model.contains("qwen") -> "none"
            model.contains("gpt-oss") || model.contains("o1") || model.contains("o3") -> "low"
            else -> null
        }

        return try {
            executeOpenAiRequest(settings, systemPrompt, history, reasoningEffort = fastEffort)
        } catch (e: HttpStatusException) {
            // Safe fallback if a model/provider rejects reasoning_effort parameter
            if (e.code == 400 && fastEffort != null) {
                executeOpenAiRequest(settings, systemPrompt, history, reasoningEffort = null)
            } else {
                throw e
            }
        }
    }

    private fun executeOpenAiRequest(
        settings: AppSettings,
        systemPrompt: String,
        history: List<ChatMessage>,
        reasoningEffort: String?
    ): String {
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
            put("max_tokens", if (reasoningEffort != null) 420 else 760)
            if (reasoningEffort != null) {
                put("reasoning_effort", reasoningEffort)
            }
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
                val msg = extractErrorMessage(respBody)
                throw HttpStatusException(resp.code, "HTTP ${resp.code}: $msg")
            }
            val json = JSONObject(respBody)
            val text = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
            if (text.isNullOrBlank()) {
                throw IllegalStateException("Empty response from provider.")
            }
            return text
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
