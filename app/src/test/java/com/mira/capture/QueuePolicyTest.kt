package com.mira.capture

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class QueuePolicyTest {
    private val gb=1024L*1024*1024
    @Test fun resourcesReduceParallelismBeforeHoldingWork(){
        assertEquals(3,QueuePolicy.Resources(0,5*gb,false).threads)
        assertEquals(2,QueuePolicy.Resources(2,5*gb,false).threads)
        assertEquals(1,QueuePolicy.Resources(0,gb,false).threads)
        assertNull(QueuePolicy.Resources(0,gb,false).waitFor)
        assertNotNull(QueuePolicy.Resources(0,gb/2,false).waitFor)
        assertNotNull(QueuePolicy.Resources(3,6*gb,false).waitFor)
        assertNotNull(QueuePolicy.Resources(0,6*gb,true).waitFor)
    }
    @Test fun firstRunNeverGuessesAnEtaFromNonlinearProgress(){
        assertNull(QueuePolicy.remaining(2100,.71f,0))
        assertNull(QueuePolicy.remaining(16000,.99f,18000))
        assertNull(QueuePolicy.remaining(16000,.7f,15500))
        assertEquals(8,QueuePolicy.remaining(2100,.71f,10000))
        assertEquals("1 分 13 秒",QueuePolicy.duration(73))
    }
    @Test fun neverMixReprocessingWithANewBurst(){
        val job=RawJob(123L,File("job"),4096,3072,20,"RGGB",1023,90,"main",9f,23,1.7f,
            CaptureSettings(look=Look.GOLD))
        val imported=job.copy(sourceUri="content://media/external/images/media/3")
        assertNotEquals(QueuePolicy.timeKey(imported),QueuePolicy.timeKey(job))
        assertNotEquals(QueuePolicy.timeKey(job),QueuePolicy.timeKey(job.copy(settings=job.settings.copy(look=Look.M9))))
        assertTrue(QueuePolicy.required(job)>QueuePolicy.required(imported))
    }
    @Test fun levelFollowsAllFourOrientations(){
        assertNull(CameraGuides.roll(0f,0f))
        for ((x,y) in listOf(0f to 9f,0f to -9f,9f to 0f,-9f to 0f))
            assertEquals(0f,CameraGuides.roll(x,y)!!,.01f)
        assertEquals(5.71f,CameraGuides.roll(-.9f,9f)!!,.02f)
    }
}
