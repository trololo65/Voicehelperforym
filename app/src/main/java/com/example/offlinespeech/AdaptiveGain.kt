package com.example.offlinespeech

import com.example.offlinespeech.dpdfnet.DpdfNetDenoiser
import kotlin.math.abs
import kotlin.math.max

/**
 * Lifts quiet far-field speech toward a target RMS without clipping.
 * Loud residual music is left near unity so the booster does not pump the speaker bleed.
 */
class AdaptiveGain(
    private val maxGain: Float,
    private val targetRms: Float = 0.08f,
    private val noiseFloor: Float = 0.006f,
) {
    private var gain = 1f

    fun reset() {
        gain = 1f
    }

    fun process(pcm: FloatArray): FloatArray {
        if (pcm.isEmpty()) return pcm
        val rms = DpdfNetDenoiser.rms(pcm)
        val desired = if (rms < noiseFloor) {
            1f
        } else {
            (targetRms / rms).coerceIn(1f, maxGain.coerceAtLeast(1f))
        }
        gain = gain * 0.82f + desired * 0.18f
        var peak = 0f
        for (sample in pcm) {
            peak = max(peak, abs(sample))
        }
        val limited = if (peak * gain > 0.98f) 0.98f / peak.coerceAtLeast(1e-6f) else gain
        return FloatArray(pcm.size) { i -> (pcm[i] * limited).coerceIn(-1f, 1f) }
    }
}
