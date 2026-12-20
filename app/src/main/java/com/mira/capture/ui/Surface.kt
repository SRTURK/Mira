package com.mira.capture.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.*
import android.widget.*
import kotlin.math.*

internal const val BACK=0xff121212.toInt()
internal const val SURFACE=0xff202020.toInt()
internal const val RED_TEXT=0xffff626b.toInt()

internal fun View.roundFill(color:Int,radius:Int)=GradientDrawable().apply {
    setColor(color);cornerRadius=dp(radius).toFloat()
}

internal fun Context.caption(label:String,sp:Float=15f,color:Int=WHITE,bold:Boolean=false)=TextView(this).apply{
    text=label;textSize=sp;setTextColor(color)
    if(bold)typeface=font(true)
    gravity=Gravity.CENTER_VERTICAL
    includeFontPadding=false
}

internal fun Activity.insetRoot(root:View){
    if(Build.VERSION.SDK_INT>=30){
        @Suppress("DEPRECATION")
        window.setDecorFitsSystemWindows(false)
        root.setOnApplyWindowInsetsListener{v,insets->
            val s=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(s.left,s.top,s.right,s.bottom);insets
        }
    }
}

internal class ToolIcon(context:Context,val symbol:String,action:()->Unit):View(context){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
        strokeWidth=1.75f
    }
    private val contour=Path()
    var selectedColor=GOLD
    init{
        contentDescription=symbol
        setOnClickListener{action()}
        isFocusable=true
    }
    override fun drawableStateChanged(){super.drawableStateChanged();invalidate()}
    override fun onDraw(c:Canvas){
        c.save()
        c.translate(width*.5f,height*.5f)
        val u=minOf(dp(26).toFloat()/26f,min(width,height)/32f)
        c.scale(u,u)
        val p=paint
        p.color=if(isSelected)selectedColor else WHITE
        p.alpha=if(!isEnabled)66 else if(isPressed)130 else 255
        p.style=Paint.Style.STROKE
        when(symbol){
            "分享"->{
                c.drawPath(contour.apply{rewind();moveTo(-5f,-3f);lineTo(-9f,-3f);lineTo(-9f,10f);lineTo(9f,10f);lineTo(9f,-3f);lineTo(5f,-3f)},p)
                c.drawLine(0f,3f,0f,-11f,p);c.drawLine(-4f,-7f,0f,-11f,p);c.drawLine(4f,-7f,0f,-11f,p)
            }
            "信息"->{
                c.drawCircle(0f,0f,10f,p)
                c.drawLine(0f,5f,0f,-.6f,p)
                p.style=Paint.Style.FILL;c.drawCircle(0f,-4.5f,1.1f,p)
            }
            "显影"->{
                for(i in -1..1){
                    val y=i*7f;val x=if(i==0)4f else -4f
                    c.drawLine(-10f,y,x-2.5f,y,p);c.drawLine(x+2.5f,y,10f,y,p)
                    c.drawCircle(x,y,2.5f,p)
                }
            }
            "批量显影"->{
                for(i in 0..3){
                    val x=if(i<2)-9.5f else 1.5f
                    val y=if(i%2==0)-9.5f else 1.5f
                    c.drawRoundRect(x,y,x+8f,y+8f,1.7f,1.7f,p)
                }
            }
            "返回"->{c.drawLine(3.5f,-8f,-4.5f,0f,p);c.drawLine(-4.5f,0f,3.5f,8f,p)}
            "删除"->{
                c.drawLine(-9f,-6f,9f,-6f,p);c.drawLine(-3f,-10f,3f,-10f,p)
                c.drawPath(contour.apply{rewind();moveTo(-7f,-3f);lineTo(-6f,9f);lineTo(6f,9f);lineTo(7f,-3f)},p)
                c.drawLine(-2f,0f,-2f,5f,p);c.drawLine(2f,0f,2f,5f,p)
            }
        }
        c.restore()
    }
}

/** A short, scrollable action sheet with the same margins as the camera controls. */
internal class ActionSheet(private val host:Activity,title:String){
    private val dialog=Dialog(host,android.R.style.Theme_Translucent_NoTitleBar)
    private val root=FrameLayout(host)
    private val body=LinearLayout(host).apply{
        orientation=LinearLayout.VERTICAL
        setPadding(dp(18),dp(9),dp(18),dp(18))
        background=roundFill(SURFACE,25)
        isClickable=true
    }
    init {
        root.setBackgroundColor(0x88000000.toInt())
        root.setOnClickListener{dialog.dismiss()}
        val scroll=ScrollView(host).apply{
            isVerticalScrollBarEnabled=false
            addView(body,-1,-2)
        }
        root.addView(scroll,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply{
            setMargins(root.dp(10),root.dp(32),root.dp(10),root.dp(16))
        })
        body.addView(View(host).apply{background=roundFill(0xff595959.toInt(),2)},
            LinearLayout.LayoutParams(body.dp(32),body.dp(4)).apply{gravity=Gravity.CENTER_HORIZONTAL})
        body.addView(host.caption(title,19f,WHITE,true).apply{gravity=Gravity.CENTER},-1,body.dp(58))
    }
    fun row(left:String,right:String){
        body.addView(LinearLayout(host).apply{
            gravity=Gravity.CENTER_VERTICAL
            addView(host.caption(left,13f,MUTED),dp(82),-2)
            addView(host.caption(right,14f).apply{gravity=Gravity.END},LinearLayout.LayoutParams(0,-2,1f))
            setPadding(dp(3),dp(10),dp(3),dp(10))
        },-1,-2)
    }
    fun action(text:String,accent:Boolean=false,detail:String="",run:()->Unit) {
        val row=LinearLayout(host).apply{
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(15),dp(4),dp(15),dp(4))
            background=roundFill(if(accent)GOLD else 0xff2e2e2e.toInt(),15)
            addView(host.caption(text,15f,WHITE,true),LinearLayout.LayoutParams(0,-2,1f))
            if(detail.isNotEmpty())addView(host.caption(detail,12f,if(accent)WHITE else MUTED))
            setOnClickListener{dialog.dismiss();run()}
        }
        body.addView(row,LinearLayout.LayoutParams(-1,body.dp(50)).apply{topMargin=body.dp(6)})
    }
    fun show(){
        if(host.isFinishing || host.isDestroyed)return
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setLayout(-1,-1)
        body.translationY=body.dp(110).toFloat()
        body.animate().translationY(0f).setDuration(230).start()
    }
}
