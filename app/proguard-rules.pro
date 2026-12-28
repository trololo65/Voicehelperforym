# Keep JNI entry points for tinyasr.
-keep class com.example.offlinespeech.TinyAsrNative { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# ONNX Runtime
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Play services / ads
-keep class com.google.android.gms.ads.** { *; }
-dontwarn com.google.android.gms.**
