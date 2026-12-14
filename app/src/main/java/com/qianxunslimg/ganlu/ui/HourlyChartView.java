package com.qianxunslimg.ganlu.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.Calendar;

/**
 * Clean 24-hour activity bar chart drawn natively on Canvas (zero dependencies).
 */
public class HourlyChartView extends View {
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int[] hourlyCounts = new int[24];
    private int currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);

    public HourlyChartView(Context context) {
        super(context);
        emptyBarPaint.setColor(0xFF1C232E);
        labelPaint.setColor(0xFF6B7C93);
        labelPaint.setTextSize(sp(10f));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        gridPaint.setColor(0xFF1A222D);
        gridPaint.setStrokeWidth(dp(1f));
    }

    public void setData(int[] counts, int highlightHour) {
        this.hourlyCounts = (counts != null && counts.length == 24) ? counts : new int[24];
        this.currentHour = highlightHour;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float labelH = dp(18f);
        float topPad = dp(6f);
        float chartH = h - labelH - topPad;
        if (chartH <= 0) return;

        // Subtle baseline
        canvas.drawLine(0, topPad + chartH, w, topPad + chartH, gridPaint);

        int maxVal = 1;
        for (int c : hourlyCounts) {
            if (c > maxVal) maxVal = c;
        }

        float slotW = w / 24f;
        float barW = Math.max(dp(4f), slotW * 0.56f);
        float radius = barW / 2f;

        barPaint.setShader(new LinearGradient(
                0, topPad, 0, topPad + chartH,
                0xFF22D3EE, 0xFF34D399, Shader.TileMode.CLAMP));

        for (int i = 0; i < 24; i++) {
            float cx = slotW * i + slotW / 2f;
            float left = cx - barW / 2f;
            float right = cx + barW / 2f;
            float bottom = topPad + chartH - dp(2f);

            int val = hourlyCounts[i];
            if (val <= 0) {
                float emptyTop = bottom - dp(4f);
                emptyBarPaint.setColor(i == currentHour ? 0xFF2D3A4B : 0xFF1A212B);
                rect.set(left, emptyTop, right, bottom);
                canvas.drawRoundRect(rect, radius, radius, emptyBarPaint);
            } else {
                float frac = Math.min(1f, val / (float) maxVal);
                float barH = Math.max(dp(8f), (chartH - dp(6f)) * frac);
                rect.set(left, bottom - barH, right, bottom);
                canvas.drawRoundRect(rect, radius, radius, barPaint);
            }

            if (i == 0 || i == 6 || i == 12 || i == 18 || i == 23) {
                String lbl = String.format("%02d", i);
                canvas.drawText(lbl, cx, h - dp(3f), labelPaint);
            }
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }
}
