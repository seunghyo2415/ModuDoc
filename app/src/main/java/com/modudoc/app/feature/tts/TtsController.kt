package com.modudoc.app.feature.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * 안드로이드 내장 TextToSpeech 로 문서 읽어주기(한국어). 긴 문서는 문장 단위 조각으로 나눠 순서대로 읽는다.
 */
class TtsController(context: Context) {
    data class State(val ready: Boolean = false, val speaking: Boolean = false, val chunk: Int = 0, val total: Int = 0,
                     val rate: Float = 1f, val error: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private var chunks: List<String> = emptyList()
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale.KOREAN) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
                    _state.value = _state.value.copy(error = "한국어 음성 데이터가 없습니다. 설정 > 텍스트 음성 변환에서 한국어 음성을 설치해 주세요.")
                _state.value = _state.value.copy(ready = true)
            } else _state.value = _state.value.copy(error = "음성 엔진을 시작할 수 없습니다.")
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { id?.toIntOrNull()?.let { _state.value = _state.value.copy(chunk = it, speaking = true) } }
            override fun onDone(id: String?) {
                if (id?.toIntOrNull() == chunks.size - 1) _state.value = _state.value.copy(speaking = false, chunk = 0)
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { _state.value = _state.value.copy(speaking = false) }
        })
    }

    fun setText(text: String) {
        val max = (TextToSpeech.getMaxSpeechInputLength() - 100).coerceAtLeast(500)
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (sentence in text.split(Regex("(?<=[.!?。\\n])"))) {
            if (sb.length + sentence.length > max && sb.isNotEmpty()) { out.add(sb.toString()); sb.setLength(0) }
            if (sentence.length > max) sentence.chunked(max).forEach { out.add(it) } else sb.append(sentence)
        }
        if (sb.isNotBlank()) out.add(sb.toString())
        chunks = out.filter { it.isNotBlank() }
        _state.value = _state.value.copy(total = chunks.size, chunk = 0)
    }

    fun play(from: Int = _state.value.chunk) {
        val t = tts ?: return
        if (chunks.isEmpty()) { _state.value = _state.value.copy(error = "읽을 텍스트가 없습니다."); return }
        t.stop()
        t.setSpeechRate(_state.value.rate)
        for (i in from.coerceIn(0, chunks.size - 1) until chunks.size) {
            t.speak(chunks[i], if (i == from) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, i.toString())
        }
        _state.value = _state.value.copy(speaking = true)
    }

    fun pause() { tts?.stop(); _state.value = _state.value.copy(speaking = false) }
    fun stop() { tts?.stop(); _state.value = _state.value.copy(speaking = false, chunk = 0) }
    fun setRate(rate: Float) {
        _state.value = _state.value.copy(rate = rate)
        if (_state.value.speaking) play(_state.value.chunk)
    }
    fun clearError() { _state.value = _state.value.copy(error = null) }
    fun shutdown() { tts?.stop(); tts?.shutdown(); tts = null }
}
