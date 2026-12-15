package com.ourmusic.foundation

import android.content.Context
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.media.audiofx.AudioEffect

object OutputDiagnostics {
    fun read(context:Context):List<String>{
        val manager=context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices=manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val result=mutableListOf<String>()
        for(device in devices){
            val rates=device.sampleRates.joinToString { (it/1000f).toString()+" kHz" }
            val exact=if(Build.VERSION.SDK_INT>=34)runCatching{manager.getSupportedMixerAttributes(device).any{it.mixerBehavior==AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT}}.getOrDefault(false) else false
            result.add(device.productName.toString()+" · "+rates.ifBlank{"샘플레이트 미보고"}+
                if(exact)" · Bit-perfect 믹서 지원 보고" else " · Bit-perfect 미확인")
        }
        val effects=runCatching{AudioEffect.queryEffects()?.toList().orEmpty()}.getOrDefault(emptyList())
        result.add("EQ 효과: "+if(effects.any{it.type==AudioEffect.EFFECT_TYPE_EQUALIZER})"기기 지원" else "미확인")
        result.add("리버브 효과: "+if(effects.any{it.type==AudioEffect.EFFECT_TYPE_PRESET_REVERB})"기기 지원" else "미확인")
        return result
    }
}
