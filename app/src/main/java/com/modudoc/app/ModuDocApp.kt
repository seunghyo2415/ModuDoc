package com.modudoc.app

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File

class ModuDocApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        cleanOldCache()
    }

    /** 하루 넘은 임시 파일 정리 (열람용 복사본, 변환 결과 등) */
    private fun cleanOldCache() {
        val limit = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        Thread {
            cacheDir.listFiles()?.forEach { dir ->
                if (dir.isDirectory && dir.name in setOf("open", "html", "export", "work")) {
                    dir.listFiles()?.forEach { f -> if (f.lastModified() < limit) f.deleteRecursively() }
                }
            }
        }.start()
    }

    companion object {
        fun workDir(app: Application, name: String): File = File(app.cacheDir, "work/$name-${System.nanoTime()}").apply { mkdirs() }
    }
}
