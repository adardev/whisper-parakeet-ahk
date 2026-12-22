package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.view.Gravity;
import android.graphics.Typeface;
import java.util.WeakHashMap;
import de.robv.android.xposed.XposedHelpers;

final class FloatingBar {
    private static final WeakHashMap<View, Boolean> configured = new WeakHashMap<>();
    private static final WeakHashMap<View,Runnable> scrollIdle = new WeakHashMap<>();
    private static final WeakHashMap<View,Integer> selectedTabs = new WeakHashMap<>();
    private static final WeakHashMap<View,Boolean> hidden = new WeakHashMap<>();
    private static final WeakHashMap<View,Boolean> keyboardHidden = new WeakHashMap<>();
    private static final WeakHashMap<View,android.animation.ValueAnimator> hideAnimations = new WeakHashMap<>();
    private static final WeakHashMap<View,Boolean> compact = new WeakHashMap<>();
    private static final WeakHashMap<View,android.animation.ValueAnimator> scrollAnimations = new WeakHashMap<>();
    private static final WeakHashMap<View,android.animation.ValueAnimator> alignAnimations = new WeakHashMap<>();
    private static final WeakHashMap<View,android.animation.ValueAnimator> entranceAnimations = new WeakHashMap<>();
    private static final WeakHashMap<View,Boolean> entranceMasked = new WeakHashMap<>();
    private static final WeakHashMap<View,Float> fabPresence = new WeakHashMap<>();
    private static final WeakHashMap<View,Boolean> fabTargets = new WeakHashMap<>();
    private static final WeakHashMap<View,Float> desiredFabScale = new WeakHashMap<>();
    private static final WeakHashMap<View,Float> desiredFabX = new WeakHashMap<>();
    private static final WeakHashMap<View,Float> desiredFabY = new WeakHashMap<>();
    private static final WeakHashMap<View,View[]> navTargets = new WeakHashMap<>();
    private static final WeakHashMap<Activity,Integer> pressedTab = new WeakHashMap<>();
    private static final WeakHashMap<View,TextView> chatBadges = new WeakHashMap<>();
    private static final WeakHashMap<View, TextView> groupBadges = new WeakHashMap<>();
    private static final WeakHashMap<View, TextView> sectionTitles = new WeakHashMap<>();
    private static final WeakHashMap<View,Integer> conversationPageRoles = new WeakHashMap<>();
    private static int dp(Activity a, int value) { return Math.round(value * a.getResources().getDisplayMetrics().density); }
    static void install(Activity a, View root) {
        int id = a.getResources().getIdentifier("bottom_nav", "id", a.getPackageName());
        View view = root.findViewById(id);
        if (!(view instanceof ViewGroup)) return;
        ViewGroup nav = (ViewGroup)view;
        if (nav.getChildCount() == 0 || !(nav.getChildAt(0) instanceof ViewGroup)) return;
        ViewGroup menu = (ViewGroup)nav.getChildAt(0);
        View chats = null, groups = null, updates = null, you = null, calls = null;
        for (int i=0;i<menu.getChildCount();i++) {
            View item = menu.getChildAt(i);
            if (hasLabel(item,"Chats")) chats = item;
            else if (hasLabel(item,"Groups") || hasLabel(item,"Communities")) groups = item;
            else if (hasLabel(item,"Updates")) updates = item;
            else if (hasLabel(item,"You")) you = item;
            else if (hasLabel(item,"Calls")) calls = item;
        }
        if (chats == null || groups == null || updates == null || you == null) return;
        if (calls != null) calls.setVisibility(View.GONE);
        hideNativeBadge(chats);
        rename(groups);
        installGroupIcon(a,groups);
        if (!"Groups".contentEquals(groups.getContentDescription() == null ? "" : groups.getContentDescription())) groups.setContentDescription("Groups");
        int selected = XposedHelpers.getIntField(a, "A01");
        setSectionTitle(root, selected == NativePages.GROUPS ? "Groups" : "WhatsApp");
        GroupSearch.bindToolbar(a, root);
        HomeChrome.apply(root,selected);
        updateChatBadge(a, root, chats);
        updateGroupBadge(a, root, groups);
        alignUpdatesBadge(a,updates);
        hideFilters(root);
        int dividerId = a.getResources().getIdentifier("bottom_nav_divider", "id", a.getPackageName());
        View divider = root.findViewById(dividerId);
        if (divider != null && divider.getVisibility() != View.GONE) divider.setVisibility(View.GONE);
        int fabId = a.getResources().getIdentifier("fab", "id", a.getPackageName());
        View fab = root.findViewById(fabId);
        if (fab != null && XposedHelpers.getAdditionalInstanceField(fab,"nemotron.fab.layout") == null) {
            XposedHelpers.setAdditionalInstanceField(fab,"nemotron.fab.layout",true);
            fab.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                if (configured.containsKey(nav)) alignCluster(nav,v,!Integer.valueOf(NativePages.YOU).equals(selectedTabs.get(nav)));
            });
        }
        Integer previous = selectedTabs.put(nav,selected);
        if (previous != null && previous != selected) {
            cancelIdle(nav);
            if (Boolean.TRUE.equals(hidden.get(nav))) animateHidden(nav,false);
            if (Boolean.TRUE.equals(compact.get(nav))) animateCompact(nav,false);
        }
        if (configured.containsKey(nav)) {
            updateKeyboard(nav,fab,root);
            alignCluster(nav, fab, selected != NativePages.YOU);
        }
        if (configured.containsKey(nav)) return;
        configured.put(nav, true);
        entranceMasked.put(nav,true);
        nav.setAlpha(0f);
        if (fab!=null) { entranceMasked.put(fab,true); fab.setAlpha(0f); }
        groups.setTooltipText("Groups"); groups.setOnLongClickListener(v -> true);
        View[] ordered = {chats, groups, updates, you}; navTargets.put(nav,ordered);
        String[] labels = {"Chats", "Groups", "Updates", "You"};
        for (int i=0;i<ordered.length;i++) { ordered[i].setContentDescription(labels[i]); ordered[i].setTooltipText(labels[i]); iconOnly(a,ordered[i]); }
        for (int i=0;i<ordered.length;i++) {
            if (menu.getChildAt(i) == ordered[i]) continue;
            ViewGroup.LayoutParams lp = ordered[i].getLayoutParams();
            menu.removeView(ordered[i]); menu.addView(ordered[i],i,lp);
        }
        GradientDrawable bg = new GradientDrawable(); bg.setColor(0xff191b1d); bg.setCornerRadius(dp(a,32));
        nav.setBackground(bg);
        nav.setElevation(dp(a,8));
        nav.setTranslationY(dp(a,24));
        nav.setClipChildren(false); nav.setClipToPadding(false);
        menu.setClipChildren(false); menu.setClipToPadding(false);
        menu.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> spread(nav,menu,ordered));
        nav.post(() -> { spread(nav,menu,ordered); updateKeyboard(nav,fab,root); alignCluster(nav,fab,selected != NativePages.YOU); });
        if (nav.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams)nav.getLayoutParams();
            p.leftMargin = dp(a,14); p.rightMargin = dp(a,62); p.bottomMargin = dp(a,10); p.height = dp(a,54);
            nav.setLayoutParams(p);
        }
        if (nav.getParent() instanceof View) ((View)nav.getParent()).setBackgroundColor(Color.TRANSPARENT);
        View container = (View) nav.getParent();
        if (container instanceof ViewGroup) { ((ViewGroup)container).setClipChildren(false); ((ViewGroup)container).setClipToPadding(false); }
        if (container.getParent() instanceof ViewGroup) {
            ViewGroup outer = (ViewGroup)container.getParent();
            outer.setClipChildren(false); outer.setClipToPadding(false);
            if (outer.getParent() instanceof ViewGroup) {
                ViewGroup host = (ViewGroup)outer.getParent();
                host.setClipChildren(false); host.setClipToPadding(false);
                outer.setTranslationY(0);
                if (outer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams op = (ViewGroup.MarginLayoutParams)outer.getLayoutParams();
                    op.topMargin = -dp(a,90); outer.setLayoutParams(op);
                }
                for (int i=0;i<host.getChildCount();i++) {
                    View child = host.getChildAt(i);
                    if (child != outer && child.getId() == android.R.id.content && child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams cp = (ViewGroup.MarginLayoutParams) child.getLayoutParams();
                        cp.height = ViewGroup.LayoutParams.MATCH_PARENT; cp.bottomMargin = 0;
                        if (cp instanceof LinearLayout.LayoutParams) ((LinearLayout.LayoutParams)cp).weight = 0;
                        child.setLayoutParams(cp);
                    }
                }
            }
        }
        View profileItem=you;
        nav.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            final long started=android.os.SystemClock.uptimeMillis();
            long readySince;
            View maskedFab=fab;
            @Override public boolean onPreDraw() {
                if (nav.getWidth()==0 || nav.getHeight()==0) return true;
                View currentFab=root.findViewById(fabId);
                if (maskedFab!=currentFab) {
                    if (maskedFab!=null) entranceMasked.remove(maskedFab);
                    maskedFab=currentFab;
                }
                if (currentFab!=null) { entranceMasked.put(currentFab,true); if (currentFab.getAlpha()!=0f) currentFab.setAlpha(0f); }
                View profile=profileItem.findViewById(a.getResources().getIdentifier("navigation_bar_item_icon_view","id",a.getPackageName()));
                boolean profileReady=profile instanceof android.widget.ImageView && ((android.widget.ImageView)profile).getDrawable()!=null;
                boolean fabReady=Integer.valueOf(NativePages.YOU).equals(selectedTabs.get(nav)) ||
                        (currentFab!=null && currentFab.isShown() && currentFab.getWidth()>0 && currentFab.getHeight()>0);
                long now=android.os.SystemClock.uptimeMillis();
                if (profileReady && fabReady) { if (readySince==0) readySince=now; }
                else readySince=0;
                if ((readySince==0 || now-readySince<220) && now-started<1400) {
                    nav.postInvalidateOnAnimation();
                    return true;
                }
                nav.getViewTreeObserver().removeOnPreDrawListener(this);
                entranceMasked.remove(nav);
                if (currentFab!=null) entranceMasked.remove(currentFab);
                startEntrance(nav,currentFab,root);
                return true;
            }
        });
    }
    static boolean entranceMasked(View view) { return Boolean.TRUE.equals(entranceMasked.get(view)); }
    private static void startEntrance(View nav,View fab,View root) {
        updateKeyboard(nav,fab,root);
        if (Boolean.TRUE.equals(keyboardHidden.get(nav))) return;
        float density=nav.getResources().getDisplayMetrics().density;
        float base=24*density;
        nav.setPivotX(nav.getWidth()/2f); nav.setPivotY(nav.getHeight());
        android.animation.ValueAnimator animator=android.animation.ValueAnimator.ofFloat(0f,1f);
        entranceAnimations.put(nav,animator);
        animator.setDuration(320);
        animator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f));
        animator.addUpdateListener(value -> {
            float fraction=(Float)value.getAnimatedValue();
            float scale=0.94f+0.06f*fraction;
            nav.setAlpha(fraction); nav.setScaleX(scale); nav.setScaleY(scale);
            nav.setTranslationY(base+10*density*(1f-fraction));
            if (fab!=null) fab.setAlpha(fraction);
            layoutCluster(nav,fab,fabPresence.getOrDefault(nav,1f));
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) { entranceAnimations.remove(nav); }
        });
        alignCluster(nav,fab,!Integer.valueOf(NativePages.YOU).equals(selectedTabs.get(nav)));
        animator.start();
    }
    static void onScroll(View recycler,int dy) {
        if (dy == 0 || !recycler.isShown() || !recycler.isAttachedToWindow()) return;
        View root = recycler.getRootView();
        int navId = root.getResources().getIdentifier("bottom_nav","id",root.getContext().getPackageName());
        View nav = root.findViewById(navId);
        if (nav == null || !configured.containsKey(nav) || !nav.isShown() || Boolean.TRUE.equals(keyboardHidden.get(nav)) || entranceAnimations.containsKey(nav)) return;
        boolean you = Integer.valueOf(NativePages.YOU).equals(selectedTabs.get(nav));
        if (you) {
            int id = recycler.getId();
            int settings = root.getResources().getIdentifier("settings_scroll_view","id",root.getContext().getPackageName());
            int nested = root.getResources().getIdentifier("settings_nested_scroll_view","id",root.getContext().getPackageName());
            if (id == View.NO_ID || (id != settings && id != nested)) return;
        } else if (Integer.valueOf(NativePages.UPDATES).equals(selectedTabs.get(nav))) {
            int updates=recycler.getResources().getIdentifier("updates_list","id",recycler.getContext().getPackageName());
            if (recycler.getId()!=updates) return;
        } else if (recycler.getId() != android.R.id.list) return;
        // WhatsApp can reattach its native filter-chip strip while the
        // conversation RecyclerView scrolls. Remove it in the same scroll
        // callback so it cannot flash over the custom Chats/Groups layout.
        hideFilters(root);
        cancelIdle(nav);
        boolean next = dy > 0;
        if (you) {
            if (next != Boolean.TRUE.equals(hidden.get(nav))) animateHidden(nav,next);
        } else if (next != Boolean.TRUE.equals(compact.get(nav))) animateCompact(nav,next);
        if (next) {
            Runnable idle = () -> {
                scrollIdle.remove(nav);
                if (you) animateHidden(nav,false); else animateCompact(nav,false);
            };
            scrollIdle.put(nav,idle);
            nav.postDelayed(idle,1100);
        }
    }
    private static void cancelIdle(View nav) {
        Runnable pending = scrollIdle.remove(nav);
        if (pending != null) nav.removeCallbacks(pending);
    }
    private static void updateKeyboard(View nav,View fab,View root) {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        android.view.WindowInsets insets = root.getRootWindowInsets();
        boolean open = insets != null && insets.isVisible(android.view.WindowInsets.Type.ime());
        boolean previous = Boolean.TRUE.equals(keyboardHidden.get(nav));
        if (open == previous) {
            if (open && fab != null && fab.getAlpha() != 0f) fab.setAlpha(0f);
            return;
        }
        keyboardHidden.put(nav,open);
        cancelIdle(nav);
        android.animation.ValueAnimator entrance=entranceAnimations.remove(nav);
        if (entrance!=null) entrance.cancel();
        android.animation.ValueAnimator fade = hideAnimations.remove(nav);
        if (fade != null) fade.cancel();
        android.animation.ValueAnimator shrink = scrollAnimations.remove(nav);
        if (shrink != null) shrink.cancel();
        hidden.put(nav,false);
        compact.put(nav,false);
        nav.setScaleX(1f); nav.setScaleY(1f);
        float density = nav.getResources().getDisplayMetrics().density;
        nav.setTranslationY(Math.round((open ? 120 : 24)*density));
        nav.setAlpha(open ? 0f : 1f);
        if (fab != null) fab.setAlpha(open ? 0f : 1f);
    }
    private static void animateHidden(View nav,boolean hide) {
        if (Boolean.TRUE.equals(keyboardHidden.get(nav))) return;
        hidden.put(nav,hide);
        android.animation.ValueAnimator prior = hideAnimations.remove(nav);
        if (prior != null) prior.cancel();
        float density = nav.getResources().getDisplayMetrics().density;
        float base = Math.round(24*density);
        float startY = nav.getTranslationY();
        float targetY = hide ? base+nav.getHeight()+Math.round(40*density) : base;
        android.animation.ValueAnimator animation = android.animation.ValueAnimator.ofFloat(nav.getAlpha(),hide ? 0f : 1f);
        hideAnimations.put(nav,animation);
        animation.setDuration(220);
        animation.setInterpolator(new android.view.animation.DecelerateInterpolator());
        animation.addUpdateListener(value -> {
            float fraction = value.getAnimatedFraction();
            nav.setAlpha((Float)value.getAnimatedValue());
            nav.setTranslationY(startY+(targetY-startY)*fraction);
        });
        animation.start();
    }
    private static void animateCompact(View nav,boolean smaller) {
        if (Boolean.TRUE.equals(keyboardHidden.get(nav))) return;
        compact.put(nav,smaller);
        nav.setPivotX(nav.getWidth()/2f);
        nav.setPivotY(nav.getHeight());
        android.animation.ValueAnimator prior = scrollAnimations.get(nav);
        if (prior != null) prior.cancel();
        android.animation.ValueAnimator animation = android.animation.ValueAnimator.ofFloat(nav.getScaleX(),smaller ? 0.86f : 1f);
        scrollAnimations.put(nav,animation);
        animation.setDuration(220);
        animation.setInterpolator(new android.view.animation.DecelerateInterpolator());
        animation.addUpdateListener(value -> {
            float scale = (Float)value.getAnimatedValue();
            nav.setScaleX(scale); nav.setScaleY(scale);
            View root = nav.getRootView();
            View fab = root.findViewById(root.getResources().getIdentifier("fab","id",root.getContext().getPackageName()));
            layoutCluster(nav,fab,fabPresence.getOrDefault(nav,1f));
        });
        animation.start();
    }
    private static void alignCluster(View nav,View fab,boolean showFab) {
        boolean show = showFab && fab != null && fab.isShown();
        float target = show ? 1f : 0f;
        if (!fabTargets.containsKey(nav)) {
            fabTargets.put(nav,show); fabPresence.put(nav,target); layoutCluster(nav,fab,target); return;
        }
        if (Boolean.valueOf(show).equals(fabTargets.get(nav))) {
            layoutCluster(nav,fab,fabPresence.getOrDefault(nav,target)); return;
        }
        fabTargets.put(nav,show);
        android.animation.ValueAnimator prior = alignAnimations.get(nav);
        if (prior != null) prior.cancel();
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(fabPresence.getOrDefault(nav,target),target);
        alignAnimations.put(nav,anim); anim.setDuration(240);
        anim.setInterpolator(new android.view.animation.DecelerateInterpolator());
        anim.addUpdateListener(value -> {
            float fraction = (Float)value.getAnimatedValue(); fabPresence.put(nav,fraction); layoutCluster(nav,fab,fraction);
        });
        anim.start();
    }
    private static void layoutCluster(View nav,View fab,float presence) {
        if (nav.getWidth() == 0) return;
        float density = nav.getResources().getDisplayMetrics().density;
        float size = 44*density*nav.getScaleX();
        float navWidth = nav.getWidth()*nav.getScaleX();
        float gap = 6*density;
        int[] navPos = new int[2], rootPos = new int[2];
        nav.getLocationOnScreen(navPos); nav.getRootView().getLocationOnScreen(rootPos);
        float left = rootPos[0]+(nav.getRootView().getWidth()-navWidth-(gap+size)*presence)/2f;
        float navDx = left-navPos[0];
        if (Math.abs(navDx)>1) nav.setTranslationX(nav.getTranslationX()+navDx);
        if (fab == null || !fab.isShown() || fab.getWidth()==0) return;
        float factor = size/fab.getWidth();
        desiredFabScale.put(fab,factor);
        if (fab instanceof android.widget.ImageView) {
            android.widget.ImageView image = (android.widget.ImageView)fab;
            // Keep the glyph's visual share constant even if the native FAB is
            // remeasured at a different size after an orientation change.
            int padding = Math.max(0,Math.round(fab.getWidth()*(44f-28f)/88f));
            if (image.getPaddingLeft()!=padding || image.getPaddingTop()!=padding || image.getPaddingRight()!=padding || image.getPaddingBottom()!=padding) image.setPadding(padding,padding,padding,padding);
            if (image.getScaleType()!=android.widget.ImageView.ScaleType.MATRIX) image.setScaleType(android.widget.ImageView.ScaleType.MATRIX);
            android.graphics.Matrix matrix=fabIconMatrix(fab);
            if (matrix!=null && !matrix.equals(image.getImageMatrix())) image.setImageMatrix(matrix);
        }
        fab.setPivotX(fab.getWidth()/2f); fab.setPivotY(fab.getHeight()/2f);
        if (Math.abs(fab.getScaleX()-factor)>0.001f) { fab.setScaleX(factor); fab.setScaleY(factor); }
        int[] fabPos = new int[2]; fab.getLocationOnScreen(fabPos);
        float targetX = left+navWidth+gap+size/2f;
        float targetY = navPos[1] + nav.getHeight()*nav.getScaleY()/2f;
        float dx = targetX - (fabPos[0]+size/2f);
        float dy = targetY - (fabPos[1]+size/2f);
        float x=fab.getTranslationX()+dx, y=fab.getTranslationY()+dy;
        desiredFabX.put(fab,x); desiredFabY.put(fab,y);
        if (Math.abs(dx)>1) fab.setTranslationX(x);
        if (Math.abs(dy)>1) fab.setTranslationY(y);
    }
    static void pinFab(View fab) {
        if (!desiredFabScale.containsKey(fab)) return;
        View root = fab.getRootView();
        View nav = root.findViewById(root.getResources().getIdentifier("bottom_nav","id",root.getContext().getPackageName()));
        if (nav == null) return;
        Runnable pending = scrollIdle.remove(nav);
        if (pending != null) nav.removeCallbacks(pending);
        android.animation.ValueAnimator anim = scrollAnimations.remove(nav);
        if (anim != null) anim.cancel();
    }
    static void resume(View root) {
        View nav = root.findViewById(root.getResources().getIdentifier("bottom_nav","id",root.getContext().getPackageName()));
        if (nav == null) return;
        if (Boolean.TRUE.equals(hidden.get(nav))) nav.postDelayed(() -> animateHidden(nav,false),250);
        if (Boolean.TRUE.equals(compact.get(nav))) nav.postDelayed(() -> animateCompact(nav,false),250);
    }
    static Float fabScale(View view) { return desiredFabScale.get(view); }
    static android.graphics.Matrix fabIconMatrix(View view) {
        if (!desiredFabScale.containsKey(view) || !(view instanceof android.widget.ImageView)) return null;
        android.widget.ImageView image=(android.widget.ImageView)view;
        android.graphics.drawable.Drawable drawable=image.getDrawable();
        if (drawable==null || drawable.getIntrinsicWidth()<=0 || drawable.getIntrinsicHeight()<=0) return null;
        int width=image.getWidth()-image.getPaddingLeft()-image.getPaddingRight();
        int height=image.getHeight()-image.getPaddingTop()-image.getPaddingBottom();
        if (width<=0 || height<=0) return null;
        float target=Math.min(Math.min(width,height),view.getWidth()*28f/44f);
        float scale=Math.min(target/drawable.getIntrinsicWidth(),target/drawable.getIntrinsicHeight());
        android.graphics.Matrix matrix=new android.graphics.Matrix();
        matrix.setScale(scale,scale);
        matrix.postTranslate((width-drawable.getIntrinsicWidth()*scale)/2f,(height-drawable.getIntrinsicHeight()*scale)/2f);
        return matrix;
    }
    static Float fabTranslation(View view,String axis) { return "X".equals(axis) ? desiredFabX.get(view) : desiredFabY.get(view); }
    static boolean navTouch(Activity activity,android.view.MotionEvent event) {
        View root = activity.getWindow().getDecorView();
        View nav = root.findViewById(root.getResources().getIdentifier("bottom_nav","id",activity.getPackageName()));
        View[] items = navTargets.get(nav);
        if (items == null || !nav.isShown() || nav.getAlpha() < 0.05f) return false;
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            pressedTab.remove(activity);
            if (!hit(nav,event)) return false;
            int nearest = -1; float distance = Float.MAX_VALUE;
            for(int i=0;i<items.length;i++) {
                int[] xy = new int[2]; items[i].getLocationOnScreen(xy);
                float d = Math.abs(event.getRawX()-(xy[0]+items[i].getWidth()*nav.getScaleX()/2f));
                if(d<distance){ distance=d; nearest=i; }
            }
            pressedTab.put(activity,nearest); return true;
        }
        Integer chosen = pressedTab.get(activity);
        if(chosen==null) return false;
        if(action==android.view.MotionEvent.ACTION_UP || action==android.view.MotionEvent.ACTION_CANCEL) {
            pressedTab.remove(activity);
            if(action==android.view.MotionEvent.ACTION_UP && hit(nav,event)) {
                Object pager = XposedHelpers.getObjectField(activity,"A0G");
                if(pager!=null) XposedHelpers.callMethod(pager,"A0L",chosen,true);
            }
        }
        return true;
    }
    private static boolean hit(View view,android.view.MotionEvent event) {
        int[] xy = new int[2]; view.getLocationOnScreen(xy);
        return event.getRawX()>=xy[0] && event.getRawX()<xy[0]+view.getWidth()*view.getScaleX() && event.getRawY()>=xy[1] && event.getRawY()<xy[1]+view.getHeight()*view.getScaleY();
    }
    private static final WeakHashMap<View,android.graphics.drawable.Drawable> groupIcons = new WeakHashMap<>();
    private static void installGroupIcon(Activity activity,View item) {
        try {
            android.graphics.drawable.Drawable icon = groupIcons.get(item);
            if (icon == null) {
                int outline = activity.getResources().getIdentifier("vec_ic_group_wds","drawable",activity.getPackageName());
                int filled = activity.getResources().getIdentifier("vec_ic_group_wds_filled","drawable",activity.getPackageName());
                if (outline == 0 || filled == 0) return;
                android.graphics.drawable.StateListDrawable selector = new android.graphics.drawable.StateListDrawable();
                int inset = dp(activity,2);
                selector.addState(new int[]{android.R.attr.state_checked},new android.graphics.drawable.InsetDrawable(activity.getDrawable(filled),inset));
                selector.addState(new int[]{android.R.attr.state_selected},new android.graphics.drawable.InsetDrawable(activity.getDrawable(filled),inset));
                selector.addState(new int[]{},new android.graphics.drawable.InsetDrawable(activity.getDrawable(outline),inset));
                groupIcons.put(item,selector);
                icon = selector;
            }
            // Native item handles selected state and icon tint, including animated transitions.
            try {
                if (XposedHelpers.callMethod(item,"getIcon")!=icon) XposedHelpers.callMethod(item,"setIcon",icon);
            } catch (Throwable ignored) { XposedHelpers.callMethod(item,"setIcon",icon); }
        } catch (Throwable ignored) { }
    }
    private static void alignUpdatesBadge(Activity activity,View item) {
        int glyphId = activity.getResources().getIdentifier("navigation_bar_item_icon_view","id",activity.getPackageName());
        int badgeId = activity.getResources().getIdentifier("bottom_nav_indicator_badge","id",activity.getPackageName());
        View glyph = item.findViewById(glyphId), badge = item.findViewById(badgeId);
        if (glyph == null || badge == null || !badge.isShown() || badge.getWidth()==0 || glyph.getWidth()==0) return;
        int[] g = new int[2], b = new int[2];
        glyph.getLocationOnScreen(g); badge.getLocationOnScreen(b);
        // The dot should touch the outside of the status glyph's upper-right edge.
        float x = g[0]+glyph.getWidth()*glyph.getScaleX()-badge.getWidth()/2f-dp(activity,1);
        float y = g[1]-badge.getHeight()/2f+dp(activity,2);
        if (Math.abs(x-b[0])>1) badge.setTranslationX(badge.getTranslationX()+x-b[0]);
        if (Math.abs(y-b[1])>1) badge.setTranslationY(badge.getTranslationY()+y-b[1]);
    }
    private static void iconOnly(Activity a, View item) {
        try { XposedHelpers.callMethod(item,"setLabelVisibilityMode",2); } catch (Throwable ignored) { }
        int labelId = a.getResources().getIdentifier("navigation_bar_item_labels_group", "id", a.getPackageName());
        View labels = item.findViewById(labelId);
        if (labels != null) labels.setVisibility(View.GONE);
        int iconId = a.getResources().getIdentifier("navigation_bar_item_icon_container", "id", a.getPackageName());
        View icon = item.findViewById(iconId);
        View glyph = item.findViewById(a.getResources().getIdentifier("navigation_bar_item_icon_view","id",a.getPackageName()));
        if (glyph != null) {
            float scale = "Groups".contentEquals(item.getContentDescription()) ? 0.96f : 1.12f;
            glyph.setScaleX(scale); glyph.setScaleY(scale);
        }
        if (icon != null) {
            Runnable center = () -> {
                if (item.getHeight() > 0 && icon.getHeight() > 0 && item.getParent() instanceof View) {
                    View menu = (View)item.getParent();
                    if (menu.getParent() instanceof View) {
                        View nav = (View)menu.getParent();
                        float offset = (nav.getHeight()-icon.getHeight())/2f-menu.getTop()-item.getTop()-icon.getTop();
                        icon.setTranslationY(offset);
                    }
                }
            };
            item.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> center.run());
            icon.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> center.run());
            item.post(center);
        }
    }
    private static void spread(ViewGroup nav, ViewGroup menu, View[] items) {
        float extra = Math.max(0, nav.getWidth() - menu.getWidth())/2f;
        for (int i=0;i<items.length;i++) items[i].setTranslationX(extra * (i-1.5f)*0.18f);
    }
    private static boolean hasLabel(View view, String label) {
        if (view instanceof TextView && label.contentEquals(((TextView)view).getText())) return true;
        if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++) if (hasLabel(((ViewGroup)view).getChildAt(i),label)) return true;
        return false;
    }
    private static void hideFilters(View view) {
        inspectAndHideFilters(view);
    }
    private static final class FilterSummary {
        int categories;
        int top = Integer.MAX_VALUE;
        int bottom = Integer.MIN_VALUE;
        void add(FilterSummary other) {
            categories |= other.categories;
            top = Math.min(top,other.top);
            bottom = Math.max(bottom,other.bottom);
        }
    }
    private static FilterSummary inspectAndHideFilters(View view) {
        FilterSummary found = new FilterSummary();
        if (view instanceof TextView && view.getVisibility() == View.VISIBLE) {
            String text = ((TextView)view).getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
            int category = 0;
            if ("all".equals(text) || "all chats".equals(text) || "todo".equals(text) || "todos".equals(text)) category = 1;
            else if ("group".equals(text) || "groups".equals(text) || "grupo".equals(text) || "grupos".equals(text)) category = 2;
            else if ("favorite".equals(text) || "favorites".equals(text) || "favorito".equals(text) || "favoritos".equals(text) || "favoritas".equals(text)) category = 4;
            if (category != 0) {
                int[] location = new int[2];
                view.getLocationOnScreen(location);
                int centerY = location[1] + view.getHeight()/2;
                found.categories = category;
                found.top = centerY;
                found.bottom = centerY;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) found.add(inspectAndHideFilters(group.getChildAt(i)));
        }
        boolean swipeReveal = false;
        if (view.getId() != View.NO_ID) try {
            swipeReveal = "conversations_swipe_to_reveal_container".equals(view.getResources().getResourceEntryName(view.getId()));
        } catch (RuntimeException ignored) { }
        boolean filterStrip = view instanceof ViewGroup && found.categories == 7
            && found.bottom-found.top <= Math.round(view.getResources().getDisplayMetrics().density*36f);
        if (filterStrip || swipeReveal) {
            if (view.getVisibility() != View.GONE) view.setVisibility(View.GONE);
            ViewGroup.LayoutParams lp = view.getLayoutParams();
            if (lp != null && lp.height != 0) { lp.height=0; view.setLayoutParams(lp); }
            return new FilterSummary();
        }
        return found;
    }
    private static void rename(View v) {
        if (v instanceof TextView && ((TextView)v).getText().toString().startsWith("Communit")) ((TextView)v).setText("Groups");
        if (v instanceof ViewGroup) for (int i=0;i<((ViewGroup)v).getChildCount();i++) rename(((ViewGroup)v).getChildAt(i));
    }
    private static void setSectionTitle(View view, String title) {
        if (!(view instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup)view;
        int logoId = view.getResources().getIdentifier("toolbar_logo", "id", view.getContext().getPackageName());
        View logo = root.findViewById(logoId);
        if (logo instanceof android.widget.ImageView && logo.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup)logo.getParent();
            TextView label = sectionTitles.get(logo);
            if ("Groups".equals(title)) {
                if (label == null) {
                    label = new TextView(view.getContext()); label.setTextSize(22); label.setTextColor(Color.WHITE);
                    label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); label.setGravity(Gravity.CENTER_VERTICAL);
                    ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
                    parent.addView(label, lp); sectionTitles.put(logo, label);
                }
                if (!title.contentEquals(label.getText())) label.setText(title); if (label.getVisibility() != View.VISIBLE) label.setVisibility(View.VISIBLE); if (logo.getVisibility() != View.GONE) logo.setVisibility(View.GONE);
            } else {
                if (label != null && label.getVisibility() == View.VISIBLE) logo.setVisibility(View.VISIBLE);
                if (label != null) label.setVisibility(View.GONE);
            }
        }

    }
    private static void updateGroupBadge(Activity a, View root, View groups) {
        TextView badge = groupBadges.get(groups);
        if (badge == null) {
            View icon = groups.findViewById(a.getResources().getIdentifier("navigation_bar_item_icon_container", "id", a.getPackageName()));
            if (!(icon instanceof FrameLayout)) return;
            badge = new TextView(a); badge.setGravity(Gravity.CENTER); badge.setTextColor(Color.BLACK); badge.setTextSize(11); badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            badge.setMinWidth(dp(a,18)); badge.setMinHeight(dp(a,18)); badge.setPadding(dp(a,4),0,dp(a,4),0);
            GradientDrawable shape = new GradientDrawable(); shape.setShape(GradientDrawable.OVAL); shape.setColor(0xff25d366); badge.setBackground(shape); badge.setElevation(dp(a,3));
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(a,18), Gravity.TOP | Gravity.END);
            ((FrameLayout)icon).addView(badge, bp); badge.setVisibility(View.GONE); groupBadges.put(groups, badge);
        }
        {
            int id = a.getResources().getIdentifier("conversations_row_message_count", "id", a.getPackageName());
            final int[] unreadRows = {0};
            View list = conversationList(root,NativePages.GROUPS);
            if (list==null) return;
            countUnreadRows(list,id,unreadRows);
            if (unreadRows[0] == 0) { if (badge.getVisibility()!=View.GONE) badge.setVisibility(View.GONE); }
            else { String count = unreadRows[0] > 99 ? "99+" : String.valueOf(unreadRows[0]); if (!count.contentEquals(badge.getText())) badge.setText(count); if (badge.getVisibility() != View.VISIBLE) badge.setVisibility(View.VISIBLE); }
        }
    }
    private static void updateChatBadge(Activity a, View root, View chats) {
        TextView badge=chatBadges.get(chats);
        if (badge==null) {
            View icon=chats.findViewById(a.getResources().getIdentifier("navigation_bar_item_icon_container","id",a.getPackageName()));
            if (!(icon instanceof FrameLayout)) return;
            badge=new TextView(a); badge.setGravity(Gravity.CENTER); badge.setTextColor(Color.BLACK); badge.setTextSize(11); badge.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
            badge.setMinWidth(dp(a,18)); badge.setMinHeight(dp(a,18)); badge.setPadding(dp(a,4),0,dp(a,4),0);
            GradientDrawable shape=new GradientDrawable(); shape.setShape(GradientDrawable.OVAL); shape.setColor(0xff25d366); badge.setBackground(shape); badge.setElevation(dp(a,3));
            ((FrameLayout)icon).addView(badge,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(a,18),Gravity.TOP|Gravity.END));
            badge.setVisibility(View.GONE); chatBadges.put(chats,badge);
        }
        int rowId = a.getResources().getIdentifier("conversations_row_message_count", "id", a.getPackageName());
        View list = conversationList(root,NativePages.CHATS);
        if (list==null) return;
        final int[] unreadRows = {0};
        countUnreadRows(list,rowId,unreadRows);
        if (unreadRows[0] == 0) {
            if (badge.getVisibility() != View.GONE) badge.setVisibility(View.GONE);
            return;
        }
        if (badge instanceof TextView) {
            String count = unreadRows[0] > 99 ? "99+" : String.valueOf(unreadRows[0]);
            if (!count.contentEquals(((TextView)badge).getText())) ((TextView)badge).setText(count);
        }
        if (badge.getVisibility() != View.VISIBLE) badge.setVisibility(View.VISIBLE);
    }
    private static void countUnreadRows(View view, int id, int[] count) {
        if (view.getId() == id && view.getVisibility() == View.VISIBLE) {
            CharSequence d = view.getContentDescription();
            if (d != null && d.length() > 0) count[0]++;
        }
        if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++) countUnreadRows(((ViewGroup)view).getChildAt(i), id, count);
    }
    static void registerConversationPage(View page,int role) {
        conversationPageRoles.put(page,role);
    }
    private static View conversationList(View root,int role) {
        for (java.util.Map.Entry<View,Integer> entry:conversationPageRoles.entrySet()) {
            View page=entry.getKey();
            if (page==null || entry.getValue()!=role || !page.isAttachedToWindow() || page.getRootView()!=root.getRootView()) continue;
            View list=page.findViewById(android.R.id.list);
            if (list instanceof ViewGroup && ((ViewGroup)list).getChildCount()>0) return list;
        }
        return null;
    }
    private static void hideNativeBadge(View item) {
        boolean changed=false;
        for (Class<?> type=item.getClass();type!=null;type=type.getSuperclass()) {
            for (java.lang.reflect.Method method:type.getDeclaredMethods()) {
                if (!method.getName().equals("getBadge") || method.getParameterCount()!=0) continue;
                try {
                    method.setAccessible(true);
                    Object badge=method.invoke(item);
                    if (badge!=null) {
                        try { XposedHelpers.callMethod(badge,"setVisible",false,false); }
                        catch (Throwable ignored) { try { XposedHelpers.callMethod(badge,"setVisible",false); } catch (Throwable ignoredAgain) { } }
                        try { XposedHelpers.callMethod(item,"removeBadge"); } catch (Throwable ignored) { }
                        changed=true;
                    }
                } catch (Throwable ignored) { }
            }
            for (java.lang.reflect.Field field:type.getDeclaredFields()) {
                if (!field.getName().toLowerCase().contains("badge")) continue;
                try {
                    field.setAccessible(true);
                    Object badge=field.get(item);
                    if (badge==null) continue;
                    try { XposedHelpers.callMethod(badge,"setVisible",false,false); }
                    catch (Throwable ignored) { try { XposedHelpers.callMethod(badge,"setVisible",false); } catch (Throwable ignoredAgain) { } }
                    try { field.set(item,null); } catch (Throwable ignored) { }
                    changed=true;
                } catch (Throwable ignored) { }
            }
        }
        if (changed) item.invalidate();
    }
}
