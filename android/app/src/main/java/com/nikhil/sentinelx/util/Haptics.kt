package com.nikhil.sentinelx.util

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Semantic haptics — name the *event*, not the vibration.
 *
 * Motion, sound and touch must fire on the same frame and mean the same thing
 * (the audio-haptic harmony rule), so call sites say what happened — a touch, a
 * tick of a counter, a seal confirmed, a rejection — and this object picks the
 * strongest constant the device's API level actually has. Everything routes
 * through [View.performHapticFeedback], which already respects the user's
 * system-wide touch-feedback setting; never bypass it with a raw Vibrator.
 *
 * Restraint is part of the contract: presses and ticks are feather-light,
 * CONFIRM/REJECT are reserved for moments with a consequence (a save, a
 * deletion, an unseal). Over-feedback trains the hand to ignore all of it.
 */
object SentinelHaptics {

    /** Finger-down on anything interactive. The lightest touch there is. */
    fun touch(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** One detent of a stepper, a checkbox, a selection toggle, a passed rune. */
    fun tick(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** An action with weight committed: saved, sealed, unlocked, verified. */
    fun confirm(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
    }

    /** Denied: wrong passcode, invalid save, a shake-your-head moment. */
    fun reject(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    /** Entering a heavier mode: long-press selection, drag pickup, deletion arm. */
    fun heavy(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}
