package com.orba.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.orba.app.data.LocalRepository
import com.orba.app.model.*
import com.orba.app.network.AiClient
import com.orba.app.speech.SpeechEngine
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

data class ActiveConversation(
    val title: String,
    val scenarioContext: String,
    val isTutorMode: Boolean,
    val lessonId: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList(),
    val isThinking: Boolean = false,
    val statusBanner: String? = null
)

class OrbaViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = LocalRepository(application)
    private val aiClient = AiClient()
    val speechEngine = SpeechEngine(application)

    private val _appData = MutableStateFlow(repository.load())
    val appData: StateFlow<AppData> = _appData.asStateFlow()

    private val _currentTab = MutableStateFlow(AppTab.HOME)
    val currentTab: StateFlow<AppTab> = _currentTab.asStateFlow()

    private val _activeConversation = MutableStateFlow<ActiveConversation?>(null)
    val activeConversation: StateFlow<ActiveConversation?> = _activeConversation.asStateFlow()

    private val _showCoursesScreen = MutableStateFlow(false)
    val showCoursesScreen: StateFlow<Boolean> = _showCoursesScreen.asStateFlow()

    private val _showSettingsSheet = MutableStateFlow(false)
    val showSettingsSheet: StateFlow<Boolean> = _showSettingsSheet.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _connectionTestState = MutableStateFlow<String?>(null)
    val connectionTestState: StateFlow<String?> = _connectionTestState.asStateFlow()

    val orbState: StateFlow<OrbState> = combine(
        speechEngine.isListening,
        speechEngine.isSpeaking,
        _activeConversation
    ) { listening, speaking, conv ->
        when {
            listening -> OrbState.LISTENING
            conv?.isThinking == true -> OrbState.THINKING
            speaking -> OrbState.SPEAKING
            else -> OrbState.IDLE
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OrbState.IDLE)

    fun selectTab(tab: AppTab) {
        _currentTab.value = tab
    }

    fun openCourses(open: Boolean) {
        _showCoursesScreen.value = open
    }

    fun openSettings(open: Boolean) {
        _showSettingsSheet.value = open
        if (!open) _connectionTestState.value = null
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    private fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = _appData.value.copy(settings = transform(_appData.value.settings))
        _appData.value = updated
        repository.save(updated)
    }

    fun previewPersona(persona: PersonaId) {
        updateSettings { it.copy(persona = persona) }
        speechEngine.speak(persona.previewLine, persona, _appData.value.settings.speechSpeed)
    }

    fun testApiConnection() {
        viewModelScope.launch {
            _connectionTestState.value = "Testing connection..."
            val result = aiClient.testConnection(_appData.value.settings)
            _connectionTestState.value = result.fold(
                onSuccess = { "✅ $it" },
                onFailure = { "❌ ${it.message ?: "Failed"}" }
            )
        }
    }

    // ----------------- Conversation Lifecycle -----------------
    fun startFreeTalk(tutorMode: Boolean = _appData.value.settings.tutorModeDefault) {
        val persona = _appData.value.settings.persona
        startConversation(
            title = if (tutorMode) "Free Talk (Tutor)" else "Free Talk",
            scenarioContext = "Free, natural everyday English conversation on any topic the user wants.",
            openingLine = persona.previewLine,
            isTutorMode = tutorMode,
            lessonId = null
        )
    }

    fun startScenario(scenario: Scenario, isTutorMode: Boolean) {
        startConversation(
            title = scenario.title,
            scenarioContext = scenario.systemContext,
            openingLine = scenario.openingLine,
            isTutorMode = isTutorMode,
            lessonId = null
        )
    }

    fun startCustomScenario(prompt: String, isTutorMode: Boolean) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        startConversation(
            title = clean.take(36),
            scenarioContext = "Roleplay or discuss this custom topic with the user: $clean",
            openingLine = "Sounds fun! Let's jump right into: $clean. You go first, or should I start?",
            isTutorMode = isTutorMode,
            lessonId = null
        )
    }

    fun startCourseLesson(lesson: CourseLesson) {
        _showCoursesScreen.value = false
        startConversation(
            title = lesson.title,
            scenarioContext = "Guided English lesson objective: ${lesson.objective}. Gently steer the user to practice this skill.",
            openingLine = lesson.openingLine,
            isTutorMode = true,
            lessonId = lesson.id
        )
    }

    private fun startConversation(
        title: String,
        scenarioContext: String,
        openingLine: String,
        isTutorMode: Boolean,
        lessonId: String?
    ) {
        val initialMsg = ChatMessage(isUser = false, text = openingLine)
        _activeConversation.value = ActiveConversation(
            title = title,
            scenarioContext = scenarioContext,
            isTutorMode = isTutorMode,
            lessonId = lessonId,
            messages = listOf(initialMsg)
        )
        val settings = _appData.value.settings
        speechEngine.speak(openingLine, settings.persona, settings.speechSpeed) {
            if (settings.handsfree && _activeConversation.value != null) {
                startVoiceInput()
            }
        }
    }

    fun startVoiceInput() {
        val conv = _activeConversation.value ?: return
        _activeConversation.value = conv.copy(statusBanner = null)
        speechEngine.startListening(
            onResult = { spokenText ->
                sendUserMessage(spokenText)
            },
            onError = { err ->
                _activeConversation.value = _activeConversation.value?.copy(statusBanner = err)
            }
        )
    }

    fun stopVoiceInput() {
        speechEngine.stopListening()
    }

    fun sendUserMessage(text: String) {
        val trimmed = text.trim()
        val conv = _activeConversation.value ?: return
        if (trimmed.isEmpty() || conv.isThinking) return

        speechEngine.stopSpeaking()

        val userMsg = ChatMessage(isUser = true, text = trimmed)
        val updatedMessages = conv.messages + userMsg
        _activeConversation.value = conv.copy(
            messages = updatedMessages,
            isThinking = true,
            statusBanner = null
        )

        viewModelScope.launch {
            val settings = _appData.value.settings
            val result = aiClient.sendConversationTurn(
                settings = settings,
                scenarioContext = conv.scenarioContext,
                isTutorMode = conv.isTutorMode,
                history = updatedMessages
            )

            val latestConv = _activeConversation.value ?: return@launch
            result.fold(
                onSuccess = { reply ->
                    // Attach tutor tip to the user's message so it displays right below what they said
                    val messagesWithFeedback = if (!reply.tutorTip.isNullOrBlank()) {
                        latestConv.messages.map { m ->
                            if (m.id == userMsg.id) m.copy(tutorFeedback = reply.tutorTip) else m
                        }
                    } else {
                        latestConv.messages
                    }

                    val aiMsg = ChatMessage(isUser = false, text = reply.replyText)
                    _activeConversation.value = latestConv.copy(
                        messages = messagesWithFeedback + aiMsg,
                        isThinking = false
                    )

                    speechEngine.speak(reply.replyText, settings.persona, settings.speechSpeed) {
                        if (settings.handsfree && _activeConversation.value != null) {
                            startVoiceInput()
                        }
                    }
                },
                onFailure = { err ->
                    _activeConversation.value = latestConv.copy(
                        isThinking = false,
                        statusBanner = err.message ?: "Request failed. Check API key or network."
                    )
                }
            )
        }
    }

    fun replayMessage(text: String, slow: Boolean = false) {
        val settings = _appData.value.settings
        val speed = if (slow) 0.70f else settings.speechSpeed
        speechEngine.speak(text, settings.persona, speed)
    }

    fun endConversation() {
        speechEngine.stopSpeaking()
        speechEngine.stopListening()

        val conv = _activeConversation.value
        _activeConversation.value = null
        if (conv == null) return

        val userMessages = conv.messages.filter { it.isUser }
        if (userMessages.isEmpty()) return

        val wordsSpoken = userMessages.sumOf { msg ->
            msg.text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        }
        val durationSec = ((System.currentTimeMillis() - conv.startedAt) / 1000L).coerceAtLeast(10L)

        val session = PracticeSession(
            title = conv.title,
            persona = _appData.value.settings.persona,
            isTutorMode = conv.isTutorMode,
            wordsSpoken = wordsSpoken,
            durationSeconds = durationSec,
            messages = conv.messages
        )

        val today = LocalDate.now().toString()
        val prevDay = _appData.value.lastPracticeDay
        val newStreak = when {
            prevDay == today -> _appData.value.streakDays
            prevDay == LocalDate.now().minusDays(1).toString() -> _appData.value.streakDays + 1
            else -> 1
        }

        val newCompleted = if (conv.lessonId != null && userMessages.size >= 2) {
            _appData.value.completedLessonIds + conv.lessonId
        } else {
            _appData.value.completedLessonIds
        }

        val updated = _appData.value.copy(
            sessions = listOf(session) + _appData.value.sessions,
            completedLessonIds = newCompleted,
            streakDays = newStreak,
            lastPracticeDay = today
        )
        _appData.value = updated
        repository.save(updated)
        showToast("Session saved! +$wordsSpoken words spoken")
    }

    // ----------------- Vocab & Decks -----------------
    fun saveWordFromChat(rawWord: String, sentenceContext: String) {
        val cleanWord = rawWord.trim().trim { !it.isLetterOrDigit() && it != '-' && it != '\'' }
        if (cleanWord.length < 2) return

        val existing = _appData.value.words.find { it.word.equals(cleanWord, ignoreCase = true) }
        if (existing != null) {
            showToast("\"$cleanWord\" is already in your Vocab!")
            return
        }

        val newWord = VocabWord(
            word = cleanWord,
            meaning = "Loading explanation...",
            example = sentenceContext,
            deckId = "my_words",
            needsPractice = true
        )
        val updated = _appData.value.copy(words = listOf(newWord) + _appData.value.words)
        _appData.value = updated
        repository.save(updated)
        showToast("Saved \"$cleanWord\" to My words")

        // Enrich meaning asynchronously if API key is configured
        viewModelScope.launch {
            val res = aiClient.explainWord(_appData.value.settings, cleanWord, sentenceContext)
            res.onSuccess { meaning ->
                val cur = _appData.value
                val patched = cur.copy(
                    words = cur.words.map { w ->
                        if (w.id == newWord.id) w.copy(meaning = meaning) else w
                    }
                )
                _appData.value = patched
                repository.save(patched)
            }.onFailure {
                val cur = _appData.value
                val patched = cur.copy(
                    words = cur.words.map { w ->
                        if (w.id == newWord.id) w.copy(meaning = "Tap to edit meaning") else w
                    }
                )
                _appData.value = patched
                repository.save(patched)
            }
        }
    }

    fun addManualWord(word: String, meaning: String, example: String, deckId: String) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val item = VocabWord(
            word = clean,
            meaning = meaning.trim(),
            example = example.trim(),
            deckId = deckId,
            needsPractice = true
        )
        val updated = _appData.value.copy(words = listOf(item) + _appData.value.words)
        _appData.value = updated
        repository.save(updated)
        showToast("Added \"$clean\"")
    }

    fun toggleWordPracticeState(wordId: String, needsPractice: Boolean) {
        val updated = _appData.value.copy(
            words = _appData.value.words.map {
                if (it.id == wordId) it.copy(needsPractice = needsPractice) else it
            }
        )
        _appData.value = updated
        repository.save(updated)
    }

    fun deleteWord(wordId: String) {
        val updated = _appData.value.copy(
            words = _appData.value.words.filterNot { it.id == wordId }
        )
        _appData.value = updated
        repository.save(updated)
    }

    fun createDeck(title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        val palette = listOf(0xFFC8E6C9, 0xFFBBDEFB, 0xFFE1BEE7, 0xFFFFCCBC, 0xFFF3D999)
        val color = palette[_appData.value.decks.size % palette.size]
        val deck = VocabDeck(id = UUID.randomUUID().toString(), title = clean, colorHex = color)
        val updated = _appData.value.copy(decks = _appData.value.decks + deck)
        _appData.value = updated
        repository.save(updated)
        showToast("Created deck \"$clean\"")
    }

    // ----------------- Backup & Restore -----------------
    fun buildExportJson(includeApiKey: Boolean = false): String {
        return repository.exportJson(_appData.value, includeApiKey = includeApiKey)
    }

    fun restoreFromJson(rawJson: String) {
        try {
            val restored = repository.importJson(rawJson, _appData.value.settings.apiKey)
            _appData.value = restored
            showToast("Backup restored successfully!")
        } catch (e: Exception) {
            showToast("Invalid backup file: ${e.message}")
        }
    }

    override fun onCleared() {
        super.onCleared()
        speechEngine.shutdown()
    }
}
