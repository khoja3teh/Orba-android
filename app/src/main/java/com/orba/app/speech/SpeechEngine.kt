package com.orba.app.speech

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

class SpeechEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var mediaPlayer: MediaPlayer? = null
    private var activeAudioTrack: AudioTrack? = null
    private var audioPlayThread: Thread? = null
    private val audioStopFlag = AtomicBoolean(false)

    // Ultra-fast AudioRecord PCM recorder + real-time 20ms VAD
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private val recordStopFlag = AtomicBoolean(false)
    @Volatile private var isRecordingPcm = false
    private val pcmLock = Any()
    private var capturedPcm = ByteArrayOutputStream(65536)
    private var activeRecordOutputFile: File? = null
    // Persist ambient noise floor across turns so zero calibration wait is needed!
    @Volatile private var persistedNoiseFloor = 380f

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _audioPitch = MutableStateFlow(0.5f)
    val audioPitch: StateFlow<Float> = _audioPitch.asStateFlow()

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

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.US)
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                        _audioLevel.value = 0.42f
                        val startCb = onSpeechStartedCallback
                        onSpeechStartedCallback = null
                        if (startCb != null) {
                            mainHandler.post { startCb() }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        _audioLevel.value = 0f
        _audioPitch.value = 0.5f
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
                        _audioLevel.value = 0f
        _audioPitch.value = 0.5f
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

    // ----------------- Smart Cloud Audio Playback (AudioTrack for WAV + Live Amplitude Meter) -----------------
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

    private fun trimSilence16Bit(pcm: ByteArray, sampleRate: Int, channels: Int): ByteArray {
        val frameBytes = (2 * channels).coerceAtLeast(2)
        val maxLeadTrim = minOf(pcm.size, (sampleRate * 26 / 100) * frameBytes)
        var startIdx = 0
        while (startIdx + frameBytes <= maxLeadTrim) {
            val lo = pcm[startIdx].toInt() and 0xFF
            val hi = pcm[startIdx + 1].toInt()
            val sample = (hi shl 8) or lo
            if (abs(sample) > 160) break
            startIdx += frameBytes
        }

        val maxTrailTrim = minOf(pcm.size - startIdx, (sampleRate * 26 / 100) * frameBytes)
        var endIdx = pcm.size
        val minEnd = (pcm.size - maxTrailTrim).coerceAtLeast(startIdx)
        while (endIdx - frameBytes >= minEnd) {
            val pos = endIdx - frameBytes
            val lo = pcm[pos].toInt() and 0xFF
            val hi = pcm[pos + 1].toInt()
            val sample = (hi shl 8) or lo
            if (abs(sample) > 140) break
            endIdx -= frameBytes
        }

        return if (endIdx > startIdx + frameBytes * 4 && (startIdx > 0 || endIdx < pcm.size)) {
            pcm.copyOfRange(startIdx, endIdx)
        } else {
            pcm
        }
    }

    private fun computeChunkMetrics16Bit(pcm: ByteArray, offset: Int, length: Int): Pair<Float, Float> {
        var sumSq = 0.0
        var count = 0
        var zeroCrossings = 0
        var prevSign = 0
        var i = offset
        val end = (offset + length - 1).coerceAtMost(pcm.size - 1)
        while (i < end) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val s = (hi shl 8) or lo
            sumSq += s.toDouble() * s.toDouble()
            val sign = if (s > 120) 1 else if (s < -120) -1 else 0
            if (sign != 0) {
                if (prevSign != 0 && sign != prevSign) zeroCrossings++
                prevSign = sign
            }
            count++
            i += 2
        }
        if (count == 0) return 0f to 0.5f
        val rms = sqrt(sumSq / count)
        val lvl = (rms / 6200.0).toFloat().coerceIn(0f, 1f)
        val zcrPer100 = (zeroCrossings * 100f) / count.coerceAtLeast(1)
        val pitch = if (lvl > 0.05f) ((zcrPer100 - 3.0f) / 20.0f).coerceIn(0f, 1f) else 0.5f
        return lvl to pitch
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
                _audioLevel.value = 0f
        _audioPitch.value = 0.5f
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
                pcmData = trimSilence16Bit(rawPcm, wav.sampleRate, wav.numChannels)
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
                pcmData = trimSilence16Bit(rawPcm, wav.sampleRate, wav.numChannels)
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
        val bufferSize = maxOf(minBuf, 6144)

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
                val chunkSize = 1536
                while (offset < pcmData.size && !audioStopFlag.get()) {
                    val toWrite = minOf(chunkSize, pcmData.size - offset)
                    if (encoding == AudioFormat.ENCODING_PCM_16BIT) {
                        val (lvl, pitch) = computeChunkMetrics16Bit(pcmData, offset, toWrite)
                        _audioLevel.value = lvl
                        _audioPitch.value = pitch
                    } else {
                        _audioLevel.value = 0.45f
                        _audioPitch.value = 0.5f
                    }
                    val written = track.write(pcmData, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                }

                if (!audioStopFlag.get()) {
                    val estimatedMs = ((totalFrames.toLong() * 1000L) / wav.sampleRate.coerceAtLeast(8000)).coerceAtLeast(150L)
                    val deadline = System.currentTimeMillis() + (estimatedMs / clampedSpeed).toLong() + 900L
                    var lastHead = -1
                    var stagnantTicks = 0
                    while (!audioStopFlag.get() && System.currentTimeMillis() < deadline) {
                        val head = runCatching { track.playbackHeadPosition }.getOrDefault(totalFrames)
                        if (head >= totalFrames - 160) break
                        if (head == lastHead) {
                            stagnantTicks++
                            if (stagnantTicks >= 5) break
                        } else {
                            lastHead = head
                            stagnantTicks = 0
                        }
                        try {
                            Thread.sleep(24L)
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
                _audioLevel.value = 0f
        _audioPitch.value = 0.5f

                if (!wasStopped && onDone != null) {
                    mainHandler.post { onDone() }
                }
            } catch (e: Exception) {
                runCatching { track?.release() }
                if (activeAudioTrack === track) activeAudioTrack = null
                _isSpeaking.value = false
                _audioLevel.value = 0f
        _audioPitch.value = 0.5f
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
                    _audioLevel.value = 0.55f
                    onStart?.invoke()
                    player.start()
                }
                setOnCompletionListener { player ->
                    _isSpeaking.value = false
                    _audioLevel.value = 0f
        _audioPitch.value = 0.5f
                    runCatching { player.release() }
                    if (mediaPlayer === player) mediaPlayer = null
                    onDone?.invoke()
                }
                setOnErrorListener { player, what, extra ->
                    _isSpeaking.value = false
                    _audioLevel.value = 0f
        _audioPitch.value = 0.5f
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
            _audioLevel.value = 0f
        _audioPitch.value = 0.5f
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
        _audioLevel.value = 0f
        _audioPitch.value = 0.5f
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
                            val normalized = ((rmsdB + 2f) / 11f).coerceIn(0f, 1f)
                            _audioLevel.value = normalized
                        }

                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            _isListening.value = false
                            _vadHearingSpeech.value = false
                            _audioLevel.value = 0f
        _audioPitch.value = 0.5f
                        }

                        override fun onError(error: Int) {
                            _isListening.value = false
                            _vadHearingSpeech.value = false
                            _audioLevel.value = 0f
        _audioPitch.value = 0.5f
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
        _audioPitch.value = 0.5f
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
                                val lastWord = partial.trim().substringAfterLast(' ')
                                val hash = lastWord.fold(0) { acc, ch -> (acc * 31 + ch.code) and 0xFFFF }
                                val lenBias = (1f - (lastWord.length.coerceAtMost(12) / 16f)) * 0.35f
                                _audioPitch.value = (((hash % 100) / 150f) + lenBias).coerceIn(0.1f, 0.95f)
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
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
                }
                speechRecognizer?.startListening(intent)
            } catch (e: Exception) {
                _isListening.value = false
                onError(-2, e.message ?: "Failed to start microphone.")
            }
        }
    }

    // ----------------- Ultra-Fast AudioRecord 16kHz PCM + 20ms Real-Time VAD -----------------
    @SuppressLint("MissingPermission")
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

            val sampleRate = 16000
            val channelIn = AudioFormat.CHANNEL_IN_MONO
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelIn, encoding).coerceAtLeast(3200)
            val bufSize = maxOf(minBuf * 2, 6400)

            val recorder = runCatching {
                AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(encoding)
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelIn)
                            .build()
                    )
                    .setBufferSizeInBytes(bufSize)
                    .build()
            }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                ?: runCatching {
                    AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.MIC)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(encoding)
                                .setSampleRate(sampleRate)
                                .setChannelMask(channelIn)
                                .build()
                        )
                        .setBufferSizeInBytes(bufSize)
                        .build()
                }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }

            if (recorder == null) {
                onError("Could not open microphone.")
                return@runOnMain
            }

            audioRecord = recorder
            activeRecordOutputFile = outputFile
            synchronized(pcmLock) {
                capturedPcm = ByteArrayOutputStream(65536)
            }
            recordStopFlag.set(false)
            isRecordingPcm = true
            _isListening.value = true
            _vadHearingSpeech.value = false
            _partialText.value = ""

            try {
                recorder.startRecording()
            } catch (e: Exception) {
                runCatching { recorder.release() }
                audioRecord = null
                isRecordingPcm = false
                _isListening.value = false
                onError("Mic start failed: ${e.message}")
                return@runOnMain
            }

            val thread = Thread {
                val frameSamples = 320 // 20ms @ 16kHz
                val shortBuf = ShortArray(frameSamples)
                val byteBuf = ByteArray(frameSamples * 2)

                // 300ms pre-roll ring buffer (15 x 20ms frames) so the first syllable is NEVER clipped!
                val preRoll = ArrayDeque<ByteArray>(16)

                var speechDetected = false
                var speechFrames = 0
                var consecutiveVoice = 0
                var firstSpeechMs = 0L
                var lastSpeechMs = 0L
                var noiseFloor = persistedNoiseFloor.coerceIn(140f, 1200f)
                val startMs = System.currentTimeMillis()
                var autoTriggeredFile: File? = null

                try {
                    while (!recordStopFlag.get()) {
                        val read = recorder.read(shortBuf, 0, frameSamples)
                        if (read <= 0) continue

                        var sumSq = 0.0
                        var zcr = 0
                        var prevSign = 0
                        for (i in 0 until read) {
                            val s = shortBuf[i].toInt()
                            sumSq += s.toDouble() * s.toDouble()
                            val sign = if (s > 120) 1 else if (s < -120) -1 else 0
                            if (sign != 0) {
                                if (prevSign != 0 && sign != prevSign) zcr++
                                prevSign = sign
                            }
                            byteBuf[i * 2] = (s and 0xFF).toByte()
                            byteBuf[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                        }
                        val rms = sqrt(sumSq / read).toFloat()
                        val normalized = ((rms - noiseFloor * 0.5f) / 3800f).coerceIn(0f, 1f)
                        _audioLevel.value = normalized
                        if (normalized > 0.06f) {
                            val zcrPer100 = (zcr * 100f) / read.coerceAtLeast(1)
                            _audioPitch.value = ((zcrPer100 - 3.5f) / 22.0f).coerceIn(0f, 1f)
                        } else {
                            _audioPitch.value = 0.5f
                        }

                        val frameBytes = byteBuf.copyOf(read * 2)

                        if (!autoStopOnSilence) {
                            synchronized(pcmLock) { capturedPcm.write(frameBytes) }
                            continue
                        }

                        val now = System.currentTimeMillis()
                        val startThreshold = maxOf(680f, noiseFloor * 2.1f)
                        val holdThreshold = maxOf(430f, noiseFloor * 1.4f)

                        if (!speechDetected) {
                            preRoll.addLast(frameBytes)
                            if (preRoll.size > 15) preRoll.removeFirst()

                            if (rms >= startThreshold) {
                                consecutiveVoice++
                                if (consecutiveVoice >= 2) {
                                    speechDetected = true
                                    firstSpeechMs = now
                                    lastSpeechMs = now
                                    speechFrames = 2
                                    _vadHearingSpeech.value = true
                                    synchronized(pcmLock) {
                                        for (chunk in preRoll) capturedPcm.write(chunk)
                                    }
                                    preRoll.clear()
                                }
                            } else {
                                consecutiveVoice = 0
                                if (rms > 20f && rms < startThreshold) {
                                    noiseFloor = (noiseFloor * 0.94f + rms * 0.06f).coerceIn(140f, 1200f)
                                    persistedNoiseFloor = noiseFloor
                                }
                                // No-op idle recycle after 30s of total silence
                                if (now - startMs > 30000L) {
                                    break
                                }
                            }
                        } else {
                            synchronized(pcmLock) { capturedPcm.write(frameBytes) }
                            if (rms >= holdThreshold) {
                                lastSpeechMs = now
                                speechFrames++
                            }
                            val silenceMs = now - lastSpeechMs
                            val spokenMs = lastSpeechMs - firstSpeechMs
                            // Snappy human-like cutoff: 520ms after normal speech, 680ms after tiny word
                            val cutoffMs = if (spokenMs >= 420L) 520L else 680L
                            if (silenceMs >= cutoffMs || (now - firstSpeechMs) >= 24000L) {
                                if (speechFrames >= 5) {
                                    autoTriggeredFile = writeCapturedWav(outputFile, sampleRate)
                                }
                                break
                            }
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    runCatching {
                        recorder.stop()
                        recorder.release()
                    }
                    if (audioRecord === recorder) audioRecord = null
                    isRecordingPcm = false
                    _isListening.value = false
                    _vadHearingSpeech.value = false
                    _audioLevel.value = 0f
        _audioPitch.value = 0.5f

                    if (!recordStopFlag.get() && autoStopOnSilence) {
                        val readyFile = autoTriggeredFile
                        if (readyFile != null && onAutoStop != null) {
                            mainHandler.post { onAutoStop(readyFile) }
                        } else if (onSilenceRestart != null) {
                            mainHandler.post { onSilenceRestart() }
                        }
                    }
                }
            }
            recordThread = thread
            thread.start()
        }
    }

    private fun writeCapturedWav(outFile: File, sampleRate: Int): File? {
        val pcmBytes = synchronized(pcmLock) { capturedPcm.toByteArray() }
        if (pcmBytes.size < 3200) return null // < 100ms
        return try {
            val header = buildWavHeader(pcmBytes.size, sampleRate, channels = 1, bitsPerSample = 16)
            FileOutputStream(outFile).use { fos ->
                fos.write(header)
                fos.write(pcmBytes)
            }
            outFile
        } catch (_: Exception) {
            null
        }
    }

    private fun buildWavHeader(dataSize: Int, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = (channels * bitsPerSample / 8).toShort()
        val buf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1) // PCM
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(byteRate)
        buf.putShort(blockAlign)
        buf.putShort(bitsPerSample.toShort())
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        return buf.array()
    }

    private fun stopRecordingForWhisperImmediate(): File? {
        if (!isRecordingPcm && recordThread == null) return null
        recordStopFlag.set(true)
        isRecordingPcm = false
        runCatching { audioRecord?.stop() }
        runCatching { recordThread?.join(250L) }
        recordThread = null
        _isListening.value = false
        _vadHearingSpeech.value = false
        _audioLevel.value = 0f
        _audioPitch.value = 0.5f

        val outFile = activeRecordOutputFile
        activeRecordOutputFile = null
        return if (outFile != null) writeCapturedWav(outFile, 16000) else null
    }

    fun stopRecordingForWhisper(): File? {
        return stopRecordingForWhisperImmediate()
    }

    private fun stopListeningImmediate() {
        if (isRecordingPcm || recordThread != null) {
            recordStopFlag.set(true)
            isRecordingPcm = false
            runCatching { audioRecord?.stop() }
            runCatching { recordThread?.join(200L) }
            recordThread = null
            activeRecordOutputFile = null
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
        _audioPitch.value = 0.5f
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
