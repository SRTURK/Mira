package com.mira.capture

internal object BurstPolicy {
    const val MIN = 20
    const val MAX = 40
    val range = MIN..MAX
    const val NIGHT_FRAMES=20

    // JCam 11.3 NightNet.order: swap frame 10 with frame 1, keeping all others.
    fun nightOrder(count:Int):IntArray{
        require(count==NIGHT_FRAMES)
        return IntArray(count){when(it){0->9;9->0;else->it}}
    }

    // A shorter per-frame exposure reduces hand shake. The telephoto needs a tighter limit.
    fun limitNs(focal35: Int): Long =
        1_000_000_000L / (2L * focal35).coerceIn(60L, 500L)

    fun frames(settings: CaptureSettings, meterNs: Long, meterIso: Int, focal35: Int): Int {
        if(settings.night)return NIGHT_FRAMES
        if(!settings.superRes)return 1
        val ns = settings.exposureNs ?: settings.iso?.let { (meterNs.toDouble()*meterIso/it).toLong() } ?: meterNs
        val iso = settings.iso ?: settings.exposureNs?.let { (meterNs.toDouble()*meterIso/it).toInt() } ?: meterIso
        if (ns <= 0 || iso <= 0) return MIN
        // Use the exposure product so changing the preview AE shutter/ISO split
        // alone cannot change the count. A manual shutter is never shortened.
        val requiredIso = if (settings.iso!=null||settings.exposureNs!=null) iso.toDouble()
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
