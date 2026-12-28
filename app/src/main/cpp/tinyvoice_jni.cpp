#include <jni.h>
#include <android/log.h>
#include <cstring>
#include <string>
#include <vector>

#include "tinyasr.h"

#define LOG_TAG "TinyVoice"
#define ALOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::string jstringToUtf8(JNIEnv* env, jstring value) {
    if (value == nullptr) {
        return {};
    }
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        return {};
    }
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

jstring utf8ToJstring(JNIEnv* env, const char* value) {
    if (value == nullptr) {
        return nullptr;
    }
    return env->NewStringUTF(value);
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_offlinespeech_TinyAsrNative_nativeLoad(
        JNIEnv* env,
        jobject /* thiz */,
        jstring asrPath,
        jstring vadPath,
        jobjectArray errorOut) {
    const std::string asr = jstringToUtf8(env, asrPath);
    const std::string vad = jstringToUtf8(env, vadPath);
    char err[512];
    err[0] = 0;
    tinyasr_models* models = tinyasr_load_file(asr.c_str(), vad.c_str(), err, sizeof err);
    if (models == nullptr) {
        ALOGE("tinyasr_load_file failed: %s", err);
        if (errorOut != nullptr && env->GetArrayLength(errorOut) > 0) {
            env->SetObjectArrayElement(errorOut, 0, env->NewStringUTF(err[0] ? err : "load failed"));
        }
        return 0;
    }
    tinyasr_set_threads(models, 1);
    return reinterpret_cast<jlong>(models);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_offlinespeech_TinyAsrNative_nativeFree(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong modelsHandle) {
    if (modelsHandle != 0) {
        tinyasr_free(reinterpret_cast<tinyasr_models*>(modelsHandle));
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_offlinespeech_TinyAsrNative_nativeSessionNew(
        JNIEnv* env,
        jobject /* thiz */,
        jlong modelsHandle,
        jstring lang,
        jint beam,
        jboolean lowCpu,
        jobjectArray errorOut) {
    auto* models = reinterpret_cast<tinyasr_models*>(modelsHandle);
    const std::string language = jstringToUtf8(env, lang);
    char err[512];
    err[0] = 0;
    tinyasr_session* session = tinyasr_session_new(
            models,
            language.c_str(),
            nullptr,
            static_cast<uint32_t>(beam),
            lowCpu ? 1 : 0,
            err,
            sizeof err);
    if (session == nullptr) {
        ALOGE("tinyasr_session_new failed: %s", err);
        if (errorOut != nullptr && env->GetArrayLength(errorOut) > 0) {
            env->SetObjectArrayElement(errorOut, 0, env->NewStringUTF(err[0] ? err : "session failed"));
        }
        return 0;
    }
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_offlinespeech_TinyAsrNative_nativeSessionPush(
        JNIEnv* env,
        jobject /* thiz */,
        jlong sessionHandle,
        jfloatArray pcm) {
    auto* session = reinterpret_cast<tinyasr_session*>(sessionHandle);
    if (session == nullptr || pcm == nullptr) {
        return nullptr;
    }
    const jsize n = env->GetArrayLength(pcm);
    if (n <= 0) {
        return utf8ToJstring(env, "[]");
    }
    jfloat* samples = env->GetFloatArrayElements(pcm, nullptr);
    if (samples == nullptr) {
        return nullptr;
    }
    const char* json = tinyasr_session_push(session, samples, static_cast<size_t>(n));
    env->ReleaseFloatArrayElements(pcm, samples, JNI_ABORT);
    return utf8ToJstring(env, json);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_offlinespeech_TinyAsrNative_nativeSessionFinish(
        JNIEnv* env,
        jobject /* thiz */,
        jlong sessionHandle) {
    auto* session = reinterpret_cast<tinyasr_session*>(sessionHandle);
    if (session == nullptr) {
        return nullptr;
    }
    return utf8ToJstring(env, tinyasr_session_finish(session));
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_offlinespeech_TinyAsrNative_nativeSessionSetContext(
        JNIEnv* env,
        jobject /* thiz */,
        jlong sessionHandle,
        jstring title,
        jstring description,
        jstring caption,
        jfloat score) {
    auto* session = reinterpret_cast<tinyasr_session*>(sessionHandle);
    if (session == nullptr) {
        return;
    }
    const std::string t = jstringToUtf8(env, title);
    const std::string d = jstringToUtf8(env, description);
    const std::string c = jstringToUtf8(env, caption);
    tinyasr_session_set_context(
            session,
            t.empty() ? nullptr : t.c_str(),
            d.empty() ? nullptr : d.c_str(),
            c.empty() ? nullptr : c.c_str(),
            score);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_offlinespeech_TinyAsrNative_nativeSessionFree(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong sessionHandle) {
    if (sessionHandle != 0) {
        tinyasr_session_free(reinterpret_cast<tinyasr_session*>(sessionHandle));
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_offlinespeech_TinyAsrNative_nativeVersion(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    return static_cast<jint>(tinyasr_version());
}
