# Add project specific ProGuard rules here.
-keepattributes *Annotation*
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**
-keep class com.squareup.okhttp3.** { *; }
-dontwarn com.squareup.okhttp3.**
