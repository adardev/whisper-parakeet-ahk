package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.content.res.ColorStateList;
import java.lang.reflect.Proxy;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Route both conversation tabs through WhatsApp's own search screen. */
final class GroupSearch {
    private static int homeSearchId,homePagerId,homeSearchBarId;
    private static final String GROUP_ORIGIN = "nemotron.group.search.origin";
    private static final String SEARCH_HIDE_PENDING = "nemotron.home.search.hide.pending";
    private static final String SEARCH_HIDE_GENERATION = "nemotron.home.search.hide.generation";
    private static final String SEARCH_BINDING = "nemotron.home.search.binding";
    static void initializeIds(android.content.Context context) {
        homeSearchId=context.getResources().getIdentifier("menuitem_search","id",context.getPackageName());
        homePagerId=context.getResources().getIdentifier("pager","id",context.getPackageName());
        homeSearchBarId=context.getResources().getIdentifier("my_search_bar","id",context.getPackageName());
    }
    static boolean hideHomeSearchBar(View view) {
        if (!NativePages.enabled || homeSearchBarId==0 || view.getId()!=homeSearchBarId) return false;
        android.content.Context context=view.getContext();
        while (context instanceof android.content.ContextWrapper && !(context instanceof Activity)) {
            android.content.Context next=((android.content.ContextWrapper)context).getBaseContext();
            if (next==null || next==context) return false;
            context=next;
        }
        return context instanceof Activity && "com.whatsapp.home.ui.HomeActivity".equals(context.getClass().getName());
    }
    static boolean duplicateHomeSearch(View view) {
        if (!NativePages.enabled || homeSearchId==0 || view.getId()!=homeSearchId || homePagerId==0) return false;
        View pager=view.getRootView().findViewById(homePagerId);
        if (pager==null || !"com.whatsapp.home.ui.TabsPager".equals(pager.getClass().getName())) return false;
        try {
            int position=(Integer)XposedHelpers.callMethod(pager,"getCurrentItem");
            // The stable toolbar action below replaces this native view on both
            // conversation pages. Letting WhatsApp toggle its native copy during
            // a swipe makes the magnifier blink even while our action is present.
            return position==0 || position==1;
        }
        catch (RuntimeException ignored) { return false; }
    }
    static void suppressDuplicateHomeSearch(View view) {
        if (duplicateHomeSearch(view) && view.getVisibility()!=View.GONE) view.setVisibility(View.GONE);
    }
    static void installFilterHooks(ClassLoader loader) {
        Class<?> controller = XposedHelpers.findClass("X.1Kl",loader);
        Class<?> providerType = XposedHelpers.findClass("X.1Kg",loader);
        Class<?> filterType = XposedHelpers.findClass("X.1b3",loader);
        Class<?> home = XposedHelpers.findClass("com.whatsapp.home.ui.HomeActivity",loader);
        for (String method : new String[]{"Czb","onSearchRequested"}) {
            XposedHelpers.findAndHookMethod(home,method,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!NativePages.enabled) return;
                    Object provider=XposedHelpers.getObjectField(p.thisObject,"A1w");
                    Object search=XposedHelpers.callMethod(provider,"get");
                    XposedHelpers.setAdditionalInstanceField(search,GROUP_ORIGIN,XposedHelpers.getIntField(p.thisObject,"A01")==NativePages.GROUPS);
                }
            });
        }
        XposedBridge.hookAllConstructors(controller,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Object original = XposedHelpers.getObjectField(p.thisObject,"A0b");
                Object searchTab = Proxy.newProxyInstance(loader,new Class<?>[]{providerType},(proxy,method,args) -> {
                    Object result = method.invoke(original,args);
                    // This provider belongs only to the native search controller.
                    // Its conversation search path accepts ID 200, while the real
                    // pager and selected fragment retain the Groups ID 600.
                    if (NativePages.enabled && "get".equals(method.getName()) && Integer.valueOf(NativePages.GROUPS).equals(result))
                        return NativePages.CHATS;
                    return result;
                });
                XposedHelpers.setObjectField(p.thisObject,"A0b",searchTab);
            }
        });
        XposedHelpers.findAndHookMethod(controller,"A0A",filterType,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!NativePages.enabled) return;
                Object provider = XposedHelpers.getObjectField(p.thisObject,"A0Y");
                Object activity = XposedHelpers.callMethod(provider,"get");
                if (!Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(p.thisObject,GROUP_ORIGIN)) &&
                    (activity == null || XposedHelpers.getIntField(activity,"A01") != NativePages.GROUPS)) return;
                p.setResult("GROUP_FILTER".equals(XposedHelpers.getObjectField(p.args[0],"value")));
            }
        });
        XposedHelpers.findAndHookMethod(controller,"A0H",boolean.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!Boolean.TRUE.equals(XposedHelpers.removeAdditionalInstanceField(p.thisObject,GROUP_ORIGIN))) return;
                Object provider=XposedHelpers.getObjectField(p.thisObject,"A0Y");
                Activity activity=(Activity)XposedHelpers.callMethod(provider,"get");
                if (activity == null) return;
                Object search=p.thisObject;
                activity.getWindow().getDecorView().postDelayed(() -> {
                    if (activity.isFinishing() || XposedHelpers.getIntField(activity,"A01")!=NativePages.CHATS || Boolean.TRUE.equals(XposedHelpers.callMethod(search,"A0I"))) return;
                    Object pager=XposedHelpers.getObjectField(activity,"A0G");
                    if (pager!=null) XposedHelpers.callMethod(pager,"A0L",1,true);
                },250);
            }
        });
    }

    static void register(Object fragment,View root) {
        int id = root.getResources().getIdentifier("search_text","id",root.getContext().getPackageName());
        View search = root.findViewById(id);
        if (!(search instanceof TextView)) return;
        Activity activity = (Activity)XposedHelpers.callMethod(fragment,"requireActivity");
        ((TextView)search).setText("Search group chats");
        View.OnClickListener open = view -> XposedHelpers.callMethod(activity,"Czb");
        search.setOnClickListener(open);
        if (search.getParent() instanceof ViewGroup) {
            View parent = (View)search.getParent();
            parent.setContentDescription("Search group chats");
            parent.setOnClickListener(open);
        }
    }

    static void bindToolbar(Activity activity,View root) {
        if (Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(root,SEARCH_BINDING))) return;
        XposedHelpers.setAdditionalInstanceField(root,SEARCH_BINDING,true);
        try { bindToolbarOnce(activity,root); }
        finally { XposedHelpers.setAdditionalInstanceField(root,SEARCH_BINDING,false); }
    }

    private static void bindToolbarOnce(Activity activity,View root) {
        int selected=selectedPage(activity,root);
        bindSearchAction(activity,root,selected);
        if (selected != NativePages.GROUPS) return;
        int searchId = root.getResources().getIdentifier("search_text","id",activity.getPackageName());
        Object page = XposedHelpers.callMethod(activity,"A4q");
        View pageRoot = page == null || NativePages.role(page)!=NativePages.GROUPS ? null : (View)XposedHelpers.callMethod(page,"getView");
        View search = pageRoot == null ? null : pageRoot.findViewById(searchId);
        if (search instanceof TextView && !(search instanceof android.widget.EditText) && search.isShown()) {
            TextView label = (TextView)search;
            if (!"Search group chats".contentEquals(label.getText())) label.setText("Search group chats");
            if (XposedHelpers.getAdditionalInstanceField(search,"nemotron.native.group.search") == null) {
                XposedHelpers.setAdditionalInstanceField(search,"nemotron.native.group.search",true);
                View.OnClickListener click = v -> XposedHelpers.callMethod(activity,"Czb");
                search.setOnClickListener(click);
                if (search.getParent() instanceof ViewGroup) ((View)search.getParent()).setOnClickListener(click);
            }
        }
        int id = root.getResources().getIdentifier("menuitem_search","id",activity.getPackageName());
        View icon = root.findViewById(id);
        if (icon != null && icon.getVisibility() != View.GONE) icon.setVisibility(View.GONE);
    }

    private static void bindSearchAction(Activity activity,View root,int selected) {
        int overflowId=activity.getResources().getIdentifier("menuitem_overflow","id",activity.getPackageName());
        View overflow=overflowId==0?null:root.findViewById(overflowId);
        if (overflow==null || !(overflow.getParent() instanceof ViewGroup)) return;
        ViewGroup menu=(ViewGroup)overflow.getParent();
        View existing=menu.findViewWithTag("nemotron.home.search.action");
        boolean visible=selected==NativePages.CHATS || selected==NativePages.GROUPS;
        if (!visible) {
            if (existing!=null) scheduleSearchHide(activity,root,existing);
            return;
        }
        ImageButton button;
        if (existing instanceof ImageButton) button=(ImageButton)existing;
        else {
            button=new ImageButton(activity);
            button.setTag("nemotron.home.search.action");
            button.setId(View.generateViewId());
            int icon=activity.getResources().getIdentifier("abc_ic_search_api_material","drawable",activity.getPackageName());
            if (icon==0) icon=android.R.drawable.ic_menu_search;
            button.setImageResource(icon);
            button.setImageTintList(ColorStateList.valueOf(0xfff7f8fa));
            android.util.TypedValue background=new android.util.TypedValue();
            if (activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,background,true) && background.resourceId!=0)
                button.setBackgroundResource(background.resourceId);
            else button.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            button.setOnClickListener(v -> XposedHelpers.callMethod(activity,"Czb"));
            int size=Math.round(48*activity.getResources().getDisplayMetrics().density);
            int index=menu.indexOfChild(overflow);
            menu.addView(button,Math.max(0,index),new LinearLayout.LayoutParams(size,size));
        }
        String label=selected==NativePages.GROUPS?"Search group chats":"Search";
        button.setContentDescription(label);
        button.setTooltipText(label);
        cancelSearchHide(button);
        if (button.getVisibility()!=View.VISIBLE) button.setVisibility(View.VISIBLE);
    }

    static void onToolbarChildAdded(View child) {
        if (child==null) return;
        android.content.Context context=child.getContext();
        while (context instanceof android.content.ContextWrapper && !(context instanceof Activity)) {
            android.content.Context base=((android.content.ContextWrapper)context).getBaseContext();
            if (base==null || base==context) return;
            context=base;
        }
        if (!(context instanceof Activity) || !"com.whatsapp.home.ui.HomeActivity".equals(context.getClass().getName())) return;
        int overflowId=context.getResources().getIdentifier("menuitem_overflow","id",context.getPackageName());
        Object tag=child.getTag();
        if (child.getId()!=homeSearchId && child.getId()!=overflowId && !"nemotron.home.search.action".equals(tag)) return;
        View root=child.getRootView();
        if (root.isAttachedToWindow()) bindToolbar((Activity)context,root);
    }

    private static int selectedPage(Activity activity,View root) {
        try {
            View pager=root.findViewById(homePagerId);
            if (pager!=null && "com.whatsapp.home.ui.TabsPager".equals(pager.getClass().getName())) {
                int position=(Integer)XposedHelpers.callMethod(pager,"getCurrentItem");
                int page=(Integer)XposedHelpers.callMethod(activity,"A4n",position);
                if (page==NativePages.CHATS || page==NativePages.GROUPS || page==NativePages.UPDATES || page==NativePages.YOU)
                    return page;
            }
        } catch (Throwable ignored) { }
        try { return XposedHelpers.getIntField(activity,"A01"); }
        catch (Throwable ignored) { return 0; }
    }

    private static void scheduleSearchHide(Activity activity,View root,View button) {
        if (button.getVisibility()!=View.VISIBLE || Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(button,SEARCH_HIDE_PENDING))) return;
        int generation=0;
        Object old=XposedHelpers.getAdditionalInstanceField(button,SEARCH_HIDE_GENERATION);
        if (old instanceof Integer) generation=(Integer)old;
        generation++;
        XposedHelpers.setAdditionalInstanceField(button,SEARCH_HIDE_GENERATION,generation);
        XposedHelpers.setAdditionalInstanceField(button,SEARCH_HIDE_PENDING,true);
        final int token=generation;
        button.postDelayed(() -> {
            Object current=XposedHelpers.getAdditionalInstanceField(button,SEARCH_HIDE_GENERATION);
            XposedHelpers.setAdditionalInstanceField(button,SEARCH_HIDE_PENDING,false);
            if (!(current instanceof Integer) || (Integer)current!=token || !button.isAttachedToWindow()) return;
            int page=selectedPage(activity,root);
            if (page!=NativePages.CHATS && page!=NativePages.GROUPS && button.getVisibility()!=View.GONE)
                button.setVisibility(View.GONE);
        },500L);
    }

    private static void cancelSearchHide(View button) {
        Object old=XposedHelpers.getAdditionalInstanceField(button,SEARCH_HIDE_GENERATION);
        int generation=old instanceof Integer?(Integer)old:0;
        XposedHelpers.setAdditionalInstanceField(button,SEARCH_HIDE_GENERATION,generation+1);
        XposedHelpers.setAdditionalInstanceField(button,SEARCH_HIDE_PENDING,false);
    }
}
