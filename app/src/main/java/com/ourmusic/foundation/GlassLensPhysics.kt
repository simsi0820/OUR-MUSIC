package com.ourmusic.foundation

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
    fun fallbackZoom(lift:Float,clarity:Float):Float=
        1.10f+.045f*lift.coerceIn(0f,1.25f)+.20f*clarity.coerceIn(0f,1f)
}
