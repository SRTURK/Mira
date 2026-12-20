package com.mira.capture

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class ModelPlanesTest {
    private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun unpack(bytes:ByteArray,hash:ByteArray):ByteArray {
        val restored=ByteArrayOutputStream()
        ModelPlanes.restore(DataInputStream(bytes.inputStream()),restored,hash)
        return restored.toByteArray()
    }
    @Test fun packedAssetsMatchImportedModelsByteForByte(){
        for(name in listOf("n7v5/prior.tflite","vivid/paired.bin")){
            val input=File("src/main/assets",name)
            val packed=File("build/generated/packedAssets",name)
            assertFalse(packed.exists())
            val expected=MessageDigest.getInstance("SHA-256")
            input.inputStream().use{it.copyTo(java.security.DigestOutputStream(java.io.OutputStream.nullOutputStream(),expected))}
            val hash=File(packed.path+".sha256").readBytes()
            assertArrayEquals(expected.digest(),hash)
            val actual=MessageDigest.getInstance("SHA-256")
            DataInputStream(File(packed.path+".planes").inputStream().buffered()).use{
                ModelPlanes.restore(it,java.security.DigestOutputStream(java.io.OutputStream.nullOutputStream(),actual),hash)
            }
            assertArrayEquals(hash,actual.digest())
        }
    }
    @Test fun damagedAssetCannotReplaceCache(){
        val out=ByteArrayOutputStream()
        val expected=byteArrayOf(0,1,2,3,4,5,6,7)
        val hash=digest(expected)
        DataOutputStream(out).use{
            it.writeInt(0x4D525731);it.writeInt(8)
            it.write(byteArrayOf(0,4,1,5,2,6,3,7));it.write(hash)
        }
        val data=out.toByteArray()
        assertArrayEquals(expected,unpack(data,hash))
        assertThrows(IOException::class.java){unpack(data.copyOf(data.size-1),hash)}
        assertThrows(IllegalStateException::class.java){unpack(data+0.toByte(),hash)}
        data[8]=7
        assertThrows(IllegalStateException::class.java){unpack(data,hash)}
    }
}
