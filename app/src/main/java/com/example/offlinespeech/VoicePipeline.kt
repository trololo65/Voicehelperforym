package com.example.offlinespeech

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.offlinespeech.dpdfnet.DpdfNetDenoiser
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class VoicePipeline(
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onPartial(text: String)
        fun onCommitted(text: String)
        fun onEndOfUtterance()
        fun onError(error: String)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val queue = ArrayBlockingQueue<FloatArray>(QUEUE_FRAMES)

    private var engineThread: HandlerThread? = null
    private var captureThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var automaticGainControl: AutomaticGainControl? = null

    private val asr = TinyAsrEngine()
    private var denoiser: DpdfNetDenoiser? = null
    private var adaptiveGain: AdaptiveGain? = null
    private var micRangeLevel = 7
    private var minPartialLength = 3

    fun start() {
        if (running.get()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            postError(context.getString(com.example.voicehelperforym.R.string.error_no_mic_permission))
            return
        }
        if (!ModelStore.asrReady(context)) {
            postError(context.getString(com.example.voicehelperforym.R.string.status_model_missing))
            return
        }
        running.set(true)
        VoiceRuntime.update(VoiceRuntime.Status.LOADING)

        engineThread = HandlerThread("tinyasr-engine").also { it.start() }
        Handler(engineThread!!.looper).post { startEngine() }
    }

    fun stop() {
        running.set(false)
        captureThread?.interrupt()
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        engineThread?.let { thread ->
            Handler(thread.looper).post { stopEngine() }
            thread.quitSafely()
            if (thread !== Thread.currentThread()) {
                try {
                    thread.join(12_000)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
        captureThread = null
        engineThread = null
    }

    private fun startEngine() {
        try {
            val language = VoiceSettings.getLanguage(context) ?: VoiceSettings.LANG_RU
            val catalog = CommandCatalog.forLanguage(language)
            asr.load(
                ModelStore.asrFile(context).absolutePath,
                ModelStore.vadFile(context).absolutePath,
            )
            if (!running.get()) {
                stopEngine()
                return
            }
            asr.startSession(language, catalog.contextPhrases())
            setupDenoiser()
            if (!running.get()) {
                stopEngine()
                return
            }
            startCapture()
            drainLoop()
        } catch (e: Exception) {
            Log.e(TAG, "Pipeline start failed", e)
            postError(e.message ?: context.getString(com.example.voicehelperforym.R.string.error_pipeline_start))
            running.set(false)
            stopEngine()
        }
    }

    private fun setupDenoiser() {
        denoiser?.close()
        denoiser = null
        if (!VoiceSettings.isDpdfNetEnabled(context) || !ModelStore.dpdfNetReady(context)) {
            return
        }
        try {
            denoiser = DpdfNetDenoiser.create(ModelStore.dpdfNetFile(context))
        } catch (e: Exception) {
            Log.w(TAG, "DPDFNet unavailable, continuing without neural denoiser", e)
            denoiser = null
        }
    }

    private fun startCapture() {
        micRangeLevel = VoiceSettings.getMicRangeLevel(context)
        minPartialLength = VoiceSettings.getMinPartialLength(context)
        adaptiveGain = AdaptiveGain(maxGain = adaptiveMaxGain(micRangeLevel)).also { it.reset() }
        val dpdfActive = denoiser != null
        val systemNs = VoiceSettings.isNoiseSuppressionEnabled(context)

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufferBytes = maxOf(minBuffer, FRAME_SAMPLES * 2 * 16)
        // VOICE_COMMUNICATION asks the HAL for AEC/AGC. Full MODE_IN_COMMUNICATION +
        // speakerphone is not enabled: that call route often ducks STREAM_MUSIC.
        val audioSource = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            when (VoiceSettings.getAudioSourceMode(context)) {
                VoiceSettings.AUDIO_SOURCE_MODE_VOICE_RECOGNITION ->
                    MediaRecorder.AudioSource.VOICE_RECOGNITION
                else -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
            }
        } else {
            MediaRecorder.AudioSource.MIC
        }

        val record = AudioRecord(
            audioSource,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferBytes,
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("AudioRecord init failed")
        }
        audioRecord = record
        attachEffects(record, dpdfActive, systemNs)
        record.startRecording()

        captureThread = Thread({
            val buffer = ShortArray(FRAME_SAMPLES)
            var errorCount = 0
            while (running.get()) {
                val read = try {
                    record.read(buffer, 0, buffer.size)
                } catch (e: Exception) {
                    Log.e(TAG, "Audio read failed", e)
                    -1
                }
                if (read > 0) {
                    errorCount = 0
                    val pcm = FloatArray(read)
                    val gain = micGain(micRangeLevel)
                    for (i in 0 until read) {
                        pcm[i] = ((buffer[i] / 32768.0f) * gain).coerceIn(-1f, 1f)
                    }
                    try {
                        queue.put(pcm)
                    } catch (_: InterruptedException) {
                        break
                    }
                } else if (read < 0) {
                    errorCount++
                    if (errorCount >= 20) {
                        postError(context.getString(com.example.voicehelperforym.R.string.error_audio_read))
                        break
                    }
                    try {
                        Thread.sleep(40)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }, "tinyasr-capture").also { it.start() }

        VoiceRuntime.update(VoiceRuntime.Status.LISTENING)
    }

    private fun drainLoop() {
        val committed = StringBuilder()
        while (running.get()) {
            val pcm = try {
                queue.poll(50, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                break
            } ?: continue
            try {
                val cleaned = cleanForAsr(pcm) ?: continue
                val events = asr.push(cleaned)
                for (event in events) {
                    when (event) {
                        is TinyAsrEngine.Event.Partial -> {
                            if (event.text.length >= minPartialLength) {
                                val text = event.text
                                mainHandler.post { listener.onPartial(text) }
                            }
                        }
                        is TinyAsrEngine.Event.Commit -> {
                            if (event.text.isNotBlank()) {
                                if (committed.isNotEmpty()) committed.append(' ')
                                committed.append(event.text)
                                val snapshot = committed.toString()
                                mainHandler.post { listener.onCommitted(snapshot) }
                            }
                        }
                        is TinyAsrEngine.Event.Eou -> {
                            mainHandler.post { listener.onEndOfUtterance() }
                            committed.setLength(0)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Engine loop failed", e)
                postError(e.message ?: context.getString(com.example.voicehelperforym.R.string.error_recognition))
                break
            }
        }
    }

    private fun cleanForAsr(pcm: FloatArray): FloatArray? {
        // Denoise every frame, including silence and music-only audio, before VAD/tinyasr.
        val denoised = denoiser?.process(pcm) ?: pcm
        if (denoised.isEmpty()) return null
        return adaptiveGain?.process(denoised) ?: denoised
    }

    private fun attachEffects(record: AudioRecord, dpdfActive: Boolean, systemNs: Boolean) {
        val sessionId = record.audioSessionId
        if (systemNs && !dpdfActive && NoiseSuppressor.isAvailable()) {
            try {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.also { it.enabled = true }
            } catch (e: Exception) {
                Log.w(TAG, "NoiseSuppressor failed", e)
            }
        }
        if (AcousticEchoCanceler.isAvailable()) {
            try {
                echoCanceler = AcousticEchoCanceler.create(sessionId)?.also { it.enabled = true }
                Log.i(TAG, "AEC attached, enabled=${echoCanceler?.enabled}")
            } catch (e: Exception) {
                Log.w(TAG, "AEC failed", e)
            }
        }
        if (micRangeLevel > 0 && AutomaticGainControl.isAvailable()) {
            try {
                automaticGainControl = AutomaticGainControl.create(sessionId)?.also { it.enabled = true }
            } catch (e: Exception) {
                Log.w(TAG, "AGC failed", e)
            }
        }
    }

    private fun stopEngine() {
        running.set(false)
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
        releaseEffects()
        try {
            asr.finish()
        } catch (_: Exception) {
        }
        asr.close()
        try {
            denoiser?.close()
        } catch (_: Exception) {
        }
        denoiser = null
        adaptiveGain = null
        queue.clear()
    }

    private fun releaseEffects() {
        try {
            noiseSuppressor?.release()
        } catch (_: Exception) {
        }
        try {
            echoCanceler?.release()
        } catch (_: Exception) {
        }
        try {
            automaticGainControl?.release()
        } catch (_: Exception) {
        }
        noiseSuppressor = null
        echoCanceler = null
        automaticGainControl = null
    }

    private fun micGain(level: Int): Float {
        val normalized = level.coerceIn(0, 10) - 5
        if (normalized <= 0) return 1f
        return 1.0f + normalized * 0.18f
    }

    private fun adaptiveMaxGain(level: Int): Float {
        return 1.4f + level.coerceIn(0, 10) * 0.16f
    }

    private fun postError(message: String) {
        VoiceRuntime.update(VoiceRuntime.Status.ERROR, message)
        mainHandler.post { listener.onError(message) }
    }

    companion object {
        private const val TAG = "VoicePipeline"
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = 640 // 40 ms
        private const val QUEUE_FRAMES = 32
    }
}
