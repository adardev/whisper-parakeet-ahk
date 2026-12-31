package com.nemotron.whatsapphooks;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.animation.AccelerateDecelerateInterpolator;
import java.util.WeakHashMap;
import de.robv.android.xposed.XposedHelpers;

/** Floating chrome around the native Home toolbar and scrolling conversation pages. */
final class HomeChrome {
    private static final String STATE="nemotron.home.chrome";
    private static final String ROOT_STATE="nemotron.home.current.chrome";
    private static final String LIST_STATE="nemotron.home.list.insets";
    private static final WeakHashMap<View,Boolean> listEntranceMasks=new WeakHashMap<>();

    static boolean listEntranceMasked(View view) { return Boolean.TRUE.equals(listEntranceMasks.get(view)); }

    static void prepareConversationList(View page) {
        View list=page.findViewById(android.R.id.list);
        if (!(list instanceof ViewGroup) || XposedHelpers.getAdditionalInstanceField(list,"nemotron.home.list.entrance")!=null) return;
        XposedHelpers.setAdditionalInstanceField(list,"nemotron.home.list.entrance",true);
        listEntranceMasks.put(list,true);
        list.setAlpha(0f);
        long started=android.os.SystemClock.uptimeMillis();
        list.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            long stableSince;
            int lastGeometry;
            @Override public boolean onPreDraw() {
                if (!listEntranceMasked(list)) {
                    list.getViewTreeObserver().removeOnPreDrawListener(this);
                    return true;
                }
                ViewGroup rows=(ViewGroup)list;
                int count=rows.getChildCount();
                View first=count==0?null:rows.getChildAt(0);
                View last=count==0?null:rows.getChildAt(count-1);
                int itemCount=count;
                try {
                    Object adapter=XposedHelpers.callMethod(list,"getAdapter");
                    if (adapter!=null) itemCount=(Integer)XposedHelpers.callMethod(adapter,"getItemCount");
                } catch (Throwable ignored) { }
                int geometry=java.util.Arrays.hashCode(new int[]{list.getTop(),list.getHeight(),list.getPaddingTop(),count,itemCount,
                        first==null?0:first.getTop(),last==null?0:last.getBottom()});
                long now=android.os.SystemClock.uptimeMillis();
                if (geometry!=lastGeometry) { lastGeometry=geometry; stableSince=now; }
                boolean ready=list.getTop()==0 && list.getHeight()>0 && count>0 &&
                        !Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(list,"nemotron.home.list.anchor.pending"));
                if ((!ready || now-started<120 || now-stableSince<80) && now-started<650) {
                    list.getRootView().postInvalidateOnAnimation();
                    return true;
                }
                list.getViewTreeObserver().removeOnPreDrawListener(this);
                revealConversationList(list);
                return true;
            }
        });
        list.postDelayed(() -> revealConversationList(list),750);
    }

    private static void revealConversationList(View list) {
        if (!listEntranceMasked(list)) return;
        Entry.logStartup("conversation list ready");
        listEntranceMasks.remove(list);
        ValueAnimator animator=ValueAnimator.ofFloat(0f,1f);
        animator.setDuration(160L);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
        animator.addUpdateListener(value -> list.setAlpha((Float)value.getAnimatedValue()));
        animator.start();
    }

    static void apply(View root,int page) {
        View pager=find(root,"pager");
        if (pager!=null) try {
            int index=(Integer)XposedHelpers.callMethod(pager,"getCurrentItem");
            int[] pages={NativePages.CHATS,NativePages.GROUPS,NativePages.UPDATES,NativePages.YOU};
            if (index>=0 && index<pages.length) page=pages[index];
        } catch (Throwable ignored) { }
        Chrome previous=(Chrome)XposedHelpers.getAdditionalInstanceField(root,ROOT_STATE);
        boolean floating=page==NativePages.CHATS || page==NativePages.GROUPS || page==NativePages.UPDATES;
        if (!floating) {
            if (previous!=null) previous.restore();
            XposedHelpers.removeAdditionalInstanceField(root,ROOT_STATE);
            return;
        }
        View header=find(root,"header");
        View toolbar=find(header,"toolbar");
        if (!(toolbar instanceof ViewGroup)) {
            toolbar=find(root,"toolbar");
            if (!(toolbar instanceof ViewGroup)) return;
            header=toolbar;
            int headerId=root.getResources().getIdentifier("header","id",root.getContext().getPackageName());
            while (header.getId()!=headerId && header.getParent() instanceof View) header=(View)header.getParent();
            if (header.getId()!=headerId) return;
        }
        View container=toolbar.getParent() instanceof View?(View)toolbar.getParent():null;
        Chrome chrome=(Chrome)XposedHelpers.getAdditionalInstanceField(toolbar,STATE);
        if (previous!=null && previous!=chrome) previous.restore();
        if (chrome==null || chrome.header!=header || chrome.container!=container) {
            if (chrome!=null) chrome.restore();
            chrome=new Chrome((ViewGroup)toolbar,header,container);
            XposedHelpers.setAdditionalInstanceField(toolbar,STATE,chrome);
        }
        XposedHelpers.setAdditionalInstanceField(root,ROOT_STATE,chrome);
        chrome.apply();
        if (page==NativePages.GROUPS || page==NativePages.UPDATES) {
            View heading=title(toolbar,chrome.actions);
            if (heading instanceof TextView) {
                TextView label=(TextView)heading;
                android.graphics.Typeface bold=android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.BOLD);
                if (!bold.equals(label.getTypeface())) label.setTypeface(bold);
            }
        }
        extendConversationLists(root);
        View updates=find(root,"updates_list");
        if (updates instanceof ViewGroup && ((ViewGroup)updates).getClipToPadding()) ((ViewGroup)updates).setClipToPadding(false);
    }

    private static void extendConversationLists(View view) {
        if (view.getId()==android.R.id.list && view.getParent() instanceof LinearLayout) {
            LinearLayout parent=(LinearLayout)view.getParent();
            View search=find(parent,"my_search_bar");
            if (search!=null && search.getParent()==parent && view.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                extendList(view,parent,search);
                return;
            }
        }
        if (view.getClass().getName().contains("RecyclerView")) return;
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) extendConversationLists(group.getChildAt(i));
        }
    }

    private static void extendList(View list,LinearLayout parent,View search) {
        if (list.getHeight()==0) return;
        LinearLayout.LayoutParams params=(LinearLayout.LayoutParams)list.getLayoutParams();
        int[] original=(int[])XposedHelpers.getAdditionalInstanceField(list,LIST_STATE);
        if (original==null) {
            original=new int[]{params.topMargin,list.getPaddingTop()};
            XposedHelpers.setAdditionalInstanceField(list,LIST_STATE,original);
            if (!list.canScrollVertically(-1)) XposedHelpers.setAdditionalInstanceField(list,"nemotron.home.list.anchor.pending",true);
        }
        // The list itself is already offset on subsequent layouts. Derive the
        // native starting point from the preceding siblings instead of its top.
        int nativeTop=parent.getPaddingTop()+original[0];
        for (int i=0;i<parent.getChildCount();i++) {
            View sibling=parent.getChildAt(i);
            if (sibling==list) break;
            if (sibling.getVisibility()==View.GONE) continue;
            nativeTop+=sibling.getHeight();
            if (sibling.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margin=(ViewGroup.MarginLayoutParams)sibling.getLayoutParams();
                nativeTop+=margin.topMargin+margin.bottomMargin;
            }
        }
        int extension=Math.max(0,nativeTop);
        int margin=original[0]-extension;
        if (params.topMargin!=margin) {
            params.topMargin=margin;
            list.setLayoutParams(params);
        }
        int padding=original[1]+extension;
        if (search.getVisibility()==View.GONE) {
            View toolbar=find(list.getRootView(),"toolbar");
            if (toolbar!=null && toolbar.getHeight()>0) {
                int[] toolbarLocation=new int[2],parentLocation=new int[2];
                toolbar.getLocationOnScreen(toolbarLocation);
                parent.getLocationOnScreen(parentLocation);
                padding=Math.max(padding,toolbarLocation[1]+toolbar.getHeight()-parentLocation[1]-dp(list,4));
            }
        }
        if (list.getPaddingTop()!=padding) list.setPadding(list.getPaddingLeft(),padding,list.getPaddingRight(),list.getPaddingBottom());
        if (list instanceof ViewGroup && ((ViewGroup)list).getClipToPadding()) ((ViewGroup)list).setClipToPadding(false);
        if (list.getTop()==0 && Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(list,"nemotron.home.list.anchor.pending")) &&
                list instanceof ViewGroup && ((ViewGroup)list).getChildCount()>0) {
            XposedHelpers.removeAdditionalInstanceField(list,"nemotron.home.list.anchor.pending");
            try {
                Object manager=XposedHelpers.callMethod(list,"getLayoutManager");
                View first=(View)XposedHelpers.callMethod(manager,"findViewByPosition",0);
                if (first!=null && first.getTop()<padding && Integer.valueOf(0).equals(XposedHelpers.callMethod(list,"getScrollState")))
                    XposedHelpers.callMethod(manager,"scrollToPositionWithOffset",0,0);
            } catch (Throwable ignored) { }
        }
        parent.setClipChildren(false);
        if (parent.getClipToPadding()) parent.setClipToPadding(false);
        clear(search);
        float elevation=Math.max(dp(search,8),list.getZ()+dp(search,4));
        if (search.getZ()<elevation) search.setZ(elevation);
        View inner=search.getVisibility()==View.GONE?null:find(search,"search_bar_inner_layout");
        if (inner!=null) {
            if (android.os.Build.VERSION.SDK_INT>=26 && inner.getDefaultFocusHighlightEnabled()) inner.setDefaultFocusHighlightEnabled(false);
            Drawable opaque=(Drawable)XposedHelpers.getAdditionalInstanceField(inner,"nemotron.home.opaque.search");
            if (opaque==null) {
                GradientDrawable shape=new GradientDrawable();
                shape.setColor(0xff000000);
                shape.setCornerRadius(dp(inner,32));
                shape.setStroke(1,0x1fffffff);
                opaque=new RippleDrawable(ColorStateList.valueOf(0x22ffffff),shape,null);
                XposedHelpers.setAdditionalInstanceField(inner,"nemotron.home.opaque.search",opaque);
            }
            if (inner.getBackground()!=opaque) inner.setBackground(opaque);
            if (inner.getAlpha()!=1f) inner.setAlpha(1f);
        }
    }

    private static View find(View root,String name) {
        if (root==null) return null;
        int id=root.getResources().getIdentifier(name,"id",root.getContext().getPackageName());
        return id==0?null:root.findViewById(id);
    }

    private static int dp(View view,int value) { return Math.round(value*view.getResources().getDisplayMetrics().density); }

    private static void clear(View view) {
        if (view!=null && (!(view.getBackground() instanceof ColorDrawable) || ((ColorDrawable)view.getBackground()).getColor()!=Color.TRANSPARENT))
            view.setBackgroundColor(Color.TRANSPARENT);
    }

    private static View title(View view,View menu) {
        if (view==menu || !view.isShown() || view.getWidth()==0) return null;
        if (view instanceof TextView && ((TextView)view).getText().length()>0) return view;
        if (view instanceof ImageView && view.getId()==view.getResources().getIdentifier("toolbar_logo","id",view.getContext().getPackageName())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                View result=title(group.getChildAt(i),menu);
                if (result!=null) return result;
            }
        }
        return null;
    }

    private static final class Chrome extends Drawable {
        final ViewGroup toolbar;
        final View header,container;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint borderPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF bounds=new RectF();
        Drawable nativeBackground,headerBackground,containerBackground;
        float nativeElevation;
        Object nativeDivider;
        View actions;
        float originalActionX;
        boolean active;

        Chrome(ViewGroup toolbar,View header,View container) {
            this.toolbar=toolbar; this.header=header; this.container=container;
            paint.setColor(0xff000000);
            borderPaint.setColor(0x1fffffff);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(1f);
        }

        void apply() {
            if (!active) {
                nativeBackground=toolbar.getBackground();
                headerBackground=header.getBackground();
                containerBackground=container==null?null:container.getBackground();
                nativeElevation=header.getElevation();
                active=true;
            }
            if (toolbar.getBackground()!=this) toolbar.setBackground(this);
            clear(header); clear(container);
            if (header.getElevation()<dp(header,16)) header.setElevation(dp(header,16));
            hideDivider();
            View menu=find(toolbar,"menuitem_overflow");
            while (menu!=null && menu.getParent()!=toolbar && menu.getParent() instanceof View) menu=(View)menu.getParent();
            if (menu!=actions) {
                if (actions!=null) actions.setTranslationX(originalActionX);
                actions=menu;
                originalActionX=actions==null?0f:actions.getTranslationX();
            }
            if (actions!=null && actions.getWidth()>0 && toolbar.getWidth()>0) {
                float target=originalActionX-dp(toolbar,8);
                if (Math.abs(actions.getTranslationX()-target)>0.5f) actions.setTranslationX(target);
            }
        }

        void hideDivider() {
            try {
                Object current=XposedHelpers.callMethod(toolbar,"getDividerVisibility");
                if (!(current instanceof Enum) || "GONE".equals(((Enum<?>)current).name())) return;
                for (Object value:current.getClass().getEnumConstants()) {
                    if ("GONE".equals(((Enum<?>)value).name())) {
                        nativeDivider=current;
                        XposedHelpers.callMethod(toolbar,"setDividerVisibility",value);
                        return;
                    }
                }
            } catch (Throwable ignored) { }
        }

        void restore() {
            if (!active) return;
            if (toolbar.getBackground()==this) toolbar.setBackground(nativeBackground);
            header.setBackground(headerBackground);
            if (container!=null) container.setBackground(containerBackground);
            header.setElevation(nativeElevation);
            if (actions!=null) actions.setTranslationX(originalActionX);
            if (nativeDivider!=null) try { XposedHelpers.callMethod(toolbar,"setDividerVisibility",nativeDivider); } catch (Throwable ignored) { }
            actions=null; originalActionX=0f; nativeDivider=null; active=false;
        }

        @Override public void draw(Canvas canvas) {
            if (!active || toolbar.getHeight()==0) return;
            float inset=dp(toolbar,4),height=toolbar.getHeight()-2*inset;
            float edge=dp(toolbar,5),right=toolbar.getWidth()-edge;
            if (actions!=null && actions.isShown() && actions.getWidth()>0) {
                View overflow=find(actions,"menuitem_overflow");
                float width=height+Math.max(0,actions.getWidth()-(overflow==null?height:overflow.getWidth()));
                pill(canvas,right-width,right,inset,height);
                right-=width+dp(toolbar,6);
            }
            View title=title(toolbar,actions);
            if (title==null) return;
            int[] origin=new int[2],position=new int[2]; toolbar.getLocationOnScreen(origin); title.getLocationOnScreen(position);
            float end=position[0]-origin[0]+title.getWidth();
            if (title instanceof ImageView) {
                ImageView image=(ImageView)title;
                Drawable drawable=image.getDrawable();
                if (drawable!=null) {
                    RectF glyph=new RectF(drawable.getBounds());
                    image.getImageMatrix().mapRect(glyph);
                    end=position[0]-origin[0]+image.getPaddingLeft()+glyph.right;
                }
            } else if (title instanceof TextView) {
                TextView text=(TextView)title;
                if (text.getLayout()!=null && text.getLayout().getLineCount()>0)
                    end=position[0]-origin[0]+text.getTotalPaddingLeft()+text.getLayout().getLineWidth(0);
            }
            pill(canvas,edge,Math.min(right,end+dp(toolbar,12)),inset,height);
        }

        private void pill(Canvas canvas,float left,float right,float top,float height) {
            if (right<=left || height<=0) return;
            bounds.set(left,top,right,top+height);
            canvas.drawRoundRect(bounds,height/2f,height/2f,paint);
            RectF borderBounds=new RectF(bounds);
            borderBounds.inset(0.5f,0.5f);
            canvas.drawRoundRect(borderBounds,height/2f,height/2f,borderPaint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
