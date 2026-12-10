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

# ML Kit(글자 인식·문서 스캔): 내부 부품 연결(Component Registrar)을 R8 최적화가 깨뜨리지 않도록 유지
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.firebase.components.** { *; }
-keep class com.google.android.datatransport.** { *; }
-keep class com.google.android.odml.** { *; }
-dontwarn com.google.mlkit.**
