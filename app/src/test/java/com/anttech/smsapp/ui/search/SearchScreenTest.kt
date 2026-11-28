package com.anttech.smsapp.ui.search

import androidx.compose.ui.text.SpanStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchScreenTest {

    private fun highlightedRanges(text: String, query: String): List<IntRange> {
        val annotated = highlightQuery(text, query, SpanStyle())
        return annotated.spanStyles.map { it.start until it.end }
    }

    @Test
    fun `matching is case insensitive`() {
        assertEquals(
            listOf(0 until 2, 8 until 10),
            highlightedRanges("He said hello", "he"),
        )
    }

    @Test
    fun `a dotted capital I does not shift highlight offsets`() {
        // Lowercasing this text expands İ into two chars. Matching on the
        // original string keeps the range inside the displayed text.
        assertEquals(
            listOf(1 until 4),
            highlightedRanges("İabc", "abc"),
        )
    }
}
