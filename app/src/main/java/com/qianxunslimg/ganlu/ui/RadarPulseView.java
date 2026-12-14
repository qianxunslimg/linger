package com.qianxunslimg.ganlu.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * Minimalist ambient radar/pulse indicator for the Hero status card.
 */
public class RadarPulseView extends View {
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private boolean active = false;
    private float phase = 0f;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!active) return;
            phase += 0.025f;
            if (phase > 1f) phase -= 1f;
            invalidate();
            postDelayed(this, 33L);
        }
    };

    public RadarPulseView(Context context) {
        super(context);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(dp(1.5f));
        corePaint.setStyle(Paint.Style.FILL);
        haloPaint.setStyle(Paint.Style.FILL);
    }

    public void setActive(boolean isActive) {
        if (this.active == isActive) return;
        this.active = isActive;
        removeCallbacks(ticker);
        if (active) {
            post(ticker);
        } else {
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(ticker);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float maxR = Math.min(cx, cy) - dp(2f);

        int baseColor = active ? 0xFF34D399 : 0xFF64748B;

        // Static subtle outer track
        ringPaint.setColor(active ? 0x3334D399 : 0x2264748B);
        canvas.drawCircle(cx, cy, maxR * 0.82f, ringPaint);

        if (active) {
            // Animated expanding wave
            float waveR = maxR * (0.28f + 0.70f * phase);
            int alpha = (int) ((1f - phase) * 140);
            ringPaint.setColor((alpha << 24) | 0x0034D399);
            canvas.drawCircle(cx, cy, waveR, ringPaint);

            // Soft inner glow
            haloPaint.setColor(0x3334D399);
            canvas.drawCircle(cx, cy, maxR * 0.42f, haloPaint);
        }

        corePaint.setColor(baseColor);
        canvas.drawCircle(cx, cy, maxR * 0.22f, corePaint);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
