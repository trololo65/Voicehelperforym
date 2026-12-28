package com.example.voicehelperforym

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.offlinespeech.ModelStore
import com.example.offlinespeech.VoiceRuntime
import com.example.offlinespeech.VoiceService
import com.example.offlinespeech.VoiceSettings
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

class MainActivity : AppCompatActivity() {

    private val adsHandler = Handler(Looper.getMainLooper())
    private var bannerWidthRetryCount = 0
    private var postedBannerFallback = false
    private var bannerLoaded = false
    private var bannerLoadFailures = 0

    private lateinit var btnStartService: MaterialButton
    private lateinit var btnStopService: MaterialButton
    private lateinit var switchRequireTrigger: MaterialSwitch
    private lateinit var btnOpenMicSettings: MaterialButton
    private lateinit var btnChangeLanguage: MaterialButton
    private lateinit var tvServiceStatus: TextView
    private lateinit var permissionOverlay: View
    private lateinit var tvPermissionMessage: TextView
    private lateinit var btnPermissionGrant: MaterialButton
    private lateinit var btnPermissionSettings: MaterialButton

    private var adView: AdView? = null
    private var adsFlowStarted = false
    private var permissionRequestAttempted = false
    private val statusListener = VoiceRuntime.Listener { status, detail ->
        tvServiceStatus.text = when (status) {
            VoiceRuntime.Status.IDLE -> getString(R.string.status_idle)
            VoiceRuntime.Status.MODEL_MISSING -> getString(R.string.status_model_missing)
            VoiceRuntime.Status.LOADING -> getString(R.string.status_loading)
            VoiceRuntime.Status.LISTENING -> detail ?: getString(R.string.status_listening)
            VoiceRuntime.Status.ERROR -> getString(R.string.status_error, detail ?: "")
        }
    }

