package com.mira.capture

import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.security.DigestOutputStream
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ModelDeltaTest {
    private val assets = File("src/main/assets/n7v5")

    private fun restore(patch: ByteArray): String {
        val hash = MessageDigest.getInstance("SHA-256")
        FileInputStream(File(assets, "prior.tflite")).use {
            val source = it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.channel.size())
            val delta = ModelDelta(DataInputStream(patch.inputStream()))
            delta.restore(source, DigestOutputStream(OutputStream.nullOutputStream(), hash))
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    @Test fun restoresOriginalLiteRtWeights() {
        val patch = File(assets, "prior.delta").readBytes()
        assertEquals("8eb6570ea87514bd9b9e3c912e320f980fafa2ffafbce1488743a1650cd512f1", restore(patch))
    }

    @Test fun rejectsCorruptPatch() {
        val patch = File(assets, "prior.delta").readBytes()
        patch[4] = patch[4].inc()
        assertThrows(IllegalStateException::class.java) { restore(patch) }
    }
}

