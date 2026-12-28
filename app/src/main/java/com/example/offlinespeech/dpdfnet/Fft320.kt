package com.example.offlinespeech.dpdfnet

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Real FFT for the DPDFNet 320-sample Vorbis window.
 * Uses Bluestein so the non-power-of-two length stays exact.
 */
internal class Fft320 {
    private val n = 320
    private val bins = 161
    private val convN = 512
    private val chirpRe = FloatArray(n)
    private val chirpIm = FloatArray(n)
    private val bRe = FloatArray(convN)
    private val bIm = FloatArray(convN)
    private val aRe = FloatArray(convN)
    private val aIm = FloatArray(convN)
    private val workRe = FloatArray(n)
    private val workIm = FloatArray(n)

    init {
        for (i in 0 until n) {
            val angle = -PI * i * i / n
            chirpRe[i] = cos(angle).toFloat()
            chirpIm[i] = sin(angle).toFloat()
        }
        for (i in 0 until n) {
            bRe[i] = chirpRe[i]
            bIm[i] = -chirpIm[i]
            if (i != 0) {
                bRe[convN - i] = chirpRe[i]
                bIm[convN - i] = -chirpIm[i]
            }
        }
        fftRadix2(bRe, bIm, inverse = false)
    }

    fun rfft(input: FloatArray, outRe: FloatArray, outIm: FloatArray) {
        for (i in 0 until n) {
            workRe[i] = input[i]
            workIm[i] = 0f
        }
        bluestein(workRe, workIm, inverse = false)
        for (k in 0 until bins) {
            outRe[k] = workRe[k]
            outIm[k] = workIm[k]
        }
    }

    fun irfft(inRe: FloatArray, inIm: FloatArray, output: FloatArray) {
        workRe[0] = inRe[0]
        workIm[0] = 0f
        workRe[n / 2] = inRe[n / 2]
        workIm[n / 2] = 0f
        for (k in 1 until n / 2) {
            workRe[k] = inRe[k]
            workIm[k] = inIm[k]
            workRe[n - k] = inRe[k]
            workIm[n - k] = -inIm[k]
        }
        bluestein(workRe, workIm, inverse = true)
        val scale = 1f / n
        for (i in 0 until n) {
            output[i] = workRe[i] * scale
        }
    }

    private fun bluestein(re: FloatArray, im: FloatArray, inverse: Boolean) {
        aRe.fill(0f)
        aIm.fill(0f)
        for (i in 0 until n) {
            val c = chirpRe[i]
            val s = if (inverse) -chirpIm[i] else chirpIm[i]
            aRe[i] = re[i] * c - im[i] * s
            aIm[i] = re[i] * s + im[i] * c
        }
        fftRadix2(aRe, aIm, inverse = false)
        for (i in 0 until convN) {
            val br = bRe[i]
            val bi = if (inverse) -bIm[i] else bIm[i]
            val r = aRe[i] * br - aIm[i] * bi
            val m = aRe[i] * bi + aIm[i] * br
            aRe[i] = r
            aIm[i] = m
        }
        fftRadix2(aRe, aIm, inverse = true)
        val invConv = 1f / convN
        for (i in 0 until n) {
            val xr = aRe[i] * invConv
            val xi = aIm[i] * invConv
            val c = chirpRe[i]
            val s = if (inverse) -chirpIm[i] else chirpIm[i]
            re[i] = xr * c - xi * s
            im[i] = xr * s + xi * c
        }
    }

    private fun fftRadix2(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val size = re.size
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= size) {
            val half = len / 2
            val angStep = (if (inverse) 2.0 else -2.0) * PI / len
            var i = 0
            while (i < size) {
                for (k in 0 until half) {
                    val angle = angStep * k
                    val wr = cos(angle).toFloat()
                    val wi = sin(angle).toFloat()
                    val vr = re[i + k + half] * wr - im[i + k + half] * wi
                    val vi = re[i + k + half] * wi + im[i + k + half] * wr
                    val ur = re[i + k]
                    val ui = im[i + k]
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + half] = ur - vr
                    im[i + k + half] = ui - vi
                }
                i += len
            }
            len = len shl 1
        }
    }
}
