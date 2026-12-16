package com.mira.capture

import kotlin.math.abs

internal object PhotoOrientation {
    // Keep the previous quadrant when flat or close to a diagonal.
    fun update(previous: Int?, reading: Int): Int? {
        if (reading !in 0..359) return previous
        if (previous != null) {
            val distance = abs(reading - previous)
            if (minOf(distance, 360 - distance) < 50) return previous
        }
        return ((reading + 45) / 90 * 90) % 360
    }

    fun rotation(sensor: Int, device: Int, front: Boolean): Int {
        val mount = if (sensor in 0..270 && sensor % 90 == 0) sensor else 90
        return (mount + (if (front) -device else device) + 360) % 360
    }

    fun tag(degrees: Int) = when (degrees) {
        90 -> 6
        180 -> 3
        270 -> 8
        else -> 1
    }

    fun degrees(tag: Int) = when (tag) {
        6 -> 90
        3 -> 180
        8 -> 270
        else -> 0
    }
}
