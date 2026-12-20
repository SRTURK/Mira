package com.mira.capture

import android.graphics.*
import kotlin.math.*

internal val swatches=intArrayOf(0xffbc4849.toInt(),0xffe1935b.toInt(),0xfff6e578.toInt(),
    0xffa0f57b.toInt(),0xff6c97f0.toInt(),0xff9a55e9.toInt())

internal class AdjustIcons {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        strokeJoin=Paint.Join.ROUND
        strokeCap=Paint.Cap.ROUND
        strokeWidth=1.55f
    }
    fun draw(c:Canvas,id:Int,x:Float,y:Float,color:Int=Color.WHITE,scale:Float=1f){
        c.save()
        c.translate(x,y)
        c.scale(scale,scale)
        p.color=color
        p.style=Paint.Style.STROKE
        fun line(a:Int,b:Int,d:Int,e:Int)=c.drawLine(a.toFloat(),b.toFloat(),d.toFloat(),e.toFloat(),p)
        fun path(vararg points:Int){
            val shape=Path()
            shape.moveTo(points[0].toFloat(),points[1].toFloat())
            for(i in 2 until points.size step 2)shape.lineTo(points[i].toFloat(),points[i+1].toFloat())
            c.drawPath(shape,p)
        }
        fun dot(dx:Float,dy:Float,r:Float){
            p.style=Paint.Style.FILL;c.drawCircle(dx,dy,r,p);p.style=Paint.Style.STROKE
        }
        fun ring(r:Float=9f)=c.drawCircle(0f,0f,r,p)
        fun rays(){
            repeat(8){line(0,-9,0,-7);c.rotate(45f)}
        }
        when(id){
            -1->{line(-7,-7,7,7);line(-7,7,7,-7)}
            -2,-3->{
                if(id==-3)c.scale(-1f,1f)
                path(-3,-8,-8,-3,-3,2)
                c.drawPath(Path().apply{moveTo(-8f,-3f);lineTo(0f,-3f);quadTo(8f,-3f,8f,5f);lineTo(8f,9f)},p)
            }
            -4->for(i in -1..1)dot(0f,i*7f,1.4f)
            -5->{
                line(0,-10,0,10)
                c.drawPath(Path().apply{moveTo(0f,-6f);lineTo(-6f,-6f);quadTo(-9f,-6f,-9f,-3f)
                    lineTo(-9f,3f);quadTo(-9f,6f,-6f,6f);lineTo(0f,6f)},p)
                p.alpha=150
                c.drawPath(Path().apply{moveTo(4f,-6f);quadTo(9f,-7f,9f,-3f)
                    lineTo(9f,3f);quadTo(9f,7f,4f,6f)},p)
            }
            -6->path(-6,-3,0,3,6,-3)
            -7->repeat(2){
                line(-10,-6,1,-6);line(7,-6,10,-6);c.drawCircle(4f,-6f,3f,p);c.rotate(180f)
            }
            -8->repeat(3){c.drawCircle(0f,-5f,5f,p);c.rotate(120f)}
            0->{rays();line(-3,3,3,-3);line(1,-6,1,-2);line(-1,-4,3,-4)}
            1->{ring();line(-2,-2,2,-2);line(0,-4,0,0);line(-2,4,2,4)}
            2->{rays();ring(4.7f)}
            3->{ring();p.style=Paint.Style.FILL;c.drawArc(-7f,-7f,7f,7f,-90f,180f,true,p)}
            4->{rays();ring(5f);line(-3,-3,3,3)}
            5->{ring();c.drawArc(-6f,-6f,6f,6f,180f,85f,false,p)}
            6->{ring();c.drawPath(Path().apply{moveTo(-7f,5f);quadTo(8f,6f,6f,-7f)},p)}
            7,8->{
                if(id==8)c.scale(-1f,1f)
                p.shader=LinearGradient(-9f,0f,9f,0f,Color.WHITE,Color.BLACK,Shader.TileMode.CLAMP)
                p.style=Paint.Style.FILL;c.drawRoundRect(-9f,-8f,9f,8f,2f,2f,p);p.shader=null
                p.style=Paint.Style.STROKE;c.drawRoundRect(-9f,-8f,9f,8f,2f,2f,p)
                line(-3,-8,-3,8);line(3,-8,3,8)
            }
            9,10->{
                p.shader=LinearGradient(-9f,0f,9f,0f,intArrayOf(Color.RED,Color.YELLOW,Color.CYAN,Color.BLUE,Color.MAGENTA),null,Shader.TileMode.CLAMP)
                if(id==9)dot(0f,0f,9.5f)
                else for(i in -9..9 step 3){val h=sqrt(90f-i*i).toInt();line(i,h,i,-h)}
                p.shader=null
            }
            11->{path(-9,-9,-9,9,9,9);c.drawPath(Path().apply{moveTo(-5f,5f);quadTo(-4f,-7f,8f,-8f)},p)}
            12->{path(0,-10,9,-5,9,5,0,10,-9,5,-9,-5,0,-10);path(-9,-5,0,0,9,-5);line(0,0,0,10)}
            13->{c.drawCircle(-2f,-2f,7f,p);p.style=Paint.Style.FILL;c.drawPath(Path().apply{
                moveTo(-3f,8f);quadTo(9f,7f,8f,-4f);quadTo(12f,11f,-3f,8f)},p)}
            14->{c.drawRoundRect(-2.5f,-10f,2.5f,4f,3f,3f,p);c.drawCircle(0f,5f,4.5f,p);for(i in -7..0 step 3)line(-2,i,0,i)}
            15->{c.drawPath(Path().apply{moveTo(0f,-9f);cubicTo(-19f,13f,19f,13f,0f,-9f);close()
                moveTo(-7f,2f);cubicTo(0f,-3f,0f,6f,7f,2f)},p)}
            16->{p.shader=LinearGradient(0f,-9f,0f,6f,Color.WHITE,Color.TRANSPARENT,Shader.TileMode.CLAMP)
                dot(0f,0f,9f);p.shader=null;ring();line(-9,0,9,0)}
            17,22->{
                if(id==17)ring() else c.drawRoundRect(-9f,-8f,9f,8f,2f,2f,p)
                for(i in -2..2)for(j in -2..2)if(i*i+j*j<6)dot(i*3f,j*3f,if(id==17).72f else .4f+abs(i+j)%3*.28f)
            }
            18->path(-8,7,0,-8,8,7,-8,7)
            19->{ring();line(-1,-9,-1,9);for(i in 2..6 step 2)line(i,-7,i,7)}
            20->{p.style=Paint.Style.FILL;c.drawPath(Path().apply{fillType=Path.FillType.EVEN_ODD
                addRoundRect(-9f,-9f,9f,9f,3f,3f,Path.Direction.CW);addCircle(0f,0f,7f,Path.Direction.CW)},p)}
            21->{path(0,-10,-8,3,0,10,8,3,0,-10);line(0,-10,0,10)}
        }
        c.restore()
    }
}
