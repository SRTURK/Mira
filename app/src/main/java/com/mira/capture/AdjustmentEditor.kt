package com.mira.capture

import android.app.Activity
import android.app.Dialog
import android.graphics.*
import android.view.*
import com.prismraw.camera.Develop
import java.io.File
import java.util.concurrent.Executors

internal class AdjustmentEditor(
    private val host:Activity, private val photos:List<Photo>,
    private val done:(Int)->Unit
):Dialog(host,android.R.style.Theme_Material_NoActionBar) {
    private var look=Look.NONE
    private val app=host.applicationContext
    private val worker=Executors.newSingleThreadExecutor()
    private val panel=AdjustmentPanel(host,::dismiss,::save,::preview,::load)
    private val dir=File(app.cacheDir,"adjust-"+java.util.UUID.randomUUID())
    private val base=File(dir,"developed.jpg")
    @Volatile private var generation=0
    @Volatile private var ticket=0
    @Volatile private var current:RawJob?=null
    private var saving=false

    override fun show(){
        setContentView(panel)
        window!!.apply {
            @Suppress("DEPRECATION")
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(com.mira.capture.ui.BACK))
            if(android.os.Build.VERSION.SDK_INT>=30){
                setDecorFitsSystemWindows(false)
                panel.setOnApplyWindowInsetsListener{v,insets->
                    val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                    insets
                }
            }
        }
        val lifecycle=object:android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityDestroyed(activity:Activity){if(activity===host)dismiss()}
            override fun onActivityCreated(activity:Activity,state:android.os.Bundle?) {}
            override fun onActivityStarted(activity:Activity) {}
            override fun onActivityResumed(activity:Activity) {}
            override fun onActivityPaused(activity:Activity) {}
            override fun onActivityStopped(activity:Activity) {}
            override fun onActivitySaveInstanceState(activity:Activity,state:android.os.Bundle) {}
        }
        host.registerActivityLifecycleCallbacks(lifecycle)
        setOnDismissListener{
            host.unregisterActivityLifecycleCallbacks(lifecycle)
            generation++;ticket++
            current?.stopRequested=true
            if(!saving)clean()
        }
        super.show()
        load(look)
    }
    override fun cancel(){
        if(!panel.collapse())super.cancel()
    }
    private fun clean(){
        worker.execute{dir.deleteRecursively()}
        worker.shutdown()
    }
    private fun load(next:Look){
        if(saving)return
        look=next
        val id=++generation
        ticket++
        // Let the first neutral render finish even on a quick filter tap.
        current?.takeUnless{it.settings.look==Look.NONE}?.stopRequested=true
        panel.begin(next)
        worker.execute {
            fun obsolete()=id!=generation && (id!=1 || worker.isShutdown)
            if(obsolete())return@execute
            try {
                dir.deleteRecursively()
                check(dir.mkdirs())
                val job=RawImport.create(app,photos.first(),next,dir)
                current=job
                if(obsolete())return@execute
                var last=-1
                try {
                    Develop.process(app,job){progress,_->
                        val percent=(progress*100).toInt()
                        if(percent!=last){
                            last=percent
                            panel.post{if(id==generation)panel.status="显影中  $percent%"}
                        }
                    }
                } finally {Develop.idle()}
                if(obsolete())return@execute
                val options=BitmapFactory.Options().apply {
                    inJustDecodeBounds=true
                    BitmapFactory.decodeFile(base.path,this)
                    inJustDecodeBounds=false
                    while(maxOf(outWidth,outHeight)/inSampleSize.coerceAtLeast(1)>1600)
                        inSampleSize=inSampleSize.coerceAtLeast(1)*2
                }
                val raw=checkNotNull(BitmapFactory.decodeFile(base.path,options))
                val angle=if(next.usesJtl)0 else job.orientation
                dir.listFiles()?.filter{it!=base}?.forEach{it.deleteRecursively()}
                panel.post{
                    if(id==generation){panel.ready(raw,angle);preview()}
                    else if(id==1)panel.rememberOriginal(raw,angle)
                }
            } catch(e:Exception){
                android.util.Log.w("MiraAdjust","Preview: "+e.javaClass.simpleName)
                panel.post{if(id==generation)panel.status="显影失败，点按重试"}
            } catch(_:OutOfMemoryError){
                panel.post{if(id==generation)panel.status="内存不足，点按重试"}
            }
        }
    }
    private fun preview(){
        val input=panel.original?:return
        val edits=Adjustments(panel.history.values.copyOf())
        val id=++ticket
        if(!edits.changed()){ panel.display=input;return }
        worker.execute {
            if(ticket!=id)return@execute
            val bitmap=input.copy(Bitmap.Config.ARGB_8888,true)
            edits.apply(bitmap)
            panel.post{if(ticket==id)panel.display=bitmap else bitmap.recycle()}
        }
    }
    private fun save(){
        if(panel.original==null || saving)return
        saving=true
        val edits=Adjustments(panel.history.values.copyOf())
        dismiss()
        RawImport.enqueue(app,photos,look,edits,base){count->
            clean()
            done(count)
        }
    }
}
