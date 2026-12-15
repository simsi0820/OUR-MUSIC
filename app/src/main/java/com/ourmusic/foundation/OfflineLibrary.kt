package com.ourmusic.foundation

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object OfflineLibrary {
    private const val MAX_BYTES=512L*1024*1024
    fun fileKey(id:String):String=MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString(""){"%02x".format(it)}
    fun save(context:Context,id:String,store:ProviderStore?):Uri {
        if(id.startsWith("content://") && Uri.parse(id).authority==context.packageName+".offline")return Uri.parse(id)
        val dir=File(context.filesDir,"offline").apply { mkdirs() }
        val file=File(dir,fileKey(if(id.startsWith("jellyfin:")) (store?.config?.server.orEmpty()+"|"+id) else id)+".audio")
        if(!file.isFile){
            val temp=File.createTempFile("download-", ".part", dir)
            try{
                if(id.startsWith("content://")){
                    context.contentResolver.openInputStream(Uri.parse(id))?.use { write(it,temp) } ?: error("음원 파일을 열 수 없습니다.")
                }else if(id.startsWith("owned:")){
                    val access=PersonalSourceStore(context).access(id,download=true) ?: error("개인 서버 연결을 확인하세요.")
                    download(access.uri,access.token,10000,dir,temp)
                }else if(id.startsWith("jellyfin:") && store!=null){
                    val track=id.removePrefix("jellyfin:")
                    require(track.matches(Regex("[a-fA-F0-9]{32}")) && store.config.server.isNotBlank() && store.jellyfinToken.isNotBlank()) {"서버 연결을 확인하세요."}
                    val uri=Uri.parse(store.config.server).buildUpon().appendPath("Items").appendPath(track).appendPath("Download").build()
                    download(uri,store.jellyfinToken,store.config.timeoutMs,dir,temp)
                }else error("다운로드가 허용된 기기/Jellyfin 음원만 저장할 수 있습니다.")
                require(temp.length()>0 && temp.renameTo(file)) {"오프라인 파일 저장 실패"}
            }finally{temp.delete()}
        }
        return FileProvider.getUriForFile(context,context.packageName+".offline",file)
    }
    private fun download(uri:Uri,token:String,timeout:Int,dir:File,temp:File) {
        val c=URL(uri.toString()).openConnection() as HttpURLConnection
        c.instanceFollowRedirects=false;c.connectTimeout=timeout;c.readTimeout=timeout
        c.setRequestProperty("X-Emby-Token",token)
        try{
            require(c.responseCode==200){"다운로드가 허용되지 않았거나 서버 연결이 실패했습니다."}
            val size=c.contentLengthLong
            require(size<=MAX_BYTES && (size<0 || size<dir.usableSpace)){"저장 공간 또는 파일 크기 제한"}
            c.inputStream.use { write(it,temp) }
        }finally{c.disconnect()}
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
