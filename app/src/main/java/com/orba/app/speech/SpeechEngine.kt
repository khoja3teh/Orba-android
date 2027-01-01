package com.orba.app.speech

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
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
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

class SpeechEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var mediaPlayer: MediaPlayer? = null
    private var activeAudioTrack: AudioTrack? = null
    private var audioPlayThread: Thread? = null
    private val audioStopFlag = AtomicBoolean(false)

    private var mediaRecorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var isRecordingWhisper = false

    // Fast VAD state for Handsfree Whisper mode
    private var vadEnabled = false
    private var vadOnAutoStop: ((File) -> Unit)? = null
    private var vadOnSilenceRestart: (() -> Unit)? = null
    private var vadStartMs = 0L
    private var vadSpeechDetected = false
    private var vadFirstSpeechMs = 0L
    private var vadConsecutiveSpeechTicks = 0
    private var vadLastSpeechMs = 0L
    private var vadNoiseFloor = 500f
    private var vadCalibrationSamples = 0

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _vadHearingSpeech = MutableStateFlow(false)
    val vadHearingSpeech: StateFlow<Boolean> = _vadHearingSpeech.asStateFlow()

    private var onSpeechStartedCallback: (() -> Unit)? = null
    private var onSpeechFinishedCallback: (() -> Unit)? = null
    private val vocalCueRegex = Regex("\\[[^\\]]+\\]")

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private val amplitudePoller = object : Runnable {
        override fun run() {
            if (!isRecordingWhisper) return
            val amp = runCatching { mediaRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
            _audioLevel.value = (amp / 12000f).coerceIn(0f, 1f)

            if (vadEnabled) {
                val now = System.currentTimeMillis()
                val elapsed = now - vadStartMs

                // Fast 220ms ambient noise calibration
                if (elapsed < 220L) {
                    if (amp > 0) {
                        vadNoiseFloor = if (vadCalibrationSamples == 0) {
                            amp.toFloat()
                        } else {
                            (vadNoiseFloor * 0.7f) + (amp * 0.3f)
                        }
                        vadCalibrationSamples++
                    }
                } else {
                    val clampedFloor = vadNoiseFloor.coerceIn(200f, 2000f)
                    val speechStartThreshold = maxOf(1050f, clampedFloor * 2.0f)
                    val speechHoldThreshold = maxOf(680f, clampedFloor * 1.35f)

                    if (!vadSpeechDetected) {
                        if (amp >= speechStartThreshold) {
                            vadConsecutiveSpeechTicks++
                            if (vadConsecutiveSpeechTicks >= 2) {
                                vadSpeechDetected = true
                                vadFirstSpeechMs = now
                                vadLastSpeechMs = now
                                _vadHearingSpeech.value = true
                            }
                        } else {
                            vadConsecutiveSpeechTicks = 0
                            if (amp > 0 && amp < speechStartThreshold) {
                                vadNoiseFloor = (vadNoiseFloor * 0.94f) + (amp * 0.06f)
                            }
                            if (elapsed > 22000L) {
                                val cb = vadOnSilenceRestart
                                stopRecordingForWhisperImmediate()
                                cb?.invoke()
                                return
                            }
                        }
                    } else {
                        if (amp >= speechHoldThreshold) {
                            vadLastSpeechMs = now
                        }
                        val silenceMs = now - vadLastSpeechMs
                        val spokenDuration = vadLastSpeechMs - vadFirstSpeechMs
                        // Snappy 780ms silence cutoff (950ms if utterance is still very short)
                        val silenceTarget = if (spokenDuration >= 450L) 780L else 980L
                        if (silenceMs >= silenceTarget || elapsed >= 35000L) {
                            val cb = vadOnAutoStop
                            val restartCb = vadOnSilenceRestart
                            val file = stopRecordingForWhisperImmediate()
                            if (file != null && cb != null) {
                                cb(file)
                            } else {
                                restartCb?.invoke()
                            }
                            return
                        }
                    }
                }
            }

            mainHandler.postDelayed(this, 65L)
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
                        val startCb = onSpeechStartedCallback
                        onSpeechStartedCallback = null
                        if (startCb != null) {
                            mainHandler.post { startCb() }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        val cb = onSpeechFinishedCallback
                        onSpeechFinishedCallback = null
                        onSpeechStartedCallback = null
                        if (cb != null) {
                            mainHandler.post { cb() }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        onSpeechStartedCallback = null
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
        onStart: (() -> Unit)? = null,
        onDone: (() -> Unit)? = null
    ) {
        runOnMain {
            val cleanText = text.replace(vocalCueRegex, "").trim()
            if (!ttsReady || cleanText.isBlank()) {
                onStart?.invoke()
                onDone?.invoke()
                return@runOnMain
            }
            stopListeningImmediate()
            stopAudioPlaybackOnly()
            onSpeechStartedCallback = onStart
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
    }

    // ----------------- Smart Cloud Audio Playback (AudioTrack for WAV + MediaPlayer for MP3/etc) -----------------
    private data class ParsedWav(
        val audioFormat: Int,
        val numChannels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val dataOffset: Int,
        val dataLength: Int
    )

    private fun parseWavHeader(bytes: ByteArray): ParsedWav? {
        if (bytes.size < 44) return null
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var audioFormat = 1
        var numChannels = 1
        var sampleRate = 24000
        var bitsPerSample = 16
        var fmtFound = false
        var dataOffset = -1
        var dataLength = 0

        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
            val rawSize = buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL
            pos += 8

            if (chunkId == "fmt " && pos + 16 <= bytes.size) {
                audioFormat = buf.getShort(pos).toInt() and 0xFFFF
                numChannels = buf.getShort(pos + 2).toInt() and 0xFFFF
                sampleRate = buf.getInt(pos + 4)
                bitsPerSample = buf.getShort(pos + 14).toInt() and 0xFFFF
                if (audioFormat == 0xFFFE && pos + 26 <= bytes.size) {
                    audioFormat = buf.getShort(pos + 24).toInt() and 0xFFFF
                }
                fmtFound = true
            } else if (chunkId == "data") {
                dataOffset = pos
                val remaining = bytes.size - pos
                dataLength = if (rawSize == 0L || rawSize == 0xFFFFFFFFL || rawSize > remaining.toLong()) {
                    remaining
                } else {
                    rawSize.toInt()
                }
                break
            }

            if (rawSize > Int.MAX_VALUE.toLong() || rawSize < 0L) break
            val padded = rawSize.toInt() + (rawSize.toInt() and 1)
            if (padded <= 0 || pos + padded > bytes.size) break
            pos += padded
        }

        if (!fmtFound || dataOffset < 0 || dataLength <= 0) return null
        return ParsedWav(
            audioFormat = audioFormat,
            numChannels = numChannels,
            sampleRate = sampleRate,
            bitsPerSample = bitsPerSample,
            dataOffset = dataOffset,
            dataLength = dataLength
        )
    }

    private fun trimLeadingSilence16Bit(pcm: ByteArray, sampleRate: Int, channels: Int): ByteArray {
        val frameBytes = (2 * channels).coerceAtLeast(2)
        val maxTrimBytes = minOf(pcm.size, (sampleRate * 22 / 100) * frameBytes) // up to 220ms
        var idx = 0
        while (idx + frameBytes <= maxTrimBytes) {
            val lo = pcm[idx].toInt() and 0xFF
            val hi = pcm[idx + 1].toInt()
            val sample = (hi shl 8) or lo
            if (abs(sample) > 140) break
            idx += frameBytes
        }
        return if (idx > frameBytes * 4 && idx < pcm.size) {
            pcm.copyOfRange(idx, pcm.size)
        } else {
            pcm
        }
    }

    private fun repairWavHeaderInPlace(file: File, bytes: ByteArray, wav: ParsedWav) {
        try {
            val fixed = bytes.copyOf()
            val bb = ByteBuffer.wrap(fixed).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(4, (fixed.size - 8).coerceAtLeast(0))
            if (wav.dataOffset >= 4) {
                bb.putInt(wav.dataOffset - 4, wav.dataLength)
            }
            file.writeBytes(fixed)
        } catch (_: Exception) {
        }
    }

    fun playAudioFile(
        file: File,
        speed: Float = 1.0f,
        onStart: (() -> Unit)? = null,
        onDone: (() -> Unit)? = null,
        onError: (String) -> Unit
    ) {
        runOnMain {
            stopListeningImmediate()
            stopSpeakingImmediate()
            try {
                val bytes = file.readBytes()
                if (bytes.size < 44) {
                    onError("Audio file too small (${bytes.size} bytes)")
                    return@runOnMain
                }

                val parsedWav = parseWavHeader(bytes)
                if (parsedWav != null && (parsedWav.audioFormat == 1 || parsedWav.audioFormat == 3)) {
                    playWavWithAudioTrack(bytes, parsedWav, speed, onStart, onDone, onError)
                } else {
                    if (parsedWav != null) {
                        repairWavHeaderInPlace(file, bytes, parsedWav)
                    }
                    playWithMediaPlayer(file, bytes, speed, onStart, onDone, onError)
                }
            } catch (e: Exception) {
                _isSpeaking.value = false
                onError(e.message ?: "Failed to read audio.")
            }
        }
    }

    private fun playWavWithAudioTrack(
        bytes: ByteArray,
        wav: ParsedWav,
        speed: Float,
        onStart: (() -> Unit)?,
        onDone: (() -> Unit)?,
        onError: (String) -> Unit
    ) {
        audioStopFlag.set(false)

        val channelMask = if (wav.numChannels <= 1) {
            AudioFormat.CHANNEL_OUT_MONO
        } else {
            AudioFormat.CHANNEL_OUT_STEREO
        }

        val encoding: Int
        val pcmData: ByteArray
        val bytesPerSampleOut: Int

        when {
            wav.audioFormat == 3 && wav.bitsPerSample == 32 -> {
                encoding = AudioFormat.ENCODING_PCM_FLOAT
                bytesPerSampleOut = 4
                val alignedLen = wav.dataLength - (wav.dataLength % (4 * wav.numChannels))
                pcmData = bytes.copyOfRange(wav.dataOffset, wav.dataOffset + alignedLen)
            }
            wav.audioFormat == 1 && wav.bitsPerSample == 16 -> {
                encoding = AudioFormat.ENCODING_PCM_16BIT
                bytesPerSampleOut = 2
                val alignedLen = wav.dataLength - (wav.dataLength % (2 * wav.numChannels))
                val rawPcm = bytes.copyOfRange(wav.dataOffset, wav.dataOffset + alignedLen)
                pcmData = trimLeadingSilence16Bit(rawPcm, wav.sampleRate, wav.numChannels)
            }
            wav.audioFormat == 1 && wav.bitsPerSample == 24 -> {
                encoding = AudioFormat.ENCODING_PCM_16BIT
                bytesPerSampleOut = 2
                val sampleCount = wav.dataLength / 3
                val rawPcm = ByteArray(sampleCount * 2)
                var src = wav.dataOffset
                var dst = 0
                for (i in 0 until sampleCount) {
                    rawPcm[dst] = bytes[src + 1]
                    rawPcm[dst + 1] = bytes[src + 2]
                    src += 3
                    dst += 2
                }
                pcmData = trimLeadingSilence16Bit(rawPcm, wav.sampleRate, wav.numChannels)
            }
            wav.audioFormat == 1 && wav.bitsPerSample == 8 -> {
                encoding = AudioFormat.ENCODING_PCM_8BIT
                bytesPerSampleOut = 1
                pcmData = bytes.copyOfRange(wav.dataOffset, wav.dataOffset + wav.dataLength)
            }
            else -> {
                onError("Unsupported WAV PCM format (fmt=${wav.audioFormat}, bits=${wav.bitsPerSample})")
                return
            }
        }

        val frameSize = (bytesPerSampleOut * wav.numChannels).coerceAtLeast(1)
        val totalFrames = pcmData.size / frameSize
        val minBuf = AudioTrack.getMinBufferSize(wav.sampleRate, channelMask, encoding)
        val bufferSize = maxOf(minBuf, 8192)

        val thread = Thread {
            var track: AudioTrack? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(encoding)
                            .setSampleRate(wav.sampleRate)
                            .setChannelMask(channelMask)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                activeAudioTrack = track

                val clampedSpeed = speed.coerceIn(0.65f, 1.45f)
                if (abs(clampedSpeed - 1.0f) > 0.02f) {
                    runCatching {
                        track.playbackParams = track.playbackParams.setSpeed(clampedSpeed)
                    }
                }

                _isSpeaking.value = true
                if (onStart != null) {
                    mainHandler.post { onStart() }
                }
                track.play()

                var offset = 0
                val chunkSize = 2048
                while (offset < pcmData.size && !audioStopFlag.get()) {
                    val toWrite = minOf(chunkSize, pcmData.size - offset)
                    val written = track.write(pcmData, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                }

                if (!audioStopFlag.get()) {
                    val estimatedMs = ((totalFrames.toLong() * 1000L) / wav.sampleRate.coerceAtLeast(8000)).coerceAtLeast(180L)
                    val deadline = System.currentTimeMillis() + (estimatedMs / clampedSpeed).toLong() + 1400L
                    var lastHead = -1
                    var stagnantTicks = 0
                    while (!audioStopFlag.get() && System.currentTimeMillis() < deadline) {
                        val head = runCatching { track.playbackHeadPosition }.getOrDefault(totalFrames)
                        if (head >= totalFrames - 128) break
                        if (head == lastHead) {
                            stagnantTicks++
                            if (stagnantTicks >= 8) break
                        } else {
                            lastHead = head
                            stagnantTicks = 0
                        }
                        try {
                            Thread.sleep(30L)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }

                val wasStopped = audioStopFlag.get()
                runCatching {
                    track.pause()
                    track.flush()
                    track.stop()
                    track.release()
                }
                if (activeAudioTrack === track) activeAudioTrack = null
                _isSpeaking.value = false

                if (!wasStopped && onDone != null) {
                    mainHandler.post { onDone() }
                }
            } catch (e: Exception) {
                runCatching { track?.release() }
                if (activeAudioTrack === track) activeAudioTrack = null
                _isSpeaking.value = false
                if (!audioStopFlag.get()) {
                    mainHandler.post { onError("AudioTrack error: ${e.message}") }
                }
            }
        }
        audioPlayThread = thread
        thread.start()
    }

    private fun playWithMediaPlayer(
        file: File,
        bytes: ByteArray,
        speed: Float,
        onStart: (() -> Unit)?,
        onDone: (() -> Unit)?,
        onError: (String) -> Unit
    ) {
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                FileInputStream(file).use { fis ->
                    setDataSource(fis.fd)
                }
                setOnPreparedListener { player ->
                    runCatching {
                        val clampedSpeed = speed.coerceIn(0.6f, 1.5f)
                        if (abs(clampedSpeed - 1.0f) > 0.02f) {
                            player.playbackParams = player.playbackParams.setSpeed(clampedSpeed)
                        }
                    }
                    _isSpeaking.value = true
                    onStart?.invoke()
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
                    val headHex = bytes.take(8).joinToString("") { String.format(Locale.US, "%02X", it) }
                    onError("MediaPlayer error ($what/$extra, hdr=$headHex, sz=${bytes.size})")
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

    private fun stopAudioPlaybackOnly() {
        audioStopFlag.set(true)
        runCatching {
            activeAudioTrack?.let { tr ->
                tr.pause()
                tr.flush()
                tr.stop()
            }
        }
        runCatching { audioPlayThread?.interrupt() }
        audioPlayThread = null
        runCatching {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
    }

    private fun stopSpeakingImmediate() {
        onSpeechStartedCallback = null
        onSpeechFinishedCallback = null
        runCatching { tts?.stop() }
        stopAudioPlaybackOnly()
        _isSpeaking.value = false
    }

    fun stopSpeaking() {
        runOnMain { stopSpeakingImmediate() }
    }

    // ----------------- Android Native STT -----------------
    fun startListening(
        onResult: (String) -> Unit,
        onError: (Int, String) -> Unit
    ) {
        runOnMain {
            stopSpeakingImmediate()
            stopListeningImmediate()
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                onError(-1, "Android speech recognition is unavailable. Switch Voice Input to Groq Whisper in Settings.")
                return@runOnMain
            }

            try {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            _isListening.value = true
                            _partialText.value = ""
                        }

                        override fun onBeginningOfSpeech() {
                            _vadHearingSpeech.value = true
                        }

                        override fun onRmsChanged(rmsdB: Float) {
                            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                            _audioLevel.value = normalized
                        }

                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            _isListening.value = false
                            _vadHearingSpeech.value = false
                            _audioLevel.value = 0f
                        }

                        override fun onError(error: Int) {
                            _isListening.value = false
                            _vadHearingSpeech.value = false
                            _audioLevel.value = 0f
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Tap mic to try again."
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                                SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                    "Speech recognition needs internet or offline English pack."
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                                11 -> "Speech server disconnected (code 11)."
                                else -> "Voice input stopped (code $error)."
                            }
                            onError(error, msg)
                        }

                        override fun onResults(results: Bundle?) {
                            _isListening.value = false
                            _vadHearingSpeech.value = false
                            _audioLevel.value = 0f
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val best = matches?.firstOrNull()?.trim().orEmpty()
                            _partialText.value = ""
                            if (best.isNotEmpty()) {
                                onResult(best)
                            } else {
                                onError(SpeechRecognizer.ERROR_NO_MATCH, "Didn't catch any words. Try again.")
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
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2200L)
                }
                speechRecognizer?.startListening(intent)
            } catch (e: Exception) {
                _isListening.value = false
                onError(-2, e.message ?: "Failed to start microphone.")
            }
        }
    }

    // ----------------- Whisper Audio Recorder + Fast Auto-Silence VAD -----------------
    fun startRecordingForWhisper(
        outputFile: File,
        autoStopOnSilence: Boolean = false,
        onAutoStop: ((File) -> Unit)? = null,
        onSilenceRestart: (() -> Unit)? = null,
        onError: (String) -> Unit
    ) {
        runOnMain {
            stopSpeakingImmediate()
            stopListeningImmediate()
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
                    setAudioEncodingBitRate(32000)
                    setOutputFile(outputFile.absolutePath)
                    prepare()
                    start()
                }
                mediaRecorder = recorder
                recordingFile = outputFile
                isRecordingWhisper = true

                vadEnabled = autoStopOnSilence
                vadOnAutoStop = onAutoStop
                vadOnSilenceRestart = onSilenceRestart
                vadStartMs = System.currentTimeMillis()
                vadSpeechDetected = false
                vadFirstSpeechMs = 0L
                vadConsecutiveSpeechTicks = 0
                vadLastSpeechMs = vadStartMs
                vadNoiseFloor = 500f
                vadCalibrationSamples = 0
                _vadHearingSpeech.value = false

                _isListening.value = true
                _partialText.value = ""
                mainHandler.postDelayed(amplitudePoller, 65L)
            } catch (e: Exception) {
                isRecordingWhisper = false
                vadEnabled = false
                _isListening.value = false
                onError("Recorder failed: ${e.message}")
            }
        }
    }

    private fun stopRecordingForWhisperImmediate(): File? {
        if (!isRecordingWhisper) return null
        isRecordingWhisper = false
        vadEnabled = false
        vadOnAutoStop = null
        vadOnSilenceRestart = null
        mainHandler.removeCallbacks(amplitudePoller)
        _isListening.value = false
        _vadHearingSpeech.value = false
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

    fun stopRecordingForWhisper(): File? {
        return stopRecordingForWhisperImmediate()
    }

    private fun stopListeningImmediate() {
        if (isRecordingWhisper) {
            stopRecordingForWhisperImmediate()
        }
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
            speechRecognizer = null
        } catch (_: Exception) {
        }
        _isListening.value = false
        _vadHearingSpeech.value = false
        _audioLevel.value = 0f
    }

    fun stopListening() {
        runOnMain { stopListeningImmediate() }
    }

    fun shutdown() {
        runOnMain {
            stopListeningImmediate()
            stopSpeakingImmediate()
        }
        tts?.shutdown()
        tts = null
    }
}
