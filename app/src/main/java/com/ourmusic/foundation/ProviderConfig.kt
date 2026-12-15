package com.ourmusic.foundation

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class SourceProvider(val label: String) {
    YOUTUBE("YouTube"), JELLYFIN("Jellyfin")
}

data class ProviderConfig(
    val provider: SourceProvider = SourceProvider.YOUTUBE,
    val server: String = "",
    val timeoutMs: Int = 10000,
    val retries: Int = 1
) {
    fun validated(): ProviderConfig {
        require(timeoutMs in 3000..30000 && retries in 0..2) { "Timeout/retry 범위를 확인하세요." }
        if (server.isNotBlank()) {
            val uri = URI(server.trim())
            require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null &&
                uri.query == null && uri.fragment == null) { "HTTPS Jellyfin 서버 주소만 허용됩니다." }
        }
        return copy(server = server.trim().trimEnd('/'))
    }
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
        require(p.getProperty("schema") == "1") { "지원하지 않는 설정 형식" }
        require(p.stringPropertyNames().all { it in setOf("schema","provider","server","timeoutMs","retries") }) { "지원하지 않는 설정 항목" }
        return ProviderConfig(
            SourceProvider.valueOf(p.getProperty("provider", "YOUTUBE")),
            p.getProperty("server", ""),
            p.getProperty("timeoutMs", "10000").toInt(),
            p.getProperty("retries", "1").toInt()
        ).validated()
    }
    fun encode(config: ProviderConfig, output: OutputStream, zipped: Boolean) {
        val v = config.validated()
        val p = Properties().apply {
            setProperty("schema","1"); setProperty("provider",v.provider.name); setProperty("server",v.server)
            setProperty("timeoutMs",v.timeoutMs.toString()); setProperty("retries",v.retries.toString())
        }
        if (zipped) ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("provider.conf")); p.store(zip,null); zip.closeEntry()
        } else p.store(output,null)
    }
}
