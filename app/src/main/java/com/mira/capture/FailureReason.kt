package com.mira.capture

internal object FailureReason {
    const val LOGIN="请先登录小米账号"
    fun describe(error:Throwable,moment:Boolean):String {
        val causes=generateSequence(error){ it.cause }.take(6).toList()
        val message=causes.joinToString(" "){it.message.orEmpty()}
        return when {
            causes.any{it is OutOfMemoryError} -> "内存不足"
            "ENOSPC" in message || "空间不足" in message -> "存储空间不足"
            moment && ("登录" in message || "401" in message) -> LOGIN
            causes.any{it is java.net.SocketTimeoutException} -> "网络超时"
            causes.any{it is java.net.SocketException || it is java.net.UnknownHostException} -> "网络连接失败"
            causes.any{it is java.io.FileNotFoundException} && !moment -> "找不到底片"
            "缺少 RAW" in message -> "底片不完整"
            "DNG 封装" in message -> "RAW 封装失败"
            "JTL" in message -> "显影失败"
            moment && "云端" in message -> "云端处理失败"
            moment -> "一瞬处理失败"
            else -> "照片处理失败"
        }
    }
}
