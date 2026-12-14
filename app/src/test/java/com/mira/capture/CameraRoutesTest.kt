package com.mira.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraRoutesTest {
    @Test fun discoversSensorsBehindLogicalBackCamera() {
        val routes = cameraRoutes(mapOf("0" to setOf("3", "2", "4"), "1" to emptySet()))
        assertEquals(mapOf("0" to "0", "1" to "1", "2" to "0", "3" to "0", "4" to "0"), routes)
    }

    @Test fun keepsDirectAccessAndDoesNotDuplicateSharedSensors() {
        val routes = cameraRoutes(mapOf("0" to setOf("2", "3"), "5" to setOf("3"), "2" to emptySet()))
        assertEquals(mapOf("0" to "0", "5" to "5", "2" to "2", "3" to "0"), routes)
    }
}
