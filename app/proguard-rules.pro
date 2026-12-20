# Keep WebView JS bridge & print hooks intact
-keepattributes *Annotation*
-keepclassmembers class com.edudesk.parents.MainActivity$* {
    @android.webkit.JavascriptInterface <methods>;
}
