package com.mira.capture

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object MomentKey {
    private const val ALIAS = "mira.moment.user.v1"
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val LIMIT = 4096
    private fun file(c:Context) = AtomicFile(File(c.noBackupFilesDir,"moment-key.v1"))
    var embedded=false
        private set

    internal fun parse(input:InputStream):String {
        val bytes=ByteArray(LIMIT+1)
        try {
            var n=0
            while(n<bytes.size){
                val count=input.read(bytes,n,bytes.size-n)
                if(count<0)break
                require(count>0)
                n+=count
            }
            require(n in 1..LIMIT)
            val value=bytes.decodeToString(0,n,throwOnInvalidSequence=true)
                .removePrefix("\uFEFF").trim()
            require(value.isNotEmpty() && value.none { it.isISOControl() || it.isWhitespace() })
            return value
        }finally{bytes.fill(0)}
    }

    private fun wrappingKey(create:Boolean):SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(ALIAS,null) as? SecretKey)?.let{return it}
        if(!create)throw IOException("请重新导入密钥")
        val spec=KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
            .apply{init(spec)}.generateKey()
    }

    private fun open(record:ByteArray,key:SecretKey):String {
        require(record.size in 29..LIMIT+28)
        val cipher=Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,record,0,12))
        val plain=cipher.doFinal(record,12,record.size-12)
        return try{parse(plain.inputStream())}finally{plain.fill(0)}
    }

    private fun publish(c:Context,enabled:Boolean){
        MomentCloud.provider=if(enabled)XiaomiMomentProvider(c.applicationContext) else null
    }

    @Synchronized fun init(c:Context){
        embedded=c.assets.list("")?.contains("secret.txt")==true
        val saved=!embedded && file(c).baseFile.isFile && runCatching{read(c).isNotEmpty()}.getOrDefault(false)
        publish(c,embedded || saved)
    }

    @Synchronized fun read(c:Context):String {
        if(embedded)return c.assets.open("secret.txt").bufferedReader().use{it.readText()}.trim()
            .ifEmpty{throw IOException("缺少云端签名配置")}
        return try{open(file(c).readFully(),wrappingKey(false))}
        catch(_:Exception){throw IOException("请重新导入密钥")}
    }

    @Synchronized fun install(c:Context,value:String){
        check(!embedded)
        val key=wrappingKey(true)
        val cipher=Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE,key)
        val bytes=value.toByteArray()
        val encoded=try{cipher.iv+cipher.doFinal(bytes)}finally{bytes.fill(0)}
        check(open(encoded,key)==value)
        val target=file(c)
        val out=target.startWrite()
        try{out.write(encoded);target.finishWrite(out)}
        catch(e:Exception){target.failWrite(out);throw e}
        publish(c,true)
    }

    @Synchronized fun remove(c:Context){
        check(!embedded)
        file(c).delete()
        check(!file(c).baseFile.exists())
        publish(c,false)
        runCatching{KeyStore.getInstance("AndroidKeyStore").apply{load(null)}.deleteEntry(ALIAS)}
    }
}
