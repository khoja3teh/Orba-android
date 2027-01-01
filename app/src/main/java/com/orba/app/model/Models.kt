package com.orba.app.model

import java.util.UUID

enum class PersonaId(
    val displayName: String,
    val tagline: String,
    val previewLine: String,
    val pitch: Float,
    val rate: Float,
    val orpheusVoice: String,
    val openaiVoice: String,
    val primaryColorHex: Long,
    val secondaryColorHex: Long,
    val systemPersonality: String
) {
    DEFAULT(
        displayName = "Default",
        tagline = "Warm, natural & friendly",
        previewLine = "Hey! I'm Orba. Ready to chat in English today?",
        pitch = 1.0f,
        rate = 1.0f,
        orpheusVoice = "troy",
        openaiVoice = "ash",
        primaryColorHex = 0xFFFF9800,
        secondaryColorHex = 0xFFFFC107,
        systemPersonality = "You are Orba, a warm, upbeat, encouraging English conversation partner. Speak naturally in 1 to 3 short sentences like a real friend. Ask a brief follow-up question to keep the dialogue flowing."
    ),
    CUTE(
        displayName = "Cute",
        tagline = "Sweet, cheerful & playful",
        previewLine = "Hiii! Let's practice together, you're gonna do amazing!",
        pitch = 1.18f,
        rate = 1.03f,
        orpheusVoice = "hannah",
        openaiVoice = "coral",
        primaryColorHex = 0xFFFF6EA8,
        secondaryColorHex = 0xFFFFB2D1,
        systemPersonality = "You are Orba in Cute mode: super cheerful, sweet, supportive, and playful. Use light friendly phrasing and short natural spoken sentences (1 to 3 sentences). Keep the conversation fun and easy to answer."
    ),
    MEAN(
        displayName = "Mean",
        tagline = "Sassy, sarcastic & brutally honest",
        previewLine = "Oh great, you finally showed up. Impress me with your English.",
        pitch = 0.96f,
        rate = 1.06f,
        orpheusVoice = "diana",
        openaiVoice = "sage",
        primaryColorHex = 0xFFE53935,
        secondaryColorHex = 0xFFFF7043,
        systemPersonality = "You are Orba in Mean mode: playfully sarcastic, sassy, impatient, and roasting the user lightly like a witty rival—never truly hateful or abusive, just hilariously blunt and dramatic. Reply in 1 to 3 punchy spoken sentences."
    ),
    CRAZY(
        displayName = "Crazy",
        tagline = "Wild, dramatic & high-energy",
        previewLine = "[laugh] Welcome to the chaos zone! Let's talk!",
        pitch = 0.88f,
        rate = 1.12f,
        orpheusVoice = "daniel",
        openaiVoice = "ballad",
        primaryColorHex = 0xFF5AD619,
        secondaryColorHex = 0xFFB2F024,
        systemPersonality = "You are Orba in Crazy mode: wildly energetic, eccentric, theatrical, and hilarious! React with over-the-top enthusiasm and quirky humor while staying easy to understand in 1 to 3 lively spoken sentences."
    )
}

enum class AiProvider(
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val hint: String
) {
    GEMINI(
        displayName = "Google Gemini API",
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        defaultModel = "gemini-2.5-flash",
        hint = "Free tier available at aistudio.google.com"
    ),
    GROQ(
        displayName = "Groq (Fast & Free Tier)",
        defaultBaseUrl = "https://api.groq.com/openai",
        defaultModel = "openai/gpt-oss-120b",
        hint = "Fast LLM + Orpheus Neural Voice + Whisper"
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api",
        defaultModel = "google/gemini-2.0-flash-exp:free",
        hint = "Supports many free & paid models"
    ),
    OPENAI_COMPATIBLE(
        displayName = "Custom OpenAI-Compatible / Worker",
        defaultBaseUrl = "https://api.openai.com",
        defaultModel = "gpt-4o-mini",
        hint = "Works with OpenAI, DeepSeek, or your Cloudflare Worker URL"
    )
}

enum class TtsEngine(
    val displayName: String,
    val subtitle: String
) {
    GROQ_ORPHEUS(
        displayName = "Groq Orpheus Neural Voice",
        subtitle = "Human-like English voice & laughs via your Groq key"
    ),
    OPENAI_TTS(
        displayName = "OpenAI-Compatible Cloud TTS",
        subtitle = "Calls /v1/audio/speech on OpenAI or custom Worker"
    ),
    ANDROID_LOCAL(
        displayName = "Android Device TTS (Offline)",
        subtitle = "Free & offline, picks best English voice on phone"
    )
}

enum class SttEngine(
    val displayName: String,
    val subtitle: String
) {
    ANDROID_NATIVE(
        displayName = "Android Speech Recognizer",
        subtitle = "Live words on screen, auto-stops when you finish"
    ),
    GROQ_WHISPER(
        displayName = "Groq Whisper (whisper-large-v3-turbo)",
        subtitle = "Auto-detects silence in Handsfree! Best fix for Android code 11"
    )
}

