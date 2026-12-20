package com.mira.capture

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.mira.capture.ui.OverlayView
import kotlin.math.*

internal class CameraGuides(context:Context,private val overlay:OverlayView):SensorEventListener {
    private val sensors=context.getSystemService(SensorManager::class.java)
    private val gravity=sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyro=sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private var running=false
    private var active=false
    private var last=0L
    private var motion=0f
    var level=false
        set(value){field=value;sync()}
    fun resume(value:Boolean){running=value;sync()}
    fun capture(superRes:Boolean){
        if(active==superRes)return
        active=superRes;sync()
    }
    private fun sync(){
        sensors.unregisterListener(this)
        overlay.shaky=false;motion=0f
        if(running && level && gravity!=null)sensors.registerListener(this,gravity,40000)
        else overlay.horizon=null
        if(running && active && gyro!=null)sensors.registerListener(this,gyro,30000)
    }
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int){}
    override fun onSensorChanged(e:SensorEvent){
        val (x,y,z)=e.values
        if(e.sensor==gyro && active){
            motion=.72f*motion+.28f*sqrt(x*x+y*y+z*z)
            if(motion>.16f)last=e.timestamp
            overlay.shaky=motion>.16f || e.timestamp-last<320000000L
        }else if(e.sensor==gravity && level){
            val roll=roll(x,y)
            val old=overlay.horizon
            val next=if(roll==null || old==null || abs(roll-old)>20f)roll else old*.70f+roll*.30f
            if(next==null || old==null || abs(old-next)>.08f)overlay.horizon=next
        }
    }
    companion object {
        fun roll(x:Float,y:Float):Float? {
            if(x*x+y*y<6.25f)return null
            val degrees=Math.toDegrees(atan2(-x,y).toDouble()).toFloat()
            return degrees-90f*(degrees/90f).roundToInt()
        }
    }
}
