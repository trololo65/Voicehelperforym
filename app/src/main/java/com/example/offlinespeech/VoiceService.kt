package com.example.offlinespeech

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.voicehelperforym.MainActivity
import com.example.voicehelperforym.R

class VoiceService : Service(), VoicePipeline.Listener {

    private lateinit var mediaController: MediaController
    private var pipeline: VoicePipeline? = null
    private lateinit var matcher: CommandMatcher

    @Volatile
    private var triggerWordActivated = false

    private val commandHandler = Handler(Looper.getMainLooper())
    private var pendingPartialRunnable: Runnable? = null
    private var pendingPartialAction: CommandMatcher.Action? = null
    private var lastUtterance: String = ""
    private var handledThisUtterance = false
    @Volatile
    private var appliedGeneration = -1
    private var controlThread: HandlerThread? = null
    private var controlHandler: Handler? = null

    override fun onCreate() {
        super.onCreate()
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return
        }
        if (!ModelStore.recognitionReady(this)) {
            VoiceRuntime.update(VoiceRuntime.Status.MODEL_MISSING)
            startForeground(NOTIFICATION_ID, createNotification(getString(R.string.status_model_missing)))
            stopSelf()
            return
        }

        VoiceRuntime.setRunning(true)
        startForeground(NOTIFICATION_ID, createNotification(getString(R.string.status_loading)))
        mediaController = MediaController(this)
        controlThread = HandlerThread("voice-control").also { it.start() }
        controlHandler = Handler(controlThread!!.looper)
        rebuildMatcher()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> reloadIfNeeded(force = true)
            else -> reloadIfNeeded(force = false)
        }
        return START_STICKY
    }

    private fun rebuildMatcher() {
        val language = VoiceSettings.getLanguage(this) ?: VoiceSettings.LANG_RU
        matcher = CommandMatcher(CommandCatalog.forLanguage(language))
    }

    private fun startPipeline() {
        val handler = controlHandler ?: return
        handler.post {
            pipeline?.stop()
            pipeline = VoicePipeline(this, this).also { it.start() }
            appliedGeneration = VoiceSettings.pipelineGeneration(this)
            commandHandler.post {
                updateNotification(getString(R.string.status_loading))
            }
        }
    }

    private fun reloadIfNeeded(force: Boolean) {
        if (!::mediaController.isInitialized) return
        val generation = VoiceSettings.pipelineGeneration(this)
        if (!force && generation == appliedGeneration) return
        rebuildMatcher()
        startPipeline()
    }

    override fun onPartial(text: String) {
        if (handledThisUtterance) return
        if (text.length < VoiceSettings.getMinPartialLength(this)) return
        val requireTrigger = VoiceSettings.isTriggerWordRequired(this)
        if (requireTrigger && matcher.containsTrigger(text)) {
            triggerWordActivated = true
        }
        val action = matcher.match(text, requireTrigger, triggerWordActivated)
        if (action == null) {
            cancelPendingPartial()
            return
        }
        if (pendingPartialAction == action && pendingPartialRunnable != null) return
        cancelPendingPartial()
        pendingPartialAction = action
        val runnable = Runnable {
            if (handledThisUtterance || pendingPartialAction != action) return@Runnable
            pendingPartialRunnable = null
            handledThisUtterance = true
            execute(action)
        }
        pendingPartialRunnable = runnable
        commandHandler.postDelayed(runnable, PARTIAL_STABLE_MS)
    }

    override fun onCommitted(text: String) {
        lastUtterance = text
        maybeHandle(text)
    }

    override fun onEndOfUtterance() {
        val pending = pendingPartialAction
        cancelPendingPartial()
        if (!handledThisUtterance) {
            if (lastUtterance.isNotBlank()) {
                maybeHandle(lastUtterance)
            } else if (pending != null) {
                handledThisUtterance = true
                execute(pending)
            }
        }
        lastUtterance = ""
        triggerWordActivated = false
        handledThisUtterance = false
    }

    override fun onError(error: String) {
        Log.e(TAG, error)
        updateNotification(getString(R.string.status_error, error))
        VoiceRuntime.update(VoiceRuntime.Status.ERROR, error)
    }

    private fun maybeHandle(text: String) {
        if (handledThisUtterance) return
        val action = matcher.match(
            text,
            VoiceSettings.isTriggerWordRequired(this),
            triggerWordActivated,
        ) ?: return
        handledThisUtterance = true
        cancelPendingPartial()
        execute(action)
    }

    private fun execute(action: CommandMatcher.Action) {
        when (action) {
            CommandMatcher.Action.STOP_SERVICE -> {
                updateNotification(getString(R.string.status_stopping))
                stopSelf()
            }
            CommandMatcher.Action.VOLUME_UP -> {
                mediaController.increaseVolume()
                updateNotification(getString(R.string.status_volume_up))
            }
            CommandMatcher.Action.VOLUME_DOWN -> {
                mediaController.decreaseVolume()
                updateNotification(getString(R.string.status_volume_down))
            }
            CommandMatcher.Action.VOLUME_MAX -> {
                mediaController.setMaxVolume()
                updateNotification(getString(R.string.status_volume_max))
            }
            CommandMatcher.Action.VOLUME_MIN -> {
                mediaController.setMinVolume()
                updateNotification(getString(R.string.status_volume_min))
            }
            CommandMatcher.Action.PLAY -> {
                mediaController.play()
                updateNotification(getString(R.string.status_playing))
            }
            CommandMatcher.Action.PAUSE -> {
                mediaController.pause()
                updateNotification(getString(R.string.status_paused))
            }
            CommandMatcher.Action.NEXT -> {
                mediaController.nextTrack()
                updateNotification(getString(R.string.status_next))
            }
            CommandMatcher.Action.PREVIOUS -> {
                mediaController.previousTrack()
                updateNotification(getString(R.string.status_previous))
            }
        }
        lastUtterance = ""
    }

    private fun cancelPendingPartial() {
        pendingPartialRunnable?.let { commandHandler.removeCallbacks(it) }
        pendingPartialRunnable = null
        pendingPartialAction = null
    }

    private fun updateNotification(contentText: String) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID, createNotification(contentText))
        if (VoiceRuntime.status != VoiceRuntime.Status.ERROR) {
            VoiceRuntime.update(VoiceRuntime.Status.LISTENING, contentText)
        }
    }

    private fun createNotification(contentText: String): Notification {
        createNotificationChannel()
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, pendingFlags)
        val stopIntent = Intent(this, VoiceService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 1, stopIntent, pendingFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_stat_voice)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .addAction(0, getString(R.string.notification_stop), stopPending)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        cancelPendingPartial()
        val handler = controlHandler
        val thread = controlThread
        if (handler != null && thread != null) {
            handler.post {
                pipeline?.stop()
                pipeline = null
            }
            thread.quitSafely()
            try {
                thread.join(12_000)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        } else {
            pipeline?.stop()
            pipeline = null
        }
        controlHandler = null
        controlThread = null
        VoiceRuntime.setRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.example.offlinespeech.STOP"
        const val ACTION_RELOAD = "com.example.offlinespeech.RELOAD"
        private const val PARTIAL_STABLE_MS = 180L
        private const val TAG = "VoiceService"
        private const val CHANNEL_ID = "voice_recognition_channel"
        private const val NOTIFICATION_ID = 1

        fun reloadIfRunning(context: Context) {
            if (!VoiceRuntime.running) return
            val intent = Intent(context, VoiceService::class.java).setAction(ACTION_RELOAD)
            context.startService(intent)
        }
    }
}
