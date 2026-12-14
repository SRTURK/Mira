package com.mira.capture

enum class OutputFormat(val label: String) {
    JPG("JPG"), RAW("RAW"), BOTH("RAW+JPG");

    val raw get() = this != JPG
    val jpeg get() = this != RAW
    companion object {
        fun restore(name: String?) = entries.find { it.name == name } ?: JPG
    }
}

/** Everything the capture engine and the merge stage need to agree on. */
data class CaptureSettings(
    val iso: Int? = null,               // null = auto metering
    val exposureNs: Long? = null,       // null = auto metering
    val ev: Float = 0f,                 // stops, only meaningful while metering
    val kelvin: Int? = null,            // null = auto white balance
    val output: OutputFormat = OutputFormat.JPG,
    val focusDiopters: Float? = null,   // null = autofocus
) {
    val manualExposure: Boolean get() = iso != null && exposureNs != null
}

data class FrameMeta(val exposureNs: Long, val iso: Int) {
    fun matches(other: FrameMeta) = iso == other.iso &&
        kotlin.math.abs(exposureNs - other.exposureNs) <= maxOf(1000L, exposureNs / 200)
}

internal fun validateSelection(frames: Int, order: IntArray) {
    require(frames in BurstPolicy.range && order.isNotEmpty())
    require(order.distinct().size == order.size && order.all { it in 0 until frames })
}
