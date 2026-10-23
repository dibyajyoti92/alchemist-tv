package com.gathin.tvhome;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

/**
 * switch_row pills, focused: a 1.08 spring zoom, a soft violet glow round the pill and, once per focus, a 30 % white
 * band sweeping left to right across it. bg_switch_pill_focused.xml draws the frosted fill under all this.
 */
final class PillFocus {

    static final float SCALE = 1.08f;
    static final float DAMPING = 0.7f;
    static final long SWEEP_MS = 400;

    private PillFocus() {
    }

    static float targetScale(boolean focused) {
        return focused ? SCALE : 1f;
    }

    /** reduced_motion: the zoom snaps and there is no sweep. */
    static boolean animate(boolean reducedMotion) {
        return !reducedMotion;
    }

    static void attach(View pill, boolean reducedMotion) {
        Fx fx = new Fx(pill.getResources().getDisplayMetrics().density);
        pill.setForeground(fx);
        boolean animate = animate(reducedMotion);
        SpringAnimation sx = animate ? spring(pill, DynamicAnimation.SCALE_X) : null;
        SpringAnimation sy = animate ? spring(pill, DynamicAnimation.SCALE_Y) : null;
        ValueAnimator sweep = animate ? ValueAnimator.ofFloat(0f, 1f).setDuration(SWEEP_MS) : null;
        if (sweep != null) {
            // getAnimatedFraction, not getAnimatedValue: no boxed Float on every frame.
            sweep.addUpdateListener(a -> fx.sweepAt(a.getAnimatedFraction()));
            sweep.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator a) {
                    fx.sweepAt(-1f);
                }
            });
        }
        pill.setOnFocusChangeListener((v, focused) -> {
            fx.focused = focused;
            float s = targetScale(focused);
            if (!animate) {
                v.setScaleX(s);
                v.setScaleY(s);
            } else {
                sx.animateToFinalPosition(s);
                sy.animateToFinalPosition(s);
                if (focused) sweep.start(); else sweep.cancel();
            }
            fx.invalidateSelf();
        });
        // buildSwitchRow removes the old pills on every rebuild: stop their animations with them.
        pill.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (!animate) return;
                sx.cancel();
                sy.cancel();
                sweep.cancel();
            }
        });
    }

    private static SpringAnimation spring(View pill, DynamicAnimation.ViewProperty property) {
        SpringAnimation s = new SpringAnimation(pill, property, 1f);
        s.getSpring().setDampingRatio(DAMPING).setStiffness(SpringForce.STIFFNESS_MEDIUM);
        return s;
    }

    /**
     * The pill's foreground: the glow as thin rings just outside the pill (so it never covers the label, and the
     * switch row leaves room for it unclipped), and the sweep band, its shape the pill's own round rect so it
     * needs no clipPath. Nothing is allocated while drawing; the band's gradient is rebuilt only on a size change.
     */
    private static final class Fx extends Drawable {
        /** The mockup's glow, rgba(150,120,255): about 40 % at the pill's edge, gone 24dp out, reaching further below. */
        private static final int GLOW_RGB = 0x9678FF, GLOW_ALPHA = 0x66, RINGS = 16;
        private static final float GLOW_DP = 24f, DROP = 0.25f, BAND = 0.35f;

        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix = new Matrix();
        private final float density;
        boolean focused;
        /** Sweep progress 0..1, or -1 for none. */
        private float sweep = -1f;

        Fx(float density) {
            this.density = density;
            ring.setStyle(Paint.Style.STROKE);
        }

        void sweepAt(float t) {
            sweep = t;
            invalidateSelf();
        }

        @Override
        protected void onBoundsChange(Rect b) {
            band.setShader(new LinearGradient(0, 0, b.width() * BAND, 0,
                    new int[]{0x00FFFFFF, 0x4DFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas c) {
            if (!focused) return;
            Rect b = getBounds();
            float r = b.height() / 2f;
            float step = GLOW_DP * density / RINGS;
            ring.setStrokeWidth(step + 0.5f);
            for (int i = 0; i < RINGS; i++) {
                float o = step * (i + 0.5f);
                float t = 1f - (float) i / RINGS;
                ring.setColor(Math.round(GLOW_ALPHA * t * t) << 24 | GLOW_RGB);
                // Each ring sits a quarter of its distance lower: the mockup's shadow is offset downwards.
                float dy = o * DROP;
                c.drawRoundRect(b.left - o, b.top - o + dy, b.right + o, b.bottom + o + dy, r + o, r + o, ring);
            }
            if (sweep < 0f) return;
            float w = b.width() * BAND;
            matrix.setTranslate(b.left - w + sweep * (b.width() + w), 0);
            band.getShader().setLocalMatrix(matrix);
            c.drawRoundRect(b.left, b.top, b.right, b.bottom, r, r, band);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
