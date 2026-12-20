package com.mira.capture.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.*
import android.view.*
import android.widget.*
import com.mira.capture.Look
import kotlin.math.*

internal fun Activity.confirmSheet(title:String,question:String,action:String,confirm:()->Unit) {
    val dialog=Dialog(this, android.R.style.Theme_Translucent_NoTitleBar)
    val root=FrameLayout(this)
    val sheet=LinearLayout(this).apply{
        orientation=LinearLayout.VERTICAL
        gravity=Gravity.CENTER
        setPadding(dp(16),dp(22),dp(16),dp(20))
        background=GradientDrawable().apply{setColor(0xff1c1c1c.toInt());cornerRadius=root.dp(30).toFloat()}
    }
    fun label(s:String,size:Float)=TextView(this).apply{
        text=s;textSize=size;setTextColor(WHITE);gravity=Gravity.CENTER
    }
    sheet.addView(label(title,19f))
    sheet.addView(label(question,14f).apply{setTextColor(0xffbbbbbb.toInt())},-1,root.dp(56))
    sheet.addView(LinearLayout(this).apply{
        listOf("取消",action).forEachIndexed{i,s->
            addView(label(s,16f).apply{
                background=GradientDrawable().apply{setColor(if(i==1)GOLD else 0xff333333.toInt());cornerRadius=root.dp(26).toFloat()}
                setOnClickListener{dialog.dismiss();if(i==1)confirm()}
            },LinearLayout.LayoutParams(0,dp(50),1f).apply{setMargins(10,0,10,0)})
        }
    },-1,-2)
    root.setBackgroundColor(0x72000000)
    root.setOnClickListener{dialog.dismiss()}
    sheet.isClickable=true
    root.addView(sheet,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply{
        setMargins(root.dp(12),0,root.dp(12),root.dp(24))
    })
    dialog.setContentView(root)
    dialog.show()
    dialog.window?.setLayout(-1,-1)
    sheet.translationY=root.dp(220).toFloat()
    sheet.animate().translationY(0f).setDuration(240).start()
}

