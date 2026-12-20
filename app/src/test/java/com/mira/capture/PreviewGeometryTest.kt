package com.mira.capture

import org.junit.Assert.*
import org.junit.Test

class PreviewGeometryTest {
    private val main=PreviewSize(4096,3072)
    private val stream=PreviewSize(1920,1440)

    @Test fun realmeSensorUsesFullFrameInsteadOfSquareStream(){
        val candidates=listOf(PreviewSize(1200,1200),PreviewSize(1920,1080),stream,PreviewSize(640,480))
        assertEquals(stream,main.chooseStream(candidates))
        val g=PreviewGeometry(main,stream,90,0)
        assertEquals(PreviewSize(1146,1528),g.frame.fit(1146,1529))
        assertEquals(1f to 1f,g.textureScale(1146,1528))
        assertEquals(PreviewSize(432,576),g.frame.fit(576,576))
        assertEquals(PreviewSize(72,96),g.frame.fit(96,96))
    }

    @Test fun lensChangesFitWidthOrHeightWithoutLeavingTheContainer(){
        val candidates=listOf(stream,PreviewSize(1920,1080),PreviewSize(1200,1200),PreviewSize(1440,960))
        val cases=mapOf(
            PreviewSize(4000,3000) to PreviewSize(1080,1440),
            PreviewSize(4000,2250) to PreviewSize(900,1600),
            PreviewSize(3000,3000) to PreviewSize(1080,1080),
            PreviewSize(6000,4000) to PreviewSize(1067,1600)
        )
        for((sensor,size) in cases) {
            val choice=sensor.chooseStream(candidates)
            assertEquals(sensor.ratio,choice.ratio,1e-6)
            val view=PreviewGeometry(sensor,choice,270,0)
            assertEquals(size,view.frame.fit(1080,1600))
        }
    }

    @Test fun scalingKeepsOnePhysicalPixelScaleForAnyMountAndDisplay(){
        for(camera in listOf(0,90,180,270))for(screen in listOf(0,90,180,270)){
            for(buffer in listOf(stream,PreviewSize(1280,720),PreviewSize(1200,1200))){
                val g=PreviewGeometry(main,buffer,camera,screen)
                val (w,h)=g.frame.fit(1089,1654)
                val (sx,sy)=g.textureScale(w,h)
                val natural=buffer.rotated(camera)
                assertEquals(w*sx/natural.width,h*sy/natural.height,1e-5f)
                val (u,v)=g.sensorPoint(.5f,.5f,w,h)
                assertEquals(.5f,u,1e-6f)
                assertEquals(.5f,v,1e-6f)
                val turned=screen%180!=0
                assertTrue(w*sx+.01f >= if(turned)h else w)
                assertTrue(h*sy+.01f >= if(turned)w else h)
            }
        }
    }

    @Test fun tapMappingAccountsForBothCropsAndRotation(){
        fun topLeft(mount:Int,display:Int=0,buffer:PreviewSize=stream):Pair<Float,Float>{
            val g=PreviewGeometry(main,buffer,mount,display)
            return g.sensorPoint(0f,0f,g.frame.width,g.frame.height)
        }
        fun checkPoint(u:Float,v:Float,point:Pair<Float,Float>){
            assertEquals(u,point.first,1e-6f)
            assertEquals(v,point.second,1e-6f)
        }
        checkPoint(0f,0f,topLeft(0))
        checkPoint(0f,1f,topLeft(90))
        checkPoint(1f,1f,topLeft(180))
        checkPoint(1f,0f,topLeft(270))
        checkPoint(0f,0f,topLeft(90,90))
        checkPoint(1f,1f,topLeft(90,270))
        checkPoint(.125f,.875f,topLeft(90,0,PreviewSize(1200,1200)))
        checkPoint(.125f,.125f,topLeft(0,0,PreviewSize(1920,1080)))
    }
}
