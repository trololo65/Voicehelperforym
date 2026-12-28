package com.example.offlinespeech

import android.content.Context
import java.io.File

object ModelStore {
    const val ASR_FILE = "en-ru-uk.tzf"
    const val VAD_FILE = "silero_vad.onnx"
    const val DPDFNET_FILE = "dpdfnet.onnx"

    fun modelsDir(context: Context): File = File(context.filesDir, "models")

    fun asrFile(context: Context): File = File(modelsDir(context), ASR_FILE)
    fun vadFile(context: Context): File = File(modelsDir(context), VAD_FILE)
    fun dpdfNetFile(context: Context): File = File(modelsDir(context), DPDFNET_FILE)

    fun asrReady(context: Context): Boolean {
        val asr = asrFile(context)
        val vad = vadFile(context)
        return asr.isFile && asr.length() >= MIN_ASR_BYTES &&
            vad.isFile && vad.length() >= MIN_VAD_BYTES
    }

    fun dpdfNetReady(context: Context): Boolean {
        val file = dpdfNetFile(context)
        return file.isFile && file.length() >= MIN_DPDFNET_BYTES
    }

    fun recognitionReady(context: Context): Boolean {
        return VoiceSettings.getLanguage(context) != null && asrReady(context)
    }

    const val MIN_ASR_BYTES = 20_000_000L
    const val MIN_VAD_BYTES = 500_000L
    const val MIN_DPDFNET_BYTES = 1_000_000L
}
