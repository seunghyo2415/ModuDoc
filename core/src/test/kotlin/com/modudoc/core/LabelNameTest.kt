package com.modudoc.core

import com.modudoc.core.label.Consensus
import com.modudoc.core.label.LabelName
import com.modudoc.core.label.ReadChar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LabelNameTest {
    private val d = LocalDate.of(2026, 12, 1)

    @Test fun fileName() {
        assertEquals("KMH8KRM362B86263 [26.12.01].jpg", LabelName.fileName("KMH8KRM362B86263", d))
        assertEquals("A_B [26.12.01].png", LabelName.fileName("A/B", d, "png"))
        assertEquals("KMH8KRM362B86263_2026-12-01.jpg", LabelName.fileName("KMH8KRM362B86263", d, template = "{문자}_{날짜}", datePattern = "yyyy-MM-dd"))
        // 형식에 {문자}가 없으면 앞에 붙임
        assertEquals("ABC [261201].jpg", LabelName.fileName("ABC", d, template = "[{날짜}]", datePattern = "yyMMdd"))
    }

    @Test fun clean() {
        assertEquals("KMH8KRM362B86263", LabelName.clean("kmh8krm 362b86263"))
        assertEquals("KMH8KRM362B86263", LabelName.clean(" KMH8KRM362B.86263 "))
        assertEquals("KMH8KRM.362B86263", LabelName.clean("KMH8KRM.362B86263", onlyAlnum = false))
    }

    @Test fun score() {
        val code = LabelName.score("KMH8KRM362B86263")
        assertTrue(code > LabelName.score("MADE IN KOREA"))
        assertTrue(code > LabelName.score("2026.12.01"))
        assertTrue(code > LabelName.score("제조번호"))
        assertTrue(LabelName.score("AB12CD34EF") > LabelName.score("SERIAL NO."))
    }

    private fun r(s: String, conf: Float = 0.95f) = s.map { ReadChar(it, conf) }

    @Test fun consensusAgree() {
        val v = Consensus.vote(listOf(r("KMH8KRM362B86263"), r("KMH8KRM362B86263"), r("KMH8KRM362B86263")))
        assertEquals("KMH8KRM362B86263", Consensus.text(v))
        assertFalse(v.any { it.needsCheck })
    }

    @Test fun consensusDisagree() {
        val v = Consensus.vote(listOf(r("KMH8KRM362B86263"), r("KMHBKRM362B86263"), r("KMH8KRM362B86263")))
        assertEquals("KMH8KRM362B86263", Consensus.text(v))
        assertEquals(listOf(3), v.indices.filter { v[it].needsCheck })
        assertEquals(setOf('B'), v[3].alternatives)
    }

    @Test fun consensusMissingAndLowConf() {
        val v = Consensus.vote(listOf(r("ABC123"), r("ABC123"), r("ABC23"), listOf(ReadChar('A'), ReadChar('B'), ReadChar('C'), ReadChar('1'), ReadChar('2'), ReadChar('3', 0.1f))))
        assertEquals("ABC123", Consensus.text(v))
        assertTrue(v[3].needsCheck) // 한 번 빠짐
        assertTrue(v[5].needsCheck) // 확신도 낮음
        assertFalse(v[0].needsCheck)
    }

    @Test fun consensusUnanimousLowishConfidenceIsOk() {
        // 모두 같은 결과면 확신도가 0.3~0.7 이어도 확인 필요 아님 (ML Kit 특성)
        val v = Consensus.vote(List(7) { r("KM8RMESA6VU186329", 0.35f) })
        assertFalse(v.any { it.needsCheck })
    }

    @Test fun codePart() {
        assertEquals("KMH8KRM362B86263", LabelName.codePart("S/N: KMH8KRM362B86263"))
        assertEquals("KMH8KRM362B86263", LabelName.codePart("S/N:KMH8KRM362B86263"))
        assertEquals("KMH8KRM362B86263", LabelName.codePart("제조번호 KMH8KRM362B86263"))
        assertEquals("KMH8KRM362B86263", LabelName.codePart("Serial No. KMH8KRM362B86263 확인"))
        assertEquals("KMH8KRM362B86263", LabelName.codePart("KMH8KRM362B86263"))
        assertEquals("KMH8 KRM362B86263", LabelName.codePart("KMH8 KRM362B86263"))
        assertEquals("S/N:", LabelName.codePart("S/N:")) // 고를 게 없으면 그대로
    }
}
