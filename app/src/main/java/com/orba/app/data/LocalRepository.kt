package com.orba.app.data

import android.content.Context
import com.orba.app.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class LocalRepository(context: Context) {
    private val dataFile = File(context.filesDir, "orba_data_v1.json")

    fun load(): AppData {
        if (!dataFile.exists()) return AppData()
        return try {
            deserialize(dataFile.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            AppData()
        }
    }

    fun save(data: AppData) {
        try {
            dataFile.writeText(serialize(data, includeApiKey = true), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    fun exportJson(data: AppData, includeApiKey: Boolean = false): String {
        return serialize(data, includeApiKey = includeApiKey)
    }

    fun importJson(rawJson: String, currentSettings: AppSettings): AppData {
        val imported = deserialize(rawJson)
        val mergedSettings = imported.settings.copy(
            apiKey = imported.settings.apiKey.ifBlank { currentSettings.apiKey },
            ttsApiKey = imported.settings.ttsApiKey.ifBlank { currentSettings.ttsApiKey }
        )
        val finalData = imported.copy(settings = mergedSettings)
        save(finalData)
        return finalData
    }

    private fun serialize(data: AppData, includeApiKey: Boolean): String {
        val root = JSONObject()
        root.put("version", 2)
        root.put("streakDays", data.streakDays)
        root.put("lastPracticeDay", data.lastPracticeDay)

        val s = data.settings
        val settingsObj = JSONObject().apply {
            put("persona", s.persona.name)
            put("provider", s.provider.name)
            put("apiKey", if (includeApiKey) s.apiKey else "")
            put("customBaseUrl", s.customBaseUrl)
            put("modelName", s.modelName)
            put("ttsEngine", s.ttsEngine.name)
            put("ttsModel", s.ttsModel)
            put("ttsCustomVoice", s.ttsCustomVoice)
            put("ttsApiKey", if (includeApiKey) s.ttsApiKey else "")
            put("ttsBaseUrl", s.ttsBaseUrl)
            put("sttEngine", s.sttEngine.name)
            put("whisperModel", s.whisperModel)
            put("voiceBeamVariant", s.voiceBeamVariant.name)
            put("voiceCallDarkTheme", s.voiceCallDarkTheme)
            put("handsfree", s.handsfree)
            put("tutorModeDefault", s.tutorModeDefault)
            put("speechSpeed", s.speechSpeed.toDouble())
            put("userLevel", s.userLevel)
            put("userName", s.userName)
            put("userSubtitle", s.userSubtitle)
            put("avatarColorHex", s.avatarColorHex)
            put("appearance", s.appearance.name)
            put("hapticsEnabled", s.hapticsEnabled)
        }
        root.put("settings", settingsObj)

        val decksArr = JSONArray()
        data.decks.forEach { d ->
            decksArr.put(JSONObject().apply {
                put("id", d.id)
                put("title", d.title)
                put("colorHex", d.colorHex)
            })
        }
        root.put("decks", decksArr)

        val wordsArr = JSONArray()
        data.words.forEach { w ->
            wordsArr.put(JSONObject().apply {
                put("id", w.id)
                put("word", w.word)
                put("meaning", w.meaning)
                put("example", w.example)
                put("deckId", w.deckId)
                put("needsPractice", w.needsPractice)
                put("createdAt", w.createdAt)
            })
        }
        root.put("words", wordsArr)

        val sessionsArr = JSONArray()
        data.sessions.forEach { sess ->
            val msgArr = JSONArray()
            sess.messages.forEach { m ->
                msgArr.put(JSONObject().apply {
                    put("id", m.id)
                    put("isUser", m.isUser)
                    put("text", m.text)
                    put("tutorFeedback", m.tutorFeedback ?: "")
                    put("translation", m.translation ?: "")
                    put("timestamp", m.timestamp)
                })
            }
            sessionsArr.put(JSONObject().apply {
                put("id", sess.id)
                put("title", sess.title)
                put("persona", sess.persona.name)
                put("isTutorMode", sess.isTutorMode)
                put("wordsSpoken", sess.wordsSpoken)
                put("durationSeconds", sess.durationSeconds)
                put("timestamp", sess.timestamp)
                put("messages", msgArr)
            })
        }
        root.put("sessions", sessionsArr)

        val lessonsArr = JSONArray()
        data.completedLessonIds.forEach { lessonsArr.put(it) }
        root.put("completedLessonIds", lessonsArr)

        return root.toString(2)
    }

    private fun deserialize(raw: String): AppData {
        val root = JSONObject(raw)
        val sObj = root.optJSONObject("settings") ?: JSONObject()
        val persona = runCatching { PersonaId.valueOf(sObj.optString("persona", "CRAZY")) }
            .getOrDefault(PersonaId.CRAZY)
        val provider = runCatching { AiProvider.valueOf(sObj.optString("provider", "GROQ")) }
            .getOrDefault(AiProvider.GROQ)
        val defaultTts = if (provider == AiProvider.GROQ) TtsEngine.GROQ_ORPHEUS else TtsEngine.ANDROID_LOCAL
        val ttsEngine = runCatching { TtsEngine.valueOf(sObj.optString("ttsEngine", defaultTts.name)) }
            .getOrDefault(defaultTts)
        val sttEngine = runCatching { SttEngine.valueOf(sObj.optString("sttEngine", SttEngine.GROQ_WHISPER.name)) }
            .getOrDefault(SttEngine.GROQ_WHISPER)
        val beamVariant = runCatching { VoiceBeamVariant.valueOf(sObj.optString("voiceBeamVariant", VoiceBeamVariant.COLORFUL.name)) }
            .getOrDefault(VoiceBeamVariant.COLORFUL)

        val settings = AppSettings(
            persona = persona,
            provider = provider,
            apiKey = sObj.optString("apiKey", ""),
            customBaseUrl = sObj.optString("customBaseUrl", ""),
            modelName = sObj.optString("modelName", provider.defaultModel),
            ttsEngine = ttsEngine,
            ttsModel = sObj.optString("ttsModel", "canopylabs/orpheus-v1-english"),
            ttsCustomVoice = sObj.optString("ttsCustomVoice", ""),
            ttsApiKey = sObj.optString("ttsApiKey", ""),
            ttsBaseUrl = sObj.optString("ttsBaseUrl", ""),
            sttEngine = sttEngine,
            whisperModel = sObj.optString("whisperModel", "whisper-large-v3-turbo"),
            voiceBeamVariant = beamVariant,
            voiceCallDarkTheme = sObj.optBoolean("voiceCallDarkTheme", true),
            handsfree = sObj.optBoolean("handsfree", false),
            tutorModeDefault = sObj.optBoolean("tutorModeDefault", true),
            speechSpeed = sObj.optDouble("speechSpeed", 1.0).toFloat().coerceIn(0.6f, 1.5f),
            userLevel = sObj.optString("userLevel", "Intermediate (B1)"),
            userName = sObj.optString("userName", "Orba Learner"),
            userSubtitle = sObj.optString("userSubtitle", "Daily English Practice"),
            avatarColorHex = sObj.optLong("avatarColorHex", 0xFF2F5BFF),
            appearance = runCatching { AppAppearance.valueOf(sObj.optString("appearance", AppAppearance.SYSTEM.name)) }.getOrDefault(AppAppearance.SYSTEM),
            hapticsEnabled = sObj.optBoolean("hapticsEnabled", true)
        )

        val decks = mutableListOf<VocabDeck>()
        val decksArr = root.optJSONArray("decks")
        if (decksArr != null) {
            for (i in 0 until decksArr.length()) {
                val o = decksArr.optJSONObject(i) ?: continue
                decks.add(
                    VocabDeck(
                        id = o.optString("id", "my_words"),
                        title = o.optString("title", "My words"),
                        colorHex = o.optLong("colorHex", 0xFFF3D999)
                    )
                )
            }
        }
        if (decks.none { it.id == "my_words" }) {
            decks.add(0, VocabDeck(id = "my_words", title = "My words", colorHex = 0xFFF3D999))
        }

        val words = mutableListOf<VocabWord>()
        val wordsArr = root.optJSONArray("words")
        if (wordsArr != null) {
            for (i in 0 until wordsArr.length()) {
                val o = wordsArr.optJSONObject(i) ?: continue
                words.add(
                    VocabWord(
                        id = o.optString("id"),
                        word = o.optString("word"),
                        meaning = o.optString("meaning", ""),
                        example = o.optString("example", ""),
                        deckId = o.optString("deckId", "my_words"),
                        needsPractice = o.optBoolean("needsPractice", true),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }
        }

        val sessions = mutableListOf<PracticeSession>()
        val sessArr = root.optJSONArray("sessions")
        if (sessArr != null) {
            for (i in 0 until sessArr.length()) {
                val o = sessArr.optJSONObject(i) ?: continue
                val msgList = mutableListOf<ChatMessage>()
                val mArr = o.optJSONArray("messages")
                if (mArr != null) {
                    for (j in 0 until mArr.length()) {
                        val m = mArr.optJSONObject(j) ?: continue
                        val fb = m.optString("tutorFeedback", "").ifBlank { null }
                        val tr = m.optString("translation", "").ifBlank { null }
                        msgList.add(
                            ChatMessage(
                                id = m.optString("id"),
                                isUser = m.optBoolean("isUser", false),
                                text = m.optString("text", ""),
                                tutorFeedback = fb,
                                translation = tr,
                                timestamp = m.optLong("timestamp", System.currentTimeMillis())
                            )
                        )
                    }
                }
                val p = runCatching { PersonaId.valueOf(o.optString("persona", "DEFAULT")) }
                    .getOrDefault(PersonaId.DEFAULT)
                sessions.add(
                    PracticeSession(
                        id = o.optString("id"),
                        title = o.optString("title", "Free Talk"),
                        persona = p,
                        isTutorMode = o.optBoolean("isTutorMode", false),
                        wordsSpoken = o.optInt("wordsSpoken", 0),
                        durationSeconds = o.optLong("durationSeconds", 0L),
                        timestamp = o.optLong("timestamp", System.currentTimeMillis()),
                        messages = msgList
                    )
                )
            }
        }

        val completedLessons = mutableSetOf<String>()
        val lArr = root.optJSONArray("completedLessonIds")
        if (lArr != null) {
            for (i in 0 until lArr.length()) {
                val id = lArr.optString(i)
                if (id.isNotBlank()) completedLessons.add(id)
            }
        }

        return AppData(
            settings = settings,
            decks = decks,
            words = words,
            sessions = sessions,
            completedLessonIds = completedLessons,
            streakDays = root.optInt("streakDays", 1),
            lastPracticeDay = root.optString("lastPracticeDay", "")
        )
    }
}
