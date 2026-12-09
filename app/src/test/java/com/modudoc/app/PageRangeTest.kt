package com.modudoc.app

import com.modudoc.app.ui.components.parsePageRanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageRangeTest {
    @Test fun ranges() {
        assertEquals(listOf(0, 1, 2, 4), parsePageRanges("1-3, 5", 10))
        assertEquals(listOf(7, 8, 9), parsePageRanges("8-", 10))
        assertEquals(listOf(0, 1), parsePageRanges("-2", 10))
        assertEquals(listOf(2), parsePageRanges("3,3", 10))
    }

    @Test fun invalid() {
        assertNull(parsePageRanges("", 10))
        assertNull(parsePageRanges("0", 10))
        assertNull(parsePageRanges("11", 10))
        assertNull(parsePageRanges("5-3", 10))
        assertNull(parsePageRanges("abc", 10))
    }
}
