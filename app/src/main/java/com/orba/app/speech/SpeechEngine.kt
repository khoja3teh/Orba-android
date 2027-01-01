package com.orba.app.speech

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.orba.app.model.PersonaId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale
import java.util.UUID

class SpeechEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var mediaPlayer: MediaPlayer? = null
    private var mediaRecorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var isRecordingWhisper = false

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private var onSpeechFinishedCallback: (() -> Unit)? = null
    private val vocalCueRegex = Regex("\\[[^\\]]+\\]")

    private val amplitudePoller = object : Runnable {
        override fun run() {
            if (!isRecordingWhisper) return
            val amp = runCatching { mediaRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
            _audioLevel.value = (amp / 14000f).coerceIn(0f, 1f)
            mainHandler.postDelayed(this, 85L)
        }
    }

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.US)
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        val cb = onSpeechFinishedCallback
                        onSpeechFinishedCallback = null
                        if (cb != null) {
                            mainHandler.post { cb() }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        onSpeechFinishedCallback = null
                    }
                })
            }
        }
    }

    private fun selectBestLocalVoice(persona: PersonaId) {
        val voices = runCatching { tts?.voices }.getOrNull() ?: return
        val enUsVoices = voices
            .filter { it.locale == Locale.US && !it.isNetworkConnectionRequired }
            .sortedByDescending { it.quality }
        if (enUsVoices.isEmpty()) return

        // Spread personas across available high-quality local voices so they sound distinct
        val chosen: Voice = when (persona) {
            PersonaId.DEFAULT -> enUsVoices.getOrElse(0) { enUsVoices.first() }
            PersonaId.CUTE -> enUsVoices.getOrElse(1) { enUsVoices.first() }
            PersonaId.MEAN -> enUsVoices.getOrElse(2) { enUsVoices.first() }
            PersonaId.CRAZY -> enUsVoices.getOrElse(3) { enUsVoices.first() }
        }
        runCatching { tts?.voice = chosen }
    }

    fun speakLocal(
        text: String,
        persona: PersonaId,
        speedMultiplier: Float = 1.0f,
        onDone: (() -> Unit)? = null
    ) {
        val cleanText = text.replace(vocalCueRegex, "").trim()
        if (!ttsReady || cleanText.isBlank()) {
            onDone?.invoke()
            return
        }
        stopListening()
        stopMediaPlayerOnly()
        onSpeechFinishedCallback = onDone
        selectBestLocalVoice(persona)
        tts?.setPitch(persona.pitch)
        tts?.setSpeechRate((persona.rate * speedMultiplier).coerceIn(0.55f, 1.8f))
        val id = UUID.randomUUID().toString()
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
        }
        tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, id)
    }

    fun playAudioFile(
        file: File,
        speed: Float = 1.0f,
        onDone: (() -> Unit)? = null,
        onError: (String) -> Unit
    ) {
        mainHandler.post {
            stopListening()
            stopSpeaking()
            try {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(file.absolutePath)
                    setOnPreparedListener { player ->
                        runCatching {
                            val clampedSpeed = speed.coerceIn(0.6f, 1.5f)
                            if (clampedSpeed != 1.0f) {
                                player.playbackParams = player.playbackParams.setSpeed(clampedSpeed)
                            }
                        }
                        _isSpeaking.value = true
                        player.start()
                    }
                    setOnCompletionListener { player ->
                        _isSpeaking.value = false
                        runCatching { player.release() }
                        if (mediaPlayer === player) mediaPlayer = null
                        onDone?.invoke()
                    }
                    setOnErrorListener { player, what, extra ->
                        _isSpeaking.value = false
                        runCatching { player.release() }
                        if (mediaPlayer === player) mediaPlayer = null
                        onError("Audio playback error ($what/$extra)")
                        true
                    }
                    prepareAsync()
                }
                mediaPlayer = mp
            } catch (e: Exception) {
                _isSpeaking.value = false
                onError(e.message ?: "Failed to play neural audio.")
            }
        }
    }

    private fun stopMediaPlayerOnly() {
        runCatching {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
    }

    fun stopSpeaking() {
        onSpeechFinishedCallback = null
        runCatching { tts?.stop() }
        stopMediaPlayerOnly()
        _isSpeaking.value = false
    }

    // ----------------- Android Native STT -----------------
    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        mainHandler.post {
            stopSpeaking()
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError("Android speech recognition is unavailable. Switch Voice Input to Groq Whisper in Settings.")
                return@post
            }

            try {
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            _isListening.value = true
                            _partialText.value = ""
                        }

                        override fun onBeginningOfSpeech() {}

                        override fun onRmsChanged(rmsdB: Float) {
                            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                            _audioLevel.value = normalized
                        }

                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            _isListening.value = false
                            _audioLevel.value = 0f
                        }

                        override fun onError(error: Int) {
                            _isListening.value = false
                            _audioLevel.value = 0f
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Tap mic to try again."
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                                SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                    "Speech recognition needs internet or offline English pack."
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                                else -> "Voice input stopped (code $error)."
                            }
                            onError(msg)
                        }

                        override fun onResults(results: Bundle?) {
                            _isListening.value = false
                            _audioLevel.value = 0f
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val best = matches?.firstOrNull()?.trim().orEmpty()
                            _partialText.value = ""
                            if (best.isNotEmpty()) {
                                onResult(best)
                            } else {
                                onError("Didn't catch any words. Try again.")
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            if (partial.isNotBlank()) {
                                _partialText.value = partial
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                speechRecognizer?.startListening(intent)
            } catch (e: Exception) {
                _isListening.value = false
                onError(e.message ?: "Failed to start microphone.")
            }
        }
    }

    // ----------------- Whisper Audio Recorder -----------------
    fun startRecordingForWhisper(
        outputFile: File,
        onError: (String) -> Unit
    ) {
        mainHandler.post {
            stopSpeaking()
            stopListening()
            try {
                if (outputFile.exists()) outputFile.delete()
                val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(context)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                recorder.apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioSamplingRate(16000)
                    setAudioEncodingBitRate(64000)
                    setOutputFile(outputFile.absolutePath)
                    prepare()
                    start()
                }
                mediaRecorder = recorder
                recordingFile = outputFile
                isRecordingWhisper = true
                _isListening.value = true
                _partialText.value = ""
                mainHandler.post(amplitudePoller)
            } catch (e: Exception) {
                isRecordingWhisper = false
                _isListening.value = false
                onError("Recorder failed: ${e.message}")
            }
        }
    }

    fun stopRecordingForWhisper(): File? {
        if (!isRecordingWhisper) return null
        isRecordingWhisper = false
        mainHandler.removeCallbacks(amplitudePoller)
        _isListening.value = false
        _audioLevel.value = 0f
        return try {
            mediaRecorder?.stop()
            mediaRecorder?.release()
            mediaRecorder = null
            val f = recordingFile
            recordingFile = null
            if (f != null && f.exists() && f.length() > 500L) f else null
        } catch (_: Exception) {
            runCatching { mediaRecorder?.release() }
            mediaRecorder = null
            recordingFile = null
            null
        }
    }

    fun stopListening() {
        mainHandler.post {
            if (isRecordingWhisper) {
                stopRecordingForWhisper()
            }
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {
            }
            _isListening.value = false
            _audioLevel.value = 0f
        }
    }

    fun shutdown() {
        mainHandler.post {
            stopRecordingForWhisper()
            speechRecognizer?.destroy()
            speechRecognizer = null
        }
        stopSpeaking()
        tts?.shutdown()
        tts = null
    }
}
