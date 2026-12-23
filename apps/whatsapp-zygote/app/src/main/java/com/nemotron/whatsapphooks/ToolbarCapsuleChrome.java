package com.nemotron.whatsapphooks;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.WeakHashMap;

/** Reusable floating chrome for WhatsApp's secondary and profile toolbars. */
final class ToolbarCapsuleChrome {
    private static final WeakHashMap<View, Chrome> installed = new WeakHashMap<>();
    private static final String[] TITLE_IDS = {
            "toolbar_profile_name", "toolbar_logo", "toolbar_title", "header_title", "title"
    };
    private static final String[] BACK_IDS = {
            "wds_toolbar_nav_button", "whatsapp_toolbar_home", "toolbar_back_button", "toolbar_back", "actionbar_up"
    };

    private ToolbarCapsuleChrome() { }

    static void attached(View view) {
        if (!(view instanceof ViewGroup)) return;
        String name = resourceName(view);
        boolean profileHeader = "me_tab_header_layout".equals(name);
        if (!profileHeader && !"toolbar".equals(name)) return;
        if (hasAncestor(view, "action_mode_bar")) return;
        boolean profileToolbar = !profileHeader && hasAncestor(view, "me_tab_header_layout");
        if (isConversation(view) || profileToolbar) return;
        if (!profileHeader && !profileToolbar) {
            if (hasBottomNavigation(view.getRootView())) return;
            View candidate=view;
            view.post(() -> {
                if (candidate.isAttachedToWindow() && !hasBottomNavigation(candidate.getRootView()) && !isConversation(candidate)) install(candidate);
            });
            return;
        }

        install(view);
    }

