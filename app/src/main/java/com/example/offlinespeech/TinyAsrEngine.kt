package com.example.offlinespeech

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Thin wrapper around the tinyasr C API. All calls must happen on one engine thread:
 * tinyasr objects are not thread-safe.
 */
class TinyAsrEngine {
    data class Word(val text: String, val start: Float, val end: Float)

    sealed class Event {
        data class Commit(val words: List<Word>, val text: String) : Event()
        data class Partial(val text: String) : Event()
        data class Eou(val at: Float, val probability: Float) : Event()
    }

    private var modelsHandle: Long = 0
    private var sessionHandle: Long = 0

    val isLoaded: Boolean get() = modelsHandle != 0L
    val hasSession: Boolean get() = sessionHandle != 0L

    fun load(asrPath: String, vadPath: String) {
        close()
        val error = arrayOfNulls<String>(1)
        modelsHandle = TinyAsrNative.nativeLoad(asrPath, vadPath, error)
        if (modelsHandle == 0L) {
            throw IllegalStateException(error[0] ?: "tinyasr load failed")
        }
        Log.i(TAG, "tinyasr loaded, api=${TinyAsrNative.nativeVersion()}")
    }

    fun startSession(lang: String, contextPhrases: String) {
        check(modelsHandle != 0L) { "Models are not loaded" }
        closeSession()
        val error = arrayOfNulls<String>(1)
        sessionHandle = TinyAsrNative.nativeSessionNew(
            modelsHandle,
            lang,
            BEAM,
            false,
            error,
        )
        if (sessionHandle == 0L) {
            throw IllegalStateException(error[0] ?: "tinyasr session failed")
        }
        if (contextPhrases.isNotBlank()) {
            TinyAsrNative.nativeSessionSetContext(
                sessionHandle,
                contextPhrases,
                null,
                null,
                CONTEXT_SCORE,
            )
        }
    }

    fun push(pcm: FloatArray): List<Event> {
        if (sessionHandle == 0L || pcm.isEmpty()) return emptyList()
        return parseEvents(TinyAsrNative.nativeSessionPush(sessionHandle, pcm))
    }

    fun finish(): List<Event> {
        if (sessionHandle == 0L) return emptyList()
        return parseEvents(TinyAsrNative.nativeSessionFinish(sessionHandle))
    }

    fun closeSession() {
        if (sessionHandle != 0L) {
            TinyAsrNative.nativeSessionFree(sessionHandle)
            sessionHandle = 0L
        }
    }

    fun close() {
        closeSession()
        if (modelsHandle != 0L) {
            TinyAsrNative.nativeFree(modelsHandle)
            modelsHandle = 0L
        }
    }

    private fun parseEvents(json: String?): List<Event> {
        if (json.isNullOrBlank()) return emptyList()
        val array = JSONArray(json)
        val events = ArrayList<Event>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            when (obj.optString("type")) {
                "commit" -> {
                    val words = parseWords(obj.optJSONArray("words"))
                    events += Event.Commit(words, joinWords(words))
                }
                "partial" -> {
                    val open = parseWords(obj.optJSONArray("open"))
                    val tail = parseWords(obj.optJSONArray("tail"))
                    events += Event.Partial(joinWords(open + tail))
                }
                "eou" -> events += Event.Eou(
                    obj.optDouble("at").toFloat(),
                    obj.optDouble("p").toFloat(),
                )
            }
        }
        return events
    }

    private fun parseWords(array: JSONArray?): List<Word> {
        if (array == null) return emptyList()
        val words = ArrayList<Word>(array.length())
        for (i in 0 until array.length()) {
            val obj: JSONObject = array.getJSONObject(i)
            words += Word(
                obj.optString("text"),
                obj.optDouble("start").toFloat(),
                obj.optDouble("end").toFloat(),
            )
        }
        return words
    }

    private fun joinWords(words: List<Word>): String {
        return words.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
    }

    companion object {
        private const val TAG = "TinyAsrEngine"
        const val BEAM = 1
        const val CONTEXT_SCORE = 1.8f
        const val SAMPLE_RATE = 16_000
    }
}
