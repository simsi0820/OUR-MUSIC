package com.ourmusic.foundation

import org.junit.Assert.*
import org.junit.Test

class GlassLensPhysicsTest {
    @Test fun pressedLensIsClearAndRestingLensFrosted() {
        assertEquals(7f,GlassLensPhysics.blurRadiusDp(0f),.001f)
        assertEquals(0f,GlassLensPhysics.blurRadiusDp(1f),.001f)
        assertTrue(GlassLensPhysics.blurRadiusDp(.75f)<GlassLensPhysics.blurRadiusDp(.25f))
        assertTrue(GlassLensPhysics.fallbackZoom(1f,1f)>GlassLensPhysics.fallbackZoom(0f,0f))
    }
    @Test fun releasingRestoresFrostSmoothly() {
        assertEquals(1f,GlassLensPhysics.releaseClarity(1f,0f),.001f)
        assertEquals(.25f,GlassLensPhysics.releaseClarity(1f,.5f),.001f)
        assertEquals(0f,GlassLensPhysics.releaseClarity(1f,1f),.001f)
        assertEquals(10f,GlassLensPhysics.blend(10f,2f,0f),.001f)
        assertEquals(2f,GlassLensPhysics.blend(10f,2f,1f),.001f)
    }
}
