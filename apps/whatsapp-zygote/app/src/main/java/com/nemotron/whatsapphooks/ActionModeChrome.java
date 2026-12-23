package com.nemotron.whatsapphooks;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import java.util.WeakHashMap;
import de.robv.android.xposed.XposedHelpers;

/** Adds the same floating capsules to WhatsApp's native contextual selection bar. */
final class ActionModeChrome {
    private static final WeakHashMap<View, Chrome> attached = new WeakHashMap<>();
    private static final String[] UNDERLYING_TITLES = {
            "toolbar_logo", "conversation_contact_name", "conversation_contact_status", "conversation_contact_subtitle"
    };

    private ActionModeChrome() { }

    static void attached(View view) {
        if (!(view instanceof ViewGroup) || !"action_mode_bar".equals(resourceName(view))) return;
        ViewGroup bar = (ViewGroup)view;
        Chrome chrome = attached.get(view);
        if (chrome == null) {
            chrome = new Chrome(bar);
            attached.put(view, chrome);
            bar.setBackground(chrome);
            bar.setElevation(FloatingCapsule.dp(bar, 8));
            bar.setClipChildren(false);
            bar.setClipToPadding(false);
            Chrome installed = chrome;
            bar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                positionCluster(bar);
                installed.invalidateSelf();
                updateUnderlyingTitle(bar);
            });
        } else if (bar.getBackground() != chrome) {
            bar.setBackground(chrome);
        }
        positionCluster(bar);
        updateUnderlyingTitle(bar);
        chrome.invalidateSelf();
    }

    private static void positionCluster(ViewGroup bar) {
        View close = find(bar, "action_mode_close_button");
        View title = find(bar, "action_bar_title");
        View overflow = find(bar, "menuitem_overflow");
        View menu = directChild(bar, overflow);
        View titleGroup = directChild(bar, title);
        if (close != null) close.setTranslationX(FloatingCapsule.dp(bar, 18));
        if (titleGroup != null) titleGroup.setTranslationX(FloatingCapsule.dp(bar, 18));
        if (menu != null) menu.setTranslationX(-FloatingCapsule.dp(bar, 18));
    }

    private static View directChild(ViewGroup parent, View descendant) {
        if (parent == null || descendant == null) return null;
        View current = descendant;
        while (current.getParent() instanceof View && current.getParent() != parent) {
            current = (View)current.getParent();
        }
        return current.getParent() == parent ? current : null;
    }

    static void visibilityChanged(View view) {
        if (!(view instanceof ViewGroup) || !"action_mode_bar".equals(resourceName(view))) return;
        updateUnderlyingTitle((ViewGroup)view);
    }

    static void detached(View view) {
        if (!(view instanceof ViewGroup) || !"action_mode_bar".equals(resourceName(view))) return;
        restoreUnderlyingTitle((ViewGroup)view);
    }

    private static void updateUnderlyingTitle(ViewGroup bar) {
        if (bar.getVisibility() == View.VISIBLE && bar.getWindowVisibility() == View.VISIBLE) {
            View root = bar.getRootView();
            for (String id : UNDERLYING_TITLES) {
                View title = find(root, id);
                if (title == null || title == bar) continue;
                String key = "nemotron.action.title.visibility." + id;
                Object original = XposedHelpers.getAdditionalInstanceField(title, key);
                if (original == null) XposedHelpers.setAdditionalInstanceField(title, key, title.getVisibility());
                if (title.getVisibility() != View.INVISIBLE) title.setVisibility(View.INVISIBLE);
            }
        } else {
            restoreUnderlyingTitle(bar);
        }
    }

    private static void restoreUnderlyingTitle(ViewGroup bar) {
        View root = bar.getRootView();
        for (String id : UNDERLYING_TITLES) {
            View title = find(root, id);
            if (title == null) continue;
            String key = "nemotron.action.title.visibility." + id;
            Object original = XposedHelpers.getAdditionalInstanceField(title, key);
            if (original instanceof Integer) {
                XposedHelpers.removeAdditionalInstanceField(title, key);
                if (title.getVisibility() != (Integer)original) title.setVisibility((Integer)original);
            }
        }
    }

    private static String resourceName(View view) {
        int id = view.getId();
        if (id == View.NO_ID || id == 0) return "";
        try { return view.getResources().getResourceEntryName(id); }
        catch (RuntimeException ignored) { return ""; }
    }

    private static View find(View root, String name) {
        if (root == null) return null;
        int id = root.getResources().getIdentifier(name, "id", root.getContext().getPackageName());
        return id == 0 ? null : root.findViewById(id);
    }

    private static final class Chrome extends Drawable {
        private final ViewGroup bar;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF left = new RectF();
        private final RectF right = new RectF();

        Chrome(ViewGroup bar) {
            this.bar = bar;
            paint.setColor(0xfa191b1d);
        }

        @Override public void draw(Canvas canvas) {
            View close = find(bar, "action_mode_close_button");
            View title = find(bar, "action_bar_title");
            View overflow = find(bar, "menuitem_overflow");
            if (close == null || title == null || overflow == null || bar.getWidth() == 0 || bar.getHeight() == 0) return;

            float outer = FloatingCapsule.dp(bar, 4);
            float inset = FloatingCapsule.dp(bar, 4);
            float pad = FloatingCapsule.dp(bar, 8);
            float titleRight = localX(title) + title.getWidth();
            float menuLeft = localX(overflow);
            View menu = overflow;
            for (ViewGroup parent = overflow.getParent() instanceof ViewGroup ? (ViewGroup)overflow.getParent() : null;
                 parent != null && parent != bar;
                 parent = parent.getParent() instanceof ViewGroup ? (ViewGroup)parent.getParent() : null) {
                menu = parent;
            }
            menuLeft = Math.min(menuLeft, localX(menu));
            float leftEdge = FloatingCapsule.dp(bar, 12);
            float leftEnd = Math.min(bar.getWidth() - outer, titleRight + pad);
            float rightStart = Math.max(leftEnd + FloatingCapsule.dp(bar, 8), menuLeft - pad);
            float rightEnd = bar.getWidth() - outer;
            float top = inset;
            float bottom = bar.getHeight() - inset;
            if (bottom <= top || leftEnd <= leftEdge || rightEnd <= rightStart) return;
            left.set(leftEdge, top, leftEnd, bottom);
            right.set(rightStart, top, rightEnd, bottom);
            FloatingCapsule.draw(canvas, paint, left);
            FloatingCapsule.draw(canvas, paint, right);
        }

        private float localX(View child) {
            float x = 0;
            View current = child;
            while (current != null && current != bar) {
                x += current.getLeft() + current.getTranslationX();
                if (!(current.getParent() instanceof View)) break;
                current = (View)current.getParent();
            }
            return x;
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
