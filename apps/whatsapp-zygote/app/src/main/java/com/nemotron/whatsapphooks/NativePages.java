package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Integrates Groups into WhatsApp's existing fragment pager. */
final class NativePages {
    static final int CHATS = 200, GROUPS = 600, UPDATES = 300, CALLS = 400, YOU = 900;
    static boolean enabled;
    private static final String ROLE = "nemotron.page.role";
    static void install(ClassLoader loader) {
        Class<?> fragment = XposedHelpers.findClass("com.whatsapp.conversationslist.ConversationsFragment", loader);
        Class<?> query = XposedHelpers.findClass("X.1Km", loader);
        Class<?> controller = XposedHelpers.findClass("X.1b1", loader);
        Class<?> adapter = XposedHelpers.findClass("X.1Lm", loader);
        XposedHelpers.findAndHookMethod("X.12r", loader, "A06", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!enabled || !(p.getResult() instanceof List)) return;
                List<?> old = (List<?>)p.getResult();
                if (!old.contains(CHATS) || !old.contains(GROUPS) || !old.contains(UPDATES)) return;
                ArrayList<Object> tabs = new ArrayList<>();
                Collections.addAll(tabs, CHATS, GROUPS, UPDATES);
                for (Object tab : old) if (!tabs.contains(tab) && !Integer.valueOf(CALLS).equals(tab)) tabs.add(tab);
                XposedBridge.log("Nemotron native pages: " + old + " -> " + tabs);
                p.setResult(tabs);
            }
        });
        XposedHelpers.findAndHookMethod(adapter, "A0N", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!enabled) return;
                Object activity = XposedHelpers.getObjectField(p.thisObject, "A08");
                int tab = (Integer)XposedHelpers.callMethod(activity, "A4n", p.args[0]);
                if (tab != GROUPS) return;
                Object page = XposedHelpers.newInstance(fragment);
                markPage(page,GROUPS);
                p.setResult(page);
                XposedBridge.log("Nemotron created independent Groups fragment");
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (enabled && fragment.isInstance(p.getResult()) && XposedHelpers.getAdditionalInstanceField(p.getResult(), ROLE) == null)
                    markPage(p.getResult(),CHATS);
            }
        });
        XposedHelpers.findAndHookMethod(adapter, "A0P", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (enabled && Integer.valueOf(GROUPS).equals(p.args[0])) p.setResult("Groups");
            }
        });
        // HomeActivity resolves its real selected fragment using this interface ID.
        // A separate Groups fragment must advertise the Groups identity as well.
        XposedHelpers.findAndHookMethod(fragment,"BEJ",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (enabled && role(p.thisObject)==GROUPS) p.setResult(GROUPS);
            }
        });
        XposedHelpers.findAndHookMethod(fragment, "A0C", fragment, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (enabled && p.getResult() != null && role(p.args[0]) != 0) XposedHelpers.setAdditionalInstanceField(p.getResult(), ROLE, role(p.args[0]));
            }
        });
        XposedHelpers.findAndHookMethod(controller, "A06", controller, XposedHelpers.findClass("X.1pO", loader), new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Object role = XposedHelpers.getAdditionalInstanceField(p.args[0], ROLE);
                if (enabled && role instanceof Integer) filter(p.getResult(), (Integer)role);
            }
        });
        XposedHelpers.findAndHookMethod(fragment, "ABi", query, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (enabled) filter(p.args[0], role(p.thisObject));
            }
        });
        XposedHelpers.findAndHookMethod(fragment,"A1i",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (enabled) filter(p.getResult(),role(p.thisObject));
            }
        });
        PageFilters.install(loader,fragment,query);
        try { GroupSearch.installFilterHooks(loader); } catch (Throwable t) { XposedBridge.log("Nemotron: group search unavailable (" + t.getClass().getSimpleName() + ")"); }
        Class<?> pager = XposedHelpers.findClass("androidx.viewpager.widget.ViewPager",loader);
        XposedHelpers.findAndHookMethod(pager,"A0K",int.class,int.class,boolean.class,boolean.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if(!enabled || !p.thisObject.getClass().getName().equals("com.whatsapp.home.ui.TabsPager")) return;
                p.setObjectExtra("originalPage",XposedHelpers.callMethod(p.thisObject,"getCurrentItem"));
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Object old = p.getObjectExtra("originalPage");
                if (old == null) return;
                Object current = XposedHelpers.callMethod(p.thisObject,"getCurrentItem");
                if (!old.equals(current)) {
                    XposedBridge.log("Nemotron pager selected " + old + " -> " + current);
                    View pagerView=(View)p.thisObject;
                    int searchId=pagerView.getResources().getIdentifier("menuitem_search","id",pagerView.getContext().getPackageName());
                    View search=searchId==0?null:pagerView.getRootView().findViewById(searchId);
                    if (search!=null) GroupSearch.suppressDuplicateHomeSearch(search);
                    Runnable refresh=() -> {
                        if (pagerView.isAttachedToWindow()) HomeChrome.apply(pagerView.getRootView(),CHATS);
                    };
                    pagerView.post(refresh);
                    pagerView.postDelayed(refresh,300);
                }
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"onScrollChanged",int.class,int.class,int.class,int.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                View view = (View)p.thisObject;
                if (!enabled || view.getId() == View.NO_ID) return;
                int dy = (Integer)p.args[1] - (Integer)p.args[3];
                if (dy != 0 && (view instanceof android.widget.ScrollView || view.getClass().getName().contains("NestedScrollView"))) FloatingBar.onScroll(view,dy);
            }
        });
        Class<?> recycler = XposedHelpers.findClass("androidx.recyclerview.widget.RecyclerView",loader);
        XposedHelpers.findAndHookMethod(recycler,"A0q",int.class,int.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (enabled && (Integer)p.args[1] != 0) FloatingBar.onScroll((View)p.thisObject,(Integer)p.args[1]);
            }
        });
        XposedHelpers.findAndHookMethod(fragment, "onViewCreated", View.class, Bundle.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!enabled || role(p.thisObject) == 0) return;
                View root = (View)p.args[0];
                FloatingBar.registerConversationPage(root,role(p.thisObject));
                HomeChrome.prepareConversationList(root);
                Object page = p.thisObject;
                root.post(() -> {
                    if (!root.isAttachedToWindow()) return;
                    try {
                        Object q = XposedHelpers.callMethod(page, "A1i");
                        q = XposedHelpers.callMethod(q, "A00");
                        filter(q, role(page));
                        XposedHelpers.callMethod(page, "ABi", q);
                        if (role(page) == GROUPS) GroupSearch.register(page, root);
                        XposedBridge.log("Nemotron initialized page role " + role(page));
                    } catch (Throwable t) { XposedBridge.log(t); }
                });
            }
        });
        enabled = true;
    }
    private static void markPage(Object page,int role) {
        XposedHelpers.setAdditionalInstanceField(page,ROLE,role);
        try {
            Bundle args = (Bundle)XposedHelpers.callMethod(page,"getArguments");
            if (args == null) args = new Bundle();
            args.putInt(ROLE,role);
            XposedHelpers.callMethod(page,"setArguments",args);
        } catch (Throwable ignored) { }
    }
    static int role(Object page) {
        if (page == null) return 0;
        Object role = XposedHelpers.getAdditionalInstanceField(page, ROLE);
        if (role instanceof Integer) return (Integer)role;
        try { Bundle args = (Bundle)XposedHelpers.callMethod(page,"getArguments"); if (args != null && args.containsKey(ROLE)) return args.getInt(ROLE); } catch (Throwable ignored) { }
        try { String tag = (String)XposedHelpers.getObjectField(page, "mTag"); if (tag != null && tag.endsWith(":600")) return GROUPS; if (tag != null && tag.endsWith(":200")) return CHATS; }
        catch (Throwable ignored) { }
        return 0;
    }
    static void filter(Object query, int role) {
        if (query != null && (role == CHATS || role == GROUPS)) XposedHelpers.setObjectField(query, "A04", new ArrayList<>(Collections.singletonList(role == GROUPS ? "GROUP_FILTER" : "ONE_ON_ONE_FILTER")));
    }
}
