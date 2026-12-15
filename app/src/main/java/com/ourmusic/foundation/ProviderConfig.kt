package com.ourmusic.foundation
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class SourceProvider(val label:String,val audioQualityPotential:Boolean) {
    YOUTUBE("YouTube Music",false), TIDAL("TIDAL",true), QOBUZ("Qobuz",true), SPOTIFY("Spotify",false)
}

data class ProviderConfig(
    val provider:SourceProvider=SourceProvider.YOUTUBE,
    val enabled:List<SourceProvider> = listOf(SourceProvider.YOUTUBE),
    val qualityFirst:Boolean = true,
    val timeoutMs:Int=10000,
    val retries:Int=1
) {
    fun validated():ProviderConfig {
        require(timeoutMs in 3000..30000 && retries in 0..2){"Timeout/retry 범위를 확인하세요."}
        require(enabled.size in 1..SourceProvider.entries.size && enabled.distinct().size==enabled.size){"서비스 목록을 확인하세요."}
        require(SourceProvider.YOUTUBE in enabled && provider in enabled){"기본 서비스와 현재 서비스를 활성화하세요."}
        return this
    }
    // This orders service suggestions only. Playback quality is controlled by each official service.
    fun displayOrder():List<SourceProvider> =
        if(qualityFirst)enabled.sortedByDescending{it.audioQualityPotential} else enabled
}

object ProviderConfigCodec {
    private const val LIMIT = 32768
    fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size() + n <= limit) { "파일 크기 제한 초과" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
    fun decode(input: InputStream): ProviderConfig {
        val bytes = readLimited(input, LIMIT)
        val data = if (bytes.size >= 2 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()) {
            ZipInputStream(bytes.inputStream()).use { zip ->
                val entry = zip.nextEntry ?: error("비어 있는 ZIP")
                require(!entry.isDirectory && entry.name == "provider.conf") { "provider.conf가 필요합니다." }
                val result = readLimited(zip, LIMIT)
                zip.closeEntry()
                require(zip.nextEntry == null) { "ZIP에는 provider.conf만 포함할 수 있습니다." }
                result
            }
        } else bytes
        val p = Properties().apply { load(data.inputStream()) }
        require(p.getProperty("schema") == "2") { "지원하지 않는 설정 형식" }
        require(p.stringPropertyNames().all { it in setOf("schema","provider","enabled","qualityFirst","timeoutMs","retries") }) { "지원하지 않는 설정 항목" }
        return ProviderConfig(
            SourceProvider.valueOf(p.getProperty("provider", "YOUTUBE")),
            p.getProperty("enabled","YOUTUBE").split(",").map{SourceProvider.valueOf(it)},
            p.getProperty("qualityFirst","true").toBooleanStrict(),
            p.getProperty("timeoutMs", "10000").toInt(),
            p.getProperty("retries", "1").toInt()
        ).validated()
    }
    fun encode(config: ProviderConfig, output: OutputStream, zipped: Boolean) {
        val v = config.validated()
        val p = Properties().apply {
            setProperty("schema","2"); setProperty("provider",v.provider.name); setProperty("enabled",v.enabled.joinToString(","){it.name}); setProperty("qualityFirst",v.qualityFirst.toString())
            setProperty("timeoutMs",v.timeoutMs.toString()); setProperty("retries",v.retries.toString())
        }
        if (zipped) ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("provider.conf")); p.store(zip,null); zip.closeEntry()
        } else p.store(output,null)
    }
}
