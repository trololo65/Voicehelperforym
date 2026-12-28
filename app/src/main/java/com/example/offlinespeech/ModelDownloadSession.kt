package com.example.offlinespeech

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Process-wide model download so a locale/config recreation of the setup
 * screen does not abort an in-flight transfer.
 */
object ModelDownloadSession {
    interface Listener {
        fun onProgress(progress: ModelDownloader.Progress)
        fun onFinished(success: Boolean, error: String?)
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()

    @Volatile
    var running: Boolean = false
        private set

    @Volatile
    var lastProgress: ModelDownloader.Progress? = null
        private set

    @Synchronized
    fun start(context: Context, includeDpdfNet: Boolean) {
        if (running) return
        running = true
        lastProgress = null
        val app = context.applicationContext
        Thread({
            try {
                ModelDownloader(app).ensureModels(includeDpdfNet) { progress ->
                    lastProgress = progress
                    main.post {
                        listeners.forEach { it.onProgress(progress) }
                    }
                }
                running = false
                main.post {
                    listeners.forEach { it.onFinished(true, null) }
                }
            } catch (e: Exception) {
                running = false
                val message = e.message ?: e.javaClass.simpleName
                main.post {
                    listeners.forEach { it.onFinished(false, message) }
                }
            }
        }, "model-download").start()
    }

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
        lastProgress?.let { progress ->
            main.post { listener.onProgress(progress) }
        }
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }
}
