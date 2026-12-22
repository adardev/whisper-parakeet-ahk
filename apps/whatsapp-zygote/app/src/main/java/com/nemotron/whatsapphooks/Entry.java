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
    private static int[] blockedAiIds,secondaryFabIds,aiGlyphIds;
    private static int pagerId;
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
        aiGlyphIds=ids(context,"meta_ai_fab_prebuilt_logo","muse_fab_prebuilt_avatar","muse_fab_avatar_photo","muse_fab_avatar_video_stub");
        blockedAiIds=ids(context,"fab_third","extended_mini_fab","meta_ai_fab_prebuilt_logo","muse_fab_prebuilt_avatar","muse_fab_avatar_photo","muse_fab_avatar_video_stub");
        secondaryFabIds=ids(context,"fab_second","extended_fab_second","fab_top_accessory");
        pagerId=context.getResources().getIdentifier("pager","id",context.getPackageName());
        installFeature("settings storage",() -> FeatureSettings.initialize(context));
        installFeature("retention metadata",() -> RetainedItems.initialize(context));
        installFeature("native navigation",() -> NativePages.install(loader));
        installFeature("Updates ads",() -> UpdatesAds.install(loader));
        installFeature("deleted messages",() -> RetainedItems.installMessages(loader));
        installFeature("deleted statuses",() -> RetainedItems.installStatuses(loader));
        installFeature("view-once copies",() -> ViewOnceCopies.install(loader));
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
                    if (supportedBuild && unwantedAiControl(view)) param.args[0] = View.GONE;
                } catch (RuntimeException ignored) { }
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"onAttachedToWindow",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (supportedBuild) suppressAiControl((View)p.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setId",int.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (supportedBuild) suppressAiControl((View)p.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setContentDescription",CharSequence.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (supportedBuild) suppressAiControl((View)p.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setAlpha",float.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (supportedBuild && (FloatingBar.entranceMasked(view) || ConversationChrome.entranceMasked(view) || HomeChrome.listEntranceMasked(view))) p.args[0]=0f;
            }
        });
        XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,"alpha",float.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)XposedHelpers.getObjectField(p.thisObject,"mView");
                if (supportedBuild && (FloatingBar.entranceMasked(view) || ConversationChrome.entranceMasked(view) || HomeChrome.listEntranceMasked(view))) p.args[0]=0f;
            }
        });
        XposedHelpers.findAndHookMethod(ViewGroup.class,"drawChild",android.graphics.Canvas.class,View.class,long.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (supportedBuild && unwantedAiControl((View)p.args[1])) p.setResult(false);
            }
        });
        XposedHelpers.findAndHookMethod(android.widget.ImageView.class,"setImageMatrix",android.graphics.Matrix.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!supportedBuild) return;
                android.graphics.Matrix matrix=FloatingBar.fabIconMatrix((View)p.thisObject);
                if (matrix!=null) p.args[0]=matrix;
            }
        });
        XposedHelpers.findAndHookMethod(android.widget.ImageView.class,"setScaleType",android.widget.ImageView.ScaleType.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (supportedBuild && FloatingBar.fabScale((View)p.thisObject)!=null) p.args[0]=android.widget.ImageView.ScaleType.MATRIX;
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
        for (String axis : new String[]{"X","Y"}) {
            XposedHelpers.findAndHookMethod(View.class,"setTranslation"+axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Float position=FloatingBar.fabTranslation((View)p.thisObject,axis);
                    if (supportedBuild && position!=null) p.args[0]=position;
                }
            });
            XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,"translation"+axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    View view=(View)XposedHelpers.getObjectField(p.thisObject,"mView");
                    Float position=FloatingBar.fabTranslation(view,axis);
                    if (supportedBuild && position!=null) p.args[0]=position;
                }
            });
            XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,"translation"+axis+"By",float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    View view=(View)XposedHelpers.getObjectField(p.thisObject,"mView");
                    if (supportedBuild && FloatingBar.fabTranslation(view,axis)!=null) p.args[0]=0f;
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
                    FeatureSettings.bindEntry(activity,root);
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

    private static int[] ids(Context context,String... names) {
        int[] result=new int[names.length];
        for (int i=0;i<names.length;i++) result[i]=context.getResources().getIdentifier(names[i],"id",context.getPackageName());
        return result;
    }
    private static boolean contains(int[] values,int id) {
        if (values==null || id==View.NO_ID || id==0) return false;
        for (int value:values) if (id==value) return true;
        return false;
    }

    private static boolean unwantedAiControl(View view) {
        int id=view.getId();
        if (contains(blockedAiIds,id)) return true;
        if (contains(secondaryFabIds,id)) {
            View pager=pagerId==0?null:view.getRootView().findViewById(pagerId);
            if (pager!=null) try {
                int page=(Integer)XposedHelpers.callMethod(pager,"getCurrentItem");
                if (page>=0 && page<=3) return true;
            } catch (Throwable ignored) { }
            Context context=view.getContext();
            while (context instanceof android.content.ContextWrapper && !(context instanceof Activity)) {
                Context base=((android.content.ContextWrapper)context).getBaseContext();
                if (base==context || base==null) break;
                context=base;
            }
            if ("com.whatsapp.home.ui.HomeActivity".equals(context.getClass().getName())) {
                try {
                    int page=XposedHelpers.getIntField(context,"A01");
                    if (page==0 || page==NativePages.CHATS || page==NativePages.GROUPS || page==NativePages.UPDATES || page==NativePages.YOU) return true;
                } catch (Throwable ignored) { }
            }
            CharSequence label=view.getContentDescription();
            if (label!=null) {
                String description=label.toString().toLowerCase(java.util.Locale.ROOT);
                if (description.contains("meta ai") || description.contains("muse")) return true;
            }
            for (int child : aiGlyphIds) if (child!=0 && view.findViewById(child)!=null) return true;
        }
        return false;
    }

    private static void suppressAiControl(View view) {
        if (!unwantedAiControl(view)) return;
        if (view.getVisibility()!=View.GONE) view.setVisibility(View.GONE);
        for (View parent=view.getParent() instanceof View?(View)view.getParent():null;parent!=null;parent=parent.getParent() instanceof View?(View)parent.getParent():null) {
            if (unwantedAiControl(parent)) {
                if (parent.getVisibility()!=View.GONE) parent.setVisibility(View.GONE);
                return;
            }
        }
    }

    private static void applyAmoled(Activity activity) {
        try {
            // Profile previews and transient activities have deliberately
            // translucent windows. Only recolor the ordinary home surfaces.
            if (!"com.whatsapp.home.ui.HomeActivity".equals(activity.getClass().getName())) return;
            activity.getWindow().getDecorView().setBackgroundColor(Color.BLACK);
            int rootId = activity.getResources().getIdentifier("root_view", "id", "com.whatsapp");
            View root = activity.findViewById(rootId);
            if (root != null) root.setBackgroundColor(Color.BLACK);
            int dividerId = activity.getResources().getIdentifier("bottom_nav_divider", "id", "com.whatsapp");
            View divider = activity.findViewById(dividerId);
            if (divider != null) divider.setVisibility(View.GONE);
            forceDarkCanvases(activity.getWindow().getDecorView());
        } catch (Throwable t) { de.robv.android.xposed.XposedBridge.log(t); }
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
