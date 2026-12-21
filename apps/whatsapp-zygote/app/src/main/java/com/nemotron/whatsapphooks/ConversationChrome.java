package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import java.util.WeakHashMap;

/** Keep the real conversation controls and draw their chrome around the native layout. */
final class ConversationChrome {
    private static final WeakHashMap<View, Chrome> bars = new WeakHashMap<>();
    private static final WeakHashMap<View, int[]> listInsets = new WeakHashMap<>();

    static void bind(Activity activity) {
        View root = activity.getWindow().getDecorView();
        if (find(root,"conversation_root_layout") == null) return;
        apply(root);
        if (de.robv.android.xposed.XposedHelpers.getAdditionalInstanceField(root,"nemotron.conversation.chrome") != null) return;
        de.robv.android.xposed.XposedHelpers.setAdditionalInstanceField(root,"nemotron.conversation.chrome",true);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> apply(root));
    }

    private static void apply(View root) {
        View conversation = find(root,"conversation_root_layout");
        View toolbar = find(root,"toolbar");
        View header = find(root,"search_fragment_and_toolbar_holder");
        View contact = find(root,"conversation_contact");
        View list = root.findViewById(android.R.id.list);
        if (conversation == null || !(toolbar instanceof ViewGroup) || header == null || list == null) return;
        boolean normal = contact != null && contact.isShown() && toolbar.isShown();
        Chrome chrome = bars.get(toolbar);
        if (normal) {
            if (chrome == null) {
                chrome = new Chrome((ViewGroup)toolbar,contact);
                bars.put(toolbar,chrome);
            }
            if (toolbar.getBackground() != chrome) toolbar.setBackground(chrome);
            clear(contact);
            clear(header);
            View back = find(contact,"whatsapp_toolbar_home");
            if (back != null && back.getVisibility() != View.GONE) back.setVisibility(View.GONE);
            chrome.invalidateSelf();
        } else if (chrome != null && toolbar.getBackground() == chrome) {
            toolbar.setBackground(chrome.original);
        }

        View footer = find(root,"footer");
        View entry = find(root,"edit_layout");
        View container = find(root,"footer_container");
        View layout = find(root,"conversation_layout");
        clear(layout);
        for (View view : new View[]{footer,container,find(root,"emoji_popup_anchor"),entry}) clear(view);

        int top = 0, bottom = 0;
        // The directly adjacent native body can extend below the toolbar while the
        // original list padding keeps its first message accessible.
        if (header.getParent() == conversation && conversation instanceof LinearLayout) {
            ViewGroup parent = (ViewGroup)conversation;
            int index = parent.indexOfChild(header)+1;
            if (index < parent.getChildCount()) {
                View body = parent.getChildAt(index);
                if (layout != null && ancestorOf(body,layout) && body.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                    top = normal ? toolbar.getHeight() : 0;
                    LinearLayout.LayoutParams params = (LinearLayout.LayoutParams)body.getLayoutParams();
                    if (params.topMargin != -top) { params.topMargin = -top; body.setLayoutParams(params); }
                    if (normal && header.getElevation() < dp(header,16)) header.setElevation(dp(header,16));
                }
            }
        }
        View content = list.getParent() instanceof View ? (View)list.getParent() : null;
        // Extend beneath the composer alone, while preserving space for the keyboard,
        // reply previews, recording controls and additional native footer panels.
        if (content != null && entry != null && container != null && content.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
            RelativeLayout.LayoutParams params = (RelativeLayout.LayoutParams)content.getLayoutParams();
            if (params.getRule(RelativeLayout.ABOVE) == container.getId()) {
                bottom = entry.isShown() ? Math.min(entry.getHeight(),dp(entry,60)) : 0;
                if (params.bottomMargin != -bottom) { params.bottomMargin = -bottom; content.setLayoutParams(params); }
            }
        }
        int[] base = listInsets.get(list);
        if (base == null) {
            base = new int[]{list.getPaddingTop(),list.getPaddingBottom()};
            listInsets.put(list,base);
        }
        if (list.getPaddingTop()!=base[0]+top || list.getPaddingBottom()!=base[1]+bottom)
            list.setPadding(list.getPaddingLeft(),base[0]+top,list.getPaddingRight(),base[1]+bottom);
        if (list instanceof ViewGroup) ((ViewGroup)list).setClipToPadding(false);
    }

    private static boolean ancestorOf(View parent,View child) {
        for (View view=child; view!=null; view=view.getParent() instanceof View ? (View)view.getParent() : null)
            if (view == parent) return true;
        return false;
    }
    private static View find(View root,String name) {
        if (root == null) return null;
        int id = root.getResources().getIdentifier(name,"id",root.getContext().getPackageName());
        return id == 0 ? null : root.findViewById(id);
    }
    private static int dp(View view,int value) { return Math.round(value*view.getResources().getDisplayMetrics().density); }
    private static void clear(View view) {
        if (view == null || view.getBackground() == null) return;
        if (!(view.getBackground() instanceof ColorDrawable) || ((ColorDrawable)view.getBackground()).getColor() != Color.TRANSPARENT)
            view.setBackgroundColor(Color.TRANSPARENT);
    }

    private static final class Chrome extends Drawable {
        final ViewGroup toolbar;
        final View contact;
        final Drawable original;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF bounds = new RectF();
        Chrome(ViewGroup toolbar,View contact) {
            this.toolbar=toolbar; this.contact=contact; original=toolbar.getBackground();
            paint.setColor(0xe6191b1d);
        }
        @Override public void draw(Canvas canvas) {
            View actions = null;
            for (int i=0;i<toolbar.getChildCount();i++) {
                View child=toolbar.getChildAt(i);
                if (child.isShown() && child.getClass().getName().contains("ActionMenuView") && child.getWidth()>0) { actions=child; break; }
            }
            int[] location = new int[2], origin = new int[2];
            toolbar.getLocationOnScreen(origin); contact.getLocationOnScreen(location);
            float start=location[0]-origin[0], end=start+contact.getWidth();
            float gap=dp(toolbar,4), outer=dp(toolbar,5);
            if (actions != null) {
                actions.getLocationOnScreen(location);
                float left=location[0]-origin[0], right=left+actions.getWidth();
                if (left>=start) end=Math.min(end,left-gap); else start=Math.max(start,right+gap);
                pill(canvas,left+gap,right-outer);
            }
            pill(canvas,Math.max(start+outer,outer),Math.min(end-gap,toolbar.getWidth()-outer));
        }
        private void pill(Canvas canvas,float left,float right) {
            float inset=dp(toolbar,4);
            if (right<=left || toolbar.getHeight()<=inset*2) return;
            bounds.set(left,inset,right,toolbar.getHeight()-inset);
            float radius=bounds.height()/2;
            canvas.drawRoundRect(bounds,radius,radius,paint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
