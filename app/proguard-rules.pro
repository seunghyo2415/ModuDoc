# hwplib: 리플렉션 사용 가능성 대비 전체 유지
-keep class kr.dogfoot.hwplib.** { *; }
-dontwarn kr.dogfoot.hwplib.**

# PdfBox-Android
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-keep class org.bouncycastle.** { *; }

# WebView 인쇄 콜백(android.print 패키지에 둔 헬퍼)
-keep class android.print.** { *; }

# Kotlin coroutines
-dontwarn kotlinx.coroutines.**
