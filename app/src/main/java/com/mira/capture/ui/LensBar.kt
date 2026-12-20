package com.mira.capture.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.*
import android.view.animation.PathInterpolator
import android.widget.*
import com.mira.capture.*
import kotlin.math.*

internal fun View.dp(value:Int)=(value*resources.displayMetrics.density).roundToInt()
internal const val GOLD=0xFFE50012.toInt()
internal const val WHITE=0xFFFFFFFF.toInt()
internal const val MUTED=0xFF999999.toInt()
internal fun View.font(bold:Boolean=false)=Typeface.createFromAsset(context.assets,if(bold)"medium.ttf" else "digits.ttf")
internal fun View.motion(from:Float,to:Float,ms:Long=290,step:(Float)->Unit)=ValueAnimator.ofFloat(from,to).apply{
    duration=ms
    interpolator=PathInterpolator(.22f,.76f,.21f,1f)
    addUpdateListener{step(it.animatedValue as Float)}
    start()
}
internal fun Paint.center(c:Canvas,s:String,x:Float,y:Float,size:Float,ink:Int=WHITE,angle:Float=0f) {
    if(s.isEmpty())return
    textAlign=Paint.Align.CENTER
    textSize=size
    style=Paint.Style.FILL
    color=ink
    c.save()
    c.rotate(angle,x,y)
    c.drawText(s,x,y-(ascent()+descent())/2,this)
    c.restore()
}
internal fun View.turn(deg:Float){
    var target=deg
    while(target-rotation>180)target-=360
    while(target-rotation< -180)target+=360
    animate().rotation(target).setDuration(240).start()
}
internal fun View.corner(radius:Float) {
    outlineProvider=object:ViewOutlineProvider(){
        override fun getOutline(v:View,o:Outline){o.setRoundRect(0,0,v.width,v.height,radius)}
    }
    clipToOutline=true
}

class LensBar(context:Context):LinearLayout(context){
    var onSelect:((Int)->Unit)?=null
    private var selected=0
    private var pos=0f
    private var slide:ValueAnimator?=null
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var choices=listOf<String>()
    init{ gravity=Gravity.CENTER;setWillNotDraw(false) }
    fun bind(lenses:List<Lens>,index:Int){
        removeAllViews()
        val base=lenses[index].focal35.coerceAtLeast(1)
        choices=lenses.map{
            val n=(it.focal35.toFloat()/base*10).roundToInt()
            if(n%10==0) "${n/10}" else "${n/10}.${n%10}"
        }
        selected=index
        pos=index.toFloat()
        for(i in lenses.indices){
            addView(TextView(context).apply{
                typeface=font(true)
                gravity=Gravity.CENTER
                setTextColor(WHITE)
                setShadowLayer(dp(2).toFloat(),0f,1f,0x88000000.toInt())
                contentDescription=lenses[i].name
                setOnClickListener{onSelect?.invoke(i)}
            },LayoutParams(0,-1,1f))
        }
        update()
    }
    private fun update(){
        for(i in choices.indices){
            val v=getChildAt(i) as TextView
            v.text=choices[i]+if(i==selected)"x" else ""
            v.alpha=if(i==selected)1f else .88f
            v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, min(width/childCount*.32f,height*.29f))
        }
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){update()}
    fun select(index:Int){
        selected=index
        update()
        slide?.cancel()
        slide=motion(pos,index.toFloat(),320){pos=it;invalidate()}
        getChildAt(index)?.apply{scaleX=.78f;scaleY=.78f;animate().scaleX(1f).scaleY(1f).setDuration(240).start()}
    }
    override fun onDraw(c:Canvas){
        if(childCount==0)return
        val step=width.toFloat()/childCount
        val x=(pos+.5f)*step
        val r=min(step,height.toFloat())*.465f
        val y=height/2f
        paint.color=0x45000000
        c.drawRoundRect(x-r,y-r,x+r,y+r,r*.29f,r*.29f,paint)
    }
}

