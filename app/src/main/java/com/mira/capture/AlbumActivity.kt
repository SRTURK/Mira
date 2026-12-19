package com.mira.capture

import android.app.Activity
import android.graphics.*
import android.os.Build
import android.os.Bundle
import android.view.*
import android.widget.*
import com.mira.capture.ui.*
import kotlin.math.*
import java.io.File

class AlbumActivity : Activity(),MergeListener {
    private val library by lazy { PhotoLibrary(this) }
    private val before by lazy { PhotoLibrary(this) }
    private val after by lazy { PhotoLibrary(this) }
    private var items=emptyList<Photo>()
    private var index=0
    private var deleting=false
    private var moving=false
    private var reload=false
    private var foreground=false
    private val image by lazy { ZoomPhotoView(this,library,::move) }
    private val prev by lazy { ImageView(this) }
    private val next by lazy { ImageView(this) }
    private val page by lazy { FrameLayout(this) }
    private val message by lazy { label("") }
    private val title by lazy { label("") }
    private val count by lazy { label("") }
    private val remove by lazy { label("删除"){confirm()}.apply{setTextColor(0xffff545e.toInt())} }
    private val bar by lazy { View(this).apply{setBackgroundColor(GOLD);pivotX=0f} }
    private val track by lazy { FrameLayout(this).apply{
        setBackgroundColor(0xff343434.toInt());corner(dp(4).toFloat());addView(bar,-1,-1)
    } }
    private val current get()=items.getOrNull(index)
    private val gap get()=image.dp(9)
    private val changes:(List<RawJob>)->Unit={runOnUiThread{
        if(foreground&&!isDestroyed&&!isFinishing){
            if(deleting||moving)reload=true else refresh(current?.uri?.toString())
        }
    }}
    private fun label(s:String,action:(()->Unit)?=null)=TextView(this).apply{
        text=s;textSize=15f;gravity=Gravity.CENTER;setTextColor(WHITE)
        if(action!=null)setOnClickListener{action()}
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val root=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(0xff151515.toInt())
            addView(LinearLayout(context).apply{
                addView(label("‹"){finish()}.apply{textSize=34f;contentDescription="返回"},dp(66),-1)
                addView(title,LinearLayout.LayoutParams(0,-1,1f))
                addView(remove,dp(66),-1)
            },-1,dp(62))
            page.addView(image,-1,-1)
            page.addView(message,-1,-1)
            addView(FrameLayout(context).apply{
                addView(prev,-1,-1);addView(next,-1,-1);addView(page,-1,-1)
            },LinearLayout.LayoutParams(-1,0,1f))
            addView(track,LinearLayout.LayoutParams(-1,dp(5)).apply{setMargins(dp(20),dp(14),dp(20),dp(4))})
            addView(count,-1,dp(64))
        }
        message.setShadowLayer(8f,0f,2f,Color.BLACK)
        if(Build.VERSION.SDK_INT>=30){
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener{v,insets->
                val s=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(s.left,s.top,s.right,s.bottom);insets
            }
        }
        image.drag={offset->
            if(!moving&&!deleting){
                val edge=(index==0&&offset>0)||(index==items.lastIndex&&offset<0)
                translate(if(edge)offset*.17f else offset)
            }
        }
        image.lift={offset->
            if(!moving)move(if(abs(offset)>image.width*.19f)if(offset<0)1 else -1 else 0)
        }
        page.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->if(!moving)translate(0f)}
        setContentView(root)
        restored=state?.getString("uri")
    }
    private var restored:String?=null
    override fun onStart(){
        super.onStart()
        foreground=true
        ProcessingService.listeners.add(this)
        JobStore.addListener(changes)
        restored?.let { refresh(it);restored=null }
    }
    override fun onStop(){
        foreground=false
        JobStore.removeListener(changes)
        ProcessingService.listeners.remove(this)
        super.onStop()
    }
    private fun translate(x:Float){
        page.translationX=x
        prev.translationX=x-image.width-gap
        next.translationX=x+image.width+gap
    }
    private fun refresh(selected:String?){
        remove.isEnabled=false
        val old=current
        library.list { saved->
            deleting=false
            val queue=JobStore.list().asReversed().map{
                Photo(android.net.Uri.fromFile(it.dir),it.settings.look.title,it,it.id)
            }
            items=queue+saved.orEmpty().filter{shot->queue.none{it.taken==shot.taken}}
            val found=items.indexOfFirst{it.uri.toString()==selected}
            val finished=items.indexOfFirst{old?.job!=null&&it.taken==old.taken}
            index=when{found>=0->found;finished>=0->finished;else->index.coerceIn(0,max(0,items.lastIndex))}
            show()
            if(saved==null&&queue.isEmpty())message.text="无法读取相册"
        }
    }
    private fun move(direction:Int){
        if(moving||deleting)return
        val step=if(index+direction in items.indices)direction else 0
        if(step==0&&page.translationX==0f)return
        moving=true
        image.motion(page.translationX,-step*(image.width+gap).toFloat(),240){x->
            translate(x)
            if(x == -step*(image.width+gap).toFloat()){
                moving=false
                if(step!=0){
                    index+=step
                    show((if(step==1)next else prev).drawable)
                }
                translate(0f)
                if(reload){reload=false;refresh(current?.uri?.toString())}
            }
        }
    }
    private fun show(fallback:android.graphics.drawable.Drawable?=null){
        val photo=current
        image.bind(photo)
        image.contentDescription=photo?.name
        fun neighbor(at:Int,view:ImageView,loader:PhotoLibrary){
            view.setImageDrawable(null)
            items.getOrNull(at)?.let{item->loader.neighbor(item){if(items.getOrNull(at)==item && at==index+(if(view===prev)-1 else 1))view.setImageBitmap(it)}}
        }
        neighbor(index-1,prev,before)
        neighbor(index+1,next,after)
        val job=photo?.job
        track.visibility=if(job==null)View.INVISIBLE else View.VISIBLE
        remove.visibility=if(job==null&&photo!=null)View.VISIBLE else View.INVISIBLE
        remove.isEnabled=photo!=null&&job==null
        count.text=if(photo==null)"" else "${index+1} / ${items.size}"
        title.text=when{
            photo==null->"相册"
            job!=null->if(job.settings.filtered)job.settings.look.title else if(job.settings.superRes)"超分" else "普通"
            photo.raw->"RAW"
            else->"JPG"
        }
        message.text=if(photo==null)"还没有照片" else ""
        if(Build.VERSION.SDK_INT>=31)image.setRenderEffect(null)
        image.alpha=1f
        if(job!=null){
            val bmp=BitmapFactory.decodeFile(File(job.dir,"thumb.jpg").path)
            if(bmp!=null)image.bind(photo,PhotoLibrary.Preview(bmp,bmp.width,bmp.height,0))
            if(Build.VERSION.SDK_INT>=31)image.setRenderEffect(RenderEffect.createBlurEffect(image.dp(9).toFloat(),image.dp(9).toFloat(),Shader.TileMode.CLAMP))
            image.alpha=.65f
            updateStatus(ProcessingService.current)
        }else if(photo!=null){
            (fallback as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let{
                image.bind(photo,PhotoLibrary.Preview(it,it.width,it.height,0))
            }
            library.preview(photo){
                if(current==photo){
                    image.bind(photo,it)
                    if(it==null)message.text="无法预览"
                }
            }
        }
    }
    private fun updateStatus(s:MergeStatus){
        val job=current?.job?:return
        val running=s.active&&s.id==job.id
        val value=if(running)s.progress.coerceIn(0f,1f) else 0f
        message.text=if(running)"正在处理  ${(value*100).toInt()}%" else "排队等待处理"
        bar.animate().scaleX(value).setDuration(180).start()
    }
    override fun onStatus(status:MergeStatus)=runOnUiThread{updateStatus(status)}
    override fun onFailed(message:String){}
    private fun confirm(){
        val photo=current?:return
        if(photo.job!=null||deleting||moving)return
        confirmSheet("永久删除这张照片？",photo.name,"删除"){
            deleting=true
            image.bind(null)
            remove.isEnabled=false
            library.delete(photo){ok->
                if(ok!=true)Toast.makeText(this,"删除失败",Toast.LENGTH_SHORT).show()
                refresh(null)
            }
        }
    }
    override fun onSaveInstanceState(outState:Bundle){
        outState.putString("uri",current?.uri?.toString());super.onSaveInstanceState(outState)
    }
    override fun onDestroy(){
        library.close();before.close();after.close()
        super.onDestroy()
    }
}
