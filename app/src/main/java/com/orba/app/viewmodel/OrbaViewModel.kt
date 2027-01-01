package com.orba.app.viewmodel

import android.app.Application
import android.speech.SpeechRecognizer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.orba.app.data.LocalRepository
import com.orba.app.model.*
import com.orba.app.network.AiClient
import com.orba.app.speech.SpeechEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class ActiveConversation(
    val title: String,
    val scenarioContext: String,
    val isTutorMode: Boolean,
    val lessonId: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList(),
    val isThinking: Boolean = false,
    val thinkingStage: String? = null,
    val handsfreePaused: Boolean = false,
    val statusBanner: String? = null
)

class OrbaViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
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

    private val _ttsTestState = MutableStateFlow<String?>(null)
    val ttsTestState: StateFlow<String?> = _ttsTestState.asStateFlow()

    private val _availableModels = MutableStateFlow<List<String>>(emptyList())
    val availableModels: StateFlow<List<String>> = _availableModels.asStateFlow()

    private val _isLoadingModels = MutableStateFlow(false)
    val isLoadingModels: StateFlow<Boolean> = _isLoadingModels.asStateFlow()

    private val _isSynthesizingAudio = MutableStateFlow(false)
    private val ttsToken = AtomicInteger(0)
    private var ttsJob: Job? = null
    private var requestJob: Job? = null
    private var autoListenJob: Job? = null
    private var consecutiveServerErrors = 0

    val orbState: StateFlow<OrbState> = combine(
        speechEngine.isListening,
        speechEngine.isSpeaking,
        _isSynthesizingAudio,
        _activeConversation
    ) { listening, speaking, synthesizing, conv ->
        when {
            listening -> OrbState.LISTENING
            conv?.isThinking == true || synthesizing -> OrbState.THINKING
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
        if (!open) {
            _connectionTestState.value = null
            _ttsTestState.value = null
        }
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

    private fun cancelTtsSafely() {
        ttsToken.incrementAndGet()
        ttsJob?.cancel()
        ttsJob = null
        _isSynthesizingAudio.value = false
    }

    private fun cancelPendingRequestSafely() {
        requestJob?.cancel()
        requestJob = null
        _activeConversation.value = _activeConversation.value?.copy(
            isThinking = false,
            thinkingStage = null
        )
    }

    fun setHandsfreeInConversation(enabled: Boolean) {
        updateSettings { it.copy(handsfree = enabled) }
        val conv = _activeConversation.value ?: return
        if (enabled) {
            _activeConversation.value = conv.copy(handsfreePaused = false, statusBanner = null)
            if (orbState.value == OrbState.IDLE) {
                scheduleHandsfreeListen(180L)
            }
        } else {
            autoListenJob?.cancel()
            _activeConversation.value = conv.copy(handsfreePaused = false)
            speechEngine.stopListening()
        }
    }

    fun previewPersona(persona: PersonaId) {
        updateSettings { it.copy(persona = persona) }
        speakWithEngine(
            text = persona.previewLine,
            persona = persona,
            slow = false,
            reportToSettingsTest = _showSettingsSheet.value
        )
    }

    fun testVoiceEngine() {
        val p = _appData.value.settings.persona
        _ttsTestState.value = "Generating voice preview..."
        speakWithEngine(
            text = p.previewLine,
            persona = p,
            slow = false,
            reportToSettingsTest = true
        )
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

    fun fetchModels() {
        viewModelScope.launch {
            _isLoadingModels.value = true
            val result = aiClient.fetchAvailableModels(_appData.value.settings)
            _isLoadingModels.value = false
            result.fold(
                onSuccess = { list ->
                    _availableModels.value = list
                    if (list.isEmpty()) showToast("No chat models returned.")
                    else showToast("Loaded ${list.size} active models!")
                },
                onFailure = { err ->
                    _connectionTestState.value = "❌ ${err.message}"
                }
            )
        }
    }

    private fun scheduleHandsfreeListen(delayMs: Long = 220L) {
        autoListenJob?.cancel()
        val settings = _appData.value.settings
        val conv = _activeConversation.value ?: return
        if (!settings.handsfree || conv.handsfreePaused) return

        autoListenJob = viewModelScope.launch {
            delay(delayMs)
            val latestConv = _activeConversation.value ?: return@launch
            val latestSettings = _appData.value.settings
            if (latestSettings.handsfree &&
                !latestConv.handsfreePaused &&
                !latestConv.isThinking &&
                !_isSynthesizingAudio.value &&
                !speechEngine.isSpeaking.value &&
                !speechEngine.isListening.value
            ) {
                startVoiceInput(isAutoHandsfree = true)
            }
        }
    }

    private fun speakWithEngine(
        text: String,
        persona: PersonaId,
        slow: Boolean = false,
        reportToSettingsTest: Boolean = false,
        onStart: (() -> Unit)? = null,
        onDone: (() -> Unit)? = null
    ) {
        autoListenJob?.cancel()
        cancelTtsSafely()
        speechEngine.stopSpeaking()

        val startedOnce = AtomicBoolean(false)
        val fireStartOnce: () -> Unit = {
            if (startedOnce.compareAndSet(false, true)) {
                onStart?.invoke()
            }
        }

        val settings = _appData.value.settings
        val speed = if (slow) 0.72f else settings.speechSpeed

        val useCloud = settings.ttsEngine != TtsEngine.ANDROID_LOCAL && settings.effectiveTtsApiKey().isNotBlank()
        if (!useCloud) {
            if (reportToSettingsTest) {
                _ttsTestState.value = if (settings.ttsEngine == TtsEngine.ANDROID_LOCAL) {
                    "✅ Playing Android device voice"
                } else {
                    "⚠️ Add API key to use Cloud Neural Voice (playing device fallback)"
                }
            }
            speechEngine.speakLocal(text, persona, speed, onStart = fireStartOnce, onDone = onDone)
            return
        }

        val myToken = ttsToken.incrementAndGet()
        ttsJob = viewModelScope.launch {
            try {
                _isSynthesizingAudio.value = true
                _activeConversation.value = _activeConversation.value?.copy(thinkingStage = "Preparing voice...")

                val ext = if (settings.ttsEngine == TtsEngine.GROQ_ORPHEUS) "wav" else "mp3"
                val outFile = File(appContext.cacheDir, "orba_tts_${System.currentTimeMillis()}.$ext")
                appContext.cacheDir.listFiles { f -> f.name.startsWith("orba_tts_") }?.forEach { old ->
                    if (old.name != outFile.name) old.delete()
                }

                val result = aiClient.synthesizeCloudSpeech(settings, text, persona, outFile)
                if (ttsToken.get() != myToken) return@launch
                _isSynthesizingAudio.value = false
                _activeConversation.value = _activeConversation.value?.copy(thinkingStage = null)

                result.fold(
                    onSuccess = { audioFile ->
                        if (reportToSettingsTest) {
                            _ttsTestState.value = "✅ Neural Voice OK (${settings.effectiveTtsVoice(persona)})"
                        }
                        speechEngine.playAudioFile(
                            file = audioFile,
                            speed = speed,
                            onStart = fireStartOnce,
                            onDone = onDone,
                            onError = { err ->
                                if (reportToSettingsTest) _ttsTestState.value = "❌ $err"
                                speechEngine.speakLocal(text, persona, speed, onStart = fireStartOnce, onDone = onDone)
                            }
                        )
                    },
                    onFailure = { err ->
                        val reason = err.message ?: "Cloud TTS failed"
                        if (reportToSettingsTest) {
                            _ttsTestState.value = "❌ $reason"
                        } else {
                            _activeConversation.value = _activeConversation.value?.copy(
                                statusBanner = "$reason (using device voice fallback)"
                            )
                        }
                        speechEngine.speakLocal(text, persona, speed, onStart = fireStartOnce, onDone = onDone)
                    }
                )
            } finally {
                if (ttsToken.get() == myToken) {
                    _isSynthesizingAudio.value = false
                    _activeConversation.value = _activeConversation.value?.copy(thinkingStage = null)
                }
            }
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
        autoListenJob?.cancel()
        cancelPendingRequestSafely()
        cancelTtsSafely()
        consecutiveServerErrors = 0

        val initialMsg = ChatMessage(isUser = false, text = openingLine)
        _activeConversation.value = ActiveConversation(
            title = title,
            scenarioContext = scenarioContext,
            isTutorMode = isTutorMode,
            lessonId = lessonId,
            isThinking = false,
            thinkingStage = "Starting...",
            handsfreePaused = false,
            messages = emptyList()
        )
        val settings = _appData.value.settings
        speakWithEngine(
            text = openingLine,
            persona = settings.persona,
            slow = false,
            onStart = {
                _activeConversation.value = _activeConversation.value?.let { c ->
                    if (c.messages.isEmpty()) c.copy(messages = listOf(initialMsg)) else c
                }
            },
            onDone = {
                scheduleHandsfreeListen(220L)
            }
        )
    }

    fun startVoiceInput(isAutoHandsfree: Boolean = false) {
        val conv = _activeConversation.value ?: return
        autoListenJob?.cancel()
        cancelTtsSafely()
        if (!isAutoHandsfree) {
            cancelPendingRequestSafely()
            _activeConversation.value = _activeConversation.value?.copy(
                handsfreePaused = false,
                statusBanner = null
            )
        }
        speechEngine.stopSpeaking()

        val settings = _appData.value.settings
        if (settings.sttEngine == SttEngine.GROQ_WHISPER) {
            val recFile = File(appContext.cacheDir, "orba_whisper_in.m4a")
            speechEngine.startRecordingForWhisper(
                outputFile = recFile,
                autoStopOnSilence = settings.handsfree,
                onAutoStop = { recordedFile ->
                    transcribeAndSendWhisperFile(recordedFile)
                },
                onSilenceRestart = {
                    scheduleHandsfreeListen(150L)
                },
                onError = { err ->
                    _activeConversation.value = _activeConversation.value?.copy(statusBanner = err)
                }
            )
        } else {
            speechEngine.startListening(
                onResult = { spokenText ->
                    consecutiveServerErrors = 0
                    sendUserMessage(spokenText)
                },
                onError = { code, err ->
                    handleAndroidSttError(code, err)
                }
            )
        }
    }

    private fun handleAndroidSttError(code: Int, err: String) {
        val conv = _activeConversation.value ?: return
        val settings = _appData.value.settings

        if (!settings.handsfree || conv.handsfreePaused) {
            _activeConversation.value = conv.copy(statusBanner = err)
            return
        }

        when (code) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                consecutiveServerErrors = 0
                scheduleHandsfreeListen(220L)
            }
            11,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                consecutiveServerErrors++
                val canAutoSwitchToWhisper = consecutiveServerErrors >= 2 &&
                    settings.effectiveTtsApiKey().isNotBlank() &&
                    (settings.provider == AiProvider.GROQ || settings.ttsEngine == TtsEngine.GROQ_ORPHEUS)

                if (canAutoSwitchToWhisper) {
                    consecutiveServerErrors = 0
                    updateSettings { it.copy(sttEngine = SttEngine.GROQ_WHISPER) }
                    showToast("Switched to Groq Whisper Handsfree (fixes Android code 11)")
                    _activeConversation.value = conv.copy(statusBanner = null)
                    scheduleHandsfreeListen(250L)
                } else {
                    val backoff = (650L * consecutiveServerErrors).coerceAtMost(2000L)
                    scheduleHandsfreeListen(backoff)
                }
            }
            else -> {
                _activeConversation.value = conv.copy(statusBanner = err)
            }
        }
    }

    fun pauseOrStopVoiceInput() {
        autoListenJob?.cancel()
        val settings = _appData.value.settings
        val conv = _activeConversation.value

        if (settings.sttEngine == SttEngine.GROQ_WHISPER) {
            val wasHearingSpeech = speechEngine.vadHearingSpeech.value
            val recorded = speechEngine.stopRecordingForWhisper()
            if (settings.handsfree && !wasHearingSpeech) {
                recorded?.delete()
                if (conv != null) {
                    _activeConversation.value = conv.copy(handsfreePaused = true, statusBanner = null)
                }
                return
            }
            if (recorded != null) {
                transcribeAndSendWhisperFile(recorded)
            } else if (conv != null) {
                _activeConversation.value = conv.copy(
                    handsfreePaused = settings.handsfree,
                    statusBanner = if (settings.handsfree) null else "Recording too short. Try again."
                )
            }
        } else {
            speechEngine.stopListening()
            if (conv != null && settings.handsfree) {
                _activeConversation.value = conv.copy(handsfreePaused = true, statusBanner = null)
            }
        }
    }

    private fun transcribeAndSendWhisperFile(recorded: File) {
        val conv = _activeConversation.value ?: return
        val settings = _appData.value.settings
        cancelPendingRequestSafely()
        _activeConversation.value = conv.copy(
            isThinking = true,
            thinkingStage = "Transcribing your speech...",
            statusBanner = null
        )

        requestJob = viewModelScope.launch {
            var nextTranscript: String? = null
            try {
                val res = aiClient.transcribeWhisper(settings, recorded)
                res.fold(
                    onSuccess = { transcript ->
                        val cleaned = transcript.trim()
                        val isLikelyNoise = cleaned.length < 2
                        if (isLikelyNoise && settings.handsfree) {
                            scheduleHandsfreeListen(250L)
                        } else if (cleaned.isNotEmpty()) {
                            nextTranscript = cleaned
                        }
                    },
                    onFailure = { err ->
                        _activeConversation.value = _activeConversation.value?.copy(
                            statusBanner = err.message ?: "Whisper transcription failed."
                        )
                        if (settings.handsfree) {
                            scheduleHandsfreeListen(1000L)
                        }
                    }
                )
            } finally {
                recorded.delete()
                _activeConversation.value = _activeConversation.value?.copy(
                    isThinking = false,
                    thinkingStage = null
                )
            }

            nextTranscript?.let { sendUserMessage(it) }
        }
    }

    fun sendUserMessage(text: String) {
        val trimmed = text.trim()
        val conv = _activeConversation.value ?: return
        if (trimmed.isEmpty() || conv.isThinking) return

        autoListenJob?.cancel()
        cancelTtsSafely()
        speechEngine.stopSpeaking()

        val userMsg = ChatMessage(isUser = true, text = trimmed)
        val updatedMessages = conv.messages + userMsg
        // Immediately show what the user said on screen!
        _activeConversation.value = conv.copy(
            messages = updatedMessages,
            isThinking = true,
            thinkingStage = "Thinking...",
            statusBanner = null
        )

        requestJob = viewModelScope.launch {
            try {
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
                        val aiMsg = ChatMessage(isUser = false, text = reply.replyText)
                        // Keep AI text hidden until the EXACT moment voice starts speaking!
                        _activeConversation.value = latestConv.copy(
                            isThinking = false,
                            thinkingStage = "Preparing voice..."
                        )

                        speakWithEngine(
                            text = reply.replyText,
                            persona = settings.persona,
                            slow = false,
                            onStart = {
                                _activeConversation.value = _activeConversation.value?.let { cur ->
                                    val withTip = if (!reply.tutorTip.isNullOrBlank()) {
                                        cur.messages.map { m ->
                                            if (m.id == userMsg.id) m.copy(tutorFeedback = reply.tutorTip) else m
                                        }
                                    } else {
                                        cur.messages
                                    }
                                    cur.copy(
                                        messages = withTip + aiMsg,
                                        thinkingStage = null
                                    )
                                }
                            },
                            onDone = {
                                scheduleHandsfreeListen(220L)
                            }
                        )
                    },
                    onFailure = { err ->
                        _activeConversation.value = latestConv.copy(
                            isThinking = false,
                            thinkingStage = null,
                            statusBanner = err.message ?: "Request failed. Check API key or network."
                        )
                    }
                )
            } finally {
                _activeConversation.value = _activeConversation.value?.copy(isThinking = false)
            }
        }
    }

    fun replayMessage(text: String, slow: Boolean = false) {
        speakWithEngine(text, _appData.value.settings.persona, slow = slow)
    }

    fun endConversation() {
        autoListenJob?.cancel()
        cancelPendingRequestSafely()
        cancelTtsSafely()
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

        val cleanContext = sentenceContext.replace(Regex("\\[[^\\]]+\\]"), "").trim()
        val newWord = VocabWord(
            word = cleanWord,
            meaning = "Loading explanation...",
            example = cleanContext,
            deckId = "my_words",
            needsPractice = true
        )
        val updated = _appData.value.copy(words = listOf(newWord) + _appData.value.words)
        _appData.value = updated
        repository.save(updated)
        showToast("Saved \"$cleanWord\" to My words")

        viewModelScope.launch {
            val res = aiClient.explainWord(_appData.value.settings, cleanWord, cleanContext)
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
            val restored = repository.importJson(rawJson, _appData.value.settings)
            _appData.value = restored
            showToast("Backup restored successfully!")
        } catch (e: Exception) {
            showToast("Invalid backup file: ${e.message}")
        }
    }

    override fun onCleared() {
        super.onCleared()
        autoListenJob?.cancel()
        cancelPendingRequestSafely()
        cancelTtsSafely()
        speechEngine.shutdown()
    }
}
