package com.mira.capture

import android.content.Context
import java.io.File

/** Only cached copies of assets shipped inside this APK are disposable. */
internal object ProcessingCache {
    private fun copies(context:Context):List<File> {
        val jtl=File(context.filesDir,"jtl-134")
        return listOf("prior-compatible.tflite","prior-compatible.tmp","prior.tflite","prior.tflite.tmp").map{File(context.cacheDir,it)}+
            listOf("landscape_control.onnx","portrait_control.onnx","tile.onnx","paired.bin",
                "bayer.onnx","srgb.icc","spectral/m9.bin","spectral/m9.lut","spectral/m10r.bin",
                "spectral/m10r.lut","spectral/meter.bin").flatMap{listOf(File(jtl,it),File(jtl,it+".tmp"))}
    }
    fun size(context:Context)=copies(context).sumOf{it.length()}
    fun clear(context:Context){
        // A preview warmup may be extracting a model while settings is open.
        synchronized(ModelStore){ copies(context).forEach{if(it.isFile)it.delete()} }
    }
    fun bytes(n:Long):String=when {
        n==0L -> "0 MB"
        n<1048576L -> "< 1 MB"
        n<1073741824L -> "%.1f MB".format(java.util.Locale.ROOT,n/1048576.0)
        else -> "%.2f GB".format(java.util.Locale.ROOT,n/1073741824.0)
    }
}