    private val requestPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permissionRequestAttempted = true
        refreshPermissionGate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!ModelStore.recognitionReady(this)) {
            startActivity(Intent(this, LanguageSetupActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_main)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)

        btnStartService = findViewById(R.id.btnStartService)
        btnStopService = findViewById(R.id.btnStopService)
        switchRequireTrigger = findViewById(R.id.switchRequireTrigger)
        btnOpenMicSettings = findViewById(R.id.btnOpenMicSettings)
        btnChangeLanguage = findViewById(R.id.btnChangeLanguage)
        tvServiceStatus = findViewById(R.id.tvServiceStatus)
        permissionOverlay = findViewById(R.id.permissionOverlay)
        tvPermissionMessage = findViewById(R.id.tvPermissionMessage)
        btnPermissionGrant = findViewById(R.id.btnPermissionGrant)
        btnPermissionSettings = findViewById(R.id.btnPermissionSettings)

        switchRequireTrigger.isChecked = VoiceSettings.isTriggerWordRequired(this)
        switchRequireTrigger.setOnCheckedChangeListener { _, isChecked ->
            VoiceSettings.setTriggerWordRequired(this, isChecked)
            VoiceService.reloadIfRunning(this)
        }

        btnStartService.setOnClickListener {
            startVoiceService()
        }
        btnStopService.setOnClickListener {
            stopVoiceService()
        }
        btnOpenMicSettings.setOnClickListener {
            openMicSettings()
        }
        btnChangeLanguage.setOnClickListener {
            startActivity(
                Intent(this, LanguageSetupActivity::class.java)
                    .putExtra(LanguageSetupActivity.EXTRA_ALLOW_BACK, true)
                    .putExtra(LanguageSetupActivity.EXTRA_FORCE_LANGUAGE, true),
            )
        }
        VoiceRuntime.addListener(statusListener)
        refreshModelStatus()

        btnPermissionGrant.setOnClickListener {
            requestNeededPermissions()
        }
        btnPermissionSettings.setOnClickListener {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            startActivity(intent)
        }

        refreshPermissionGate()
    }

    private fun refreshModelStatus() {
        if (!::tvServiceStatus.isInitialized) return
        if (!ModelStore.recognitionReady(this)) {
            tvServiceStatus.text = getString(R.string.status_model_missing)
        } else if (!VoiceRuntime.running) {
            tvServiceStatus.text = getString(R.string.status_idle)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_help -> {
                startActivity(Intent(this, HelpActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    private fun allPermissionsGranted(): Boolean {
        return requiredPermissions().all { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun refreshPermissionGate() {
        if (allPermissionsGranted()) {
            permissionOverlay.visibility = View.GONE
            startAdsFlowOnce()
        } else {
            permissionOverlay.visibility = View.VISIBLE
            val needsMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO,
            ) != PackageManager.PERMISSION_GRANTED
            val needsNotif =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) != PackageManager.PERMISSION_GRANTED

            val msg = buildString {
                if (needsMic) append(getString(R.string.permission_message_mic))
                if (needsMic && needsNotif) append("\n\n")
                if (needsNotif) append(getString(R.string.permission_message_notifications))
            }
            tvPermissionMessage.text = if (msg.isNotBlank()) msg else getString(R.string.permission_message)

            val showSettings =
                permissionRequestAttempted &&
                    requiredPermissions().any { perm ->
                        ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED &&
                            !shouldShowRequestPermissionRationale(perm)
                    }
            btnPermissionSettings.visibility = if (showSettings) View.VISIBLE else View.GONE
        }
    }

    private fun requestNeededPermissions() {
        val toRequest = requiredPermissions().filter { perm ->
            ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED
        }
        if (toRequest.isEmpty()) {
            refreshPermissionGate()
            return
        }
        requestPermissions.launch(toRequest.toTypedArray())
    }

    override fun onResume() {
        super.onResume()
        if (!::permissionOverlay.isInitialized) return
        refreshPermissionGate()
        refreshModelStatus()
        if (!ModelStore.recognitionReady(this)) {
            startActivity(Intent(this, LanguageSetupActivity::class.java))
        }
    }

    private fun initMobileAdsThenLoadBanner() {
        MobileAds.initialize(this) { status ->
            Log.d(TAG, "Mobile Ads init готов, адаптеры: ${status.adapterStatusMap.size}")
            runOnUiThread {
                bannerWidthRetryCount = 0
                loadAnchoredBanner()
            }
        }
    }

    private fun startAdsFlowOnce() {
        if (adsFlowStarted) return
        adsFlowStarted = true
        postedBannerFallback = false

        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Реклама (debug): тестовый App ID + unit из BuildConfig, загрузка после init SDK")
            initMobileAdsThenLoadBanner()
            postBannerFallbackIfStillEmpty()
            return
        }

        val consentInformation = UserMessagingPlatform.getConsentInformation(this)
        consentInformation.requestConsentInfoUpdate(
            this,
            ConsentRequestParameters.Builder().build(),
            {
                runOnUiThread {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(this) { formError ->
                        if (formError != null) {
                            Log.w(TAG, "Consent form: $formError")
                        }
                        initMobileAdsThenLoadBanner()
                        postBannerFallbackIfStillEmpty()
                    }
                }
            },
            { error ->
                Log.w(TAG, "Consent info update failed: $error — всё равно инициализируем рекламу")
                runOnUiThread {
                    initMobileAdsThenLoadBanner()
                    postBannerFallbackIfStillEmpty()
                }
            },
        )
        postBannerFallbackIfStillEmpty()
    }

    private fun postBannerFallbackIfStillEmpty() {
        if (postedBannerFallback) return
        postedBannerFallback = true
        adsHandler.postDelayed({
            postedBannerFallback = false
            if (isFinishing) return@postDelayed
            if (!allPermissionsGranted()) return@postDelayed
            if (bannerLoaded) return@postDelayed
            Log.w(TAG, "Баннер не появился, повторяем запрос")
            bannerWidthRetryCount = 0
            loadAnchoredBanner()
        }, 5000L)
    }

    private fun scheduleBannerRetryAfterFailure() {
        if (postedBannerFallback) return
        postedBannerFallback = true
        val delayMs = (5_000L * (1 shl bannerLoadFailures.coerceAtMost(4))).coerceAtMost(60_000L)
        adsHandler.postDelayed({
            postedBannerFallback = false
            if (isFinishing) return@postDelayed
            if (!allPermissionsGranted()) return@postDelayed
            if (bannerLoaded) return@postDelayed
            Log.d(TAG, "Повторная загрузка баннера после ошибки, попытка #${bannerLoadFailures + 1}")
            bannerWidthRetryCount = 0
            loadAnchoredBanner()
        }, delayMs)
    }

    private fun loadAnchoredBanner() {
        if (!allPermissionsGranted()) return
        if (BuildConfig.ADMOB_BANNER_AD_UNIT_ID.isBlank()) {
            Log.e(TAG, "Пустой ADMOB_BANNER_AD_UNIT_ID — баннер не запрашиваем")
            return
        }

        val container = findViewById<FrameLayout>(R.id.ad_view_container)
        container.post {
            val wPx = container.width
            if (wPx <= 0 && bannerWidthRetryCount < 25) {
                bannerWidthRetryCount++
                adsHandler.postDelayed({ loadAnchoredBanner() }, 50L)
                return@post
            }
            bannerWidthRetryCount = 0

            container.removeAllViews()
            adView?.destroy()
            adView = null

            val density = resources.displayMetrics.density
            val wPxResolved =
                if (wPx > 0) wPx else resources.displayMetrics.widthPixels
            val widthDp =
                ((wPxResolved / density).toInt()).coerceIn(320, 1200)
            val adSize =
                AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this@MainActivity, widthDp)

            val ad = AdView(this@MainActivity).apply {
                adUnitId = BuildConfig.ADMOB_BANNER_AD_UNIT_ID
                setAdSize(adSize)
                adListener =
                    object : AdListener() {
                        override fun onAdLoaded() {
                            Log.d(TAG, "Баннер загружен (size=${adSize.width}x${adSize.height}dp)")
                            bannerLoaded = true
                            bannerLoadFailures = 0
                        }

                        override fun onAdFailedToLoad(adError: LoadAdError) {
                            Log.e(
                                TAG,
                                "Баннер не загрузился: ${adError.message} code=${adError.code} domain=${adError.domain}",
                            )
                            bannerLoaded = false
                            bannerLoadFailures++
                            adView?.destroy()
                            adView = null
                            scheduleBannerRetryAfterFailure()
                        }
                    }
            }
            adView = ad
            container.addView(
                ad,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.CENTER_HORIZONTAL,
                ),
            )
            Log.d(TAG, "Запрос баннера: unit=${BuildConfig.ADMOB_BANNER_AD_UNIT_ID} widthDp=$widthDp")
            ad.loadAd(AdRequest.Builder().build())
        }
    }

    private fun openMicSettings() {
        startActivity(Intent(this, MicSettingsActivity::class.java))
    }

    private fun startVoiceService() {
        if (!allPermissionsGranted()) {
            refreshPermissionGate()
            return
        }
        if (!ModelStore.recognitionReady(this)) {
            Toast.makeText(this, R.string.toast_need_model, Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, LanguageSetupActivity::class.java))
            return
        }
        val intent = Intent(this, VoiceService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        Toast.makeText(this, R.string.toast_service_started, Toast.LENGTH_SHORT).show()
    }

    private fun stopVoiceService() {
        val intent = Intent(this, VoiceService::class.java)
        stopService(intent)
        Toast.makeText(this, R.string.toast_service_stopped, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        VoiceRuntime.removeListener(statusListener)
        adsHandler.removeCallbacksAndMessages(null)
        adView?.let { banner ->
            val parent = banner.parent
            if (parent is android.view.ViewGroup) {
                parent.removeView(banner)
            }
            banner.destroy()
        }
        adView = null
        super.onDestroy()
    }

    private companion object {
        private const val TAG = "MainActivity"
    }
}
