package com.doppelganger.clone.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloneLabelSanitizerTest {

    @Test
    fun `ellipsizedLabel leaves labels up to the limit untouched`() {
        assertEquals("Work Chat", CloneLabelSanitizer.ellipsizedLabel("  Work Chat "))
        val exact = "C".repeat(CloneLabelSanitizer.MAX_LABEL_CODE_POINTS)
        assertEquals(exact, CloneLabelSanitizer.ellipsizedLabel(exact))
    }

    @Test
    fun `ellipsizedLabel ends a longer label with an ellipsis and stays within the limit`() {
        val raw = "Virtual Copies Fixture Extremely Long Label Ellipsis Test"
        val result = CloneLabelSanitizer.ellipsizedLabel(raw)!!
        assertEquals("Virtual Copies Fixture Extremely Long Label Ell…", result)
        assertEquals(CloneLabelSanitizer.MAX_LABEL_CODE_POINTS, result.codePointCount(0, result.length))

        val plain = CloneLabelSanitizer.label(raw)!!
        assertEquals("label() still hard-cuts, which is why shortcut labels use ellipsizedLabel()", 48, plain.length)
        assertTrue(!plain.endsWith("…"))
    }

    @Test
    fun `ellipsizedLabel strips control and format characters before measuring`() {
        assertEquals("WorkChat", CloneLabelSanitizer.ellipsizedLabel("Work\n\u200BChat"))
        assertNull(CloneLabelSanitizer.ellipsizedLabel("\u200B \n"))
        assertNull(CloneLabelSanitizer.ellipsizedLabel(null))
    }

    @Test
    fun `ellipsize is code point safe and drops a dangling open parenthesis`() {
        val emoji = "\uD83D\uDE00"
        val result = CloneLabelSanitizer.ellipsize("A".repeat(5) + emoji.repeat(10), 8)
        assertEquals("AAAAA$emoji$emoji…", result)
        assertEquals(8, result.codePointCount(0, result.length))

        assertEquals("App With Long Name…", CloneLabelSanitizer.ellipsize("App With Long Name (Clone)", 24))
        assertEquals("X", CloneLabelSanitizer.ellipsize("XYZ", 1))
        assertEquals("", CloneLabelSanitizer.ellipsize("", 5))
    }

    @Test
    fun `ellipsize is idempotent so a stored label is not shortened again`() {
        val once = CloneLabelSanitizer.ellipsizedLabel("Q".repeat(70))!!
        assertEquals(once, CloneLabelSanitizer.ellipsizedLabel(once))
    }
}