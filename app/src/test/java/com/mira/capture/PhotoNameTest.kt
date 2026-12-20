package com.mira.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoNameTest {
    private val base = "IMG_20261219_231704"

    @Test fun eachLookHasADistinctName() {
        val names = Look.entries.associateWith { PhotoSink.uniqueName(base, it) { false } }
        assertEquals(names.size, names.values.toSet().size)
        assertEquals(base, names[Look.NONE])
        assertEquals("${base}_MomentM9", names[Look.MOMENT_M9])
        assertEquals("${base}_LeicaM9", names[Look.M9])
        assertEquals("${base}_LeicaM10-R", names[Look.M10R])
        assertEquals("${base}_Gold200", names[Look.GOLD])
        assertEquals("${base}_Ektar100", names[Look.EKTAR])
        assertEquals("${base}_Portra400", names[Look.PORTRA])
        assertEquals("${base}_Pro400H", names[Look.PRO])
    }

    @Test fun repeatedShotsKeepTheFilterAtTheEnd() {
        val files = setOf("${base}_Gold200.jpg", "${base}_1_Gold200.jpg")
        assertEquals("${base}_2_Gold200", PhotoSink.uniqueName(base, Look.GOLD, files::contains))
        assertEquals("${base}_Ektar100", PhotoSink.uniqueName(base, Look.EKTAR, files::contains))
    }

    @Test fun unfilteredPairSharesTheFirstAvailableStem() {
        val files = setOf("$base.dng", "${base}_1.jpg")
        assertEquals("${base}_2", PhotoSink.uniqueName(base, Look.NONE, files::contains))
    }
}
