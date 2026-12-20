package com.mira.capture

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.os.ParcelFileDescriptor
import android.system.Os
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.security.DigestInputStream
import java.security.MessageDigest

/** Only immutable, verified files are mapped by HTP or LiteRT. */
object ModelStore {
    private const val PRIOR="n7v5/prior.tflite"
    private data class Stamp(val inode:Long,val size:Long,val sec:Long,val nano:Long)
    private val verified=mutableMapOf<File,Stamp>()
    private fun stamp(file:File):Stamp {
        val s=Os.stat(file.path)
        return Stamp(s.st_ino,s.st_size,s.st_mtim.tv_sec,s.st_mtim.tv_nsec)
    }
    private fun valid(file:File,matches:(ByteArray)->Boolean):Boolean{
        if(!file.isFile)return false
        val current=stamp(file)
        if(verified[file]==current)return true
        val hash=MessageDigest.getInstance("SHA-256")
        DigestInputStream(file.inputStream(),hash).use { stream->
            val buffer=ByteArray(128*1024)
            while(stream.read(buffer)>=0)Unit
        }
        if(!matches(hash.digest()))return false
        verified[file]=current
        return true
    }
    @Synchronized
    internal fun expand(context:Context,asset:String,file:File){
        val hash=context.assets.open(asset+".sha256").use{it.readBytes()}
        require(hash.size==32)
        if(valid(file){hash.contentEquals(it)})return
        val tmp=File(file.parentFile,file.name+".tmp")
        try{
            DataInputStream(context.assets.open(asset+".planes").buffered(128*1024)).use{input->
                tmp.outputStream().use{ModelPlanes.restore(input,it,hash)}
            }
            check(tmp.renameTo(file))
            verified[file]=stamp(file)
        }finally{tmp.delete()}
    }

    private fun descriptor(file:File)=AssetFileDescriptor(
        ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY),0,file.length())

    @JvmStatic
    @Synchronized
    fun open(context: Context, name: String):AssetFileDescriptor {
        if(name==PRIOR){
            val file=File(context.cacheDir,"prior.tflite")
            expand(context,PRIOR,file)
            return descriptor(file)
        }
        if(name!="n7v5/prior-compatible.tflite")return context.assets.openFd(name)
        val file=File(context.cacheDir,"prior-compatible.tflite")
        DataInputStream(context.assets.open("n7v5/prior.delta").buffered()).use{input->
            val delta=ModelDelta(input)
            if(file.length()!=delta.size.toLong() || !valid(file,delta::matches)){
                val tmp=File(context.cacheDir,"prior-compatible.tmp")
                try{
                    open(context,PRIOR).use{base->
                        FileInputStream(base.fileDescriptor).use{stream->
                            val source=stream.channel.map(FileChannel.MapMode.READ_ONLY,base.startOffset,base.length)
                            tmp.outputStream().use{delta.restore(source,it)}
                        }
                    }
                    check(tmp.renameTo(file))
                    verified[file]=stamp(file)
                }finally{tmp.delete()}
            }
        }
        return descriptor(file)
    }
}
