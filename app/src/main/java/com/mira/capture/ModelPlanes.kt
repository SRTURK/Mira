package com.mira.capture

import java.io.DataInputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Lossless byte deinterleaving, in bounded blocks. No floating point conversion. */
internal object ModelPlanes {
    const val BLOCK=1024*1024
    fun restore(input:DataInputStream,output:OutputStream,expected:ByteArray){
        require(input.readInt()==0x4D525731)
        var remaining=input.readInt()
        require(remaining in 4..256*BLOCK && remaining%4==0)
        val bytes=ByteArray(minOf(remaining,BLOCK))
        val decoded=ByteArray(bytes.size)
        val digest=MessageDigest.getInstance("SHA-256")
        while(remaining>0){
            val n=minOf(remaining,bytes.size)
            input.readFully(bytes,0,n)
            val stride=n/4
            for(i in 0 until stride){
                decoded[4*i]=bytes[i]
                decoded[4*i+1]=bytes[stride+i]
                decoded[4*i+2]=bytes[2*stride+i]
                decoded[4*i+3]=bytes[3*stride+i]
            }
            digest.update(decoded,0,n)
            output.write(decoded,0,n)
            remaining-=n
        }
        val recorded=ByteArray(32)
        input.readFully(recorded)
        check(input.read()==-1 && recorded.contentEquals(expected) && digest.digest().contentEquals(expected)){"模型数据校验失败"}
    }
}
