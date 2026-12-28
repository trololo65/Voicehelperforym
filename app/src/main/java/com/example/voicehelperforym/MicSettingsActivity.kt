package com.example.voicehelperforym

import android.os.Bundle
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.offlinespeech.ModelStore
import com.example.offlinespeech.VoiceService
import com.example.offlinespeech.VoiceSettings
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.materialswitch.MaterialSwitch

class MicSettingsActivity : AppCompatActivity() {

    private lateinit var tvMicRangeValue: TextView
    private lateinit var seekMicRange: SeekBar
    private lateinit var switchNoiseSuppression: MaterialSwitch
    private lateinit var switchDpdfNet: MaterialSwitch
    private lateinit var radioGroupAudioSource: RadioGroup
    private lateinit var radioVoiceRecognition: RadioButton
    private lateinit var radioVoiceCommunication: RadioButton
    private lateinit var tvMinPartialValue: TextView
    private lateinit var seekMinPartial: SeekBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mic_settings)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        tvMicRangeValue = findViewById(R.id.tvMicRangeValue)
        seekMicRange = findViewById(R.id.seekMicRange)
        switchNoiseSuppression = findViewById(R.id.switchNoiseSuppression)
        switchDpdfNet = findViewById(R.id.switchDpdfNet)
        radioGroupAudioSource = findViewById(R.id.radioGroupAudioSource)
        radioVoiceRecognition = findViewById(R.id.radioVoiceRecognition)
        radioVoiceCommunication = findViewById(R.id.radioVoiceCommunication)
        tvMinPartialValue = findViewById(R.id.tvMinPartialValue)
        seekMinPartial = findViewById(R.id.seekMinPartial)

        initMicRange()
        initNoiseSuppression()
        initDpdfNet()
        initAudioSourceMode()
        initMinPartialLength()
    }

    override fun onPause() {
        super.onPause()
        VoiceService.reloadIfRunning(this)
    }

    private fun initMicRange() {
        val current = VoiceSettings.getMicRangeLevel(this)
        seekMicRange.max = 10
        seekMicRange.progress = current
        updateMicRangeText(current)

        seekMicRange.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                VoiceSettings.setMicRangeLevel(this@MicSettingsActivity, progress)
                updateMicRangeText(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun updateMicRangeText(level: Int) {
        val description = when {
            level <= 3 -> getString(R.string.mic_range_near)
            level <= 7 -> getString(R.string.mic_range_mid)
            else -> getString(R.string.mic_range_far)
        }
        tvMicRangeValue.text = getString(R.string.mic_range_value, level, description)
    }

    private fun initNoiseSuppression() {
        switchNoiseSuppression.isChecked = VoiceSettings.isNoiseSuppressionEnabled(this)
        switchNoiseSuppression.setOnCheckedChangeListener { _, isChecked ->
            VoiceSettings.setNoiseSuppressionEnabled(this, isChecked)
        }
    }

    private fun initDpdfNet() {
        switchDpdfNet.isChecked = VoiceSettings.isDpdfNetEnabled(this)
        switchDpdfNet.setOnCheckedChangeListener { _, isChecked ->
            VoiceSettings.setDpdfNetEnabled(this, isChecked)
            if (isChecked && !ModelStore.dpdfNetReady(this)) {
                startActivity(
                    android.content.Intent(this, LanguageSetupActivity::class.java)
                        .putExtra(LanguageSetupActivity.EXTRA_ALLOW_BACK, true),
                )
            }
        }
    }

    private fun initAudioSourceMode() {
        when (VoiceSettings.getAudioSourceMode(this)) {
            VoiceSettings.AUDIO_SOURCE_MODE_VOICE_COMMUNICATION -> radioVoiceCommunication.isChecked = true
            else -> radioVoiceRecognition.isChecked = true
        }

        radioGroupAudioSource.setOnCheckedChangeListener { _, checkedId ->
            val newMode = when (checkedId) {
                R.id.radioVoiceCommunication -> VoiceSettings.AUDIO_SOURCE_MODE_VOICE_COMMUNICATION
                else -> VoiceSettings.AUDIO_SOURCE_MODE_VOICE_RECOGNITION
            }
            VoiceSettings.setAudioSourceMode(this, newMode)
        }
    }

    private fun initMinPartialLength() {
        val current = VoiceSettings.getMinPartialLength(this)
        seekMinPartial.max = 5
        seekMinPartial.progress = current - 1
        updateMinPartialText(current)

        seekMinPartial.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = (progress + 1).coerceIn(1, 6)
                VoiceSettings.setMinPartialLength(this@MicSettingsActivity, value)
                updateMinPartialText(value)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun updateMinPartialText(length: Int) {
        tvMinPartialValue.text = getString(R.string.mic_partial_value, length)
    }
}
