package com.mira.capture

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import com.mira.capture.ui.ActionSheet
import com.mira.capture.ui.confirmSheet
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun RawJob.caption():String {
    val time=SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(Date(shotTime))
    val name=if(settings.filtered)settings.look.title else settings.modeLabel
    return time+"   "+name
}

internal fun Activity.queueMenu(){
    val tasks=JobStore.list()
    val sheet=ActionSheet(this,"处理队列")
    val paused=JobStore.paused
    val active=JobStore.active
    val current=ProcessingService.current
    if(tasks.isEmpty())sheet.row("任务","暂无待处理照片")
    sheet.action(if(paused)"继续队列" else "暂停队列",true,
        if(active!=null && !paused)"当前照片完成后" else ""){
        JobStore.setPaused(this,!paused)
    }
    for(job in tasks){
        val holdReason=job.waitReason
        val state=when {
            job.stopRequested -> "正在停止"
            job.settings.look.moment && !MomentCloud.available -> "等待导入密钥"
            holdReason!=null -> holdReason
            job===active && current.id==job.id -> (current.progress*100).toInt().toString()+"%"
            paused -> "已暂停"
            else -> "等待中"
        }
        sheet.action(job.caption(),detail=state){taskMenu(job)}
    }
    sheet.show()
}

internal fun Activity.taskMenu(job:RawJob){
    if(job !in JobStore.list())return
    val sheet=ActionSheet(this,job.caption())
    val current=ProcessingService.current
    val held=job.waitReason
    val active=JobStore.active===job
    if(active && current.id==job.id)sheet.row("进度",current.description())
    if(held!=null){
        val missing=job.settings.look.moment && !MomentCloud.available
        sheet.row("状态",if(missing)"等待导入密钥" else held)
        if(missing){
            sheet.action("导入密钥",true){startActivity(Intent(this,SettingsActivity::class.java))}
        }else if(held==FailureReason.LOGIN && !MomentSession.mayBeSignedIn(this)){
            sheet.action("登录小米账号",true){startActivity(Intent(this,LoginActivity::class.java))}
        }else{
            sheet.action(if(held=="保存失败")"重新保存" else "继续处理",true){
                if(JobStore.resume(job)){
                    if(JobStore.paused)JobStore.setPaused(this,false) else ProcessingService.start(this)
                }
            }
        }
        val derived=job.sourceUri!=null
        sheet.action(if(derived)"移除任务" else "删除待处理照片"){
            confirmSheet(if(derived)"移除显影任务？" else "删除待处理照片？",
                if(derived)"原始 RAW 会保留" else "底片与任务将一并删除",
                if(derived)"移除" else "删除"){JobStore.discard(job)}
        }
    }else{
        val paused=JobStore.paused
        sheet.action(if(paused)"继续队列" else "暂停队列",true,
            if(JobStore.active!=null && !paused)"当前照片完成后" else ""){
            JobStore.setPaused(this,!paused)
        }
        if(!job.stopRequested){
            val derived=job.sourceUri!=null
            val text=if(derived)"取消显影" else "停止处理"
            sheet.action(text,detail=if(derived)"保留原图" else "保留底片"){
                confirmSheet(text+"？",when{
                    derived -> "不会修改原始 RAW"
                    job.settings.look.moment -> "保留本地任务。已提交的云端处理可能继续。"
                    else -> "可在相册继续处理"
                },text){
                    if(!JobStore.stop(job))Toast.makeText(this,"照片已在保存",Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    sheet.show()
}
