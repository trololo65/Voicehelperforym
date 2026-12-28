package com.example.offlinespeech

import android.content.Context
import android.content.SharedPreferences

object VoiceSettings {
    const val LANG_RU = "ru"
    const val LANG_EN = "en"

    const val AUDIO_SOURCE_MODE_VOICE_RECOGNITION = 0
    const val AUDIO_SOURCE_MODE_VOICE_COMMUNICATION = 1

    private const val PREFS_NAME = "voice_helper_prefs"
    private const val KEY_REQUIRE_TRIGGER_WORD = "require_trigger_word"
    private const val KEY_MIC_RANGE_LEVEL = "mic_range_level"
    private const val KEY_NOISE_SUPPRESSION_ENABLED = "noise_suppression_enabled"
    private const val KEY_DPDFNET_ENABLED = "dpdfnet_enabled"
    private const val KEY_AUDIO_SOURCE_MODE = "audio_source_mode"
    private const val KEY_MIN_PARTIAL_LENGTH = "min_partial_length"
    private const val KEY_LANGUAGE = "asr_language"
    private const val KEY_PIPELINE_GENERATION = "pipeline_generation"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isTriggerWordRequired(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_REQUIRE_TRIGGER_WORD, true)
    }

    fun setTriggerWordRequired(context: Context, required: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_REQUIRE_TRIGGER_WORD, required).apply()
        bumpPipelineGeneration(context)
    }

    fun getMicRangeLevel(context: Context): Int {
        return getPrefs(context).getInt(KEY_MIC_RANGE_LEVEL, 7).coerceIn(0, 10)
    }

    fun setMicRangeLevel(context: Context, level: Int) {
        getPrefs(context).edit()
            .putInt(KEY_MIC_RANGE_LEVEL, level.coerceIn(0, 10))
            .apply()
        bumpPipelineGeneration(context)
    }

    fun isNoiseSuppressionEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_NOISE_SUPPRESSION_ENABLED, true)
    }

    fun setNoiseSuppressionEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit()
            .putBoolean(KEY_NOISE_SUPPRESSION_ENABLED, enabled)
            .apply()
        bumpPipelineGeneration(context)
    }

    fun isDpdfNetEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_DPDFNET_ENABLED, true)
    }

    fun setDpdfNetEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit()
            .putBoolean(KEY_DPDFNET_ENABLED, enabled)
            .apply()
        bumpPipelineGeneration(context)
    }

    fun getAudioSourceMode(context: Context): Int {
        return getPrefs(context).getInt(KEY_AUDIO_SOURCE_MODE, AUDIO_SOURCE_MODE_VOICE_COMMUNICATION)
    }

    fun setAudioSourceMode(context: Context, mode: Int) {
        val safeMode = when (mode) {
            AUDIO_SOURCE_MODE_VOICE_COMMUNICATION -> AUDIO_SOURCE_MODE_VOICE_COMMUNICATION
            else -> AUDIO_SOURCE_MODE_VOICE_RECOGNITION
        }
        getPrefs(context).edit()
            .putInt(KEY_AUDIO_SOURCE_MODE, safeMode)
            .apply()
        bumpPipelineGeneration(context)
    }

    fun getMinPartialLength(context: Context): Int {
        return getPrefs(context).getInt(KEY_MIN_PARTIAL_LENGTH, 3).coerceIn(1, 6)
    }

    fun setMinPartialLength(context: Context, length: Int) {
        getPrefs(context).edit()
            .putInt(KEY_MIN_PARTIAL_LENGTH, length.coerceIn(1, 6))
            .apply()
    }

    fun getLanguage(context: Context): String? {
        val value = getPrefs(context).getString(KEY_LANGUAGE, null) ?: return null
        return if (value == LANG_EN) LANG_EN else if (value == LANG_RU) LANG_RU else null
    }

    fun setLanguage(context: Context, language: String) {
        val safe = if (language == LANG_EN) LANG_EN else LANG_RU
        getPrefs(context).edit().putString(KEY_LANGUAGE, safe).apply()
        bumpPipelineGeneration(context)
    }

    fun pipelineGeneration(context: Context): Int {
        return getPrefs(context).getInt(KEY_PIPELINE_GENERATION, 0)
    }

    private fun bumpPipelineGeneration(context: Context) {
        val prefs = getPrefs(context)
        prefs.edit().putInt(KEY_PIPELINE_GENERATION, prefs.getInt(KEY_PIPELINE_GENERATION, 0) + 1).apply()
    }
}
