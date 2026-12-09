package com.modudoc.app.feature.editor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.modudoc.app.data.DocumentOpener
import com.modudoc.app.data.FileAccess
import com.modudoc.app.data.OpenedDoc
import com.modudoc.app.ui.components.Busy
import com.modudoc.core.DocFormat
import com.modudoc.core.edit.DeleteResult
import com.modudoc.core.edit.EditPara
import com.modudoc.core.edit.ParagraphDocument
import com.modudoc.core.txt.TextReader
import com.modudoc.core.xlsx.XSheet
import com.modudoc.core.xlsx.XlsxWorkbook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

/** 편집 대상 모델 */
sealed interface EditModel {
    data class Paragraphs(val doc: ParagraphDocument) : EditModel
    data class Sheet(val wb: XlsxWorkbook) : EditModel
    data class Text(val decoded: TextReader.Decoded) : EditModel
}

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    val busy = MutableStateFlow<Busy?>(Busy("편집 준비 중…"))
    val message = MutableStateFlow<String?>(null)
    val error = MutableStateFlow<String?>(null)
    val paragraphs = MutableStateFlow<List<EditPara>>(emptyList())
    val sheetIndex = MutableStateFlow(0)
    val sheet = MutableStateFlow<XSheet?>(null)
    val text = MutableStateFlow("")
    val modified = MutableStateFlow(false)
    /** 저장 성공 후 뷰어를 새로 열기 위한 신호 */
    val saved = MutableStateFlow(false)
    var model: EditModel? = null
        private set
    var doc: OpenedDoc? = null
        private set
    private val lock = Mutex()
    private var started = false

    fun start(uri: String) {
        if (started) return
        started = true
        viewModelScope.launch {
            try {
                val d = DocumentOpener.open(getApplication(), uri, recordRecent = false) { busy.value = Busy("편집 준비 중…", it) }
                doc = d
                model = withContext(Dispatchers.IO) {
                    when (d.format) {
                        DocFormat.DOCX, DocFormat.HWP, DocFormat.HWPX -> EditModel.Paragraphs(ParagraphDocument.open(d.file, d.format))
                        DocFormat.XLSX -> EditModel.Sheet(XlsxWorkbook(d.file))
                        DocFormat.TXT -> EditModel.Text(TextReader.read(d.file))
                        else -> error("이 형식은 편집을 지원하지 않습니다")
                    }
                }
                refresh()
            } catch (e: Throwable) {
                error.value = "편집할 수 없습니다: ${e.message}"
            } finally { busy.value = null }
        }
    }

    private suspend fun refresh() = withContext(Dispatchers.IO) {
        when (val m = model) {
            is EditModel.Paragraphs -> { paragraphs.value = m.doc.paragraphs(); modified.value = m.doc.isModified }
            is EditModel.Sheet -> { sheet.value = m.wb.readSheet(sheetIndex.value, 3000); modified.value = m.wb.isModified }
            is EditModel.Text -> { if (text.value.isEmpty()) text.value = m.decoded.text }
            null -> {}
        }
    }

    private fun op(block: suspend () -> Unit) = viewModelScope.launch {
        lock.withLock {
            try { withContext(Dispatchers.IO) { block() }; refresh() } catch (e: Throwable) { message.value = e.message ?: "실패" }
        }
    }

    // ----- 문단 편집 -----
    fun updatePara(i: Int, t: String, b: Boolean, it: Boolean, size: Float?) = op { (model as EditModel.Paragraphs).doc.update(i, t, b, it, size) }
    fun insertPara(i: Int, t: String) = op { (model as EditModel.Paragraphs).doc.insertAfter(i, t) }
    fun deletePara(i: Int) = op {
        when ((model as EditModel.Paragraphs).doc.delete(i)) {
            DeleteResult.NOT_ALLOWED -> message.value = "이 문단은 삭제할 수 없습니다. (구역 설정·개체 포함 문단)"
            DeleteResult.CLEARED -> message.value = "표 칸의 마지막 문단이라 내용만 비웠습니다."
            DeleteResult.DELETED -> {}
        }
    }

    // ----- 시트 편집 -----
    val sheetNames: List<String> get() = (model as? EditModel.Sheet)?.wb?.sheets?.map { it.name } ?: emptyList()
    fun selectSheet(i: Int) { sheetIndex.value = i; op { } }
    fun rawCell(r: Int, c: Int): String = (model as? EditModel.Sheet)?.wb?.rawInput(sheetIndex.value, r, c) ?: ""
    fun setCell(r: Int, c: Int, v: String) = op { (model as EditModel.Sheet).wb.setCell(sheetIndex.value, r, c, v) }
    fun insertRow(at: Int) = op { (model as EditModel.Sheet).wb.insertRow(sheetIndex.value, at) }
    fun deleteRow(at: Int) = op { (model as EditModel.Sheet).wb.deleteRow(sheetIndex.value, at) }
    fun insertCol(at: Int) = op { (model as EditModel.Sheet).wb.insertColumn(sheetIndex.value, at) }
    fun deleteCol(at: Int) = op { (model as EditModel.Sheet).wb.deleteColumn(sheetIndex.value, at) }

    // ----- 텍스트 -----
    fun setText(t: String) { text.value = t; modified.value = true }

    private fun writeModel(out: OutputStream) {
        when (val m = model) {
            is EditModel.Paragraphs -> m.doc.save(out)
            is EditModel.Sheet -> m.wb.save(out)
            is EditModel.Text -> out.write(TextReader.encode(text.value, m.decoded))
            null -> error("문서가 없습니다")
        }
    }

    /** 원본 형식 그대로 저장: dest 가 null 이면 원본 위치에 덮어쓰기 */
    fun save(dest: Uri?) = viewModelScope.launch {
        val d = doc ?: return@launch
        busy.value = Busy("저장하는 중…")
        lock.withLock {
            try {
                val tmp = File(getApplication<Application>().cacheDir, "export/edit_${System.nanoTime()}_${d.name}").apply { parentFile?.mkdirs() }
                withContext(Dispatchers.IO) { tmp.outputStream().use { writeModel(it) } }
                val target = dest ?: d.uri
                try {
                    FileAccess.writeFileToUri(getApplication(), tmp, target)
                } catch (e: Throwable) {
                    if (dest == null) throw IllegalStateException("원본 위치에 쓸 수 없습니다(읽기 전용으로 받은 파일일 수 있음). '다른 이름으로 저장'을 사용하세요.")
                    throw e
                } finally { tmp.delete() }
                modified.value = false
                message.value = "저장했습니다."
                if (dest == null) saved.value = true
            } catch (e: Throwable) {
                message.value = "저장 실패: ${e.message}"
            } finally { busy.value = null }
        }
    }

    override fun onCleared() {
        when (val m = model) {
            is EditModel.Paragraphs -> runCatching { m.doc.close() }
            is EditModel.Sheet -> runCatching { m.wb.close() }
            else -> {}
        }
    }
}
