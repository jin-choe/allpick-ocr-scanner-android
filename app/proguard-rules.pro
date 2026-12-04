# Keep Allpick OCR Scanner & ML Kit / AdMob classes intact
-keep class org.allpick.ocrscanner.** { *; }
-keepattributes *Annotation*
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
