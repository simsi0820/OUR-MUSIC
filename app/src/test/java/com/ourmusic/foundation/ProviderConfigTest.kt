package com.ourmusic.foundation

import java.io.ByteArrayOutputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import org.junit.Assert.*
import org.junit.Test

class ProviderConfigTest {
    private val config=ProviderConfig(SourceProvider.JELLYFIN,"https://example.org/media",15000,2)
    @Test fun roundTripConf() {
        val out=ByteArrayOutputStream()
        ProviderConfigCodec.encode(config,out,false)
        assertEquals(config,ProviderConfigCodec.decode(out.toByteArray().inputStream()))
    }
    @Test fun roundTripZip() {
        val out=ByteArrayOutputStream()
        ProviderConfigCodec.encode(config,out,true)
        assertEquals(config,ProviderConfigCodec.decode(out.toByteArray().inputStream()))
    }
    @Test(expected=IllegalArgumentException::class) fun noCleartext() {
        config.copy(server="http://example.org").validated()
    }
    @Test(expected=IllegalArgumentException::class) fun noCredentialsInConfig() {
        ProviderConfigCodec.decode("schema=1\nprovider=JELLYFIN\ntoken=secret".byteInputStream())
    }
    @Test(expected=IllegalArgumentException::class) fun noZipTraversal() {
        val out=ByteArrayOutputStream()
        ZipOutputStream(out).use{zip->zip.putNextEntry(ZipEntry("../provider.conf"));zip.write("schema=1".toByteArray());zip.closeEntry()}
        ProviderConfigCodec.decode(out.toByteArray().inputStream())
    }
    @Test(expected=IllegalArgumentException::class) fun boundedInput() {
        ProviderConfigCodec.decode(ByteArray(33000).inputStream())
    }
}
