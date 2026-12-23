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
            "toolbar_logo", "conversation_contact_name", "conversation_contact_status", "conversation_contact_subtitle", "conversation_contact_photo"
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
        View menu = findMenuContainer(bar);
        View titleGroup = directChild(bar, title);
        if (close == null || title == null) return;
        float pad = FloatingCapsule.dp(bar, 8), gap = FloatingCapsule.dp(bar, 8);
        float contentLeft = localX(close, bar) + close.getWidth()/2f - FloatingCapsule.dp(bar, 28);
        float contentRight = textRight(title, bar);
        float leftWidth = Math.max(0, contentRight-contentLeft);
        float menuWidth = menu==null ? 0 : menu.getWidth();
        float total = leftWidth + 2*pad + (menu==null ? 0 : gap + menuWidth + 2*pad);
        float outerLeft = Math.max(FloatingCapsule.dp(bar, 8),(bar.getWidth()-total)/2f);
        float desiredContentLeft = outerLeft+pad;
        float leftShift = desiredContentLeft-contentLeft;
        close.setTranslationX(close.getTranslationX()+leftShift);
        if (titleGroup!=null && titleGroup!=close) titleGroup.setTranslationX(titleGroup.getTranslationX()+leftShift);
        if (menu!=null) {
            float desiredMenuLeft = desiredContentLeft+leftWidth+2*pad+gap;
            menu.setTranslationX(menu.getTranslationX()+desiredMenuLeft-localX(menu, bar));
            float gapAfterLayout=localX(menu,bar)-pad-(textRight(title,bar)+pad);
            if (gapAfterLayout<gap) menu.setTranslationX(menu.getTranslationX()+gap-gapAfterLayout);
        }
    }

    private static float localX(View child, ViewGroup root) {
        float x=0;
        View current=child;
        while (current!=null && current!=root) {
            x+=current.getLeft()+current.getTranslationX();
            if (!(current.getParent() instanceof View)) break;
            current=(View)current.getParent();
        }
        return x;
    }

    private static float textRight(View view, ViewGroup root) {
        if (!(view instanceof android.widget.TextView)) return localX(view, root)+view.getWidth();
        android.widget.TextView text=(android.widget.TextView)view;
        android.text.Layout layout=text.getLayout();
        float lineRight=layout!=null && layout.getLineCount()>0 ? layout.getLineRight(0)
                : text.getWidth()-text.getTotalPaddingRight()-text.getTotalPaddingLeft();
        return localX(view, root)+text.getTotalPaddingLeft()+lineRight;
    }

    private static View findMenuContainer(ViewGroup bar) {
        View overflow = find(bar, "menuitem_overflow");
        if (overflow != null) return directChild(bar, overflow);
        for (int i=0;i<bar.getChildCount();i++) {
            View child=bar.getChildAt(i);
            if (child!=find(bar,"action_mode_close_button") && child!=find(bar,"action_bar_title") && containsMenuItem(child)) return child;
        }
        return null;
    }

    private static boolean containsMenuItem(View view) {
        if (resourceName(view).startsWith("menuitem_")) return true;
        if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++) if (containsMenuItem(((ViewGroup)view).getChildAt(i))) return true;
        return false;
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
            View menu = findMenuContainer(bar);
            if (close == null || title == null || bar.getWidth() == 0 || bar.getHeight() == 0) return;

            float outer = FloatingCapsule.dp(bar, 4);
            float inset = FloatingCapsule.dp(bar, 4);
            float pad = FloatingCapsule.dp(bar, 8);
            float leftStart = localX(close) + close.getWidth()/2f - FloatingCapsule.dp(bar, 28);
            float titleRight = textRight(title);
            float leftEdge = Math.max(outer,leftStart-pad);
            float leftEnd = Math.min(bar.getWidth()-outer,titleRight+pad);
            float top = inset;
            float bottom = bar.getHeight() - inset;
            if (bottom <= top || leftEnd <= leftEdge) return;
            left.set(leftEdge, top, leftEnd, bottom);
            FloatingCapsule.draw(canvas, paint, left);
            if (menu!=null && menu.getVisibility()==View.VISIBLE) {
                float rightStart=localX(menu)-pad;
                float rightEnd=Math.min(bar.getWidth()-outer,localX(menu)+menu.getWidth()+pad);
                if (rightEnd>rightStart && rightStart-leftEnd>=0) {
                    right.set(rightStart,top,rightEnd,bottom);
                    FloatingCapsule.draw(canvas,paint,right);
                }
            }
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

        private float textRight(View view) {
            if (!(view instanceof android.widget.TextView)) return localX(view) + view.getWidth();
            android.widget.TextView text = (android.widget.TextView)view;
            android.text.Layout layout = text.getLayout();
            float lineRight = layout != null && layout.getLineCount() > 0
                    ? layout.getLineRight(0)
                    : text.getWidth() - text.getTotalPaddingRight() - text.getTotalPaddingLeft();
            return localX(view) + text.getTotalPaddingLeft() + lineRight;
        }

        private String resourceName(View view) {
            if (view==null || view.getId()==0 || view.getId()==View.NO_ID) return "";
            try { return view.getResources().getResourceEntryName(view.getId()); }
            catch (RuntimeException ignored) { return ""; }
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
