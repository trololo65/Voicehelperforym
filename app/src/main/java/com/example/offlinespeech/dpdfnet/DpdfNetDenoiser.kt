package com.example.offlinespeech.dpdfnet

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Streaming DPDFNet (official T=1 ONNX): 16 kHz, 20 ms window, 10 ms hop.
 * The caller feeds arbitrary PCM chunks; output is hop-aligned enhanced audio.
 */
class DpdfNetDenoiser private constructor(
    private val env: OrtEnvironment,
    private val session: OrtSession,
    private val specName: String,
    private val stateName: String,
    private val initState: FloatArray,
    private val stateShape: LongArray,
) : AutoCloseable {

    private val fft = Fft320()
    private val window = vorbisWindow(WIN)
    private val analysis = FloatArray(WIN)
    private val ola = FloatArray(WIN)
    private val frame = FloatArray(WIN)
    private val specRe = FloatArray(BINS)
    private val specIm = FloatArray(BINS)
    private val specPacked = FloatArray(BINS * 2)
    private val enhancedPacked = FloatArray(BINS * 2)
    private val enhancedRe = FloatArray(BINS)
    private val enhancedIm = FloatArray(BINS)
    private val hopOut = FloatArray(HOP)
    private var state = initState.copyOf()
    private val pendingIn = FloatArray(HOP)
    private var pendingCount = 0
    private val pendingOut = ArrayList<Float>(HOP * 4)

    fun reset() {
        analysis.fill(0f)
        ola.fill(0f)
        pendingCount = 0
        pendingOut.clear()
        state = initState.copyOf()
    }

    fun process(input: FloatArray, length: Int = input.size): FloatArray {
        pendingOut.clear()
        var offset = 0
        while (offset < length) {
            val take = minOf(HOP - pendingCount, length - offset)
            System.arraycopy(input, offset, pendingIn, pendingCount, take)
            pendingCount += take
            offset += take
            if (pendingCount == HOP) {
                processHop(pendingIn)
                pendingCount = 0
            }
        }
        return pendingOut.toFloatArray()
    }

    private fun processHop(hop: FloatArray) {
        System.arraycopy(analysis, HOP, analysis, 0, WIN - HOP)
        System.arraycopy(hop, 0, analysis, WIN - HOP, HOP)
        for (i in 0 until WIN) {
            frame[i] = analysis[i] * window[i]
        }
        fft.rfft(frame, specRe, specIm)
        for (k in 0 until BINS) {
            specPacked[k * 2] = specRe[k]
            specPacked[k * 2 + 1] = specIm[k]
        }

        val specTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(specPacked),
            longArrayOf(1, 1, BINS.toLong(), 2),
        )
        val stateTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(state),
            stateShape,
        )
        specTensor.use { spec ->
            stateTensor.use { st ->
                session.run(mapOf(specName to spec, stateName to st)).use { result ->
                    copyTensor(result.get(0) as OnnxTensor, enhancedPacked)
                    val nextState = FloatArray(state.size)
                    copyTensor(result.get(1) as OnnxTensor, nextState)
                    state = nextState
                }
            }
        }

        for (k in 0 until BINS) {
            enhancedRe[k] = enhancedPacked[k * 2]
            enhancedIm[k] = enhancedPacked[k * 2 + 1]
        }
        fft.irfft(enhancedRe, enhancedIm, frame)
        for (i in 0 until WIN) {
            frame[i] *= window[i]
        }
        System.arraycopy(ola, HOP, ola, 0, WIN - HOP)
        for (i in WIN - HOP until WIN) {
            ola[i] = 0f
        }
        for (i in 0 until WIN) {
            ola[i] += frame[i]
        }
        System.arraycopy(ola, 0, hopOut, 0, HOP)
        for (sample in hopOut) {
            pendingOut.add(sample.coerceIn(-1f, 1f))
        }
    }

    override fun close() {
        session.close()
    }

    companion object {
        private const val TAG = "DpdfNetDenoiser"
        const val SAMPLE_RATE = 16_000
        const val WIN = 320
        const val HOP = 160
        const val BINS = 161

        fun create(modelFile: File): DpdfNetDenoiser {
            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(1)
                setInterOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val session = env.createSession(modelFile.absolutePath, options)
            if (session.inputNames.size < 2 || session.outputNames.size < 2) {
                session.close()
                throw IllegalStateException("DPDFNet ONNX must expose spec and state tensors")
            }
            val specName = pickName(session.inputNames, "spec") ?: session.inputNames.elementAt(0)
            val stateName = pickName(session.inputNames, "state") ?: session.inputNames.elementAt(1)
            val initState = loadInitialState(session)
            val stateShape = resolveStateShape(session, stateName, initState.size)
            Log.i(TAG, "DPDFNet ready, state=${initState.size}, shape=${stateShape.contentToString()}, inputs=$specName/$stateName")
            return DpdfNetDenoiser(
                env,
                session,
                specName,
                stateName,
                initState,
                stateShape,
            )
        }

        private fun pickName(names: Set<String>, token: String): String? {
            return names.firstOrNull { it.contains(token, ignoreCase = true) }
        }

        private fun copyTensor(tensor: OnnxTensor, dest: FloatArray) {
            val buffer = tensor.floatBuffer
            val count = minOf(dest.size, buffer.remaining())
            buffer.get(dest, 0, count)
        }

        private fun resolveStateShape(session: OrtSession, stateName: String, stateSize: Int): LongArray {
            val info = session.inputInfo[stateName]?.info
            val shape = (info as? ai.onnxruntime.TensorInfo)?.shape
            if (shape != null && shape.isNotEmpty() && shape.all { it > 0 }) {
                return shape
            }
            return longArrayOf(stateSize.toLong())
        }

        private fun loadInitialState(session: OrtSession): FloatArray {
            val meta = session.metadata.customMetadata
            val stateSize = meta["state_size"]?.toIntOrNull()
                ?: throw IllegalStateException("DPDFNet model is missing state_size")
            val erbSize = meta["erb_norm_state_size"]?.toIntOrNull() ?: 0
            val specSize = meta["spec_norm_state_size"]?.toIntOrNull() ?: 0
            val erbInit = parseFloats(meta["erb_norm_init"])
            val specInit = parseFloats(meta["spec_norm_init"])
            val state = FloatArray(stateSize)
            if (erbInit.size >= erbSize) {
                System.arraycopy(erbInit, 0, state, 0, erbSize)
            }
            if (specInit.size >= specSize) {
                System.arraycopy(specInit, 0, state, erbSize, specSize)
            }
            return state
        }

        private fun parseFloats(raw: String?): FloatArray {
            if (raw.isNullOrBlank()) return FloatArray(0)
            return raw.split(',').map { it.trim().toFloat() }.toFloatArray()
        }

        private fun vorbisWindow(windowLen: Int): FloatArray {
            val half = windowLen / 2.0
            return FloatArray(windowLen) { i ->
                val s = sin(0.5 * PI * (i + 0.5) / half)
                sin(0.5 * PI * s * s).toFloat()
            }
        }

        fun rms(samples: FloatArray, length: Int = samples.size): Float {
            if (length <= 0) return 0f
            var sum = 0.0
            for (i in 0 until length) {
                val v = samples[i]
                sum += v * v
            }
            return sqrt(sum / length).toFloat()
        }
    }
}
