package com.mira.capture

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object NativeAlignment {
    // Fixed little-endian layout consumed by Spec in align.hpp.
    fun prepare(job: File, spec: JSONObject, sharpness: FloatArray) {
        val frames = spec.getJSONArray("frames")
        val cfa = spec.getJSONArray("cfa")
        val matrix = spec.optJSONArray("cameraToSrgb")
        require(frames.length() in 1..BurstPolicy.MAX && sharpness.size == frames.length() && cfa.length() == 4)
        val data = ByteBuffer.allocate(128 + 100 * frames.length()).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(2).putInt(spec.getInt("width")).putInt(spec.getInt("height"))
        data.putInt(spec.getInt("iso")).putInt(frames.length()).putInt(if (matrix != null) 1 else 0)
        repeat(4) { data.putInt(cfa.getInt(it)) }
        data.putDouble(spec.getDouble("renderExposureScale")).putDouble(spec.optDouble("autoEv", 0.0))
        repeat(9) { data.putDouble(matrix?.getDouble(it) ?: 0.0) }
        repeat(frames.length()) { i ->
            data.putFloat(sharpness[i])
            val frame = frames.getJSONArray(i)
            repeat(4) { phase ->
                val calibration = frame.getJSONArray(phase)
                repeat(3) { data.putDouble(calibration.getDouble(it)) }
            }
        }
        File(job, "align.dat").writeBytes(data.array())
    }

    fun start(context: Context, job: File): Process {
        // 1.2 and 1.3 unpacked their private interpreter here. Do not follow symlinks.
        for (name in listOf("registration", "registration.tmp")) {
            val old = File(context.noBackupFilesDir, name).toPath()
            if (java.nio.file.Files.exists(old)) {
                runCatching {
                    java.nio.file.Files.walk(old).use { paths ->
                        paths.sorted(Comparator.reverseOrder()).forEach { java.nio.file.Files.deleteIfExists(it) }
                    }
                }.onFailure { android.util.Log.w("MiraEngine", "Previous runtime cleanup failed", it) }
            }
        }
        val lib = context.applicationInfo.nativeLibraryDir
        return ProcessBuilder("$lib/libMiraAlign.so").directory(job).redirectErrorStream(true)
            .redirectOutput(File(job, "alignment.log")).apply {
                environment()["LD_LIBRARY_PATH"] = lib
            }.start()
    }
}
