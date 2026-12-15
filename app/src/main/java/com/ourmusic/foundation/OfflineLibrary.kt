package com.ourmusic.foundation

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

object OfflineLibrary {
    private const val MAX_BYTES=512L*1024*1024
    fun fileKey(id:String):String=MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString(""){"%02x".format(it)}
    fun save(context:Context,id:String):Uri {
        require(id.startsWith("content://")){"오프라인 저장은 사용자가 가져온 파일만 지원합니다."}
        if(Uri.parse(id).authority==context.packageName+".offline")return Uri.parse(id)
        val dir=File(context.filesDir,"offline").apply { mkdirs() }
        val file=File(dir,fileKey(id)+".audio")
        if(!file.isFile){
            val temp=File.createTempFile("download-", ".part", dir)
            try{
                context.contentResolver.openInputStream(Uri.parse(id))?.use { write(it,temp) } ?: error("음원 파일을 열 수 없습니다.")
                require(temp.length()>0 && temp.renameTo(file)) {"오프라인 파일 저장 실패"}
            }finally{temp.delete()}
        }
        return FileProvider.getUriForFile(context,context.packageName+".offline",file)
    }
    private fun write(input:InputStream,file:File){
        val buffer=ByteArray(65536)
        var total=0L
        file.outputStream().use { out ->
            while(true){
                val n=input.read(buffer)
                if(n<0)break
                total+=n
                require(total<=MAX_BYTES && file.parentFile!!.usableSpace>n){"저장 공간 또는 파일 크기 제한"}
                out.write(buffer,0,n)
            }
        }
    }
}
