package com.mira.capture

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class MomentBundleTest {
    @Test fun shutterRotationSelectsCanvasForBothResolutions(){
        for(scale in 1..2)for(angle in listOf(0,90,180,270)){
            assertEquals(angle%180!=0,MomentBundle.portrait(4096*scale,3072*scale,angle))
        }
    }
    @Test fun portraitSensorSwapsAxesOnQuarterTurn(){
        assertTrue(MomentBundle.portrait(3072,4096,0))
        assertFalse(MomentBundle.portrait(3072,4096,90))
    }

    @Test fun bothModesKeepTheDngAndNeverConfuseLocalM9(){
        assertFalse(Look.M9.moment)
        assertEquals(listOf(Look.NONE,Look.MOMENT_M9),Look.pickerOrder.take(2))
        assertEquals(Look.entries.toSet(),Look.pickerOrder.toSet())
        val look=Look.MOMENT_M9
        for(sr in listOf(true,false)){
            val dir=Files.createTempDirectory("moment").toFile()
            try{
                val settings=CaptureSettings(look=look,superRes=sr,output=OutputFormat.BOTH)
                val job=RawJob(100,dir,4096,3072,if(sr)20 else 1,"RGGB",1023,90,"lens",9f,23,1.7f,settings)
                val raw=File(dir,"private.dng").apply{ writeBytes(ByteArray(300000){it.toByte()}) }
                assertEquals(OutputFormat.JPG,settings.savedFormat)
                val old=File(dir,"moment.zip")
                java.util.zip.ZipOutputStream(old.outputStream()).use {
                    it.putNextEntry(java.util.zip.ZipEntry("source.dng"))
                    it.write(raw.readBytes())
                }
                assertArrayEquals(raw.readBytes(),MomentBundle.legacySource(old).readBytes())
                val jpg=File(dir,"IMG_20261219_123456.jpg")
                val request=MomentBundle.request(job,jpg)
                assertEquals(look.badge,request.model)
                assertEquals(jpg,request.archive)
                assertTrue(old.exists())
            }finally{dir.deleteRecursively()}
        }
    }
}
