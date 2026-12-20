package com.mira.capture

import android.app.Activity
import android.content.Intent
import android.content.ClipData
import android.graphics.*
import android.os.Build
import android.os.Bundle
import android.view.*
import android.widget.*
import com.mira.capture.ui.*
import kotlin.math.*

class AlbumActivity : Activity(),MergeListener {
    private val library by lazy { PhotoLibrary(this) }
    private val catalog by lazy { PhotoLibrary(this) }
    private val compareLoader by lazy{PhotoLibrary(this)}
    private val detailLoader by lazy{PhotoLibrary(this)}
    private var compareActive=false
    private var rawSelected=false
    private val display get()=if(rawSelected)current?.companionRaw?:current else current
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
    private val formats by lazy { FormatSwitch(this){raw->
        if(current?.companionRaw!=null && rawSelected!=raw && !deleting && !moving){
            rawSelected=raw
            show()
        }
    } }
    private val source:Photo? get() {
        val item=current?:return null
        item.negative?.let{return it}
        val link=item.original?:return null
        return items.firstNotNullOfOrNull{it.negative?.takeIf{raw->raw.uri==link}}
    }
    private val count by lazy { label("") }
    private val remove by lazy { ToolIcon(this,"删除"){confirm()} }
    private val share by lazy{ToolIcon(this,"分享"){sharePhoto()}}
    private val edit by lazy{ToolIcon(this,"显影"){source?.let{negative->chooseLook(listOf(negative)){refresh(null)}}}}
    private val details by lazy{ToolIcon(this,"信息"){showInfo()}}
    private val batch by lazy{ToolIcon(this,"批量显影"){
        startActivity(Intent(this,RawBatchActivity::class.java).putExtra("start",source?.uri?.toString()))
    }}
    private val originalBadge by lazy {label("原图").apply{
        visibility=View.GONE
        textSize=13f
        background=roundFill(0xaa000000.toInt(),14)
    } }
    private val toolbar by lazy{LinearLayout(this).apply{
        gravity=Gravity.CENTER
        for(tool in listOf(share,edit,details,batch))addView(tool,LinearLayout.LayoutParams(0,-1,1f))
    }}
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
            setBackgroundColor(BACK)
            addView(LinearLayout(context).apply{
                addView(ToolIcon(context,"返回"){finish()},dp(58),-1)
                addView(FrameLayout(context).apply{
                    addView(title,-1,-1)
                    addView(formats,FrameLayout.LayoutParams(dp(134),dp(46),Gravity.CENTER))
                },LinearLayout.LayoutParams(0,-1,1f))
                addView(remove,dp(58),-1)
            },-1,dp(62))
            page.addView(image,-1,-1)
            page.addView(message,-1,-1)
            page.addView(originalBadge,FrameLayout.LayoutParams(dp(60),dp(28),Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply{topMargin=dp(12)})
            addView(FrameLayout(context).apply{
                addView(prev,-1,-1);addView(next,-1,-1);addView(page,-1,-1)
            },LinearLayout.LayoutParams(-1,0,1f))
            addView(track,LinearLayout.LayoutParams(-1,dp(5)).apply{setMargins(dp(20),dp(14),dp(20),dp(4))})
            addView(count,-1,dp(38))
            addView(toolbar,LinearLayout.LayoutParams(-1,dp(56)).apply{setMargins(dp(10),0,dp(10),dp(6))})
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
        image.info={showInfo()}
        image.compare={compare(it)}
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
        rawSelected=state?.getBoolean("raw")?:false
    }
    private var retryLogin:RawJob?=null
    private var restored:String?=null
    override fun onStart(){
        super.onStart()
        foreground=true
        retryLogin?.let { job ->
            retryLogin=null
            if(MomentCloud.available && MomentSession.mayBeSignedIn(this) && JobStore.resume(job)) ProcessingService.start(this)
        }
        ProcessingService.listeners.add(this)
        JobStore.addListener(changes)
        restored?.let { refresh(it);restored=null }
    }
    override fun onStop(){
        foreground=false
        compare(false)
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
        catalog.list { saved->
            if(moving){reload=true;return@list}
            deleting=false
            val queue=JobStore.list().asReversed().map{
                Photo(android.net.Uri.fromFile(it.dir),it.settings.look.title,it,it.id)
            }
            items=queue+saved.orEmpty().filter{shot->queue.none{it.taken==shot.taken}}
            val found=items.indexOfFirst{it.uri.toString()==selected}
            val finished=items.indexOfFirst{old?.job!=null&&it.taken==old.taken}
            index=when{found>=0->found;finished>=0->finished;else->index.coerceIn(0,max(0,items.lastIndex))}
            if(old!=null && old.uri!=current?.uri)rawSelected=false
            if(old!=null && old.job==null && current==old && !moving) {
                remove.isEnabled=true
                count.text=(index+1).toString()+" / "+items.size
                neighbors()
            } else show()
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
                    rawSelected=false
                    index+=step
                    show((if(step==1)next else prev).drawable)
                }
                translate(0f)
                if(reload){reload=false;refresh(current?.uri?.toString())}
            }
        }
    }
    private fun neighbors(){
        fun neighbor(at:Int,view:ImageView,loader:PhotoLibrary){
            view.setImageDrawable(null)
            items.getOrNull(at)?.let{item->loader.neighbor(item){if(items.getOrNull(at)==item && at==index+(if(view===prev)-1 else 1))view.setImageBitmap(it)}}
        }
        neighbor(index-1,prev,before)
        neighbor(index+1,next,after)
    }
    private fun show(fallback:android.graphics.drawable.Drawable?=null){
        compare(false)
        val photo=display
        val saved=photo!=null && photo.job==null
        toolbar.visibility=if(saved)View.VISIBLE else View.GONE
        batch.isEnabled=items.any{it.negative!=null}
        edit.isEnabled=source!=null
        share.isEnabled=saved;details.isEnabled=saved
        val paired=current?.companionRaw!=null
        formats.select(rawSelected,paired)
        title.visibility=if(paired)View.INVISIBLE else View.VISIBLE
        image.bind(photo)
        image.contentDescription=photo?.name
        neighbors()
        val job=photo?.job
        val held=job?.waitReason!=null
        count.setOnClickListener(null)
        count.setTextColor(WHITE)
        count.isClickable=false
        track.visibility=if(job==null||held)View.INVISIBLE else View.VISIBLE
        remove.visibility=if((job==null||held)&&photo!=null)View.VISIBLE else View.INVISIBLE
        remove.isEnabled=photo!=null&&(job==null||held)
        count.text=if(photo==null)"" else "${index+1} / ${items.size}"
        if(job!=null && !held){
            count.text="处理选项  ›"
            count.setOnClickListener{taskMenu(job)}
        }
        if(job!=null && held){
            count.setTextColor(GOLD)
            val missing=job.settings.look.moment && !MomentCloud.available
            val login=!missing && job.waitReason==FailureReason.LOGIN
            count.text=if(missing)"导入密钥" else if(login)"登录小米账号" else if(job.waitReason=="保存失败")"重新保存" else "重新处理"
            count.setOnClickListener {
                if(missing)startActivity(android.content.Intent(this,SettingsActivity::class.java))
                else if(login) {
                    startActivity(android.content.Intent(this,LoginActivity::class.java))
                    retryLogin=job
                } else if(JobStore.paused)taskMenu(job)
                else if(JobStore.resume(job)) ProcessingService.start(this)
            }
        }
        title.text=when{
            photo==null->"相册"
            job!=null->if(job.settings.filtered)job.settings.look.title else job.settings.modeLabel
            photo.raw->"RAW"
            else->"JPG"
        }
        message.text=if(photo==null)"还没有照片" else ""
        if(Build.VERSION.SDK_INT>=31)image.setRenderEffect(null)
        image.alpha=1f
        if(job!=null){
            library.neighbor(photo){ bmp ->
                if(current==photo && bmp!=null)image.bind(photo,PhotoLibrary.Preview(bmp,bmp.width,bmp.height,0))
            }
            if(Build.VERSION.SDK_INT>=31)image.setRenderEffect(RenderEffect.createBlurEffect(image.dp(9).toFloat(),image.dp(9).toFloat(),Shader.TileMode.CLAMP))
            image.alpha=.65f
            updateStatus(ProcessingService.current)
        }else if(photo!=null){
            (fallback as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let{
                image.bind(photo,PhotoLibrary.Preview(it,it.width,it.height,0))
            }
            library.preview(photo){
                if(display==photo){
                    image.bind(photo,it)
                    if(it==null)message.text="无法预览"
                }
            }
        }
    }
    private fun updateStatus(s:MergeStatus){
        val job=current?.job?:return
        job.waitReason?.let{
            message.text=when{
                job.settings.look.moment && !MomentCloud.available->"等待导入密钥"
                it!="已封装"->it
                !MomentCloud.available->"已封装 · 等待云端接入"
                else->"已封装"
            }
            return
        }
        val running=s.active&&s.id==job.id
        val value=if(running)s.progress.coerceIn(0f,1f) else 0f
        message.text=when {
            job.stopRequested -> "正在停止"
            running -> s.description()
            JobStore.paused -> "队列已暂停"
            else -> "排队等待处理"
        }
        bar.animate().scaleX(value).setDuration(180).start()
    }
    override fun onStatus(status:MergeStatus)=runOnUiThread{updateStatus(status)}
    override fun onFailed(message:String){}
    private fun compare(pressed:Boolean){
        compareActive=pressed
        if(!pressed){
            image.original(null)
            originalBadge.visibility=View.GONE
            return
        }
        val photo=display?:return
        val raw=source
        if(raw==null || photo.raw){
            if(!photo.raw)Toast.makeText(this,"没有关联的 RAW 底片",Toast.LENGTH_SHORT).show()
            return
        }
        originalBadge.text="读取中"
        originalBadge.visibility=View.VISIBLE
        compareLoader.preview(raw){source->
            if(compareActive && display==photo){
                if(source==null){compare(false);return@preview}
                image.original(source.bitmap)
                originalBadge.text="原图"
            }
        }
    }
    private fun sharePhoto(){
        val photo=display?:return
        if(photo.job!=null)return
        val send=Intent(Intent.ACTION_SEND).apply{
            type=if(photo.raw)"image/x-adobe-dng" else "image/jpeg"
            putExtra(Intent.EXTRA_STREAM,photo.uri)
            clipData=ClipData.newUri(contentResolver,photo.name,photo.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send,"分享照片"))
    }
    private fun showInfo(){
        val photo=display?:return
        if(photo.job!=null || moving || deleting)return
        detailLoader.details(photo){info->
            if(!foreground || display!=photo)return@details
            val sheet=ActionSheet(this,"照片信息")
            sheet.row("文件名",photo.name)
            info?.details(this,photo)?.forEach{sheet.row(it.first,it.second)}
            if(current?.companionRaw!=null){
                sheet.action(if(rawSelected)"查看 JPG" else "查看 RAW"){
                    rawSelected=!rawSelected;show()
                }
            }
            if(source!=null)sheet.action("重新显影",true,"另存 JPG"){edit.performClick()}
            sheet.show()
        }
    }
    private fun confirm(){
        val photo=display?:return
        if(deleting||moving)return
        photo.job?.let { job ->
            if(job.waitReason!=null && job.sourceUri!=null)confirmSheet("移除显影任务？","原始 RAW 会保留","移除"){
                JobStore.discard(job)
            }else if(job.waitReason!=null)confirmSheet("删除待处理照片？","底片与任务将一并删除","删除"){
                JobStore.discard(job)
            }
            return
        }
        if(photo.raw && JobStore.list().any{it.sourceUri==photo.uri.toString()}){
            Toast.makeText(this,"这张底片正在显影，取消任务后可删除",Toast.LENGTH_SHORT).show()
            return
        }
        val prompt=if(current?.companionRaw==null)"永久删除这张照片？"
            else if(rawSelected)"仅删除 RAW 底片？" else "仅删除 JPG 成片？"
        confirmSheet(prompt,photo.name,"删除"){
            deleting=true
            image.bind(null)
            remove.isEnabled=false
            rawSelected=false
            library.delete(photo){ok->
                if(ok!=true)Toast.makeText(this,"删除失败",Toast.LENGTH_SHORT).show()
                refresh(null)
            }
        }
    }
    override fun onSaveInstanceState(outState:Bundle){
        outState.putBoolean("raw",rawSelected)
        outState.putString("uri",current?.uri?.toString());super.onSaveInstanceState(outState)
    }
    override fun onDestroy(){
        compareLoader.close();detailLoader.close()
        catalog.close();library.close();before.close();after.close()
        super.onDestroy()
    }
}