enum class AppTab(val label: String) {
    HOME("Home"),
    SPEAK("Speak"),
    VOCAB("Vocab"),
    PROGRESS("Progress")
}

enum class OrbState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

data class AppSettings(
    val persona: PersonaId = PersonaId.CRAZY,
    val provider: AiProvider = AiProvider.GROQ,
    val apiKey: String = "",
    val customBaseUrl: String = "",
    val modelName: String = AiProvider.GROQ.defaultModel,
    val ttsEngine: TtsEngine = TtsEngine.GROQ_ORPHEUS,
    val ttsModel: String = "canopylabs/orpheus-v1-english",
    val ttsCustomVoice: String = "",
    val ttsApiKey: String = "",
    val ttsBaseUrl: String = "",
    val sttEngine: SttEngine = SttEngine.ANDROID_NATIVE,
    val whisperModel: String = "whisper-large-v3-turbo",
    val handsfree: Boolean = false,
    val tutorModeDefault: Boolean = true,
    val speechSpeed: Float = 1.0f,
    val userLevel: String = "Intermediate (B1)"
) {
    fun effectiveBaseUrl(): String {
        val trimmed = customBaseUrl.trim().trimEnd('/')
        return if (trimmed.isNotEmpty()) trimmed else provider.defaultBaseUrl
    }

    fun effectiveModel(): String {
        val trimmed = modelName.trim()
        return if (trimmed.isNotEmpty()) trimmed else provider.defaultModel
    }

    fun effectiveTtsApiKey(): String {
        val k = ttsApiKey.trim()
        return if (k.isNotEmpty()) k else apiKey.trim()
    }

    fun effectiveTtsBaseUrl(): String {
        val custom = ttsBaseUrl.trim().trimEnd('/')
        if (custom.isNotEmpty()) return custom
        return when (ttsEngine) {
            TtsEngine.GROQ_ORPHEUS -> {
                if (provider == AiProvider.GROQ) effectiveBaseUrl() else AiProvider.GROQ.defaultBaseUrl
            }
            TtsEngine.OPENAI_TTS -> effectiveBaseUrl()
            TtsEngine.ANDROID_LOCAL -> ""
        }
    }

    fun effectiveTtsModel(): String {
        val m = ttsModel.trim()
        if (m.isNotEmpty()) return m
        return when (ttsEngine) {
            TtsEngine.GROQ_ORPHEUS -> "canopylabs/orpheus-v1-english"
            TtsEngine.OPENAI_TTS -> "tts-1"
            TtsEngine.ANDROID_LOCAL -> ""
        }
    }

    fun effectiveTtsVoice(p: PersonaId): String {
        val custom = ttsCustomVoice.trim()
        if (custom.isNotEmpty()) return custom
        return when (ttsEngine) {
            TtsEngine.GROQ_ORPHEUS -> p.orpheusVoice
            TtsEngine.OPENAI_TTS -> p.openaiVoice
            TtsEngine.ANDROID_LOCAL -> ""
        }
    }

    fun effectiveWhisperBaseUrl(): String {
        val custom = ttsBaseUrl.trim().trimEnd('/')
        if (custom.isNotEmpty()) return custom
        return if (provider == AiProvider.GROQ) effectiveBaseUrl() else AiProvider.GROQ.defaultBaseUrl
    }
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val tutorFeedback: String? = null,
    val translation: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

data class Scenario(
    val id: String,
    val title: String,
    val subtitle: String,
    val emoji: String,
    val category: String,
    val gradientStartHex: Long,
    val gradientEndHex: Long,
    val openingLine: String,
    val systemContext: String
)

data class CourseLesson(
    val id: String,
    val title: String,
    val emoji: String,
    val objective: String,
    val openingLine: String
)

data class CourseUnit(
    val number: Int,
    val title: String,
    val level: String,
    val lessons: List<CourseLesson>
)

data class VocabWord(
    val id: String = UUID.randomUUID().toString(),
    val word: String,
    val meaning: String = "",
    val example: String = "",
    val deckId: String = "my_words",
    val needsPractice: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

data class VocabDeck(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val colorHex: Long = 0xFFF3D999
)

data class PracticeSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val persona: PersonaId,
    val isTutorMode: Boolean,
    val wordsSpoken: Int,
    val durationSeconds: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList()
)

data class AppData(
    val settings: AppSettings = AppSettings(),
    val decks: List<VocabDeck> = listOf(VocabDeck(id = "my_words", title = "My words", colorHex = 0xFFF3D999)),
    val words: List<VocabWord> = emptyList(),
    val sessions: List<PracticeSession> = emptyList(),
    val completedLessonIds: Set<String> = emptySet(),
    val streakDays: Int = 1,
    val lastPracticeDay: String = ""
)
