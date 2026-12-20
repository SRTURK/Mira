package com.mira.capture

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.view.*
import android.widget.*
import com.mira.capture.ui.*

internal class Toggle(context:Context,initial:Boolean):View(context){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val colors=android.animation.ArgbEvaluator()
    private var t=if(initial)1f else 0f
    private var slide:android.animation.ValueAnimator?=null
    fun switch(value:Boolean){
        slide?.cancel()
        slide=motion(t,if(value)1f else 0f,180){t=it;invalidate()}
    }
    override fun onDraw(c:Canvas){
        paint.color=colors.evaluate(t,0xff515151.toInt(),GOLD) as Int
        val r=height*.5f
        c.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),r,r,paint)
        paint.color=WHITE
        c.drawCircle(r+(width-height)*t,r,r-dp(3),paint)
    }
}
class SettingsActivity:Activity(){
    private val prefs by lazy{getSharedPreferences("capture",MODE_PRIVATE)}
    private val list by lazy{LinearLayout(this).apply{
        orientation=LinearLayout.VERTICAL
        setPadding(dp(16),0,dp(16),dp(26))
    }}
    private lateinit var block:LinearLayout
    private val queue by lazy{caption("",14f,MUTED)}
    private val cache by lazy{caption("…",14f,MUTED)}
    private val keyState by lazy{caption("",14f,MUTED)}
    private var editingKey=false
    private fun updateKey(){
        keyState.text=when {
            editingKey -> "处理中"
            MomentCloud.available -> "已导入  ›"
            else -> "导入  ›"
        }
    }
    private fun chooseKey(){
        val intent=android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*")
        try{startActivityForResult(intent,260)}
        catch(_:android.content.ActivityNotFoundException){
            Toast.makeText(this,"未找到文件选择器",Toast.LENGTH_SHORT).show()
        }
    }
    private fun manageKey(){
        if(editingKey)return
        if(!MomentCloud.available){chooseKey();return}
        val sheet=ActionSheet(this,"云端密钥")
        sheet.action("重新导入",true){chooseKey()}
        sheet.action("移除密钥"){
            confirmSheet("移除密钥？","将隐藏一瞬 M9 和小米账号入口","移除"){
                changeKey(null)
            }
        }
        sheet.show()
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:android.content.Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=260 || resultCode!=RESULT_OK || MomentKey.embedded)return
        val uri=data?.data ?: return
        if(uri.scheme=="content")changeKey(uri)
    }
    private fun changeKey(uri:android.net.Uri?){
        if(editingKey || MomentKey.embedded)return
        if(JobStore.list().any{it.settings.look.moment && it.waitReason==null}){
            Toast.makeText(this,"请先完成或停止一瞬任务",Toast.LENGTH_SHORT).show()
            return
        }
        editingKey=true
        updateKey()
        val app=applicationContext
        io.execute{
            val message=try{
                if(uri==null){
                    MomentKey.remove(app)
                    "已移除密钥"
                }else{
                    val value=app.contentResolver.openInputStream(uri)?.use{MomentKey.parse(it)}
                        ?: throw java.io.IOException()
                    MomentKey.install(app,value)
                    "已导入密钥"
                }
            }catch(_:IllegalArgumentException){"请选择单行 UTF-8 密钥文件"}
             catch(_:java.nio.charset.CharacterCodingException){"请选择 UTF-8 文本文件"}
             catch(_:Exception){if(uri==null)"移除失败" else "导入失败，请检查文件"}
            runOnUiThread{
                if(!isDestroyed){
                    editingKey=false
                    updateKey()
                    Toast.makeText(this,message,Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    private val io=java.util.concurrent.Executors.newSingleThreadExecutor()
    private val changes:(List<RawJob>)->Unit={jobs->runOnUiThread{
        if(!isDestroyed){
            queue.text=when{
                JobStore.paused -> "已暂停  ·  "+jobs.size
                jobs.isEmpty() -> "空闲"
                jobs.all{it.waitReason!=null} -> "待确认  ·  "+jobs.size
                else -> jobs.size.toString()+" 张"
            }+"  ›"
            cacheSize()
        }
    }}
    private lateinit var clipping:View
    private fun clippingState(){
        clipping.isEnabled=prefs.getBoolean("histogram",true)
        clipping.alpha=if(clipping.isEnabled)1f else .36f
    }
    private fun cacheSize(){
        if(!io.isShutdown)io.execute{
            val size=ProcessingCache.size(applicationContext)
            runOnUiThread{if(!isDestroyed)cache.text=ProcessingCache.bytes(size)+"  ›"}
        }
    }
    private fun manageCache(){
        val sheet=ActionSheet(this,"处理缓存")
        sheet.row("模型副本",cache.text.toString().substringBefore("  ›"))
        sheet.row("可用空间",ProcessingCache.bytes(filesDir.usableSpace))
        if(JobStore.list().isEmpty()){
            sheet.action("清理缓存",true,"下次使用时重新加载"){
                io.execute{
                    val cleared=JobStore.clearCache(applicationContext)
                    runOnUiThread{if(!isDestroyed){
                        cacheSize()
                        Toast.makeText(this,if(cleared)"已清理" else "请先完成队列中的任务",Toast.LENGTH_SHORT).show()
                    }}
                }
            }
        }else sheet.row("清理缓存","队列清空后可用")
        sheet.show()
    }
    override fun onStart(){super.onStart();JobStore.addListener(changes)}
    override fun onStop(){JobStore.removeListener(changes);super.onStop()}
    override fun onDestroy(){io.shutdown();super.onDestroy()}
    private fun section(text:String){
        list.addView(caption(text,13f,MUTED).apply{setPadding(dp(14),dp(18),0,dp(8))})
        block=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            background=roundFill(SURFACE,20)
        }
        list.addView(block,-1,-2)
    }
    private fun row(title:String,trailing:View):LinearLayout{
        val line=LinearLayout(this).apply{
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(17),0,dp(15),0)
            addView(caption(title,16f),LinearLayout.LayoutParams(0,-2,1f))
            addView(trailing)
            isFocusable=true
        }
        block.addView(line,-1,line.dp(56))
        return line
    }
    private fun toggle(title:String,key:String,initial:Boolean):View{
        var state=prefs.getBoolean(key,initial)
        val toggle=Toggle(this,state).apply{layoutParams=LinearLayout.LayoutParams(dp(46),dp(27))}
        val line=row(title,toggle)
        fun describe(){line.contentDescription=title+if(state)"，已开启" else "，已关闭"}
        describe()
        line.setOnClickListener{
            state=!state;describe()
            prefs.edit().putBoolean(key,state).apply()
            if(key=="histogram")clippingState()
            toggle.switch(state)
            line.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        return line
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val root=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(BACK)
            addView(LinearLayout(context).apply{
                gravity=Gravity.CENTER_VERTICAL
                addView(ToolIcon(context,"返回"){finish()},dp(54),-1)
                addView(caption("设置",20f,WHITE,true),-2,-2)
            },-1,dp(58))
            addView(ScrollView(context).apply{
                isVerticalScrollBarEnabled=false
                addView(list,-1,-2)
            },-1,-1)
        }
        section("取景")
        toggle("九宫格","grid",false)
        toggle("水平仪","level",false)
        toggle("直方图","histogram",true)
        clipping=toggle("高光与阴影溢出提示","clipping",true)
        clippingState()
        toggle("手动对焦峰值","peaks",true)
        section("拍摄")
        toggle("滑动调整曝光","slideEv",true)
        toggle("多帧防抖提示","shake",true)
        toggle("快门振动","haptic",true)
        toggle("文件名显示滤镜","suffix",true)
        if(!MomentKey.embedded){
            section("云端")
            row("云端密钥",keyState).setOnClickListener{manageKey()}
            updateKey()
        }
        section("后台处理")
        toggle("预热多帧引擎","prewarm",true)
        row("处理队列",queue).setOnClickListener{queueMenu()}
        row("处理缓存",cache).setOnClickListener{manageCache()}
        list.addView(caption("MIRA    2.6",12f,0xff777777.toInt(),true).apply{
            gravity=Gravity.CENTER
        },-1,list.dp(68))
        insetRoot(root)
        setContentView(root)
    }
}
