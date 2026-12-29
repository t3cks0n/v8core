# Keep JNI entry points and callbacks invoked from v8core_jni.cpp
-keep class com.v8core.app.engine.NativeBridge { *; }
-keep interface com.v8core.app.engine.NativeBridge$* { *; }
-keepclassmembers class * implements com.v8core.app.engine.NativeBridge$* { *; }
-keep interface com.v8core.app.engine.TokenBytesCallback { *; }
-keep interface com.v8core.app.engine.DiffusionProgressCallback { *; }
-keepclassmembers class * implements com.v8core.app.engine.TokenBytesCallback { void onTokenBytes(byte[]); }
-keepclassmembers class * implements com.v8core.app.engine.DiffusionProgressCallback { void onProgress(int); }
