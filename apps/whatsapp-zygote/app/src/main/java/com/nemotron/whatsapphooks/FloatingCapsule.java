package com.nemotron.whatsapphooks;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Shared surface and geometry for the floating WhatsApp capsules. */
final class FloatingCapsule {
    static final int SURFACE = 0xff191b1d;

    private FloatingCapsule() { }

    static int dp(View view, float value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable background(Context context, int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(Math.round(radiusDp * context.getResources().getDisplayMetrics().density));
        return drawable;
    }

    static void draw(Canvas canvas, Paint paint, RectF bounds) {
        if (bounds == null || bounds.width() <= 0 || bounds.height() <= 0) return;
        float radius = bounds.height() / 2f;
        canvas.drawRoundRect(bounds, radius, radius, paint);
    }
}
