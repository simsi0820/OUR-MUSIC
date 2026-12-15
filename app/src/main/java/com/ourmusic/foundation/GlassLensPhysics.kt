package com.ourmusic.foundation

import kotlin.math.exp
import kotlin.math.sin

/** Optical blending is independent of gesture geometry and platform rendering. */
internal object GlassLensPhysics {
    fun blend(from:Float,to:Float,phase:Float):Float=from+(to-from)*phase.coerceIn(0f,1f)
    fun releaseClarity(start:Float,progress:Float):Float {
        val left=1f-progress.coerceIn(0f,1f)
        return start.coerceIn(0f,1f)*left*left
    }
    fun blurRadiusDp(clarity:Float):Float {
        val frost=1f-clarity.coerceIn(0f,1f)
        return 7f*frost*frost
    }
    /** Secondary damped slosh follows the fast magnetic snap. */
    fun releaseRipple(start:Float,kick:Float,progress:Float):Float {
        val t=progress.coerceIn(0f,1f)
        if(t>=1f)return 0f
        return (start.coerceIn(-1.2f,1.2f)*exp(-6.7f*t)+kick.coerceIn(-1.25f,1.25f)*.78f*exp(-4.8f*t)*sin(17.6f*t)).coerceIn(-1.2f,1.2f)
    }
    fun fallbackZoom(lift:Float,clarity:Float):Float=
        1.10f+.045f*lift.coerceIn(0f,1.25f)+.20f*clarity.coerceIn(0f,1f)
}
