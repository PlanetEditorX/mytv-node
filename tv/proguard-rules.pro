# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

-keep class tv.danmaku.ijk.media.player.** { *; }
-keep class com.aliyun.rts.network.** { *; }
-keep class com.wangsu.httpclient.** { *; }
-keep class org.mozilla.javascript.** { *; }

-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.swing.**

-dontwarn dalvik.system.VMStack
-keep class com.tencent.smtt.** { *; }
-keep class com.tencent.tbs.** { *; }
# WebViewUpgrade：整个库靠反射 + 注解 + 动态代理工作，R8 一裁就静默退回系统内核
# （现象是 debug 包能替换、release 包仍是系统 83/66）。这里整体保留。
-keep class com.norman.webviewup.lib.** { *; }
-keep interface com.norman.webviewup.lib.** { *; }
-keep @interface com.norman.webviewup.lib.** { *; }
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod
-dontwarn com.norman.webviewup.lib.**
