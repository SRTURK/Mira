package com.mira.capture.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** Two independently accessible targets, one animated selection. */
internal class FormatSwitch(context:Context,val choose:(Boolean)->Unit):LinearLayout(context){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var shift=0f
    private var animation:ValueAnimator?=null
    init{
        orientation=HORIZONTAL
        gravity=Gravity.CENTER
        setWillNotDraw(false)
        visibility=View.INVISIBLE
        listOf("JPG","RAW").forEachIndexed{i,text->
            addView(context.caption(text,13f,WHITE,true).apply{
                gravity=Gravity.CENTER
                setOnClickListener{choose(i==1)}
            },LayoutParams(0,-1,1f))
        }
    }
    fun select(raw:Boolean,visible:Boolean){
        val next=if(raw)1f else 0f
        if(!visible){visibility=INVISIBLE;return}
        animation?.cancel()
        if(visibility==VISIBLE && next!=shift){
            animation=motion(shift,next,175){shift=it;invalidate()}
        }else{shift=next;invalidate()}
        for(i in 0..1){
            val on=raw==(i==1)
            getChildAt(i).isSelected=on
            getChildAt(i).alpha=if(on)1f else .65f
        }
        visibility=VISIBLE
    }
    override fun onDraw(canvas:Canvas){
        val y=height*.5f
        val r=dp(17).toFloat()
        paint.color=0xff242424.toInt()
        canvas.drawRoundRect(0f,y-r,width.toFloat(),y+r,r,r,paint)
        val d=dp(3).toFloat()
        val half=(width-2*d)*.5f
        val left=d+shift*half
        paint.color=0xff494949.toInt()
        canvas.drawRoundRect(left,y-r+d,left+half,y+r-d,r-d,r-d,paint)
    }
}
