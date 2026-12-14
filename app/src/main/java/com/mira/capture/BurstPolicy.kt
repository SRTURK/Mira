package com.mira.capture

internal object BurstPolicy {
    const val MIN = 20
    const val MAX = 40
    val range = MIN..MAX

    // A shorter per-frame exposure reduces hand shake. The telephoto needs a tighter limit.
    fun limitNs(focal35: Int): Long =
        1_000_000_000L / (2L * focal35).coerceIn(60L, 500L)

    fun frames(settings: CaptureSettings, meterNs: Long, meterIso: Int, focal35: Int): Int {
        val ns = settings.exposureNs ?: meterNs
        val iso = settings.iso ?: meterIso
        if (ns <= 0 || iso <= 0) return MIN
        // Use the exposure product so changing the preview AE shutter/ISO split
        // alone cannot change the count. A manual shutter is never shortened.
        val requiredIso = if (settings.manualExposure) iso.toDouble()
            else ns.toDouble() * iso / limitNs(focal35)
        return when {
            requiredIso < 125 -> MIN
            requiredIso < 200 -> 25
            requiredIso < 320 -> 30
            requiredIso < 500 -> 35
            else -> MAX
        }
    }

    // Before shooting, reserve room for stored DNGs and one decoder at a time.
    fun workspace(pixels: Long, frames: Int, raw: Boolean = false) =
        pixels * (7L * frames + 30 + if (raw) 48 else 0)

    fun capacity(bytes: Long, pixels: Long, queuedWorkspace: Long, raw: Boolean = false): Int {
        val free = bytes - 1_000_000_000L
        return (MAX downTo MIN).firstOrNull {
            free >= pixels * 2 * it + maxOf(queuedWorkspace, workspace(pixels, it, raw))
        } ?: 0
    }
}
