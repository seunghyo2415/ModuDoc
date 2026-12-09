package com.modudoc.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.modudoc.app.feature.annotate.AnnotateScreen
import com.modudoc.app.feature.batch.BatchConvertScreen
import com.modudoc.app.feature.editor.EditorScreen
import com.modudoc.app.feature.home.HomeScreen
import com.modudoc.app.feature.imagepdf.ImagesToPdfScreen
import com.modudoc.app.feature.imagepdf.PdfToImagesScreen
import com.modudoc.app.feature.ocr.OcrScreen
import com.modudoc.app.feature.pdftools.PdfToolsScreen
import com.modudoc.app.feature.scan.ScanScreen
import com.modudoc.app.feature.viewer.ViewerScreen
import com.modudoc.app.ui.theme.ModuDocTheme
import kotlinx.coroutines.flow.MutableStateFlow

/** 다른 앱에서 공유/열기로 들어온 파일 */
object Incoming {
    sealed interface Request
    data class View(val uri: Uri) : Request
    data class Images(val uris: List<Uri>) : Request
    data class Many(val uris: List<Uri>) : Request

    val pending = MutableStateFlow<Request?>(null)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            ModuDocTheme {
                Surface {
                    val nav = rememberNavController()
                    val pending by Incoming.pending.collectAsState()
                    LaunchedEffect(pending) {
                        when (val p = pending) {
                            is Incoming.View -> nav.navigate(Routes.viewer(p.uri.toString()))
                            is Incoming.Images -> nav.navigate(Routes.IMAGES_TO_PDF)
                            is Incoming.Many -> nav.navigate(Routes.BATCH)
                            null -> {}
                        }
                        if (pending is Incoming.View) Incoming.pending.value = null
                    }
                    val uriArg = listOf(navArgument("uri") { type = NavType.StringType; nullable = true; defaultValue = null })
                    fun arg(e: androidx.navigation.NavBackStackEntry) = e.arguments?.getString("uri")?.takeIf { it.isNotEmpty() }
                    val back: () -> Unit = { if (!nav.popBackStack()) finish() }
                    NavHost(navController = nav, startDestination = Routes.HOME) {
                        composable(Routes.HOME) { HomeScreen(nav) }
                        composable(Routes.VIEWER, arguments = uriArg) { ViewerScreen(arg(it)!!, nav, back) }
                        composable(Routes.EDITOR, arguments = uriArg) { EditorScreen(arg(it)!!, nav, back) }
                        composable(Routes.IMAGES_TO_PDF) { ImagesToPdfScreen(back) }
                        composable(Routes.PDF_TO_IMAGES, arguments = uriArg) { PdfToImagesScreen(arg(it), back) }
                        composable(Routes.PDF_TOOLS, arguments = uriArg) { PdfToolsScreen(arg(it), back) }
                        composable(Routes.SCAN) { ScanScreen(nav, back) }
                        composable(Routes.OCR, arguments = uriArg) { OcrScreen(arg(it), back) }
                        composable(Routes.ANNOTATE, arguments = uriArg) { AnnotateScreen(arg(it)!!, back) }
                        composable(Routes.BATCH) { BatchConvertScreen(back) }
                        composable(Routes.LABEL_PHOTO) { com.modudoc.app.feature.label.LabelPhotoScreen(back) }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { Incoming.pending.value = Incoming.View(it) }
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_STREAM)
                uri?.let { Incoming.pending.value = Incoming.View(it) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM))?.toList() ?: return
                val allImages = intent.type?.startsWith("image/") == true
                Incoming.pending.value = if (allImages) Incoming.Images(uris) else Incoming.Many(uris)
            }
        }
    }
}
