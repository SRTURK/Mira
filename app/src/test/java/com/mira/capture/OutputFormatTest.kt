package com.mira.capture

import org.junit.Assert.*
import org.junit.Test

class OutputFormatTest {
    @Test fun filterLockAndModes() {
        for(mode in listOf(true,false))for(format in OutputFormat.entries)for(look in Look.entries){
            val shot=CaptureSettings(superRes=mode,output=format,look=look)
            assertEquals(if(look==Look.NONE)format else OutputFormat.JPG,shot.savedFormat)
            assertEquals(format,shot.copy(look=Look.NONE).savedFormat)
            val count=BurstPolicy.frames(shot,10_000_000,100,23)
            assertTrue(if(mode) count in 20..40 else count==1)
        }
    }

    @Test fun spectralLooksHaveDistinctPersistentNames() {
        assertEquals(Look.entries.size, Look.entries.map { it.film }.distinct().size)
        for (look in Look.entries) assertEquals(look, Look.restore(look.name))
        assertEquals(-3, Look.M9.film)
        assertEquals(-4, Look.M10R.film)
        assertEquals(Look.NONE, Look.restore("VIVID"))
        assertEquals(listOf(Look.M9,Look.M10R), Look.entries.filter { it.usesJtl })
        assertEquals(-2, Look.NONE.film)
    }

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
