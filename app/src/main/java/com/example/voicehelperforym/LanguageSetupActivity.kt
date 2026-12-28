package com.example.voicehelperforym

import android.os.Bundle
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.offlinespeech.LocaleHelper
import com.example.offlinespeech.ModelDownloadSession
import com.example.offlinespeech.ModelDownloader
import com.example.offlinespeech.ModelStore
import com.example.offlinespeech.VoiceService
import com.example.offlinespeech.VoiceSettings
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton

class LanguageSetupActivity : AppCompatActivity(), ModelDownloadSession.Listener {

    private lateinit var languageGroup: View
    private lateinit var downloadGroup: View
    private lateinit var tvProgress: TextView
    private lateinit var tvError: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnRetry: MaterialButton
    private var downloadStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_language_setup)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        if (intent.getBooleanExtra(EXTRA_ALLOW_BACK, false)) {
            supportActionBar?.setDisplayHomeAsUpEnabled(true)
            toolbar.setNavigationOnClickListener { finish() }
        }

        languageGroup = findViewById(R.id.languageGroup)
        downloadGroup = findViewById(R.id.downloadGroup)
        tvProgress = findViewById(R.id.tvDownloadProgress)
        tvError = findViewById(R.id.tvDownloadError)
        progressBar = findViewById(R.id.downloadProgress)
        btnRetry = findViewById(R.id.btnRetryDownload)

        findViewById<MaterialButton>(R.id.btnLangRu).setOnClickListener { chooseLanguage(VoiceSettings.LANG_RU) }
        findViewById<MaterialButton>(R.id.btnLangEn).setOnClickListener { chooseLanguage(VoiceSettings.LANG_EN) }
        btnRetry.setOnClickListener { startDownload() }

        downloadStarted = savedInstanceState?.getBoolean(STATE_DOWNLOAD_STARTED) == true
        val current = VoiceSettings.getLanguage(this)
        val modelsReady = modelsReady()
        val forceLanguage = intent.getBooleanExtra(EXTRA_FORCE_LANGUAGE, false)
        if (current != null && !forceLanguage && modelsReady && !ModelDownloadSession.running) {
            openMainAndFinish()
            return
        }
        if (downloadStarted || ModelDownloadSession.running || (current != null && !forceLanguage)) {
            startDownload()
        } else {
            showLanguagePicker()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_DOWNLOAD_STARTED, downloadStarted)
    }

    override fun onStart() {
        super.onStart()
        ModelDownloadSession.addListener(this)
    }

    override fun onStop() {
        ModelDownloadSession.removeListener(this)
        super.onStop()
    }

    private fun chooseLanguage(language: String) {
        VoiceSettings.setLanguage(this, language)
        LocaleHelper.apply(language)
        startDownload()
    }

    private fun showLanguagePicker() {
        languageGroup.visibility = View.VISIBLE
        downloadGroup.visibility = View.GONE
    }

    private fun showDownload() {
        languageGroup.visibility = View.GONE
        downloadGroup.visibility = View.VISIBLE
        tvError.visibility = View.GONE
        btnRetry.visibility = View.GONE
    }

    private fun startDownload() {
        downloadStarted = true
        showDownload()
        progressBar.isIndeterminate = false
        if (ModelDownloadSession.lastProgress == null) {
            progressBar.progress = 0
            tvProgress.text = getString(R.string.download_starting)
        }
        ModelDownloadSession.addListener(this)
        ModelDownloadSession.start(this, VoiceSettings.isDpdfNetEnabled(this))
        if (!ModelDownloadSession.running && modelsReady()) {
            onFinished(true, null)
        }
    }

    override fun onProgress(progress: ModelDownloader.Progress) {
        if (!downloadStarted || isFinishing || isDestroyed) return
        val percent = (progress.overallFraction * 100).toInt().coerceIn(0, 100)
        progressBar.progress = percent
        tvProgress.text = getString(
            R.string.download_progress,
            progress.fileLabel,
            progress.fileIndex,
            progress.fileCount,
            percent,
        )
    }

    override fun onFinished(success: Boolean, error: String?) {
        if (!downloadStarted || isFinishing || isDestroyed) return
        if (success) {
            VoiceService.reloadIfRunning(this)
            openMainAndFinish()
            return
        }
        tvError.visibility = View.VISIBLE
        tvError.text = getString(R.string.download_error, error ?: "")
        btnRetry.visibility = View.VISIBLE
    }

    private fun modelsReady(): Boolean {
        return ModelStore.asrReady(this) &&
            (!VoiceSettings.isDpdfNetEnabled(this) || ModelStore.dpdfNetReady(this))
    }

    private fun openMainAndFinish() {
        startActivity(
            android.content.Intent(this, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    companion object {
        const val EXTRA_ALLOW_BACK = "allow_back"
        const val EXTRA_FORCE_LANGUAGE = "force_language"
        private const val STATE_DOWNLOAD_STARTED = "download_started"
    }
}
