package com.ourmusic.foundation

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View

/** One short tactile tick per tab crossing, without changing tap/release cadence. */
internal object GlassSwipeHaptics {
    @Suppress("DEPRECATION")
    fun tick(view:View) {
        if(!view.isHapticFeedbackEnabled)return
        val context=view.context
        if(runCatching { Settings.System.getInt(context.contentResolver,Settings.System.HAPTIC_FEEDBACK_ENABLED,1)==0 }.getOrDefault(false))return
        val played=runCatching {
            val motor=if(Build.VERSION.SDK_INT>=31)
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if(motor==null||!motor.hasVibrator())return@runCatching false
            // Use the same short tick primitive with a stronger intensity on supported motors.
            // Older motors with amplitude control receive a single short pulse; no double buzz.
            val effect=if(Build.VERSION.SDK_INT>=30 &&
                motor.arePrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK).firstOrNull()==true){
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK,1f).compose()
            }else if(motor.hasAmplitudeControl()){
                VibrationEffect.createOneShot(12L,210)
            }else return@runCatching false
            if(Build.VERSION.SDK_INT>=33)
                motor.vibrate(effect,VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build())
            else
                motor.vibrate(effect,AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            true
        }.getOrDefault(false)
        if(!played)view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
}