internal class Picker(context:Context, initial:Look, private val close:(Look?)->Unit):View(context){
    private val rect=RectF()
    private val outlinePath=Path()
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val digits=font(true)
    private val looks=Look.visible(com.mira.capture.MomentCloud.available)
    private var index=looks.indexOf(initial).coerceAtLeast(0)
    private var pos=index.toFloat()
    private var start=0f
    private var down=0f
    private var animation:android.animation.ValueAnimator?=null
    private val car=context.assets.open("card.webp").use{BitmapFactory.decodeStream(it)}
    private val filters=arrayOf(
        floatArrayOf(1f,1f,1f,1f),
        floatArrayOf(1.02f,.98f,.94f,1.08f),floatArrayOf(1f,1.01f,.99f,1.03f),
        floatArrayOf(1.09f,1.03f,.88f,1.11f),floatArrayOf(1.07f,1.03f,1.05f,1.42f),
        floatArrayOf(1.06f,1f,.94f,.88f),floatArrayOf(.93f,1.08f,1.03f,.85f)
    ).map{f->
        val mat=ColorMatrix().apply{setSaturation(f[3])}
        mat.postConcat(ColorMatrix().apply{setScale(f[0],f[1],f[2],1f)})
        ColorMatrixColorFilter(mat)
    }
    private val u get()=width/1200f
    private val h get()=height/u
    private val stride get()=min(968f,(h-1120)*.75f+54).coerceAtLeast(300f)
    private val descriptions=listOf("保留原色，可选择 JPG、RAW 或双格式。","KAF-18500 光谱响应与机身白平衡。","M10-R 估计光谱响应与机身白平衡。","温暖的金黄色调，适合晴天和日常街景。","饱和的色彩，适合建筑与风光。","柔和的肤色与细腻的明暗过渡。","轻盈的色彩与清透的绿色。",
        "徕卡 M9 相机风格，以鲜活色彩、清晰的细节、浓郁的日光色温，打造 CCD 标志性的质感，将日常场景定格为永恒的瞬间")
    init{setBackgroundColor(Color.BLACK);isClickable=true}
    override fun onDraw(c:Canvas){
        c.save();c.scale(u,u)
        p.typeface=Typeface.DEFAULT;p.strokeWidth=6f;p.color=WHITE
        c.drawLine(102f,91f,72f,121f,p);c.drawLine(72f,121f,102f,151f,p)
        p.textAlign=Paint.Align.LEFT;p.textSize=86f
        c.drawText("滤镜选择",76f,335f,p)
        if(looks[index].usesJtl){
            p.center(c,"Jiangtherapee-to-Leica  ↗",820f,300f,38f,0xffcccccc.toInt())
        }
        val cw=stride-54;val ch=cw*4/3
        val y=420f+ch/2
        for(i in looks.indices){
            val x=600+(i-pos)*stride
            if(abs(x-600)>1200)continue
            val k=1-min(abs(i-pos),1f)*.045f
            rect.set(x-cw/2,y-ch/2,x+cw/2,y+ch/2)
            c.save();c.scale(k,k,x,y)
            c.save()
            outlinePath.rewind()
            outlinePath.addRoundRect(rect,30f,30f,Path.Direction.CW)
            c.clipPath(outlinePath)
            val stock=looks[i]
            p.alpha=255
            if(stock.moment){
                c.drawBitmap(car,null,rect,p)
            }else{
            p.colorFilter=filters[stock.ordinal]
            c.drawBitmap(car,null,rect,p);p.colorFilter=null
            p.color=0xff171719.toInt()
            val bx=rect.left+cw*.187f
            val by=y-ch*.004f
            p.color=0xff28151c.toInt()
            c.drawRoundRect(bx-cw*.132f,by-ch*.068f,bx+cw*.132f,by+ch*.068f,cw*.024f,cw*.024f,p)
            p.typeface=digits
            p.center(c,stock.badge,bx,by,cw*.073f)
            }
            c.restore()
            if(i==index){
                p.color=WHITE;p.style=Paint.Style.STROKE;p.strokeWidth=10f
                c.drawRoundRect(rect,30f,30f,p);p.style=Paint.Style.FILL
            }
            c.restore()
        }
        for(i in looks.indices){
            p.color=if(i==index)WHITE else 0xff505050.toInt()
            c.drawCircle(600+(i-looks.lastIndex/2f)*45,530+ch,if(i==index)11f else 7f,p)
        }
        p.typeface=Typeface.DEFAULT
        p.center(c,looks[index].title,600f,625+ch,51f)
        if(looks[index].moment){
            p.textAlign=Paint.Align.LEFT
            p.color=0xffbdbdbd.toInt()
            p.textSize=((h-ch-955f)/4.2f).coerceIn(26f,42f)
            val text=descriptions[looks[index].ordinal]
            var offset=0
            var baseline=725f+ch
            while(offset<text.length){
                val n=p.breakText(text,offset,text.length,true,960f,null).coerceAtLeast(1)
                c.drawText(text,offset,offset+n,120f,baseline,p)
                offset+=n;baseline+=p.textSize*1.35f
            }
        }else p.center(c,descriptions[looks[index].ordinal],600f,711+ch,42f,0xffbdbdbd.toInt())
        p.color=0xff252525.toInt()
        c.drawRoundRect(90f,h-245,1110f,h-93,48f,48f,p)
        p.center(c,if(looks[index].moment && !com.mira.capture.MomentCloud.available)"应用 · 等待云端接入" else "应用",600f,h-169,50f)
        c.restore()
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        val x=e.x/u;val y=e.y/u
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{animation?.cancel();start=pos;down=x}
            MotionEvent.ACTION_MOVE->{
                pos=(start+(down-x)/stride).coerceIn(0f,looks.lastIndex.toFloat())
                index=pos.roundToInt();invalidate()
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                val dx=down-x
                if(abs(dx)<35&&e.actionMasked==MotionEvent.ACTION_UP){
                    if(y in 235f..360f && x>540 && looks[index].usesJtl){
                        val link=android.net.Uri.parse("https://github.com/y-g-jiang/Jiangtherapee-To-Leica")
                        try{context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,link))}
                        catch(_:android.content.ActivityNotFoundException){}
                        return true
                    }
                    if(x<210&&y<225){close(null);return true}
                    if(y>h-285&&x in 64f..1136f){close(looks[index]);return true}
                    if(y>415&&y<470+stride*4/3)pos+=(x-600)/stride
                }else if(abs(dx)>100&&abs(pos-start)<.5f)pos=start+sign(dx)*.51f
                index=pos.roundToInt().coerceIn(looks.indices)
                animation=motion(pos,index.toFloat(),320){pos=it;invalidate()}
                performClick()
            }
        }
        return true
    }
    override fun performClick():Boolean{super.performClick();return true}
}
