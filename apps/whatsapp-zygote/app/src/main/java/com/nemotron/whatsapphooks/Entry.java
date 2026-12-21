package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class Entry implements IXposedHookLoadPackage {
    private static volatile boolean supportedBuild;
    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        if (!"com.whatsapp".equals(p.packageName) || !"com.whatsapp".equals(p.processName)) return;
        XposedHelpers.findAndHookMethod(Application.class,"attach",Context.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                Context context = (Context)param.args[0];
                if (context == null || !"com.whatsapp".equals(context.getPackageName())) return;
                initialize(context,p.classLoader);
            }
        });
    }
    private static boolean attempted;
    private static synchronized void initialize(Context context,ClassLoader loader) {
        if (attempted) return;
        attempted = true;
        try { supportedBuild = "2.26.49.97".equals(context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName); }
        catch (Throwable ignored) { supportedBuild = false; }
        if (!supportedBuild) { de.robv.android.xposed.XposedBridge.log("Nemotron: unsupported WhatsApp build; hooks skipped"); return; }
        installFeature("settings storage",() -> FeatureSettings.initialize(context));
        installFeature("retention metadata",() -> RetainedItems.initialize(context));
        installFeature("native navigation",() -> NativePages.install(loader));
        installFeature("Updates ads",() -> UpdatesAds.install(loader));
        installFeature("deleted messages",() -> RetainedItems.installMessages(loader));
        installFeature("deleted statuses",() -> RetainedItems.installStatuses(loader));
        installFeature("settings menu",() -> FeatureSettings.installMenu(loader));
        installFeature("visual hooks",Entry::installVisualHooks);
    }
    private static void installFeature(String name,Runnable action) {
        try { action.run(); de.robv.android.xposed.XposedBridge.log("Nemotron: " + name + " ready"); }
        catch (Throwable t) { de.robv.android.xposed.XposedBridge.log("Nemotron: " + name + " unavailable (" + t.getClass().getSimpleName() + ")"); }
    }
    private static void installVisualHooks() {
        XposedHelpers.findAndHookMethod(View.class, "setVisibility", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                View view = (View) param.thisObject;
                try {
                    if (!supportedBuild) return;
                    if (!"com.whatsapp".equals(view.getContext().getPackageName()) || view.getId() == View.NO_ID) return;
                    String name = view.getResources().getResourceEntryName(view.getId());
                    if ("fab_third".equals(name) || "extended_mini_fab".equals(name)) param.args[0] = View.GONE;
                } catch (RuntimeException ignored) { }
            }
        });
        XposedHelpers.findAndHookMethod(View.class, "setBackgroundColor", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                View view = (View)param.thisObject;
                if (supportedBuild && isWhatsApp(view) && isDarkCanvas((Integer)param.args[0])) param.args[0] = Color.BLACK;
            }
        });
        XposedHelpers.findAndHookMethod(View.class, "setBackground", Drawable.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                View view = (View)param.thisObject;
                Drawable bg = (Drawable)param.args[0];
                if (supportedBuild && isWhatsApp(view) && bg instanceof ColorDrawable && isDarkCanvas(((ColorDrawable)bg).getColor())) param.args[0] = new ColorDrawable(Color.BLACK);
            }
        });
        for (String axis : new String[]{"setScaleX","setScaleY"}) {
            XposedHelpers.findAndHookMethod(View.class,axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Float scale = FloatingBar.fabScale((View)p.thisObject);
                    if (supportedBuild && scale != null) p.args[0] = scale;
                }
            });
        }
        for (String axis : new String[]{"scaleX","scaleY"}) {
            XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!supportedBuild) return;
                    View view = (View)XposedHelpers.getObjectField(p.thisObject,"mView");
                    Float scale = FloatingBar.fabScale(view);
                    if (scale != null) p.args[0] = scale;
                }
            });
        }
        XposedHelpers.findAndHookMethod(View.class,"performClick",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (supportedBuild) FloatingBar.pinFab((View)p.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class,"dispatchTouchEvent",android.view.MotionEvent.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Activity activity = (Activity)p.thisObject;
                if (supportedBuild && NativePages.enabled && "com.whatsapp.home.ui.HomeActivity".equals(activity.getClass().getName()) && FloatingBar.navTouch(activity,(android.view.MotionEvent)p.args[0])) p.setResult(true);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Activity activity = (Activity) param.thisObject;
                if (!"com.whatsapp".equals(activity.getPackageName())) return;
                if (!supportedBuild) return;
                applyAmoled(activity);
                ConversationChrome.bind(activity);
                if (!NativePages.enabled || !"com.whatsapp.home.ui.HomeActivity".equals(activity.getClass().getName())) return;
                View root = activity.getWindow().getDecorView();
                if (XposedHelpers.getAdditionalInstanceField(root,"nemotron.layout.listener") == null) {
                XposedHelpers.setAdditionalInstanceField(root,"nemotron.layout.listener",true);
                root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                    applyAmoled(activity);
                    for (String name : new String[]{"fab_third", "extended_mini_fab"}) {
                        int id = activity.getResources().getIdentifier(name, "id", "com.whatsapp");
                        View button = root.findViewById(id);
                        if (button != null && button.getVisibility() != View.GONE) button.setVisibility(View.GONE);
                    }
                    FloatingBar.install(activity, root);
                });
                }
                root.post(() -> { FloatingBar.install(activity, root); FloatingBar.resume(root); });
            }
        });
    }

    private static void applyAmoled(Activity activity) {
        try {
            activity.getWindow().getDecorView().setBackgroundColor(Color.BLACK);
            int rootId = activity.getResources().getIdentifier("root_view", "id", "com.whatsapp");
            View root = activity.findViewById(rootId);
            if (root != null) root.setBackgroundColor(Color.BLACK);
            int conversationRootId = activity.getResources().getIdentifier("conversation_root_layout", "id", "com.whatsapp");
            View conversationRoot = activity.findViewById(conversationRootId);
            if (conversationRoot != null) conversationRoot.setBackgroundColor(Color.BLACK);
            int conversationId = activity.getResources().getIdentifier("conversation_layout", "id", "com.whatsapp");
            View conversation = activity.findViewById(conversationId);
            if (conversation != null) conversation.setBackgroundColor(Color.BLACK);
            int wallpaperId = activity.getResources().getIdentifier("conversation_background", "id", "com.whatsapp");
            View wallpaper = activity.findViewById(wallpaperId);
            if (wallpaper instanceof android.widget.ImageView) {
                ((android.widget.ImageView) wallpaper).setImageDrawable(null);
                wallpaper.setBackgroundColor(Color.BLACK);
            }
            int dividerId = activity.getResources().getIdentifier("bottom_nav_divider", "id", "com.whatsapp");
            View divider = activity.findViewById(dividerId);
            if (divider != null) divider.setVisibility(View.GONE);
            forceDarkCanvases(activity.getWindow().getDecorView());
        } catch (Throwable t) { de.robv.android.xposed.XposedBridge.log(t); }
    }
    private static boolean isWhatsApp(View view) {
        try { return "com.whatsapp".equals(view.getContext().getPackageName()); }
        catch (Throwable ignored) { return false; }
    }
    private static boolean isDarkCanvas(int color) {
        return Color.alpha(color) == 255 && Color.red(color) <= 16 && Color.green(color) <= 24 && Color.blue(color) <= 32;
    }
    private static void forceDarkCanvases(View view) {
        Drawable bg = view.getBackground();
        if (bg instanceof ColorDrawable && isDarkCanvas(((ColorDrawable)bg).getColor())) view.setBackgroundColor(Color.BLACK);
        if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++) forceDarkCanvases(((ViewGroup)view).getChildAt(i));
    }
}
