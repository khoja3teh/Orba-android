package com.orba.app.network

import com.orba.app.model.AiProvider
import com.orba.app.model.AppSettings
import com.orba.app.model.ChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AiReplyResult(
    val replyText: String,
    val tutorTip: String? = null
)

class AiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun sendConversationTurn(
        settings: AppSettings,
        scenarioContext: String,
        isTutorMode: Boolean,
        history: List<ChatMessage>
    ): Result<AiReplyResult> = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("API Key is empty. Open Settings (⚙️) and add your Gemini, Groq, or OpenRouter key.")
            )
        }

        val systemPrompt = buildSystemPrompt(settings, scenarioContext, isTutorMode)

        return@withContext try {
            val raw = when (settings.provider) {
                AiProvider.GEMINI -> callGemini(settings, systemPrompt, history)
                else -> callOpenAiCompatible(settings, systemPrompt, history)
            }
            Result.success(parseTutorAwareResponse(raw, isTutorMode))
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
            Result.success(raw.trim())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testConnection(settings: AppSettings): Result<String> = withContext(Dispatchers.IO) {
        if (settings.apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Please enter an API Key first."))
        }
        val pingHistory = listOf(ChatMessage(isUser = true, text = "Say 'Connection OK!' in 2 words."))
        return@withContext try {
            val reply = when (settings.provider) {
                AiProvider.GEMINI -> callGemini(settings, "Be brief.", pingHistory)
                else -> callOpenAiCompatible(settings, "Be brief.", pingHistory)
            }
            Result.success("Connected! Reply: ${reply.trim().take(60)}")
        } catch (e: Exception) {
            Result.failure(e)
        }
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
        sb.appendLine("- Never use markdown asterisks, bullet lists, or emojis in the spoken reply.")
        sb.appendLine("- Keep replies conversational, natural, and short (1-3 sentences) so they sound great when read aloud.")
        if (isTutorMode) {
            sb.appendLine("- Format your output EXACTLY in two sections:")
            sb.appendLine("REPLY: <your in-character spoken reply>")
            sb.appendLine("TIP: <if the user's last English message had a grammar/wording mistake or could sound more natural, write 1 short friendly tip + better phrasing. If it was already natural, write 'Great phrasing!'>")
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
        val base = settings.effectiveBaseUrl()
        val model = settings.effectiveModel()
        val url = "$base/v1beta/models/$model:generateContent?key=${settings.apiKey.trim()}"

        val contents = JSONArray()
        history.takeLast(14).forEach { msg ->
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
                put("temperature", 0.8)
                put("maxOutputTokens", 260)
            })
        }

        val req = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(req).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = extractErrorMessage(respBody)
                throw IllegalStateException("HTTP ${resp.code}: $msg")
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
        val base = settings.effectiveBaseUrl()
        val url = if (base.endsWith("/v1")) "$base/chat/completions" else "$base/v1/chat/completions"

        val messages = JSONArray()
        messages.put(JSONObject().apply {
            put("role", "system")
            put("content", systemPrompt)
        })
        history.takeLast(14).forEach { msg ->
            messages.put(JSONObject().apply {
                put("role", if (msg.isUser) "user" else "assistant")
                put("content", msg.text)
            })
        }

        val bodyJson = JSONObject().apply {
            put("model", settings.effectiveModel())
            put("messages", messages)
            put("temperature", 0.8)
            put("max_tokens", 260)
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
                throw IllegalStateException("HTTP ${resp.code}: $msg")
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

    private fun extractErrorMessage(raw: String): String {
        return try {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: raw.take(180)
        } catch (_: Exception) {
            raw.take(180).ifBlank { "Unknown network error" }
        }
    }
}
