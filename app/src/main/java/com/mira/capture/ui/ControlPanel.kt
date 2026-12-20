package com.mira.capture.ui

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import com.mira.capture.*
import kotlin.math.*
import java.util.Locale

class ControlPanel(context:Context):FrameLayout(context) {
    var onChange:((CaptureSettings)->Unit)?=null
    var onShutter:(()->Unit)?=null
    var onFilter:(()->Unit)?=null
    var onReset:(()->Unit)?=null
    var angle=0f
        set(value){field=value;album.rotation=value;invalidate()}
    private val medium=font(true)
    private val regular=font()
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply{typeface=medium;strokeCap=Paint.Cap.ROUND}
    private var lastTapAt=0L
    private var lastTapIndex=-1
    private var active=-1
    private var reveal=0f
    private var slide:android.animation.ValueAnimator?=null
    private var settings=CaptureSettings()
    private lateinit var lens:Lens
    private var meterExposure=10000000L
    private var meterIso=100
    private var meterFocus=0f
    private var temperature=0
    private var exposures=listOf<Long>()
    private var sensitivities=listOf<Int>()
    private var ready=false
    private var busy=false
    private var fraction=0f
    private val buttons=CaptureButtons(medium,context)
    private var shutterDown=false
    private var filterDown=false
    private var release:android.animation.ValueAnimator?=null
    private var pressingFilter=false
    private var press=0f

