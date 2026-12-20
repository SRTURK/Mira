package com.mira.capture

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class AdjustmentsTest {
    @Test fun oneStepPerGestureAndBranch(){
        val h=EditHistory()
        for(i in 0..40)h.values[2]=i
        h.commit()
        h.commit()
        h.move(-1)
        assertFalse(h.canUndo)
        assertEquals(0,h.values[2])
        h.move(1)
        assertEquals(40,h.values[2])
        h.move(-1)
        h.values[24]=-65
        h.commit()
        assertFalse(h.canRedo)
        assertEquals(-65,h.values[24])
        assertEquals(0,h.values[2])
    }

    @Test fun switchingFiltersPreservesAdjustments(){
        val h=EditHistory()
        h.values[3]=22
        h.commit()
        h.look=Look.EKTAR
        h.commit()
        h.move(-1)
        assertEquals(Look.NONE,h.look)
        assertEquals(22,h.values[3])
        h.move(1)
        assertEquals(Look.EKTAR,h.look)
        assertEquals(22,h.values[3])
    }

    @Test fun queuedRecipeRoundTrip(){
        val dir=Files.createTempDirectory("adjustments").toFile()
        try {
            assertFalse(Adjustments.read(dir).changed())
            val before=Adjustments(IntArray(50){it*4-100})
            before.write(dir)
            assertArrayEquals(before.values,Adjustments.read(dir).values)
        } finally {dir.deleteRecursively()}
    }
}
