package com.mira.capture

internal object FailureReason {
    fun describe(error:Throwable):String {
        val causes=generateSequence(error){ it.cause }.take(6).toList()
        val message=causes.joinToString(" "){it.message.orEmpty()}
        return when {
            causes.any{it is OutOfMemoryError} -> "内存不足"
            "ENOSPC" in message || "空间不足" in message -> "存储空间不足"
            causes.any{it is java.io.FileNotFoundException} -> "找不到底片"
            "缺少 RAW" in message -> "底片不完整"
            "DNG 封装" in message -> "RAW 封装失败"
            "JTL" in message -> "显影失败"
            else -> "照片处理失败"
        }
    }
}
