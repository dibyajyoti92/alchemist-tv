package com.gathin.tvhome;

import android.animation.TimeAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * weather_line: the weather card's sky icon in the Tabler outline style (white 1.6 stroke on a 24 grid), drawn
 * with a slow loop from {@link WeatherMotion}: the sun's rays turn, a cloud sways, rain falls, lightning flashes and
 * mist drifts. The clouds are the vector drawables; the moving parts are lines, so a frame allocates nothing.
 * The loop runs at about 30 fps, only while asked to and while the view is on screen.
 */
public final class WeatherIconView extends View {
    /** The still frame without motion: every rain drop visible and the lightning lit. */
    private static final long STILL_MS = 200;
    private long frameMs = 33;
    /** The sun's eight rays, 8 to 9 units from the centre, as in Tabler's sun. */
    private static final float[] RAYS = rays();
    private static final float[] BOLT = {13, 12, 11, 16, 11, 16, 14, 16, 14, 16, 12, 20};

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable cloud, openCloud, fogCloud, moon;
    private final TimeAnimator ticker = new TimeAnimator();
    /** Room left around the 24-unit icon for the cloud's sway, in px. */
    private final float pad;
    private final float density;
    private Weather.Sky sky = Weather.Sky.CLOUDS;
    /** Clear skies at night show the moon instead of the sun. */
    private boolean night;
    private boolean animating;
    private long now = STILL_MS;
    private long drawnAt;
    private float unit = 1f;   // px per icon unit

    public WeatherIconView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        pad = 2 * density;
        cloud = context.getDrawable(R.drawable.ic_wx_cloud);
        openCloud = context.getDrawable(R.drawable.ic_wx_cloud_open);
        fogCloud = context.getDrawable(R.drawable.ic_wx_fog);
        moon = context.getDrawable(R.drawable.ic_wx_moon);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.6f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setColor(0xFFFFFFFF);
        ticker.setTimeListener((animation, total, delta) -> {
            if (total - drawnAt < frameMs) return;   // ~30 fps is plenty for a 28 dp icon; small ones run slower
            drawnAt = total;
            now = SystemClock.uptimeMillis();
            invalidate();
        });
    }

    void setSky(Weather.Sky sky) {
        if (this.sky == sky) return;
        this.sky = sky;
        invalidate();
    }

    void setNight(boolean night) {
        if (this.night == night) return;
        this.night = night;
        invalidate();
    }

    /** Frames per loop step: 33 ms (~30 fps) by default; the week rows' small icons use 66 ms. */
    void setFrameMs(long frameMs) {
        this.frameMs = frameMs;
    }

    /** Runs the loop (while the view is shown); off leaves the current frame. */
    void setAnimating(boolean on) {
        animating = on;
        run(isShown());
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        run(isVisible);
    }

    @Override
    protected void onDetachedFromWindow() {
        ticker.cancel();
        super.onDetachedFromWindow();
    }

    private void run(boolean visible) {
        if (animating && visible) {
            if (!ticker.isStarted()) {
                drawnAt = -frameMs;
                ticker.start();
            }
        } else {
            ticker.cancel();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        int size = Math.round(Math.min(w, h) - 2 * pad);
        unit = size / 24f;
        cloud.setBounds(0, 0, size, size);
        openCloud.setBounds(0, 0, size, size);
        fogCloud.setBounds(0, 0, size, size);
        moon.setBounds(0, 0, size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int save = canvas.save();
        float sway = WeatherMotion.cloudDrift(now) * density;
        switch (sky) {
            case CLEAR:
                if (night) {
                    canvas.translate(pad, pad + sway / 2);   // the moon bobs gently
                    moon.draw(canvas);
                    break;
                }
                canvas.translate(pad, pad);
                canvas.scale(unit, unit);
                canvas.drawCircle(12, 12, 4, stroke);
                canvas.rotate(WeatherMotion.sunAngle(now), 12, 12);
                canvas.drawLines(RAYS, stroke);
                break;
            case FOG:
                canvas.translate(pad, pad);
                fogCloud.draw(canvas);
                canvas.scale(unit, unit);
                float mist = sway / unit;
                canvas.drawLine(5 + mist, 19, 19 + mist, 19, stroke);
                canvas.drawLine(8 - mist, 22, 16 - mist, 22, stroke);
                break;
            case RAIN:
                canvas.translate(pad, pad);
                openCloud.draw(canvas);
                canvas.scale(unit, unit);
                for (int i = 0; i < 3; i++) {
                    float t = WeatherMotion.rainDropY(now, i, 3);
                    float x = 10 + 3.5f * i, y = 12 + 8 * t;
                    stroke.setAlpha((int) (255 * Math.sin(Math.PI * t)));   // fades in under the cloud, out below
                    canvas.drawLine(x, y, x - 1.2f, y + 2, stroke);
                }
                stroke.setAlpha(255);
                break;
            case STORM:
                canvas.translate(pad, pad);
                openCloud.draw(canvas);
                canvas.scale(unit, unit);
                stroke.setAlpha(WeatherMotion.lightningOn(now) ? 255 : 90);
                canvas.drawLines(BOLT, stroke);
                stroke.setAlpha(255);
                break;
            default:
                canvas.translate(pad + sway, pad);
                cloud.draw(canvas);
                break;
        }
        canvas.restoreToCount(save);
    }

    private static float[] rays() {
        float[] lines = new float[32];
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            lines[4 * i] = 12 + 8 * cos;
            lines[4 * i + 1] = 12 + 8 * sin;
            lines[4 * i + 2] = 12 + 9 * cos;
            lines[4 * i + 3] = 12 + 9 * sin;
        }
        return lines;
    }
}
