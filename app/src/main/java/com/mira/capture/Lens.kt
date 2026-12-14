package com.mira.capture

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Size
import android.util.SizeF

/**
 * A lens the system exposes on this device. Built from CameraCharacteristics only — the app keeps
 * the "know your camera" behaviour of a real camera engine: sensor size, crop, RAW capability,
 * manual ranges, 35 mm equivalent focal length.
 */
class Lens(
    val id: String,
    val openId: String,
    val facing: Int,
    val physicalIds: Set<String>,
    val focal: Float,
    val focal35: Int,
    val pixelArray: Size,
    val activeArray: Rect,
    val sensorSize: SizeF,
    val rawSize: Size,
    val previewSize: Size,
    val isoRange: IntRange?,
    val exposureRange: LongRange?,
    val evSteps: Float,
    val evRange: IntRange,
    val supportsAfRegions: Boolean,
    val minFocus: Float,
    val hardwareLevel: Int,
    val cfa: String,
    val whiteLevel: Int,
    val blackLevel: IntArray,
    val xyzToSensor: FloatArray?,
    val sensorOrientation: Int,
    val aperture: Float
) {
    /** JPEG orientation for a portrait-locked UI. */
    fun orientationFor(): Int = when (sensorOrientation) {
        0, 90, 180, 270 -> sensorOrientation
        else -> 90
    }

    val name: String get() = when {
        focal35 > 0 -> "$focal35 mm"
        focal > 0f -> "%.1f mm".format(java.util.Locale.US, focal)
        else -> "#$id"
    }

    val isFront get() = facing == CameraCharacteristics.LENS_FACING_FRONT

    companion object {
        fun readAll(manager: CameraManager): List<Lens> {
            val public = manager.cameraIdList.associateWith { id ->
                runCatching { manager.getCameraCharacteristics(id) }.getOrNull()
            }
            val routes = cameraRoutes(public.mapValues { it.value?.physicalCameraIds.orEmpty() })
            val out = routes.mapNotNull { (id, openId) ->
                try {
                    val info = public[id] ?: manager.getCameraCharacteristics(id)
                    read(id, openId, info)
                } catch (e: Exception) {
                    android.util.Log.w("MiraCamera", "Cannot read $openId/$id", e)
                    null
                }
            }
            // Back cameras first, widest to longest so the chips read like a real lens bar.
            // A logical camera and its main physical sensor can both be public.
            return out.filterNot { lens ->
                out.any { logical ->
                    lens.id in logical.physicalIds && lens.facing == logical.facing &&
                        lens.focal == logical.focal && lens.sensorSize == logical.sensorSize &&
                        lens.rawSize == logical.rawSize
                }
            }.sortedWith(
                compareBy<Lens>({ if (it.facing == CameraCharacteristics.LENS_FACING_BACK) 0 else 1 })
                    .thenBy { if (it.focal35 > 0) it.focal35 else 999 }
            ).also { lenses ->
                android.util.Log.i("MiraCamera", "RAW lenses " + lenses.joinToString {
                    "${it.openId}/${it.id} ${it.name} ${it.rawSize}"
                })
            }
        }

        private fun read(id: String, openId: String, c: CameraCharacteristics): Lens? {
            val facing = c.get(CameraCharacteristics.LENS_FACING) ?: return null
            val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
            val rawSizes = map.getOutputSizes(android.graphics.ImageFormat.RAW_SENSOR)
            val raw = rawSizes?.maxByOrNull { it.width.toLong() * it.height } ?: return null
            val pixelArray = c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                ?: return null
            val active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                ?: Rect(0, 0, pixelArray.width, pixelArray.height)
            val sensor = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                ?: SizeF(0f, 0f)
            val focals = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?: floatArrayOf(0f)
            val focal = focals.firstOrNull() ?: 0f
            // 35 mm equivalent from the diagonal of the physical sensor.
            val diag = Math.hypot(sensor.width.toDouble(), sensor.height.toDouble())
            val crop = if (diag > 0.1) 43.27 / diag else 0.0
            val focal35 = Math.round(focal * crop).toInt()
            val iso = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val exposure = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val evStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
                ?.toFloat()?.takeIf { it > 0 } ?: 0.5f
            val evRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val minFocus = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            val level = c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL) ?: 2
            val cfa = when (c.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)) {
                CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB -> "RGGB"
                CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR -> "BGGR"
                CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG -> "GRBG"
                CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG -> "GBRG"
                else -> "RGGB"
            }
            val white = c.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL) ?: 16383
            val sensorOrientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val aperture = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 0f

            val sizes = map.getOutputSizes(android.graphics.SurfaceTexture::class.java)
                ?.toList()?.takeIf { it.isNotEmpty() } ?: return null
            val target = raw.width.toDouble() / raw.height
            // Prefer a preview-sized stream over a 12 MP stream for near-4:3 sensors.
            val preview = sizes.filter {
                it.width <= 1920 && kotlin.math.abs(it.width.toDouble() / it.height - target) < 0.02
            }.ifEmpty { sizes }.minWith(
                compareBy<Size> { kotlin.math.abs(it.width.toDouble() / it.height - target) }
                    .thenBy { if (it.width <= 1920) -it.width else it.width }
            )

            return Lens(
                id = id,
                openId = openId,
                facing = facing,
                physicalIds = c.physicalCameraIds,
                focal = focal,
                focal35 = focal35,
                pixelArray = pixelArray,
                activeArray = active,
                sensorSize = sensor,
                rawSize = raw,
                previewSize = preview,
                isoRange = iso?.let { it.lower..it.upper },
                exposureRange = exposure?.let { it.lower..it.upper },
                evSteps = evStep,
                evRange = evRange?.let { it.lower..it.upper } ?: 0..0,
                supportsAfRegions = (c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0) > 0,
                minFocus = minFocus,
                hardwareLevel = level,
                cfa = cfa,
                whiteLevel = white,
                blackLevel = IntArray(4) { i ->
                    c.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN)
                        ?.getOffsetForIndex(i % 2, i / 2) ?: white / 64
                },
                xyzToSensor = c.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1)?.let { m ->
                    val cal = c.get(CameraCharacteristics.SENSOR_CALIBRATION_TRANSFORM1)
                    FloatArray(9) { i ->
                        val col = i % 3
                        val row = i / 3
                        if (cal == null) m.getElement(col, row).toFloat()
                        else (0..2).sumOf { k ->
                            cal.getElement(k, row).toDouble() * m.getElement(col, k).toDouble()
                        }.toFloat()
                    }
                },
                sensorOrientation = sensorOrientation,
                aperture = aperture
            )
        }
    }
}
