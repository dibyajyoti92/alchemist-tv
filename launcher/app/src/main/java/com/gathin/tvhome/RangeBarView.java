package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/**
 * weather_line: a day's low-to-high bar on the week's temperature span, iOS style: a faint track, and over it a
 * rounded segment shaded from the low's colour to the high's. The shader is built when the range changes, never
 * per frame.
 */
public final class RangeBarView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float start, end = 1f;
    private int lowColour = 0xFFFFFFFF, highColour = 0xFFFFFFFF;

    public RangeBarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        track.setColor(0x26FFFFFF);
    }

    void setRange(float start, float end, int lowColour, int highColour) {
        this.start = start;
        this.end = end;
        this.lowColour = lowColour;
        this.highColour = highColour;
        shade();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        shade();
    }

    private void shade() {
        float w = getWidth();
        if (w <= 0) return;
        bar.setShader(new LinearGradient(start * w, 0, Math.max(start * w + 1, end * w), 0, lowColour, highColour,
                Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), r = h / 2f;
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, r, r, track);
        rect.set(start * w, 0, Math.max(start * w + h, end * w), h);   // never thinner than a dot
        canvas.drawRoundRect(rect, r, r, bar);
    }
}
