-keep class dev.splicer.josjis.nativebridge.SplicerNative { *; }
-keep class moe.shizuku.api.BinderContainer { *; }
-keep class moe.shizuku.server.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
