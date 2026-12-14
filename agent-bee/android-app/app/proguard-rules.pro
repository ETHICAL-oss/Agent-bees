-keep class com.agentbee.app.ai.local.** { *; }
-keep class com.agentbee.app.voice.WhisperBridge { *; }
-keep class com.agentbee.app.data.local.** { *; }
-keepclassmembers class * {
    native <methods>;
}
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.**

