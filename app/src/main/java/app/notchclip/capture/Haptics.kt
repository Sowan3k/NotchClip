package app.notchclip.capture

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/** Short, gentle confirmations. Uses the visible overlay view when available (most reliable). */
class Haptics(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
    }
    var enabled = true

    enum class Kind { START, STOP, SUCCESS, FAIL }

    fun play(kind: Kind, view: View? = null) {
        if (!enabled) return
        if (view != null && view.isAttachedToWindow && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val c = when (kind) {
                Kind.START -> HapticFeedbackConstants.CONFIRM
                Kind.STOP -> HapticFeedbackConstants.CLOCK_TICK
                Kind.SUCCESS -> HapticFeedbackConstants.CONFIRM
                Kind.FAIL -> HapticFeedbackConstants.REJECT
            }
            if (view.performHapticFeedback(c)) return
        }
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            VibrationEffect.createPredefined(
                when (kind) {
                    Kind.START -> VibrationEffect.EFFECT_CLICK
                    Kind.STOP -> VibrationEffect.EFFECT_TICK
                    Kind.SUCCESS -> VibrationEffect.EFFECT_DOUBLE_CLICK
                    Kind.FAIL -> VibrationEffect.EFFECT_HEAVY_CLICK
                },
            )
        } else {
            VibrationEffect.createOneShot(if (kind == Kind.STOP) 12 else 24, VibrationEffect.DEFAULT_AMPLITUDE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            @Suppress("DEPRECATION") v.vibrate(effect)
        }
    }
}