    private static void install(View view) {
        ViewGroup target = (ViewGroup)view;
        Chrome chrome = installed.get(view);
        if (chrome == null) {
            chrome = new Chrome(target);
            installed.put(view, chrome);
            target.setBackground(chrome);
            target.setElevation(FloatingCapsule.dp(target, 8));
            target.setClipChildren(false);
            target.setClipToPadding(false);
            Chrome drawable = chrome;
            target.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                position(target);
                drawable.invalidateSelf();
            });
        } else if (target.getBackground() != chrome) {
            target.setBackground(chrome);
        }
        position(target);
        chrome.invalidateSelf();
        Chrome deferred = chrome;
        target.post(() -> {
            if (installed.get(target) != deferred) return;
            if (target.getBackground() != deferred) target.setBackground(deferred);
            position(target);
            deferred.invalidateSelf();
        });
    }

    private static boolean hasBottomNavigation(View root) {
        return find(root, "bottom_nav") != null;
    }

    private static boolean isConversation(View view) {
        android.content.Context context = view.getContext();
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof android.app.Activity) {
                return "com.whatsapp.Conversation".equals(context.getClass().getName());
            }
            android.content.Context base = ((android.content.ContextWrapper)context).getBaseContext();
            if (base == null || base == context) break;
            context = base;
        }
        return false;
    }

    private static boolean hasAncestor(View view, String name) {
        android.view.ViewParent parent = view.getParent();
        while (parent instanceof View) {
            View ancestor = (View)parent;
            if (name.equals(resourceName(ancestor))) return true;
            parent = ancestor.getParent();
        }
        return false;
    }

    private static void position(ViewGroup target) {
        View title = findTitle(target);
        View back = findBack(target);
        View menu = findMenu(target);
        if (!sharesToolbarBand(target,title,back,menu)) title=null;
        if (title == null && back == null) return;

        float pad = FloatingCapsule.dp(target, 8);
        float gap = FloatingCapsule.dp(target, 8);
        float leftStart = title != null ? textLeft(title, target) : localX(back, target) - FloatingCapsule.dp(target, 28);
        if (back != null && title != null) {
            float iconStart = localX(back, target) + back.getWidth()/2f - FloatingCapsule.dp(target, 28);
            leftStart = Math.min(leftStart, iconStart);
        }
        float leftEnd = title != null ? textRight(title, target) : localX(back, target) + back.getWidth()/2f + FloatingCapsule.dp(target, 28);
        if (leftEnd <= leftStart) return;

        float leftWidth = leftEnd - leftStart;
        float menuLeft = menu == null ? 0 : localX(menu, target);
        float menuWidth = menu == null ? 0 : menu.getWidth();
        float outerWidth = leftWidth + 2*pad + (menu == null ? 0 : gap + menuWidth + 2*pad);
        float outerLeft = Math.max(FloatingCapsule.dp(target, 8), (target.getWidth() - outerWidth)/2f);
        float desiredLeftContent = outerLeft + pad;
        float leftShift = desiredLeftContent - leftStart;

        ArrayList<View> movedLeft = new ArrayList<>(2);
        moveWithDelta(target, back, leftShift, movedLeft);
        moveWithDelta(target, title, leftShift, movedLeft);
        if (menu != null) {
            float desiredMenuLeft = desiredLeftContent + leftWidth + 2*pad + gap;
            menu.setTranslationX(menu.getTranslationX() + desiredMenuLeft - menuLeft);
            float contentEnd = title != null ? textRight(title,target)
                    : localX(back,target) + back.getWidth()/2f + FloatingCapsule.dp(target,28);
            float capsuleGap = localX(menu,target) - pad - (contentEnd + pad);
            if (capsuleGap < gap) menu.setTranslationX(menu.getTranslationX() + gap - capsuleGap);
        }
    }

    private static void moveWithDelta(ViewGroup target, View child, float dx, ArrayList<View> moved) {
        if (child == null) return;
        View direct = directChild(target, child);
        if (direct == null || moved.contains(direct)) return;
        moved.add(direct);
        direct.setTranslationX(direct.getTranslationX() + dx);
    }

    private static void hideExpandedProfileLogo(ViewGroup target) {
        if (!"me_tab_header_layout".equals(resourceName(target))) return;
        View title=find(target,"toolbar_profile_name");
        if (title!=null && title.getVisibility()==View.VISIBLE && title instanceof TextView
                && hasVisibleText(((TextView)title).getText())) return;
        View logo=find(target,"toolbar_logo");
        if (logo!=null && logo.getVisibility()==View.VISIBLE) logo.setVisibility(View.GONE);
    }
    private static View findTitle(ViewGroup target) {
        for (String id : TITLE_IDS) {
            View view = find(target, id);
            if (view instanceof TextView && view.getVisibility() == View.VISIBLE
                    && ((TextView)view).getText() != null && hasVisibleText(((TextView)view).getText())) return view;
        }
        // The expanded You header contains a large profile name much lower down;
        // it is content, not a toolbar title. Only the collapsing toolbar title
        // participates in the top capsule.
        if ("me_tab_header_layout".equals(resourceName(target))) return null;
        return firstText(target, findMenu(target));
    }

    private static boolean hasVisibleText(CharSequence text) {
        if (text == null) return false;
        for (int i=0;i<text.length();) {
            int codePoint=Character.codePointAt(text,i);
            int type=Character.getType(codePoint);
            if (!Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint)
                    && type!=Character.FORMAT && type!=Character.CONTROL) return true;
            i+=Character.charCount(codePoint);
        }
        return false;
    }
    private static View firstText(ViewGroup root, View menu) {
        for (int i=0;i<root.getChildCount();i++) {
            View child=root.getChildAt(i);
            if (child==menu || menu!=null && isDescendant(child,menu)) continue;
            if (child instanceof TextView && child.getVisibility()==View.VISIBLE && ((TextView)child).getText()!=null && hasVisibleText(((TextView)child).getText())) return child;
            if (child instanceof ViewGroup) {
                View candidate=firstText((ViewGroup)child,menu);
                if (candidate!=null) return candidate;
            }
        }
        return null;
    }

    private static View findBack(View root) {
        for (String id : BACK_IDS) {
            View view = find(root, id);
            if (view != null && view.getVisibility() == View.VISIBLE) return view;
        }
        return findByDescription(root, "back");
    }

    private static View findByDescription(View root, String needle) {
        if (root.getContentDescription()!=null && root.getContentDescription().toString().toLowerCase(java.util.Locale.ROOT).contains(needle)) return root;
        if (root instanceof ViewGroup) for (int i=0;i<((ViewGroup)root).getChildCount();i++) {
            View match=findByDescription(((ViewGroup)root).getChildAt(i),needle);
            if (match!=null) return match;
        }
        return null;
    }

    private static View findMenu(ViewGroup root) {
        View item=findMenuItem(root);
        if (item==null) return null;
        View current=item;
        while (current.getParent() instanceof ViewGroup && current.getParent()!=root) {
            ViewGroup parent=(ViewGroup)current.getParent();
            String className=parent.getClass().getName();
            if (className.contains("ActionMenuView") || className.contains("LinearLayoutCompat")) return parent;
            current=parent;
        }
        return directChild(root,item);
    }

    private static View findMenuItem(View view) {
        if (view.getVisibility()!=View.VISIBLE) return null;
        String id=resourceName(view);
        if (id.startsWith("menuitem_")) return view;
        if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++) {
            View match=findMenuItem(((ViewGroup)view).getChildAt(i));
            if (match!=null) return match;
        }
        return null;
    }

    private static boolean isDescendant(View view, View ancestor) {
        android.view.ViewParent parent=view.getParent();
        while (parent instanceof View) {
            if (parent==ancestor) return true;
            parent=((View)parent).getParent();
        }
        return false;
    }

    private static float textLeft(View view, ViewGroup target) {
        if (!(view instanceof TextView)) return localX(view, target);
        TextView text=(TextView)view;
        android.text.Layout layout=text.getLayout();
        float lineLeft=layout!=null && layout.getLineCount()>0 ? layout.getLineLeft(0) : 0;
        return localX(view, target)+text.getTotalPaddingLeft()+lineLeft;
    }

    private static float textRight(View view, ViewGroup target) {
        if (!(view instanceof TextView)) return localX(view, target)+view.getWidth();
        TextView text=(TextView)view;
        android.text.Layout layout=text.getLayout();
        float lineRight=layout!=null && layout.getLineCount()>0 ? layout.getLineRight(0) : text.getWidth()-text.getTotalPaddingRight()-text.getTotalPaddingLeft();
        return localX(view, target)+text.getTotalPaddingLeft()+lineRight;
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

    private static float localY(View child, ViewGroup root) {
        float y=0;
        View current=child;
        while (current!=null && current!=root) {
            y+=current.getTop()+current.getTranslationY();
            if (!(current.getParent() instanceof View)) break;
            current=(View)current.getParent();
        }
        return y;
    }

    private static boolean sharesToolbarBand(ViewGroup target, View title, View back, View menu) {
        View anchor=back!=null ? back : menu;
        if (title==null || anchor==null) return true;
        float titleCenter=localY(title,target)+title.getHeight()/2f;
        float anchorCenter=localY(anchor,target)+anchor.getHeight()/2f;
        return Math.abs(titleCenter-anchorCenter)<=FloatingCapsule.dp(target,80);
    }

    private static View directChild(ViewGroup parent, View descendant) {
        if (parent==null || descendant==null) return null;
        View current=descendant;
        while (current.getParent() instanceof View && current.getParent()!=parent) current=(View)current.getParent();
        return current.getParent()==parent ? current : null;
    }

    private static View find(View root, String name) {
        if (root==null) return null;
        int id=root.getResources().getIdentifier(name,"id",root.getContext().getPackageName());
        return id==0 ? null : root.findViewById(id);
    }

    private static String resourceName(View view) {
        if (view==null || view.getId()==0 || view.getId()==View.NO_ID) return "";
        try { return view.getResources().getResourceEntryName(view.getId()); }
        catch (RuntimeException ignored) { return ""; }
    }

    private static final class Chrome extends Drawable {
        private final ViewGroup target;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF left=new RectF(), right=new RectF();

        Chrome(ViewGroup target) { this.target=target; paint.setColor(FloatingCapsule.SURFACE); }

        @Override public void draw(Canvas canvas) {
            View title=findTitle(target), back=findBack(target), menu=findMenu(target);
            if (!sharesToolbarBand(target,title,back,menu)) title=null;
            if (target.getWidth()==0 || target.getHeight()==0) return;
            float pad=FloatingCapsule.dp(target,8), inset=FloatingCapsule.dp(target,4);
            float bandTop=target.getHeight(), bandBottom=0;
            View[] bandViews={title,back,menu};
            for (View item:bandViews) if (item!=null && item.getVisibility()==View.VISIBLE) {
                bandTop=Math.min(bandTop,localY(item,target));
                bandBottom=Math.max(bandBottom,localY(item,target)+item.getHeight());
            }
            if (bandBottom<=bandTop) return;
            float top=Math.max(inset,bandTop+inset), bottom=Math.min(target.getHeight()-inset,bandBottom-inset);
            if (bottom<=top) return;
            if (title!=null || back!=null) {
                float start=title!=null ? textLeft(title,target) : localX(back,target)+back.getWidth()/2f-FloatingCapsule.dp(target,28);
                if (back!=null && title!=null) start=Math.min(start,localX(back,target)+back.getWidth()/2f-FloatingCapsule.dp(target,28));
                float end=title!=null ? textRight(title,target) : localX(back,target)+back.getWidth()/2f+FloatingCapsule.dp(target,28);
                if (end<=start) return;
                left.set(Math.max(FloatingCapsule.dp(target,4),start-pad),top,end+pad,bottom);
            }
            if (menu!=null && menu.getVisibility()==View.VISIBLE) {
                float menuLeft=localX(menu,target), menuRight=menuLeft+menu.getWidth();
                right.set(menuLeft-pad,top,Math.min(target.getWidth()-FloatingCapsule.dp(target,4),menuRight+pad),bottom);
                if (title==null && back==null || right.left-left.right>0) FloatingCapsule.draw(canvas,paint,right);
            }
            if (title!=null || back!=null) FloatingCapsule.draw(canvas,paint,left);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
