package com.example.offlinespeech

import com.example.offlinespeech.dpdfnet.DpdfNetDenoiser
import java.util.ArrayDeque

/**
 * Cheap RMS gate so DPDFNet is not run on silence.
 * A short preroll is kept so word onsets are not clipped.
 */
class SilenceGate(
    private val denoiser: DpdfNetDenoiser,
    private val prerollSamples: Int = 16_000 * 280 / 1000,
    private val rmsOn: Float = 0.012f,
    private val hangoverChunks: Int = 8,
) {
    private val preroll = ArrayDeque<FloatArray>()
    private var prerollCount = 0
    private var hangover = 0
    private var active = false

    fun reset() {
        preroll.clear()
        prerollCount = 0
        hangover = 0
        active = false
        denoiser.reset()
    }

    fun process(pcm: FloatArray): FloatArray {
        val rms = DpdfNetDenoiser.rms(pcm)
        val speech = rms >= rmsOn
        if (speech) {
            hangover = hangoverChunks
        } else if (hangover > 0) {
            hangover--
        }
        val shouldDenoise = speech || hangover > 0
        if (!shouldDenoise) {
            remember(pcm)
            if (active) {
                active = false
                denoiser.reset()
            }
            return pcm
        }

        val chunks = ArrayList<FloatArray>()
        if (!active) {
            while (preroll.isNotEmpty()) {
                chunks += preroll.removeFirst()
            }
            prerollCount = 0
            active = true
        }
        chunks += pcm

        val out = ArrayList<Float>(pcm.size + prerollSamples)
        for (chunk in chunks) {
            val enhanced = denoiser.process(chunk)
            for (sample in enhanced) out.add(sample)
        }
        // Keep ASR fed even if the denoiser buffered a hop.
        if (out.isEmpty()) return pcm
        return FloatArray(out.size) { out[it] }
    }

    private fun remember(pcm: FloatArray) {
        val copy = pcm.copyOf()
        preroll.addLast(copy)
        prerollCount += copy.size
        while (prerollCount > prerollSamples && preroll.isNotEmpty()) {
            prerollCount -= preroll.removeFirst().size
        }
    }
}
