package com.sicmatik.app.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.ui.theme.Motion

/** Uses the phone's touch-feedback setting, so it stays quiet for people who turned that off. */
class Haptics(context: Context) {
    private val vibrator: Vibrator? =
        context.getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() }

    /** Pressure building up for as long as the button is held. */
    fun build() {
        val steps = 12
        val each = Motion.HOLD_MILLIS / steps.toLong()
        if (vibrator?.hasAmplitudeControl() == true) {
            play(VibrationEffect.createWaveform(LongArray(steps) { each }, IntArray(steps) { 8 + it * it }, -1))
        } else {
            tick()
        }
    }

    fun release() {
        vibrator?.cancel()
    }

    fun land(type: LogType) = play(
        when (type) {
            LogType.Shit -> VibrationEffect.createWaveform(longArrayOf(0, 55, 60, 25), intArrayOf(0, 255, 0, 110), -1)
            LogType.Piss -> VibrationEffect.createWaveform(
                longArrayOf(0, 18, 45, 18, 45, 18), intArrayOf(0, 190, 0, 130, 0, 80), -1,
            )
        },
    )

    fun tick() = play(VibrationEffect.createOneShot(12, 70))

    private fun play(effect: VibrationEffect) {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT >= 33) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(
                effect,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build(),
            )
        }
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val context = LocalContext.current
    return remember(context) { Haptics(context) }
}
