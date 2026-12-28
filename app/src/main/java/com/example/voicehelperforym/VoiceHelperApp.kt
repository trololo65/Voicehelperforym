package com.example.voicehelperforym

import android.app.Application
import com.example.offlinespeech.LocaleHelper
import com.example.offlinespeech.VoiceSettings

class VoiceHelperApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LocaleHelper.apply(VoiceSettings.getLanguage(this))
    }
}
