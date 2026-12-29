# Keep JNI callback methods invoked from native code
-keep class com.v8core.app.engine.NativeBridge { *; }
-keep interface com.v8core.app.engine.TokenBytesCallback { *; }
-keep interface com.v8core.app.engine.DiffusionProgressCallback { *; }
-keep class * implements com.v8core.app.engine.TokenBytesCallback { void onTokenBytes(byte[]); }
-keep class * implements com.v8core.app.engine.DiffusionProgressCallback { void onProgress(int); }
