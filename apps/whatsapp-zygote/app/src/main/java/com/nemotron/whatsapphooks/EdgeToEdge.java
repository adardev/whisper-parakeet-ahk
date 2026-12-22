package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Insets;
import android.os.Build;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;

/** Makes WhatsApp draw beneath transparent system bars while retaining native inset dispatch. */
final class EdgeToEdge {
    private EdgeToEdge() { }

    static void apply(Activity activity) {
        if (activity == null || activity.isFinishing() || !"com.whatsapp".equals(activity.getPackageName())) return;
        try {
            Window window = activity.getWindow();
            if (window == null) return;
            window.setDecorFitsSystemWindows(false);
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setStatusBarContrastEnforced(false);
                window.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams attributes = window.getAttributes();
                if (attributes.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
                    attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    window.setAttributes(attributes);
                }
            }
        } catch (Throwable ignored) { }
    }

    static WindowInsets withoutStatusBarTop(WindowInsets insets) {
        if (insets == null || Build.VERSION.SDK_INT < 30) return insets;
        try {
            Insets status = insets.getInsets(WindowInsets.Type.statusBars());
            Insets stableStatus = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars());
            Insets displayCutout = insets.getInsets(WindowInsets.Type.displayCutout());
            boolean legacyTop = insets.getSystemWindowInsetTop() != 0 || insets.getStableInsetTop() != 0;
            if (status.top == 0 && stableStatus.top == 0 && displayCutout.top == 0 && !legacyTop) return insets;

            WindowInsets.Builder builder = new WindowInsets.Builder(insets);
            builder.setInsets(WindowInsets.Type.statusBars(), Insets.of(status.left, 0, status.right, status.bottom));
            builder.setInsetsIgnoringVisibility(WindowInsets.Type.statusBars(), Insets.of(stableStatus.left, 0, stableStatus.right, stableStatus.bottom));
            builder.setInsets(WindowInsets.Type.displayCutout(), Insets.of(displayCutout.left, 0, displayCutout.right, displayCutout.bottom));
            builder.setSystemWindowInsets(Insets.of(insets.getSystemWindowInsetLeft(), 0,
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom()));
            builder.setStableInsets(Insets.of(insets.getStableInsetLeft(), 0,
                    insets.getStableInsetRight(), insets.getStableInsetBottom()));
            return builder.build();
        } catch (Throwable ignored) { return insets; }
    }
}
