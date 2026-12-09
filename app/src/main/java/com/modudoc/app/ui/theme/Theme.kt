package com.modudoc.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(
    primary = Color(0xFF1B5FD1), onPrimary = Color.White, primaryContainer = Color(0xFFD9E2FF), onPrimaryContainer = Color(0xFF001945),
    secondary = Color(0xFF575E71), tertiary = Color(0xFF0B7A5A),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFB0C6FF), onPrimary = Color(0xFF002D6F), primaryContainer = Color(0xFF00429C), onPrimaryContainer = Color(0xFFD9E2FF),
    secondary = Color(0xFFBFC6DC), tertiary = Color(0xFF7DD8B1),
)

/** Material 3 테마 — 시스템 다크 모드 자동 대응, Android 12+ 에서는 배경화면 기반 동적 색상 */
@Composable
fun ModuDocTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** 형식별 대표 색 */
fun formatColor(f: com.modudoc.core.DocFormat): Color = when (f) {
    com.modudoc.core.DocFormat.HWP, com.modudoc.core.DocFormat.HWPX -> Color(0xFF1E88E5)
    com.modudoc.core.DocFormat.DOCX -> Color(0xFF2B579A)
    com.modudoc.core.DocFormat.XLSX -> Color(0xFF217346)
    com.modudoc.core.DocFormat.PPTX -> Color(0xFFD24726)
    com.modudoc.core.DocFormat.PDF -> Color(0xFFE53935)
    com.modudoc.core.DocFormat.IMAGE -> Color(0xFF8E24AA)
    com.modudoc.core.DocFormat.TXT -> Color(0xFF616161)
    else -> Color(0xFF757575)
}
