package com.ourmusic.foundation

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class GlassSpringTest {
    @Test fun convergesAndIsStableAtDifferentRefreshRates(){
        val at60=GlassSpring();val at120=GlassSpring()
        repeat(60){at60.step(1f,1f/60f,18f,.60f)}
        repeat(120){at120.step(1f,1f/120f,18f,.60f)}
        assertEquals(1f,at60.value,.002f)
        assertEquals(at60.value,at120.value,.002f)
    }
    @Test fun softSurfaceOvershootsAndThenSettles(){
        val spring=GlassSpring()
        var peak=0f
        repeat(120){spring.step(1f,1f/120f,15f,.48f);peak=maxOf(peak,spring.value)}
        assertTrue(peak>1.05f)
        assertTrue(peak<1.35f)
        assertTrue(abs(spring.value-1f)<.005f)
    }
    @Test fun rippleBeginsAtCurrentSurfaceAndEndsAtRest(){
        assertEquals(.4f,GlassLensPhysics.releaseRipple(.4f,1f,0f),.0001f)
        assertEquals(0f,GlassLensPhysics.releaseRipple(.4f,1f,1f),.0001f)
        assertTrue(GlassLensPhysics.releaseRipple(0f,1f,.1f)>0f)
        assertTrue(GlassLensPhysics.releaseRipple(0f,1f,.3f)<0f)
    }
}
