package com.example.offlinespeech

internal object TinyAsrNative {
    init {
        System.loadLibrary("tinyvoice")
    }

    external fun nativeLoad(asrPath: String, vadPath: String, errorOut: Array<String?>): Long
    external fun nativeFree(modelsHandle: Long)
    external fun nativeSessionNew(
        modelsHandle: Long,
        lang: String,
        beam: Int,
        lowCpu: Boolean,
        errorOut: Array<String?>,
    ): Long

    external fun nativeSessionPush(sessionHandle: Long, pcm: FloatArray): String?
    external fun nativeSessionFinish(sessionHandle: Long): String?
    external fun nativeSessionSetContext(
        sessionHandle: Long,
        title: String?,
        description: String?,
        caption: String?,
        score: Float,
    )

    external fun nativeSessionFree(sessionHandle: Long)
    external fun nativeVersion(): Int
}
