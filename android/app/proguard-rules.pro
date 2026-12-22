# app_process invokes this entry point outside Android component discovery.
-keep class app.ezcall.android.CallAudioServer {
    public static void main(java.lang.String[]);
}

# Offline guided number tests access libvosk by name through JNA.
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep interface app.ezcall.android.VpnGatewayLib { *; }
# JNA's optional desktop window handles are never requested on Android.
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window

# Preserve the JNI bindings, ADB pairing protocol and reflective TLS provider lookup.
-keep class app.ezcall.android.NativeCallOpus** { *; }
-keep class io.github.muntashirakon.adb.** { *; }
-keep class org.conscrypt.** { *; }
-keep class app.ezcall.android.IShizukuAudioLauncher** { *; }

# Native WebRTC resolves callback classes and methods by their original names.
-keep class org.webrtc.** { *; }
# Preserve JNI bootstrap callbacks. The SDK omits the optional Java class-loader setter's generated helper.
-keep class org.jni_zero.JniZero { private static <methods>; }
-dontwarn org.jni_zero.JniZeroJni