    private fun releaseButton(){
        shutterDown=false
        filterDown=false
        if(press!=0f)release=motion(press,0f,145){press=it;invalidate()}
    }
    private val labels=listOf("EV","S","ISO","WB","F")
    private val centers=floatArrayOf(280f,490f,695f,895f,1080f)
    private val u get()=width/1200f
    private val v get()=height/660f
    val album=ImageView(context).apply {
        contentDescription="相册"
        scaleType=ImageView.ScaleType.CENTER
        setBackgroundColor(0xff202020.toInt())
        setImageResource(R.drawable.album)
    }
    init {setWillNotDraw(false);addView(album)}
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
        val x=(122*u).toInt()
        val y=(493*v).toInt()
        val radius=(min(u,v)*56).toInt()
        album.layout(x-radius,y-radius,x+radius,y+radius)
        album.corner(radius*.22f)
    }
    fun setup(lens:Lens,initial:CaptureSettings){
        this.lens=lens
        val range=lens.exposureRange ?: 125000L..1000000000L
        val iso=lens.isoRange ?: 50..12800
        exposures=listOf(8000,6400,5000,4000,3200,2500,2000,1600,1250,1000,800,640,500,400,
            320,250,200,160,125,100,80,60,50,40,30,25,20,15,13,10,8,6,5,4,3,2,1)
            .map{(1000000000L/it).coerceIn(range)}.distinct()
        sensitivities=listOf(50,64,80,100,125,160,200,250,320,400,500,640,800,1000,1250,
            1600,2000,2500,3200,4000,5000,6400,8000,10000,12800,16000,20000,25600)
            .map{it.coerceIn(iso)}.distinct()
        settings=initial.copy(iso=initial.iso?.coerceIn(iso),exposureNs=initial.exposureNs?.coerceIn(range),
            ev=(initial.ev/lens.evSteps).roundToInt().coerceIn(lens.evRange)*lens.evSteps,
            focusDiopters=initial.focusDiopters?.coerceAtMost(lens.minFocus)?.takeIf{lens.minFocus>0})
        if(settings!=initial)onChange?.invoke(settings)
        collapse()
    }
    fun options(value:CaptureSettings){settings=value;invalidate()}
    fun setReady(ok:Boolean){ready=ok;invalidate()}
    fun plannedFrames()=if(settings.multiFrame)BurstPolicy.frames(settings,meterExposure,meterIso,lens.focal35) else 1
    fun setBurst(done:Int,total:Int){
        busy=total>0;album.isEnabled=!busy
        fraction=if(busy)done.toFloat()/total else 0f
        invalidate()
    }
    fun setMeter(iso:Int,exposure:Long,focus:Float,kelvin:Int){
        temperature=kelvin
        meterIso=iso;meterExposure=exposure;meterFocus=focus;invalidate()
    }
    private val ns get()=settings.exposureNs?:settings.iso?.let{(meterExposure.toDouble()*meterIso/it).toLong().coerceIn(exposures.first(),exposures.last())}?:meterExposure
    private val iso get()=settings.iso?:settings.exposureNs?.let{(meterExposure.toDouble()*meterIso/it).roundToInt().coerceIn(sensitivities.first(),sensitivities.last())}?:meterIso
    private fun index()=when(active){
        0->(settings.ev/lens.evSteps).roundToInt()-lens.evRange.first
        1->exposures.indices.minBy{abs(exposures[it]-ns)}
        2->sensitivities.indices.minBy{abs(sensitivities[it]-iso)}
        3->((settings.kelvin?:5000)-2000)/100
        else->((1-(settings.focusDiopters?:meterFocus)/max(.001f,lens.minFocus))*100).roundToInt().coerceIn(0,100)
    }
    private fun limit()=when(active){
        0->lens.evRange.last-lens.evRange.first
        1->exposures.lastIndex
        2->sensitivities.lastIndex
        3->60
        else->100
    }
    private fun auto(i:Int)=when(i){
        1->settings.exposureNs==null
        2->settings.iso==null
        3->settings.kelvin==null
        4->settings.focusDiopters==null
        else->false
    }
    private fun publish(next:CaptureSettings){settings=next;onChange?.invoke(next);invalidate()}
    fun reset(){
        publish(CaptureSettings(superRes=settings.superRes,night=settings.night,output=settings.output,look=settings.look))
        collapse()
    }
    private fun adjust(i:Int){
        val manual=settings.copy(ev=0f)
        publish(when(active){
            0->settings.copy(iso=null,exposureNs=null,ev=(i+lens.evRange.first)*lens.evSteps)
            1->manual.copy(exposureNs=exposures[i])
            2->manual.copy(iso=sensitivities[i])
            3->settings.copy(kelvin=2000+i*100)
            else->settings.copy(focusDiopters=lens.minFocus*(100-i)/100)
        })
    }
    private fun toggle(){
        if(auto(active)){adjust(index().coerceIn(0,limit()));return}
        resetParameter(active)
    }
    private fun resetParameter(parameter:Int){
        publish(when(parameter){
            0->settings.copy(ev=0f)
            1->settings.copy(exposureNs=null)
            2->settings.copy(iso=null)
            3->settings.copy(kelvin=null)
            else->settings.copy(focusDiopters=null)
        })
    }
    fun collapse():Boolean{
        if(active<0)return false
        slide?.cancel()
        slide=motion(reveal,0f,165){reveal=it;if(it==0f)active=-1;invalidate()}
        return true
    }
    private fun show(i:Int){
        if(active==i){collapse();return}
        slide?.cancel()
        active=i
        slide=motion(0f,1f,230){reveal=it;invalidate()}
    }
    private fun ev(value:Float)=if(abs(value)<.01f)"0" else String.format(Locale.US,"%+.1f",value)
    private fun speed(value:Long)=if(value>=1000000000L)"1″" else "1/"+(1000000000.0/max(1L,value)).roundToInt()
    private val step get()=when(active){0->72f;1->78f;2->86f;3->24f;else->10f}
    override fun onDraw(c:Canvas){
        if(!::lens.isInitialized)return
        c.save()
        val s=min(u,v)
        c.scale(u,v)
        val p=ink
        p.typeface=regular
        p.color=if(settings.iso!=null||settings.exposureNs!=null||settings.ev!=0f||settings.kelvin!=null||settings.focusDiopters!=null)WHITE else 0xff555555.toInt()
        p.style=Paint.Style.STROKE;p.strokeWidth=4f
        c.drawArc(91f,63f,148f,120f,160f,315f,false,p)
        c.drawLine(75f,90f,92f,102f,p);c.drawLine(92f,102f,107f,86f,p)
        val values=listOf(ev(settings.ev),speed(ns),iso.toString(),(settings.kelvin?:temperature).let{if(it>0)"${it}K" else "WB"},if(auto(4))"AF" else "MF")
        for(i in labels.indices){
            val x=centers[i]
            c.save()
            c.rotate(angle,x,95f)
            val size=if(values[i].length>5)38f else 43f
            p.typeface=if(active==i)medium else regular
            p.textSize=size
            val shift=if(auto(i))14f else 0f
            val tw=p.measureText(values[i])
            if(auto(i))p.center(c,"A",x-tw/2-7,72f,36f,GOLD)
            p.center(c,values[i],x+shift,72f,size,if(active==i||i==0)WHITE else 0xffb2b2b2.toInt())
            p.center(c,labels[i],x,125f,29f,if(active==i)WHITE else MUTED)
            c.restore()
        }
        if(active>=0){
            c.saveLayerAlpha(0f,154f,1200f,367f,(255*reveal).toInt())
            c.translate(0f,32*(1-reveal))
            val center=if(active==0)600f else 716f
            if(active>0){
                p.style=Paint.Style.FILL;p.color=if(auto(active))GOLD else 0xff222222.toInt()
                c.drawCircle(120f,291f,40f,p)
                p.center(c,"A",120f,291f,40f,WHITE,angle)
            }
            c.save()
            c.clipRect(if(active==0)56f else 226f,174f,1150f,350f)
            val idx=index()
            for(i in 0..limit()){
                val x=center+(i-idx)*step
                val major=when(active){0->abs((i+lens.evRange.first)*lens.evSteps%1f)<.01f;1,2->(i-idx)%3==0;3->i%10==0;else->i%10==0}
                p.color=if(major)WHITE else MUTED
                p.strokeWidth=if(major)3f else 2f
                c.drawLine(x,292f,x,if(major)321f else 309f,p)
                if(major){
                    val str=when(active){
                        0->ev((i+lens.evRange.first)*lens.evSteps)
                        1->speed(exposures[i])
                        2->sensitivities[i].toString()
                        3->(2000+100*i).toString()
                        else->when(i){0->"✿";100->"∞";else->""}
                    }
                    p.center(c,str,x,226f,39f,if(i==idx)WHITE else MUTED,angle)
                }
            }
            if(active==4)p.center(c,if(auto(4))"AF" else "MF",center,226f,40f)
            p.color=GOLD;p.strokeWidth=8f
            c.drawLine(center,276f,center,327f,p)
            c.restore();c.restore()
        }else{
            p.color=WHITE;p.strokeWidth=4f
            c.drawLine(569f,214f,631f,214f,p)
            p.center(c,"专业",600f,269f,42f)
        }
        c.restore()
        val y=493*v
        c.save()
        c.translate(width*.5f,y)
        c.scale(s,s)
        buttons.shutter(c,ready,busy,fraction,if(pressingFilter)0f else press)
        c.restore()
        c.save()
        c.translate(990*u,y)
        c.rotate(angle)
        c.scale(s,s)
        buttons.filter(c,settings.look,if(pressingFilter)press else 0f)
        c.restore()
    }
    private var down=0f
    private var start=0
    private var dragged=false
    private var sliding=false
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!::lens.isInitialized||busy)return true
        val x=e.x/u;val y=e.y/v
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                down=x;start=if(active>=0)index() else 0;dragged=false
                sliding=y in 161f..358f && active>=0 && x>(if(active==0)0f else 214f)
                shutterDown=y>=365&&abs(x-600)<160&&ready
                filterDown=y>=361&&x>800
                if(shutterDown||filterDown){
                    release?.cancel()
                    pressingFilter=filterDown
                    press=1f
                    invalidate()
                }
            }
            MotionEvent.ACTION_MOVE->if(sliding&&active>=0){
                val i=(start+((down-x)/step).roundToInt()).coerceIn(0,limit())
                if(i!=index()&&abs(x-down)>8){
                    dragged=true;adjust(i);performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            MotionEvent.ACTION_UP->{
                val shutterTap=shutterDown&&y>=365&&abs(x-600)<160
                val filterTap=filterDown&&y>=361&&x>800
                releaseButton()
                if(!dragged&&abs(x-down)<55f)when{
                    y<=161&&x<205->onReset?.invoke()
                    y<=161->{
                        val i=centers.indices.minBy{abs(x-centers[it])}
                        if(i==lastTapIndex && e.eventTime-lastTapAt<=ViewConfiguration.getDoubleTapTimeout()){
                            resetParameter(i)
                            collapse()
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            lastTapIndex=-1
                        }else{
                            lastTapAt=e.eventTime
                            lastTapIndex=i
                            show(i)
                        }
                    }
                    y<361&&active>0&&x<220->toggle()
                    y<361&&active>=0->adjust((index()+((x-(if(active==0)600f else 716f))/step).roundToInt()).coerceIn(0,limit()))
                    shutterTap&&ready->onShutter?.invoke()
                    filterTap->onFilter?.invoke()
                }
                performClick()
            }
            MotionEvent.ACTION_CANCEL->releaseButton()
        }
        return true
    }
    override fun performClick():Boolean{super.performClick();return true}
}
