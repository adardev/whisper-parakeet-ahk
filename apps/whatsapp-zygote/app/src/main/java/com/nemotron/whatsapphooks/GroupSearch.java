package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.content.res.ColorStateList;
import java.lang.reflect.Proxy;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Route both conversation tabs through WhatsApp's own search screen. */
final class GroupSearch {
    private static int homeSearchId,homePagerId,homeSearchBarId;
    private static final String HOME_SEARCH_TAG="nemotron.home.search.action";
    private static final String GROUP_ORIGIN = "nemotron.group.search.origin";
    static void initializeIds(android.content.Context context) {
        homeSearchId=context.getResources().getIdentifier("menuitem_search","id",context.getPackageName());
        homePagerId=context.getResources().getIdentifier("pager","id",context.getPackageName());
        homeSearchBarId=context.getResources().getIdentifier("my_search_bar","id",context.getPackageName());
    }
    /** Keep one compact search action across Chats/Groups and route it through WhatsApp. */
    static boolean ensureHomeSearch(View source) {
        if (!NativePages.enabled || source==null) return true;
        android.content.Context context=source.getContext();
        while (context instanceof android.content.ContextWrapper && !(context instanceof Activity)) {
            android.content.Context base=((android.content.ContextWrapper)context).getBaseContext();
            if (base==null || base==context) return true;
            context=base;
        }
        if (!(context instanceof Activity) || !"com.whatsapp.home.ui.HomeActivity".equals(context.getClass().getName())) return true;
        return ensureHomeSearch((Activity)context);
    }
    static boolean ensureHomeSearch(Activity activity) {
        if (!NativePages.enabled || activity==null || !"com.whatsapp.home.ui.HomeActivity".equals(activity.getClass().getName())) return true;
        int page=0;
        try { page=XposedHelpers.getIntField(activity,"A01"); } catch (Throwable ignored) { }
        if (page!=NativePages.CHATS && page!=NativePages.GROUPS) {
            try {
                View pager=activity.getWindow().getDecorView().findViewById(homePagerId);
                if (pager!=null) page=(Integer)XposedHelpers.callMethod(activity,"A4n",XposedHelpers.callMethod(pager,"getCurrentItem"));
            } catch (Throwable ignored) { }
        }
        View decor=activity.getWindow().getDecorView();
        View overflow=decor.findViewById(activity.getResources().getIdentifier("menuitem_overflow","id",activity.getPackageName()));
        if (overflow==null || !(overflow.getParent() instanceof ViewGroup)) return false;
        ViewGroup menu=(ViewGroup)overflow.getParent();
        View action=null;
        for (int i=0;i<menu.getChildCount();i++) if (HOME_SEARCH_TAG.equals(menu.getChildAt(i).getTag())) { action=menu.getChildAt(i); break; }
        View nativeSearch=homeSearchId==0?null:decor.findViewById(homeSearchId);
        if (page!=NativePages.CHATS && page!=NativePages.GROUPS) {
            if (page==0) page=NativePages.CHATS; // WhatsApp's cold-start page is Chats; A01 may not be assigned yet.
        }
        if (page!=NativePages.CHATS && page!=NativePages.GROUPS) {
            if (action!=null) menu.removeView(action);
            if (nativeSearch!=null && nativeSearch.getVisibility()!=View.VISIBLE) nativeSearch.setVisibility(View.VISIBLE);
            return true;
        }
        if (action==null) {
            ImageButton button=new ImageButton(activity);
            button.setTag(HOME_SEARCH_TAG);
            int icon=activity.getResources().getIdentifier("abc_ic_search_api_material","drawable",activity.getPackageName());
            button.setImageResource(icon==0?android.R.drawable.ic_menu_search:icon);
            button.setImageTintList(ColorStateList.valueOf(android.graphics.Color.WHITE));
            button.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            button.setContentDescription(page==NativePages.GROUPS?"Search group chats":"Search");
            button.setTooltipText(page==NativePages.GROUPS?"Search group chats":"Search");
            int size=Math.round(48*activity.getResources().getDisplayMetrics().density);
            int index=menu.indexOfChild(overflow);
            menu.addView(button,Math.max(0,index),new LinearLayout.LayoutParams(size,size));
            button.setOnClickListener(v -> XposedHelpers.callMethod(activity,"Czb"));
            action=button;
        } else {
            String label=page==NativePages.GROUPS?"Search group chats":"Search";
            action.setContentDescription(label);
            action.setTooltipText(label);
        }
        if (nativeSearch!=null && nativeSearch!=action && nativeSearch.getVisibility()!=View.GONE) {
            nativeSearch.setVisibility(View.GONE);
        }
        return true;
    }
    /** HomeActivity can reach onResume before the pager has assigned its first page. */
    static void ensureHomeSearchWhenReady(View source) {
        if (source==null) return;
        android.content.Context context=source.getContext();
        while (context instanceof android.content.ContextWrapper && !(context instanceof Activity)) {
            android.content.Context base=((android.content.ContextWrapper)context).getBaseContext();
            if (base==null || base==context) return;
            context=base;
        }
        if (context instanceof Activity) ensureHomeSearchWhenReady((Activity)context,source);
    }
    static void ensureHomeSearchWhenReady(Activity activity,View source) { retryHomeSearch(activity,source,0); }
    private static void retryHomeSearch(Activity activity,View source,int attempt) {
        if (source==null || source.getWindowToken()==null) return;
        if (ensureHomeSearch(activity) || attempt>=12) return;
        source.postDelayed(() -> retryHomeSearch(activity,source,attempt+1),150L);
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

}
