package com.ourmusic.foundation

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.View
import androidx.annotation.RequiresApi
import kotlin.math.ceil

/**
 * Real backdrop lens. Only the sibling content host is recorded; the
 * navigation itself is never sampled, so there is no recursive feedback.
 * The distortion is spatially varying: the central field magnifies and the
 * curved edge bends the underlying pixels. The output is clipped to the gel.
 */
@RequiresApi(33)
internal class LiveGlassRenderer {
    private val node=RenderNode("OUR MUSIC live glass backdrop")
    private val shader=RuntimeShader("""
        uniform shader content;
        uniform float2 center;
        uniform float2 radius;
        uniform float density;
        uniform float lift;
        uniform float2 extent;

        half4 main(float2 p) {
            float2 q=(p-center)/max(radius,float2(1.0));
            float r=length(q);
            float edge=smoothstep(0.42,1.03,r);
            float focus=0.11+0.07*lift;
            float2 inward=(p-center)*(focus*(1.0-0.65*edge));
            float2 normal=q/max(r,0.001);
            float2 bend=normal*(edge*edge)*(3.7+2.5*lift)*density;
            float2 uv=clamp(p-inward-bend,float2(0.5),extent-float2(0.5));
            float2 chroma=normal*edge*0.72*density;
            half4 base=content.eval(uv);
            half4 red=content.eval(clamp(uv+chroma,float2(0.5),extent-float2(0.5)));
            half4 blue=content.eval(clamp(uv-chroma,float2(0.5),extent-float2(0.5)));
            return half4(red.r,base.g,blue.b,base.a);
        }
    """.trimIndent())

    fun draw(c:Canvas,host:View,hostX:Float,hostY:Float,width:Int,height:Int,
             mask:Path,lens:RectF,lift:Float,density:Float,refract:Boolean=true):Boolean {
        if(!c.isHardwareAccelerated||width<=0||height<=0)return false
        val padding=ceil(28f*density).toInt()
        val w=width+padding*2
        val h=height+padding*2
        node.setPosition(0,0,w,h)
        val recording=node.beginRecording(w,h)
        try {
            recording.drawColor(0xff14141b.toInt())
            recording.translate(hostX+padding,hostY+padding)
            host.draw(recording)
        } finally {
            node.endRecording()
        }
        shader.setFloatUniform("center",lens.centerX()+padding,lens.centerY()+padding)
        shader.setFloatUniform("radius",lens.width()/2f,lens.height()/2f)
        shader.setFloatUniform("density",density)
        shader.setFloatUniform("lift",lift.coerceIn(0f,1.25f))
        shader.setFloatUniform("extent",w.toFloat(),h.toFloat())
        // Frost the sampled background before refraction; foreground controls remain sharp.
        val blurRadius=(if(refract) 7f else 10f)*density
        val blur=RenderEffect.createBlurEffect(blurRadius,blurRadius,Shader.TileMode.CLAMP)
        node.setRenderEffect(if(refract) RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(shader,"content"),blur
        ) else blur)
        val save=c.save()
        try {
            c.clipPath(mask)
            c.translate(-padding.toFloat(),-padding.toFloat())
            c.drawRenderNode(node)
        } finally {c.restoreToCount(save)}
        return true
    }
}
