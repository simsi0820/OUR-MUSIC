package com.ourmusic.foundation

import java.io.ByteArrayOutputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import org.junit.Assert.*
import org.junit.Test

class ProviderConfigTest {
    private val config=ProviderConfig(SourceProvider.TIDAL,listOf(SourceProvider.YOUTUBE,SourceProvider.QOBUZ,SourceProvider.TIDAL),true,15000,2)
    @Test fun roundTripConf(){
        val out=ByteArrayOutputStream();ProviderConfigCodec.encode(config,out,false)
        assertEquals(config,ProviderConfigCodec.decode(out.toByteArray().inputStream()))
    }
    @Test fun roundTripZip(){
        val out=ByteArrayOutputStream();ProviderConfigCodec.encode(config,out,true)
        assertEquals(config,ProviderConfigCodec.decode(out.toByteArray().inputStream()))
    }
    @Test fun readsBomAndCrLfText(){
        assertEquals(ProviderConfig(),ProviderConfigCodec.decode("\uFEFFschema=2\r\nprovider=YOUTUBE\r\n".byteInputStream()))
    }
    @Test fun supportsOwnTxtInZip(){
        val out=ByteArrayOutputStream()
        ZipOutputStream(out).use{zip->zip.putNextEntry(ZipEntry("provider.conf.txt"));zip.write("schema=2".toByteArray());zip.closeEntry()}
        assertEquals(ProviderConfig(),ProviderConfigCodec.decode(out.toByteArray().inputStream()))
    }
    @Test fun rejectsVpnWithoutExposingContents(){
        val result=runCatching { ProviderConfigCodec.decode("[Interface]\nPrivateKey=REDACTED_TEST_VALUE\n[Peer]".byteInputStream()) }
        val message=result.exceptionOrNull()?.message.orEmpty()
        assertTrue(message.contains("WireGuard"))
        assertFalse(message.contains("REDACTED_TEST_VALUE"))
    }
    @Test fun rejectsUnknownProviderWithoutExposingContents(){
        val result=runCatching { ProviderConfigCodec.decode("schema=2\nprovider=REDACTED_TEST_VALUE".byteInputStream()) }
        assertNotNull(result.exceptionOrNull())
        assertFalse(result.exceptionOrNull()?.message.orEmpty().contains("REDACTED_TEST_VALUE"))
    }
    @Test fun displayOrderPrefersDesignatedServices(){
        assertEquals(listOf(SourceProvider.QOBUZ,SourceProvider.TIDAL,SourceProvider.YOUTUBE),config.displayOrder())
        assertEquals(config.enabled,config.copy(qualityFirst=false).displayOrder())
    }
    @Test(expected=IllegalArgumentException::class) fun requiresDefaultSource(){
        ProviderConfig(SourceProvider.TIDAL,listOf(SourceProvider.TIDAL)).validated()
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsUnregisteredSource(){
        ProviderConfigCodec.decode("schema=2\nprovider=YOUTUBE\nenabled=YOUTUBE,UNREGISTERED".byteInputStream())
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsRawStreamUrl(){
        ProviderConfigCodec.decode("schema=2\nprovider=YOUTUBE\nenabled=YOUTUBE\nstreamUrl=https://example.org/file".byteInputStream())
    }
    @Test(expected=IllegalArgumentException::class) fun requiresUniqueProviders(){
        ProviderConfig(enabled=listOf(SourceProvider.YOUTUBE,SourceProvider.YOUTUBE)).validated()
    }
    @Test(expected=IllegalArgumentException::class) fun noCredentialsInConfig(){
        ProviderConfigCodec.decode("schema=2\nprovider=YOUTUBE\ntoken=secret".byteInputStream())
    }
    @Test(expected=IllegalArgumentException::class) fun noZipTraversal(){
        val out=ByteArrayOutputStream()
        ZipOutputStream(out).use{zip->zip.putNextEntry(ZipEntry("../provider.conf"));zip.write("schema=2".toByteArray());zip.closeEntry()}
        ProviderConfigCodec.decode(out.toByteArray().inputStream())
    }
    @Test(expected=IllegalArgumentException::class) fun boundedInput(){
        ProviderConfigCodec.decode(ByteArray(33000).inputStream())
    }
}
