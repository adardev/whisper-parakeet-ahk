package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.Proxy;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Route both conversation tabs through WhatsApp's own search screen. */
final class GroupSearch {
    private static int homeSearchId,homePagerId;
    private static final String GROUP_ORIGIN = "nemotron.group.search.origin";
    static void initializeIds(android.content.Context context) {
        homeSearchId=context.getResources().getIdentifier("menuitem_search","id",context.getPackageName());
        homePagerId=context.getResources().getIdentifier("pager","id",context.getPackageName());
    }
    static boolean duplicateHomeSearch(View view) {
        if (!NativePages.enabled || homeSearchId==0 || view.getId()!=homeSearchId || homePagerId==0) return false;
        View pager=view.getRootView().findViewById(homePagerId);
        if (pager==null || !"com.whatsapp.home.ui.TabsPager".equals(pager.getClass().getName())) return false;
        try { return Integer.valueOf(1).equals(XposedHelpers.callMethod(pager,"getCurrentItem")); }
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
        if (XposedHelpers.getIntField(activity,"A01") != NativePages.GROUPS) return;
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
}
