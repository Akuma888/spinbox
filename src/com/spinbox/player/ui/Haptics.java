package com.spinbox.player.ui;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** Wheel ticks and button clicks. Uses vibration primitives where the motor supports them (S25), else fallbacks. */
public final class Haptics {
    public static final int OFF = 0, LIGHT = 1, STRONG = 2;

    private final Vibrator vib;
    private final View view;
    private final boolean motor, primitives;
    public int level = STRONG;
    private long lastTick;

    public Haptics(Context ctx, View view) {
        this.view = view;
        Vibrator v;
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager vm = (VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            v = vm != null ? vm.getDefaultVibrator() : null;
        } else {
            v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        }
        vib = v;
        motor = vib != null && vib.hasVibrator();
        boolean prim = false;
        if (motor && Build.VERSION.SDK_INT >= 30) {
            try {
                prim = vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK,
                        VibrationEffect.Composition.PRIMITIVE_CLICK);
            } catch (Throwable ignored) {}
        }
        primitives = prim;
    }

    public boolean hasMotor() { return motor; }

    public String describe() {
        return !motor ? "NO MOTOR" : primitives ? "PRIMITIVES" : "BASIC";
    }

    /** One wheel step. Rate-limited so fast spins don't blur into a buzz. */
    public void tick() {
        if (level == OFF) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastTick < 12) return;
        lastTick = now;
        if (primitives) {
            compose(VibrationEffect.Composition.PRIMITIVE_TICK, level == STRONG ? 1f : 0.45f);
        } else if (motor && Build.VERSION.SDK_INT >= 29) {
            vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK));
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    /** A button press. */
    public void click() {
        if (level == OFF) return;
        if (primitives) {
            compose(VibrationEffect.Composition.PRIMITIVE_CLICK, level == STRONG ? 0.9f : 0.5f);
        } else if (motor && Build.VERSION.SDK_INT >= 29) {
            vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    /** A long-press or a game hit. */
    public void heavy() {
        if (level == OFF) return;
        if (primitives && Build.VERSION.SDK_INT >= 30) {
            float s = level == STRONG ? 1f : 0.6f;
            vib.vibrate(VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, s)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, s, 40)
                    .compose());
        } else if (motor && Build.VERSION.SDK_INT >= 29) {
            vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK));
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
    }

    private void compose(int primitive, float scale) {
        if (Build.VERSION.SDK_INT < 30) return;
        vib.vibrate(VibrationEffect.startComposition().addPrimitive(primitive, scale).compose());
    }
}
