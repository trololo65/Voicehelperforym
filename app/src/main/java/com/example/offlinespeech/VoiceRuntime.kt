package com.example.offlinespeech

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

object VoiceRuntime {
    enum class Status {
        IDLE,
        MODEL_MISSING,
        LOADING,
        LISTENING,
        ERROR,
    }

    fun interface Listener {
        fun onStatus(status: Status, detail: String?)
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()

    @Volatile
    var running: Boolean = false
        private set

    @Volatile
    var status: Status = Status.IDLE
        private set

    @Volatile
    var detail: String? = null
        private set

    fun addListener(listener: Listener) {
        listeners.add(listener)
        listener.onStatus(status, detail)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun setRunning(value: Boolean) {
        running = value
        if (!value && status != Status.ERROR && status != Status.MODEL_MISSING) {
            update(Status.IDLE, null)
        }
    }

    fun update(newStatus: Status, newDetail: String? = null) {
        status = newStatus
        detail = newDetail
        main.post {
            listeners.forEach { it.onStatus(newStatus, newDetail) }
        }
    }
}
