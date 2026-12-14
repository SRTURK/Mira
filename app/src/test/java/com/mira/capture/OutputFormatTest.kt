package com.mira.capture

import org.junit.Assert.*
import org.junit.Test

class OutputFormatTest {
    @Test fun outputs() {
        assertEquals(OutputFormat.JPG, CaptureSettings().output)
        assertEquals(OutputFormat.JPG, OutputFormat.restore(null))
        assertEquals(OutputFormat.JPG, OutputFormat.restore("invalid"))
        for (format in OutputFormat.entries) assertEquals(format, OutputFormat.restore(format.name))
        assertEquals(listOf(true, false, true), OutputFormat.entries.map { it.jpeg })
        assertEquals(listOf(false, true, true), OutputFormat.entries.map { it.raw })
    }

    @Test fun rawSpace() {
        val pixels = 12_500_000L
        val free = 1_000_000_000L + 40 * pixels + BurstPolicy.workspace(pixels, 20)
        assertEquals(20, BurstPolicy.capacity(free, pixels, 0))
        assertEquals(0, BurstPolicy.capacity(free, pixels, 0, true))
    }
}
