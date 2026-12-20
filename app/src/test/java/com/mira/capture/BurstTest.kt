package com.mira.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BurstTest {
    @Test fun manualWhiteBalanceWarmsAsKelvinIncreases() {
        val calibration = floatArrayOf(0.9848f, -0.3684f, -0.1011f,
            -0.2682f, 1.1295f, 0.1152f, 0.0588f, 0.0403f, 0.5348f)
        for (matrix in listOf(calibration, null, FloatArray(9))) {
            val ratios = (2300..10000 step 100).map {
                val gains = sensorGains(it, matrix)
                gains[0] / gains[2]
            }
            org.junit.Assert.assertTrue(ratios.zipWithNext().all { (a, b) -> a < b })
        }
    }

    @Test fun burstRequiresMatchingExposure() {
        val reference = FrameMeta(10_000_000L, 200)
        assertEquals(true, reference.matches(FrameMeta(10_050_000L, 200)))
        assertEquals(false, reference.matches(FrameMeta(10_050_001L, 200)))
        assertEquals(false, reference.matches(FrameMeta(10_000_000L, 201)))
    }

    @Test fun rejectsInvalidAndIncompleteSelections() {
        for (n in listOf(0, 2, 12, 16, 19, 41, 100)) {
            assertThrows(IllegalArgumentException::class.java) {
                validateSelection(n, IntArray(n) { it })
            }
        }
        for (bad in listOf(intArrayOf(), intArrayOf(0, 0), intArrayOf(0, 20))) {
            assertThrows(IllegalArgumentException::class.java) { validateSelection(20, bad) }
        }
        validateSelection(20, intArrayOf(18, 1, 2, 3))
    }

    @Test fun nightUsesTheTenthReferenceAndAllTwentyFrames() {
        val shot = CaptureSettings(night = true, superRes = false)
        for (iso in listOf(50, 100, 6400)) {
            assertEquals(20, BurstPolicy.frames(shot, 10_000_000L, iso, 75))
        }
        assertEquals("夜景",shot.modeLabel)
        assertEquals(true,shot.multiFrame)
        assertEquals(listOf(9,1,2,3,4,5,6,7,8,0,10,11,12,13,14,15,16,17,18,19),
            BurstPolicy.nightOrder(20).toList())
        for (n in listOf(1,19,21,40)) {
            assertThrows(IllegalArgumentException::class.java) { BurstPolicy.nightOrder(n) }
        }
    }

    @Test fun selectionsRespectAutoBounds() {
        for (n in 20..40) validateSelection(n, intArrayOf(n - 1, 0))
        val policy = (1..10000).map {
            BurstPolicy.frames(CaptureSettings(), 16_666_666L, it, 23)
        }
        assertEquals(setOf(20, 25, 30, 35, 40), policy.toSet())
    }

    @Test fun automaticCountsScaleWithExposureProductAndFocalLength() {
        val auto = CaptureSettings()
        fun count(iso: Int, mm: Int = 23, ns: Long = 16_000_000L) = BurstPolicy.frames(auto, ns, iso, mm)
        assertEquals(20, count(50))
        assertEquals(40, count(8000))
        assertEquals(count(800), count(400, ns = 32_000_000L))
        assertEquals(true, count(150, 75) > count(150))
        assertEquals(true, (1..10000).map { count(it) }.zipWithNext().all { (a,b) -> a <= b })
        assertEquals(16_666_666L, BurstPolicy.limitNs(23))
        assertEquals(6_666_666L, BurstPolicy.limitNs(75))
        val manual = CaptureSettings(iso = 100, exposureNs = 250_000_000L)
        assertEquals(20, BurstPolicy.frames(manual, 10_000_000L, 6400, 75))
    }

    @Test fun capacityIncludesQueuedDecoderAndReserve() {
        val pixels = 4096L * 3072
        val free = 1_000_000_000L + pixels * (9 * 40 + 30)
        assertEquals(40, BurstPolicy.capacity(free,pixels,0))
        assertEquals(39, BurstPolicy.capacity(free-1,pixels,0))
        assertEquals(0, BurstPolicy.capacity(free,pixels,free))
        assertEquals(0, BurstPolicy.capacity(1,pixels,0))
    }
}
