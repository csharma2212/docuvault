# Keep ML Kit, PDFBox, and Security Crypto classes intact
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**

-keep class androidx.security.crypto.** { *; }
-dontwarn com.google.crypto.tink.**
