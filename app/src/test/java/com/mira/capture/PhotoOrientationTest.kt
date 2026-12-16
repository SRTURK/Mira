package com.mira.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoOrientationTest {
    @Test fun rotations() {
        // Portrait, top to the right, upside down, top to the left.
        val angles = listOf(0, 90, 180, 270)
        fun tags(mount: Int, front: Boolean) = angles.map {
            PhotoOrientation.tag(PhotoOrientation.rotation(mount, it, front))
        }
        assertEquals(listOf(6, 3, 8, 1), tags(90, false))
        assertEquals(listOf(8, 3, 6, 1), tags(270, true))
        assertEquals(angles, angles.map { PhotoOrientation.degrees(PhotoOrientation.tag(it)) })
    }

    @Test fun diagonalAndFlat() {
        assertEquals(0, PhotoOrientation.update(null, 359))
        assertEquals(0, PhotoOrientation.update(0, 314))
        assertEquals(270, PhotoOrientation.update(0, 309))
        assertEquals(270, PhotoOrientation.update(270, -1))
    }
}
