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
