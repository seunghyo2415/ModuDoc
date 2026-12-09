package android.print

import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * WebView 의 PrintDocumentAdapter 를 인쇄 대화상자 없이 PDF 파일로 출력한다.
 * LayoutResultCallback/WriteResultCallback 의 생성자가 패키지 전용이라 android.print 패키지에 둔다.
 * (널리 쓰이는 방식이지만 공식 API 가 아니므로, 실패하면 호출 측에서 시스템 인쇄 화면으로 대체한다)
 */
class PdfPrinter(private val attributes: PrintAttributes) {
    fun print(adapter: PrintDocumentAdapter, out: File, done: (Boolean, String?) -> Unit) {
        adapter.onStart()
        adapter.onLayout(null, attributes, null, object : PrintDocumentAdapter.LayoutResultCallback() {
            override fun onLayoutFinished(info: PrintDocumentInfo, changed: Boolean) {
                val pfd = ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_READ_WRITE)
                adapter.onWrite(arrayOf(PageRange.ALL_PAGES), pfd, CancellationSignal(), object : PrintDocumentAdapter.WriteResultCallback() {
                    override fun onWriteFinished(pages: Array<PageRange>) {
                        pfd.close(); adapter.onFinish(); done(true, null)
                    }
                    override fun onWriteFailed(error: CharSequence?) {
                        pfd.close(); adapter.onFinish(); done(false, error?.toString())
                    }
                    override fun onWriteCancelled() {
                        pfd.close(); adapter.onFinish(); done(false, "취소됨")
                    }
                })
            }
            override fun onLayoutFailed(error: CharSequence?) { adapter.onFinish(); done(false, error?.toString()) }
            override fun onLayoutCancelled() { adapter.onFinish(); done(false, "취소됨") }
        }, null)
    }
}
