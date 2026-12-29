# Keep JNI bridge methods and progress listener callback
-keep class com.mosstile.studio.engine.MossNativeBridge { *; }
-keep interface com.mosstile.studio.engine.NativeProgressListener { *; }
-keep class * implements com.mosstile.studio.engine.NativeProgressListener {
    void onNativeProgress(java.lang.String, java.lang.String, long, long, float);
}
