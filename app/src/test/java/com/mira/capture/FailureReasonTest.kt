package com.mira.capture

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Test

class FailureReasonTest {
    @Test fun loginOnlyForCloud(){
        assertEquals(FailureReason.LOGIN,FailureReason.describe(IOException("401"),true))
        assertEquals("照片处理失败",FailureReason.describe(IOException("401"),false))
    }
    @Test fun nestedNetwork(){
        assertEquals("网络超时",FailureReason.describe(IOException(SocketTimeoutException()),true))
        assertEquals("网络连接失败",FailureReason.describe(UnknownHostException(),true))
    }
    @Test fun disk(){
        assertEquals("存储空间不足",FailureReason.describe(IOException("ENOSPC"),false))
    }
    @Test fun noSensitiveMessages(){
        assertEquals("一瞬处理失败",FailureReason.describe(IOException("private data"),true))
    }
}
