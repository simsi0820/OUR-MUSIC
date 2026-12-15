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
                val entry = requireNotNull(zip.nextEntry) { "비어 있거나 손상된 ZIP 파일입니다." }
                require(!entry.isDirectory && entry.name in setOf("provider.conf", "provider.conf.txt")) { "ZIP에는 아워뮤직의 provider.conf 또는 provider.conf.txt가 필요합니다." }
                val result = readLimited(zip, LIMIT)
                zip.closeEntry()
                require(zip.nextEntry == null) { "ZIP에는 아워뮤직 설정 파일 하나만 포함할 수 있습니다." }
                result
            }
        } else bytes
        val raw = data.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        require(raw.isNotBlank()) { "비어 있는 설정 파일입니다." }
        // Detect unsupported VPN profiles only to reject them with a clear message.
        require(raw.lineSequence().none { line ->
            val header = line.trim()
            header.equals("[Interface]", ignoreCase = true) || header.equals("[Peer]", ignoreCase = true)
        }) { "WireGuard VPN 설정 파일입니다. 아워뮤직 공급자 설정과 다른 형식이며 이 앱에서는 연결할 수 없습니다." }
        val p = Properties()
        try {
            p.load(raw.reader())
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("잘못된 설정 파일입니다.")
        }
        require(p.getProperty("schema") == "2") { "아워뮤직 설정 형식(schema=2)이 아닙니다. 설정에서 내보낸 CONF/ZIP을 선택하세요." }
        require(p.stringPropertyNames().all { it in setOf("schema","provider","enabled","qualityFirst","timeoutMs","retries") }) { "지원하지 않는 설정 항목" }
        fun source(value: String): SourceProvider =
            requireNotNull(SourceProvider.entries.find { it.name == value.trim() }) { "지원하지 않는 음원 공급자입니다." }
        val quality = requireNotNull(p.getProperty("qualityFirst", "true").trim().toBooleanStrictOrNull()) { "음질 우선 설정값이 잘못되었습니다." }
        val timeout = requireNotNull(p.getProperty("timeoutMs", "10000").trim().toIntOrNull()) { "연결 시간 설정값이 잘못되었습니다." }
        val retries = requireNotNull(p.getProperty("retries", "1").trim().toIntOrNull()) { "재시도 설정값이 잘못되었습니다." }
        return ProviderConfig(
            source(p.getProperty("provider", "YOUTUBE")),
            p.getProperty("enabled", "YOUTUBE").split(",").map(::source),
            quality, timeout, retries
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
