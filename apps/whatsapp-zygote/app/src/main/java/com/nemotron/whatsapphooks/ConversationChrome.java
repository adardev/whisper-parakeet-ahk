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
import de.robv.android.xposed.XposedHelpers;

/** Keep the real conversation controls and draw their chrome around the native layout. */
final class ConversationChrome {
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
        Chrome chrome = (Chrome)XposedHelpers.getAdditionalInstanceField(toolbar,"nemotron.chrome");
        if (normal) {
            if (chrome == null) {
                chrome = new Chrome((ViewGroup)toolbar,contact);
                XposedHelpers.setAdditionalInstanceField(toolbar,"nemotron.chrome",chrome);
            }
            if (toolbar.getBackground() != chrome) toolbar.setBackground(chrome);
            clear(contact);
            clear(header);
            View nameHolder=find(contact,"conversation_contact_name_holder");
            if (nameHolder==null) nameHolder=contact;
            Integer originalPadding=(Integer)XposedHelpers.getAdditionalInstanceField(nameHolder,"nemotron.name.start.padding");
            if (originalPadding==null) {
                originalPadding=nameHolder.getPaddingStart();
                XposedHelpers.setAdditionalInstanceField(nameHolder,"nemotron.name.start.padding",originalPadding);
            }
            int namePadding=Math.max(0,originalPadding-dp(nameHolder,6));
            if (nameHolder.getPaddingStart()!=namePadding)
                nameHolder.setPaddingRelative(namePadding,nameHolder.getPaddingTop(),nameHolder.getPaddingEnd(),nameHolder.getPaddingBottom());
            alignPills((ViewGroup)toolbar,contact);
            View back = find(toolbar,"whatsapp_toolbar_home");
            if (back != null && back.getVisibility() != View.GONE) back.setVisibility(View.GONE);
            chrome.hideNavigationIcon();
            int inset = dp(toolbar,13);
            if (toolbar.getPaddingStart()!=inset || toolbar.getPaddingEnd()!=inset)
                toolbar.setPaddingRelative(inset,toolbar.getPaddingTop(),inset,toolbar.getPaddingBottom());
            constrainContactText((ViewGroup)toolbar,contact);
            chrome.invalidateSelf();
        } else if (chrome != null && toolbar.getBackground() == chrome) {
            toolbar.setBackground(chrome.original);
            toolbar.setPaddingRelative(chrome.startPadding,toolbar.getPaddingTop(),chrome.endPadding,toolbar.getPaddingBottom());
            chrome.restoreNavigationIcon();
            resetPillPosition(contact);
            resetPillPosition(find(toolbar,"conversation_contact_photo"));
            View actionMenu=findActionMenu((ViewGroup)toolbar);
            resetPillPosition(actionMenu);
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
        View date = find(root,"date_divider_header");
        if (date != null && date.getTranslationY() != top) date.setTranslationY(top);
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
    private static View findActionMenu(ViewGroup toolbar) {
        for (int i=0;i<toolbar.getChildCount();i++) {
            View child=toolbar.getChildAt(i);
            if (child.getClass().getName().contains("ActionMenuView")) return child;
        }
        return null;
    }
    private static float baseTranslation(View view) {
        Object value=XposedHelpers.getAdditionalInstanceField(view,"nemotron.pill.base.translation");
        if (value instanceof Float) return (Float)value;
        float base=view.getTranslationX();
        XposedHelpers.setAdditionalInstanceField(view,"nemotron.pill.base.translation",base);
        return base;
    }
    private static void resetPillPosition(View view) {
        if (view==null) return;
        Object value=XposedHelpers.getAdditionalInstanceField(view,"nemotron.pill.base.translation");
        if (value instanceof Float) view.setTranslationX((Float)value);
    }
    private static void alignPills(ViewGroup toolbar,View contact) {
        if (toolbar.getWidth()==0 || contact.getWidth()==0) return;
        View actions=findActionMenu(toolbar);
        if (actions==null || actions.getWidth()==0) return;
        View photo=find(toolbar,"conversation_contact_photo");
        float contactBase=baseTranslation(contact),photoBase=photo==null?0f:baseTranslation(photo),actionsBase=baseTranslation(actions);
        contact.setTranslationX(contactBase); actions.setTranslationX(actionsBase);
        if (photo!=null) photo.setTranslationX(photoBase);
        int[] origin=new int[2],location=new int[2]; toolbar.getLocationOnScreen(origin);
        contact.getLocationOnScreen(location); float start=location[0]-origin[0];
        float end=start+contact.getWidth();
        if (photo!=null && photo.isShown()) {
            photo.getLocationOnScreen(location);
            start=Math.min(start,location[0]-origin[0]);
            end=Math.max(end,location[0]-origin[0]+photo.getWidth());
        }
        float contentEnd=0;
        for (String name : new String[]{"conversation_contact_name","conversation_contact_status","conversation_contact_subtitle"}) {
            View child=find(contact,name);
            if (!(child instanceof android.widget.TextView) || !child.isShown()) continue;
            android.widget.TextView text=(android.widget.TextView)child;
            android.text.Layout layout=text.getLayout();
            if (layout==null || layout.getLineCount()==0) continue;
            text.getLocationOnScreen(location);
            float width=Math.min(text.getWidth(),layout.getLineWidth(0)+text.getTotalPaddingLeft()+text.getTotalPaddingRight());
            contentEnd=Math.max(contentEnd,location[0]-origin[0]+width+dp(toolbar,8));
        }
        if (contentEnd>start) end=Math.min(end,contentEnd);
        actions.getLocationOnScreen(location);
        float actionStart=location[0]-origin[0]-dp(toolbar,3);
        float currentGap=Math.max(0,actionStart-end);
        if (currentGap<=0) return;
        float leftMargin=start;
        float rightMargin=toolbar.getWidth()-(location[0]-origin[0]+actions.getWidth()+dp(toolbar,3));
        float centerCorrection=(rightMargin-leftMargin)/2f;
        float inward=currentGap/4f;
        float contactShift=inward+centerCorrection;
        contact.setTranslationX(contactBase+contactShift);
        if (photo!=null) photo.setTranslationX(photoBase+contactShift);
        actions.setTranslationX(actionsBase-inward+centerCorrection);
        toolbar.invalidate();
    }
    private static void constrainContactText(ViewGroup toolbar,View contact) {
        int[] position=new int[2];
        contact.getLocationOnScreen(position);
        int right=position[0]+contact.getWidth();
        for (int i=0;i<toolbar.getChildCount();i++) {
            View child=toolbar.getChildAt(i);
            if (child.isShown() && child.getClass().getName().contains("ActionMenuView")) {
                child.getLocationOnScreen(position);
                right=Math.min(right,position[0]-dp(toolbar,6));
            }
        }
        for (String name : new String[]{"conversation_contact_name","conversation_contact_status","conversation_contact_subtitle"}) {
            View child=find(contact,name);
            if (!(child instanceof android.widget.TextView)) continue;
            android.widget.TextView text=(android.widget.TextView)child;
            text.getLocationOnScreen(position);
            int available=Math.max(0,right-position[0]-dp(toolbar,18));
            if (available==0) continue;
            if (text.getMaxWidth()!=available) text.setMaxWidth(available);
            if (text.getEllipsize()!=android.text.TextUtils.TruncateAt.END) text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (text.getMaxLines()!=1) text.setSingleLine(true);
            if (XposedHelpers.getAdditionalInstanceField(text,"nemotron.text.constrained")==null) {
                text.setHorizontallyScrolling(false);
                XposedHelpers.setAdditionalInstanceField(text,"nemotron.text.constrained",true);
            }
        }
    }
    private static void clear(View view) {
        if (view == null || view.getBackground() == null) return;
        if (!(view.getBackground() instanceof ColorDrawable) || ((ColorDrawable)view.getBackground()).getColor() != Color.TRANSPARENT)
            view.setBackgroundColor(Color.TRANSPARENT);
    }

    private static final class Chrome extends Drawable {
        final ViewGroup toolbar;
        final View contact;
        final Drawable original;
        final int startPadding, endPadding;
        Drawable navigationIcon;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF bounds = new RectF();
        Chrome(ViewGroup toolbar,View contact) {
            this.toolbar=toolbar; this.contact=contact; original=toolbar.getBackground();
            startPadding=toolbar.getPaddingStart(); endPadding=toolbar.getPaddingEnd();
            paint.setColor(0xfa191b1d);
        }
        void hideNavigationIcon() {
            try {
                Drawable current=(Drawable)XposedHelpers.callMethod(toolbar,"getNavigationIcon");
                if (current != null) {
                    navigationIcon=current;
                    XposedHelpers.callMethod(toolbar,"setNavigationIcon",new Class<?>[]{Drawable.class},(Object)null);
                }
            } catch (Throwable ignored) { }
        }
        void restoreNavigationIcon() {
            try {
                if (navigationIcon != null && XposedHelpers.callMethod(toolbar,"getNavigationIcon")==null)
                    XposedHelpers.callMethod(toolbar,"setNavigationIcon",new Class<?>[]{Drawable.class},navigationIcon);
            } catch (Throwable ignored) { }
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
            float contentEnd=0;
            for (String name : new String[]{"conversation_contact_name","conversation_contact_status","conversation_contact_subtitle"}) {
                View child=find(contact,name);
                if (!(child instanceof android.widget.TextView) || !child.isShown()) continue;
                android.widget.TextView text=(android.widget.TextView)child;
                android.text.Layout layout=text.getLayout();
                if (layout==null || layout.getLineCount()==0) continue;
                text.getLocationOnScreen(location);
                float width=Math.min(text.getWidth(),layout.getLineWidth(0)+text.getTotalPaddingLeft()+text.getTotalPaddingRight());
                contentEnd=Math.max(contentEnd,location[0]-origin[0]+width+dp(toolbar,8));
            }
            if (contentEnd>start) end=Math.min(end,contentEnd);
            View photo = find(toolbar,"conversation_contact_photo");
            if (photo != null && photo.isShown()) {
                photo.getLocationOnScreen(location);
                start = Math.min(start,location[0]-origin[0]);
                end = Math.max(end,location[0]-origin[0]+photo.getWidth());
            }
            float gap=dp(toolbar,3), outer=dp(toolbar,1);
            if (actions != null) {
                actions.getLocationOnScreen(location);
                float left=location[0]-origin[0], right=left+actions.getWidth();
                if (left>=start) end=Math.min(end,left-gap); else start=Math.max(start,right+gap);
                pill(canvas,Math.max(left-dp(toolbar,3),outer),Math.min(right+dp(toolbar,3),toolbar.getWidth()-outer));
            }
            pill(canvas,Math.max(start-dp(toolbar,5),outer),Math.min(end,toolbar.getWidth()-outer));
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