class CameraTop(context:Context):View(context){
    var settings=CaptureSettings()
        set(value){field=value;invalidate()}
    var onTools:(()->Unit)?=null
    var onAccount:(()->Unit)?=null
    var notifyChange:((CaptureSettings)->Unit)?=null
    var onExpand:((Boolean)->Unit)?=null
    var angle=0f
        set(value){field=value;invalidate()}
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{typeface=font(true)}
    private var open=0
    private var amount=0f
    private var anim:ValueAnimator?=null
    fun collapse():Boolean{if(open==0)return false;transition(0);return true}
    private fun transition(to:Int){
        anim?.cancel()
        if(to!=0)open=to
        onExpand?.invoke(to!=0)
        anim=motion(amount,if(to==0)0f else 1f,245){amount=it;if(it==0f&&to==0)open=0;invalidate()}
    }
    override fun onDraw(c:Canvas){
        val u=width/1200f
        val y=height*.5f
        fun button(x:Float,label:String,selected:Boolean,opacity:Float,wide:Boolean=false){
            if(opacity<=0)return
            c.save()
            c.rotate(angle,x*u,y)
            c.scale(u,u,x*u,y)
            if(selected){
                val r=if(wide)94 else 67
                p.color=Color.argb((55*opacity).toInt(),255,255,255)
                c.drawRoundRect(x*u-r,y-59,x*u+r,y+59,17f,17f,p)
            }
            p.center(c,label,x*u,y,if(label.length>5)39f else 50f,Color.argb((255*opacity).toInt(),255,255,255))
            c.restore()
        }
        val fmt=settings.savedFormat
        val mode=settings.modeLabel
        if(amount<1){
            if(onAccount!=null){
                c.save()
                c.translate(108f*u,y)
                c.rotate(angle)
                c.scale(u,u)
                p.color=Color.argb((255*(1-amount)).toInt(),255,255,255)
                p.style=Paint.Style.STROKE
                p.strokeWidth=5f
                c.drawCircle(0f,0f,40f,p)
                c.drawCircle(0f,-10f,13f,p)
                c.drawArc(-27f,10f,27f,50f,190f,160f,false,p)
                p.style=Paint.Style.FILL
                c.restore()
            }
            c.save()
            c.translate((if(onAccount==null)108f else 286f)*u,y)
            c.rotate(angle)
            c.scale(u,u)
            p.color=Color.argb((255*(1-amount)).toInt(),255,255,255)
            p.style=Paint.Style.STROKE
            p.strokeWidth=5f
            p.strokeCap=Paint.Cap.ROUND
            for(i in -1..1){
                val sy=23f*i
                val sx=if(i==0)-14f else 14f
                c.drawLine(-34f,sy,sx-8f,sy,p)
                c.drawCircle(sx,sy,8f,p)
                c.drawLine(sx+8f,sy,34f,sy,p)
            }
            c.restore()
            button(840f,mode,false,1-amount)
            button(1052f,fmt.label,false,(1-amount)*if(settings.filtered).55f else 1f)
        }
        if(amount>0){
            val labels=if(open==1) listOf("普通","超分","夜景") else OutputFormat.entries.map{it.label}
            labels.forEachIndexed{i,label->
                val x=(i+.5f)*1200/labels.size
                button(x*amount+(if(open==1)840f else 1052f)*(1-amount),label,label==if(open==1)mode else fmt.label,amount,label.length>5)
            }
        }
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        if(e.action==MotionEvent.ACTION_UP && isEnabled){
            val t=(e.x/width).coerceIn(0f,.9999f)
            when(open){
                0->when{
                    t<.162f->(onAccount?:onTools)?.invoke()
                    t<.34f && onAccount!=null->onTools?.invoke()
                    t<.60f->Unit
                    t<.786f->transition(1)
                    !settings.filtered->transition(2)
                }
                1->{
                    val mode=(t*3).toInt()
                    notifyChange?.invoke(settings.copy(superRes=mode==1,night=mode==2))
                    collapse()
                }
                2->{notifyChange?.invoke(settings.copy(output=OutputFormat.entries[(t*3).toInt()]));collapse()}
            }
            performClick()
        }
        return true
    }
    override fun performClick():Boolean{super.performClick();return true}
}
