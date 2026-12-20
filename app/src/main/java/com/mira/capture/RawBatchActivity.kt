package com.mira.capture

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.util.LruCache
import android.view.*
import android.widget.*
import com.mira.capture.ui.*
import java.util.concurrent.Executors

internal fun Activity.chooseLook(raws:List<Photo>,after:()->Unit={}){
    if(raws.isEmpty())return
    val sheet=ActionSheet(this,if(raws.size==1)"RAW 显影" else "批量显影  ·  "+raws.size+" 张")
    for(look in RawImport.looks){
        val title=if(look==Look.NONE)"原色" else look.title
        sheet.action(title,detail=when{
            look.usesJtl -> "JTL"
            look==Look.NONE -> "JPG"
            else -> "SPEKTRA"
        }){
            RawImport.enqueue(this,raws,look){count->
                if(!isDestroyed && !isFinishing){
                    val text=when(count){
                        0->"无法读取底片"
                        raws.size->"$count 张已加入显影队列"
                        else->"已加入 $count 张，另有 "+(raws.size-count)+" 张无法读取"
                    }
                    Toast.makeText(this,text,Toast.LENGTH_SHORT).show()
                    if(count>0)after()
                }
            }
        }
    }
    sheet.show()
}

class RawBatchActivity:Activity(){
    private val library by lazy{PhotoLibrary(this)}
    private val selected=linkedSetOf<String>()
    private var files=emptyList<Photo>()
    private var previews=emptyMap<String,Photo>()
    private val worker=Executors.newFixedThreadPool(2)
    private val cache=object:LruCache<String,Bitmap>(16*1024*1024){
        override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
    }
    private val apply by lazy{caption("选择滤镜",16f,WHITE,true).apply{
        gravity=Gravity.CENTER
        background=roundFill(GOLD,24)
        setOnClickListener{
            val batch=files.filter{it.uri.toString() in selected}.sortedBy{it.taken}
            chooseLook(batch){finish()}
        }
    }}
    private val all by lazy{caption("全选",15f).apply{
        gravity=Gravity.CENTER
        setOnClickListener {
            if(selected.size==files.size)selected.clear()
            else files.forEach{selected.add(it.uri.toString())}
            refresh()
        }
    }}
    private val adapter=object:BaseAdapter(){
        override fun getCount()=files.size
        override fun getItem(i:Int)=files[i]
        override fun getItemId(i:Int)=i.toLong()
        override fun getView(i:Int,recycled:View?,parent:ViewGroup):View{
            val item=getItem(i)
            val key=item.uri.toString()
            val cell=(recycled as? FrameLayout)?:FrameLayout(parent.context).apply{
                setBackgroundColor(SURFACE)
                addView(ImageView(context).apply{scaleType=ImageView.ScaleType.CENTER_CROP},-1,-1)
                addView(caption("",13f,WHITE,true).apply{gravity=Gravity.CENTER},
                    FrameLayout.LayoutParams(dp(24),dp(24),Gravity.TOP or Gravity.END).apply{
                        setMargins(0,dp(7),dp(7),0)
                    })
            }
            cell.layoutParams=AbsListView.LayoutParams(-1,(parent.width/3).coerceAtLeast(parent.dp(80)))
            val thumb=cell.getChildAt(0) as ImageView
            val checked=key in selected
            val dot=cell.getChildAt(1) as TextView
            dot.background=cell.roundFill(if(checked)GOLD else 0x55000000,12).apply{
                if(!checked)setStroke(cell.dp(1),WHITE)
            }
            dot.text=if(checked)"✓" else ""
            thumb.alpha=if(checked).65f else 1f
            cell.contentDescription=item.name+if(checked)" 已选择" else ""
            if(thumb.tag!=key){
                thumb.tag=key
                val cached=cache.get(key)
                thumb.setImageBitmap(cached)
                if(cached==null)worker.execute {
                    if(thumb.tag!=key || isDestroyed)return@execute
                    val bitmap=runCatching{library.batchThumb(previews[key]?:item)}.getOrNull()
                    if(bitmap!=null)cache.put(key,bitmap)
                    runOnUiThread {
                        if(!isDestroyed && thumb.tag==key){
                            if(bitmap==null)thumb.setImageResource(R.drawable.album) else thumb.setImageBitmap(bitmap)
                        }
                    }
                }
            }
            return cell
        }
    }
    private fun refresh(){
        apply.isEnabled=selected.isNotEmpty()
        apply.alpha=if(selected.isEmpty()).42f else 1f
        apply.text=if(selected.isEmpty())"选择底片" else "选择滤镜  ·  "+selected.size
        all.text=if(selected.size==files.size && files.isNotEmpty())"取消全选" else "全选"
        adapter.notifyDataSetChanged()
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val root=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setBackgroundColor(BACK)
            addView(LinearLayout(context).apply{
                gravity=Gravity.CENTER_VERTICAL
                addView(ToolIcon(context,"返回"){finish()},dp(54),-1)
                addView(caption("批量显影",19f,WHITE,true),LinearLayout.LayoutParams(0,-2,1f))
                addView(all,dp(86),-1)
            },-1,dp(58))
            addView(GridView(context).apply{
                numColumns=3;horizontalSpacing=dp(2);verticalSpacing=dp(2)
                adapter=this@RawBatchActivity.adapter
                setOnItemClickListener{_,_,index,_->
                    val key=files[index].uri.toString()
                    if(!selected.add(key))selected.remove(key)
                    refresh()
                }
            },LinearLayout.LayoutParams(-1,0,1f))
            addView(this@RawBatchActivity.apply,LinearLayout.LayoutParams(-1,dp(50)).apply{
                setMargins(dp(22),dp(14),dp(22),dp(16))
            })
        }
        insetRoot(root)
        setContentView(root)
        refresh()
        library.list{saved->
            files=saved.orEmpty().mapNotNull{it.negative}
            previews=saved.orEmpty().filter{it.companionRaw!=null}.associateBy{it.companionRaw!!.uri.toString()}
            val start=intent.getStringExtra("start")
            files.find{it.uri.toString()==start}?.let{selected.add(it.uri.toString())}
            refresh()
            if(files.isEmpty())apply.text="暂无 RAW 底片"
        }
    }
    override fun onDestroy(){
        library.close();worker.shutdownNow();cache.evictAll()
        super.onDestroy()
    }
}
