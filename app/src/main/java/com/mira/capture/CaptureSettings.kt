package com.mira.capture

enum class OutputFormat(val label: String) {
    JPG("JPG"), RAW("RAW"), BOTH("JPG+RAW");

    val raw get() = this != JPG
    val jpeg get() = this != RAW
    companion object {
        fun restore(name: String?) = entries.find { it.name == name } ?: JPG
    }
}

/** Everything the capture engine and the merge stage need to agree on. */
enum class Look(val title: String, val badge: String, val film: Int) {
    NONE("无", "无", -2),
    M9("徕卡 M9", "M9", -3), M10R("徕卡 M10-R", "M10-R", -4),
    GOLD("柯达 Gold 200", "G200", 1),
    EKTAR("柯达 Ektar 100", "E100", 2), PORTRA("柯达 Portra 400", "P400", 0), PRO("富士 Pro 400H", "400H", 3),
    MOMENT_M9("徕卡一瞬 M9", "M9", -5);
    val moment get() = this == MOMENT_M9
    val usesJtl get() = this == M9 || this == M10R
    companion object {
        val pickerOrder = listOf(NONE, MOMENT_M9) + entries.filter { it != NONE && !it.moment }
        fun visible(cloud:Boolean) = if(cloud)pickerOrder else pickerOrder.filterNot{it.moment}
        fun restore(value: String?) = entries.find { it.name == value } ?: NONE
    }
}
data class CaptureSettings(
    val superRes: Boolean = true,
    val look: Look = Look.NONE,
    val iso: Int? = null,               // null = auto metering
    val exposureNs: Long? = null,       // null = auto metering
    val ev: Float = 0f,                 // stops, only meaningful while metering
    val kelvin: Int? = null,            // null = auto white balance
    val output: OutputFormat = OutputFormat.JPG,
    val focusDiopters: Float? = null,   // null = autofocus
    val night:Boolean=false,
) {
    val multiFrame get()=superRes || night
    val modeLabel get()=when{night->"夜景";superRes->"超分";else->"普通"}
    val filtered get() = look != Look.NONE
    val savedFormat get() = if (filtered) OutputFormat.JPG else output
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
