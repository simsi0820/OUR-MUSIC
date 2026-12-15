package com.ourmusic.foundation

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Closed-form damped oscillator; smooth under varying refresh rates and frame times. */
internal class GlassSpring(initial:Float=0f){
    var value=initial
        private set
    private var speed=0f
    fun snap(target:Float){value=target;speed=0f}
    fun step(target:Float,seconds:Float,omega:Float,damping:Float){
        if(seconds<=0f)return
        val dt=seconds.coerceAtMost(.05f)
        val w=omega.coerceIn(1f,100f)
        val z=damping.coerceIn(.05f,.98f)
        val decay=z*w
        val wd=w*sqrt(1f-z*z)
        val a=value-target
        val b=(speed+decay*a)/wd
        val damp=exp(-decay*dt)
        val c=cos(wd*dt);val s=sin(wd*dt)
        val displacement=a*c+b*s
        value=target+damp*displacement
        speed=damp*(-decay*displacement+wd*(-a*s+b*c))
    }
}
