package com.mira.capture

import com.mira.capture.ui.*
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.*
import kotlin.math.*

internal class AdjustmentPanel(context:Context,private val close:()->Unit,private val save:()->Unit,
    private val update:()->Unit,private val load:(Look)->Unit):View(context){
    val history=EditHistory()
    private val v=history.values
    private val tools=listOf("智能美化","曝光","亮度","对比度","光感","高光","阴影","白色色阶","黑色色阶",
        "饱和度","自然饱和度","曲线","HSL","色调分离","色温","色调","褪色","颗粒","锐化","降噪","晕影","色散","噪点")
    private val starts=listOf(0,9,17)
    private val icons=AdjustIcons()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val normal=Typeface.DEFAULT
    private val medium=font(true)
    private val paper=BACK
    private val gray=0xff2e2e2e.toInt()
    private val muted=MUTED
    private var tool=1
    private var expanded=false
    private var filters=false
    private var more=false
    private var color=0
    private var split=0
    private var look=Look.NONE
    private var offset=0f
    private var animator:ValueAnimator?=null
    private var comparing=false
    private var angle=0
    private var before:Bitmap?=null
    private var beforeAngle=0
    var original:Bitmap?=null
        private set
    var display:Bitmap?=null
        set(value){field=value;invalidate()}
    var status=""
        set(value){field=value;invalidate()}
    fun begin(next:Look){
        look=next;original=null;display=null;status="显影中"
    }
    fun ready(input:Bitmap,rotation:Int){
        angle=rotation;original=input;display=input;status=""
        if(look==Look.NONE)rememberOriginal(input,rotation)
    }
    fun rememberOriginal(input:Bitmap,rotation:Int){
        before=input;beforeAngle=rotation
    }
    fun collapse():Boolean{
        if(more)more=false else if(expanded)expanded=false else if(filters)filters=false else return false
        invalidate();return true
    }

    private val zoom get()=min((width-paddingLeft-paddingRight)/360f,(height-paddingTop-paddingBottom)/500f)
    private val bottom get()=(height-paddingTop-paddingBottom)/zoom-20f
    private val origin get()=paddingLeft+(width-paddingLeft-paddingRight-360*zoom)/2
    private val compareY get()=if(expanded)bottom-362 else bottom-193
    private val stripY get()=bottom-89
    private val slider get()=if(tool==13)42+split*2 else tool
    private fun minimum(id:Int)=if(id==16 || id in 17..19 || id in 21..22 || id==42 || id==44)0 else -100
    private fun box(c:Canvas,x:Float,y:Float,w:Float,h:Float,r:Float,tint:Int){
        p.color=tint
        c.drawRoundRect(x-w/2,y-h/2,x+w/2,y+h/2,r,r,p)
    }
    private fun label(c:Canvas,s:String,x:Float,y:Float,size:Float,tint:Int=WHITE,bold:Boolean=false){
        p.color=tint;p.textSize=size;p.typeface=if(bold)medium else normal;p.textAlign=Paint.Align.CENTER
        c.drawText(s,x,y-(p.ascent()+p.descent())*.5f,p)
    }
    private fun button(c:Canvas,x:Float,id:Int,enabled:Boolean=true){
        val w=if(id==0)57f else 39f
        p.setShadowLayer(10f,0f,2f,0x42000000)
        box(c,x,34f,w,39f,20f,if(id==0 && enabled)GOLD else SURFACE);p.clearShadowLayer()
        val tint=if(enabled)WHITE else 0xff656565.toInt()
        if(id==0)label(c,"保存",x,34f,14f,tint,true) else icons.draw(c,id,x,34f,tint)
    }
    override fun onDraw(c:Canvas){
        c.drawColor(paper)
        if(zoom<=0)return
        c.save();c.translate(origin,paddingTop.toFloat());c.scale(zoom,zoom)
        c.clipRect(0f,0f,360f,bottom)
        val pic=if(comparing)before?:original else display
        val rotation=if(comparing && before!=null)beforeAngle else angle
        val center=(65f+compareY-24f)/2
        if(pic!=null){
            val swap=rotation%180!=0
            val ratio=min(360f/(if(swap)pic.height else pic.width),
                (compareY-89f)/(if(swap)pic.width else pic.height))
            c.save();c.translate(180f,center);c.rotate(rotation.toFloat());c.scale(ratio,ratio)
            p.color=Color.WHITE
            c.drawBitmap(pic,-pic.width/2f,-pic.height/2f,p);c.restore()
        }
        if(status.isNotEmpty() && !comparing)label(c,status,180f,center,14f,muted)
        button(c,30f,-1);button(c,76f,-2,history.canUndo);button(c,122f,-3,history.canRedo)
        button(c,275f,0,original!=null);button(c,330f,-4)
        icons.draw(c,-5,329f,compareY,if(comparing)GOLD else WHITE,.91f)
        if(expanded)drawPanel(c) else drawStrip(c)
        if(more){
            p.setShadowLayer(12f,0f,3f,0x63000000)
            box(c,276f,108f,144f,94f,18f,SURFACE);p.clearShadowLayer()
            label(c,"重置当前项",276f,85f,14f)
            label(c,"重置全部",276f,131f,14f)
        }
        c.restore()
    }
    private fun drawStrip(c:Canvas){
        if(filters){
            label(c,if(look==Look.NONE)"原色" else look.title,180f,compareY,14f)
            RawImport.looks.forEachIndexed{i,item->
                val x=57f+(i%4)*82
                val y=bottom-139+(i/4)*49
                if(item==look)outline(c,x,y,77f,44f)
                box(c,x,y,71f,38f,12f,gray)
                label(c,if(i==0)"原色" else item.title.removePrefix("柯达 ").removePrefix("富士 "),x,y,11f)
            }
        }else{
            if(tool==0)label(c,if(v[0]==0)"关闭" else "开启",180f,compareY,14f)
            else if(tool !in 11..13)track(c,tool,180f,compareY,237f)
            val group=starts.indexOfLast{it<=tool}
            listOf("影调","颜色","细节").forEachIndexed{i,s->
                label(c,s,126f+i*54,bottom-148,12.5f,if(group==i)WHITE else muted,group==i)
            }
            for(i in tools.indices){
                val x=46f+i*80-offset
                if(x !in -44f..404f)continue
                if(i==tool)outline(c,x,stripY,80f,66f)
                box(c,x,stripY,72f,57f,11f,gray)
                icons.draw(c,i,x,stripY-11f,scale=.94f)
                if(i==0)label(c,if(v[0]==0)"OFF" else "ON",x+13,stripY-4,6.5f,if(v[0]==0)WHITE else RED_TEXT,true)
                val name=tools[i]
                label(c,name,x,stripY+12,10.8f)
                if(range(i).any{v[it]!=0}){p.color=GOLD;c.drawCircle(x+26,stripY-19,2.6f,p)}
            }
        }
        for(i in 0..1){
            val active=filters==(i==1)
            val x=150f+60*i
            if(active)box(c,x,bottom-21,66f,42f,22f,gray)
            val tint=if(active)WHITE else muted
            icons.draw(c,-7-i,x,bottom-28,tint,.74f)
            label(c,if(i==0)"调节" else "滤镜",x,bottom-9,9f,tint)
            if(i==1 && look!=Look.NONE){p.color=GOLD;c.drawCircle(x+14,bottom-32,2.4f,p)}
        }
    }
    private fun range(i:Int)=when(i){11->45..49;12->23..40;13->41..44;else->i..i}
    private fun outline(c:Canvas,x:Float,y:Float,w:Float,h:Float){
        p.style=Paint.Style.STROKE;p.strokeWidth=2.6f
        box(c,x,y,w,h,14f,GOLD);p.style=Paint.Style.FILL
    }
    private fun track(c:Canvas,id:Int,x:Float,y:Float,w:Float){
        val left=x-w/2
        val m=minimum(id)
        val thumb=left+12+(w-24)*(v[id]-m)/(100-m)
        val target=swatches[if(tool==13)v[slider-1] else color]
        val colors=when(id){
            14->intArrayOf(0xff4a5aa7.toInt(),0xffbfb47b.toInt())
            15->intArrayOf(0xff89b38e.toInt(),0xffba727e.toInt())
            42,44->intArrayOf(0xffa2a2a2.toInt(),target)
            in 23..40->when((id-23)%3){
                0->intArrayOf(swatches[(color+5)%6],target,swatches[(color+1)%6])
                1->intArrayOf(0xffa2a2a2.toInt(),target)
                else->intArrayOf(Color.BLACK,target,Color.WHITE)
            }
            else->null
        }
        if(colors!=null)p.shader=LinearGradient(left,0f,left+w,0f,colors,null,Shader.TileMode.CLAMP)
        box(c,x,y,w,25f,13f,0xff343434.toInt());p.shader=null
        if(colors==null){p.color=GOLD;c.drawCircle(thumb,y,12.5f,p)}
        p.color=Color.WHITE;c.drawCircle(thumb,y,9.2f,p)
        if(!expanded && (v[id]!=0 || drag==id))label(c,v[id].toString(),thumb,y,8.5f,Color.BLACK,true)
    }
    private fun drawPanel(c:Canvas){
        box(c,180f,bottom-145,360f,366f,27f,0xff1c1c1c.toInt())
        if(tool==12){
            listOf("色相","饱和度","亮度").forEachIndexed{i,name->
                val y=bottom-270+70*i
                val id=23+color*3+i
                label(c,name,52f,y-27,12f)
                label(c,v[id].toString(),318f,y-27,12f)
                track(c,id,180f,y,294f)
            }
        }else if(tool==13){
            for(i in 0..1)label(c,if(i==0)"高光" else "阴影",153f+i*54,bottom-173,13f,
                if(split==i)WHITE else muted,split==i)
            track(c,slider,180f,bottom-120,294f)
            label(c,v[slider].toString(),180f,bottom-94,11f)
        }else{
            label(c,"曲线",180f,bottom-256,13f)
            p.color=0xff3e3e3e.toInt();p.strokeWidth=1f
            for(i in 0..4){
                val a=80f+50*i;val b=bottom-238+50*i
                c.drawLine(a,bottom-238,a,bottom-38,p);c.drawLine(80f,b,280f,b,p)
            }
            p.color=WHITE;p.strokeWidth=1.6f
            fun y(i:Int)=(bottom-38-50*i-v[45+i]*2).coerceIn(bottom-238,bottom-38)
            for(i in 0..3)c.drawLine(80f+i*50,y(i),130f+i*50,y(i+1),p)
            for(i in 0..4){p.color=GOLD;c.drawCircle(80f+i*50,y(i),6f,p);p.color=Color.WHITE;c.drawCircle(80f+i*50,y(i),4f,p)}
        }
        if(tool!=11)for(i in swatches.indices){
            val x=49f+i*52.4f
            p.color=swatches[i];c.drawCircle(x,bottom-51,14f,p)
            if(i==if(tool==13)v[slider-1] else color){
                p.color=Color.WHITE;p.strokeWidth=2f;p.style=Paint.Style.STROKE
                c.drawCircle(x,bottom-51,10.5f,p);p.style=Paint.Style.FILL
            }
        }
        box(c,180f,bottom-16,44f,25f,13f,gray)
        icons.draw(c,-6,180f,bottom-16)
    }

    private var drag=-1
    private var downX=0f
    private var downY=0f
    private var initial=0f
    private var strip=false
    private var moved=false
    private val maxOffset get()=(tools.size-1)*80-268f
    private fun select(index:Int){
        if(index !in tools.indices)return
        tool=index
        animator?.cancel()
        animator=ValueAnimator.ofFloat(offset,(46+80*index-180f).coerceIn(0f,maxOffset)).apply{
            duration=215
            addUpdateListener{offset=it.animatedValue as Float;invalidate()}
            start()
        }
        if(index==0){v[0]=100-v[0];commit()}
        expanded=index in 11..13
        invalidate()
    }
    private fun commit(){
        history.commit();update();invalidate()
    }
    private fun dragAt(x:Float,y:Float){
        val id=drag
        val value=if(id>=45){
            val base=(id-45)*25
            ((bottom-38-y)*.5f).roundToInt().coerceIn(0,100)-base
        } else{
            val w=if(expanded)270f else 213f
            val min=minimum(id)
            (min+((x-180)/w+.5f).coerceIn(0f,1f)*(100-min)).roundToInt()
        }
        if(v[id]!=value){v[id]=value;update();invalidate()}
    }
    private fun press(x:Float,y:Float){
        if(more){
            more=false
            if(x in 202f..350f && y in 61f..155f){
                if(y<108)for(i in range(tool))v[i]=0 else v.fill(0)
                commit()
            }
            return
        }
        if(y<60){
            when {
                x<53->close()
                x<147->{
                    history.move(if(x<99)-1 else 1)
                    if(look!=history.look)load(history.look) else update()
                }
                x in 242f..306f->save()
                x>306->more=true
            }
            return
        }
        if(status.contains("重试") && y<compareY-24){load(look);return}
        if(expanded){
            when {
                y>bottom-32 || y<bottom-328->expanded=false
                tool!=11 && abs(y-bottom+51)<19->{
                    val i=((x-49)/52.4f).roundToInt().coerceIn(0,5)
                    if(tool==12)color=i else {v[slider-1]=i;commit()}
                }
                tool==13 && abs(y-bottom+173)<24->split=if(x<180)0 else 1
            }
        } else if(y in (bottom-49)..(bottom+4)){
            if(x in 102f..258f)filters=x>=180
        } else if(filters){
            val i=((x-57)/82).roundToInt()+if(y>bottom-115)4 else 0
            if(y in (bottom-164)..(bottom-67))RawImport.looks.getOrNull(i)?.let{
                if(it!=look){
                    history.look=it
                    history.commit()
                    load(it)
                }
            }
        } else if(strip)select(((x+offset-46)/80).roundToInt())
        else if(abs(y-bottom+148)<21 && x in 99f..261f)select(listOf(1,9,17)[((x-126)/54).roundToInt().coerceIn(0,2)])
        else if(abs(y-compareY)<22 && (tool==0 || tool in 11..13))select(tool)
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        val x=(e.x-origin)/zoom
        val y=(e.y-paddingTop)/zoom
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                downX=x;downY=y;moved=false
                strip=!expanded && !more && !filters && abs(y-stripY)<37
                if(strip)animator?.cancel()
                initial=offset
                comparing=!more && x>306 && abs(y-compareY)<23
                drag=when{
                    comparing || more || filters->-1
                    expanded && tool==11 && x in 62f..298f && y in (bottom-245)..(bottom-33)->
                        45+((x-80)/50).roundToInt().coerceIn(0,4)
                    expanded && tool==12 && x in 20f..340f->(0..2).firstOrNull{
                        abs(y-bottom+270-70*it)<20
                    }?.let{23+3*color+it}?:-1
                    expanded && tool==13 && abs(y-bottom+120)<21->slider
                    !expanded && tool!=0 && tool !in 11..13 && abs(y-compareY)<21 && x in 48f..305f->tool
                    else->-1
                }
                if(drag>=0)dragAt(x,y)
            }
            MotionEvent.ACTION_MOVE->{
                if(abs(x-downX)>5 || abs(y-downY)>5)moved=true
                if(strip && moved)offset=(initial+downX-x).coerceIn(0f,maxOffset)
                if(drag>=0)dragAt(x,y)
            }
            MotionEvent.ACTION_UP->{
                if(drag>=0){dragAt(x,y);history.commit()}
                else if(!comparing && !moved)press(x,y)
                comparing=false;drag=-1
            }
            MotionEvent.ACTION_CANCEL->{
                comparing=false
                if(drag>=0){history.move(0);update()}
                drag=-1
            }
        }
        invalidate()
        return true
    }
}
