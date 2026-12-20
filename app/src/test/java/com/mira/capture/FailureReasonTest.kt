package com.mira.capture

import java.io.*
import org.junit.Test
import org.junit.Assert.assertEquals

class FailureReasonTest {
    @Test fun localErrors(){
        assertEquals("找不到底片",FailureReason.describe(IOException(FileNotFoundException())))
        assertEquals("存储空间不足",FailureReason.describe(IOException("ENOSPC")))
        assertEquals("照片处理失败",FailureReason.describe(IOException("private data")))
    }
}
