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
import java.util.WeakHashMap;

public final class Entry implements IXposedHookLoadPackage {
    static volatile long startupStarted;
    private static volatile boolean hooksEnabled;
    private static int[] blockedAiIds,secondaryFabIds,aiGlyphIds;
    private static int pagerId,mediaPickerPanelId,attachmentMediaGridId,mediaPickerContainerId,mediaGridFragmentId,galleryContainerId,
            expressionsTrayId,expressionsRootId,expressionsBrowserId,expressionsHeaderId,expressionsFooterId;
    private static final WeakHashMap<View,Boolean> homeCanvasRoots=new WeakHashMap<>();
    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        if ("com.android.systemui".equals(p.packageName)) {
            installFeature("WhatsApp system splash",() -> SystemSplashHook.install(p.classLoader));
            return;
        }
        if (!"com.whatsapp".equals(p.packageName) || !"com.whatsapp".equals(p.processName)) return;
        XposedHelpers.findAndHookMethod(Application.class,"attach",Context.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                Context context = (Context)param.args[0];
                if (context == null || !"com.whatsapp".equals(context.getPackageName())) return;
                initialize(context,p.classLoader);
            }
        });
    }
    private static void installGroupIconHook(ClassLoader loader) {
        XposedHelpers.findAndHookMethod("X.1Qm",loader,"setIcon",Drawable.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Drawable icon=FloatingBar.groupIcon((View)p.thisObject);
                if (hooksEnabled && icon!=null) p.args[0]=icon;
            }
        });
    }
    private static boolean attempted;
    private static synchronized void initialize(Context context,ClassLoader loader) {
        if (attempted) return;
        attempted = true;
        startupStarted=android.os.SystemClock.uptimeMillis();
        String version="unknown";
        try { version=context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName; }
        catch (Throwable ignored) { }
        hooksEnabled=true;
        de.robv.android.xposed.XposedBridge.log("Nemotron: WhatsApp "+version+" detected; resolving hook entry points independently");
        aiGlyphIds=ids(context,"meta_ai_fab_prebuilt_logo","muse_fab_prebuilt_avatar","muse_fab_avatar_photo","muse_fab_avatar_video_stub");
        blockedAiIds=ids(context,"fab_third","extended_mini_fab","meta_ai_fab_prebuilt_logo","muse_fab_prebuilt_avatar","muse_fab_avatar_photo","muse_fab_avatar_video_stub");
        secondaryFabIds=ids(context,"fab_second","extended_fab_second","fab_top_accessory");
        pagerId=context.getResources().getIdentifier("pager","id",context.getPackageName());
        mediaPickerPanelId=context.getResources().getIdentifier("media_picker_popup_content","id",context.getPackageName());
        attachmentMediaGridId=context.getResources().getIdentifier("conversation_attachment_media_grid","id",context.getPackageName());
        mediaPickerContainerId=context.getResources().getIdentifier("media_picker_container","id",context.getPackageName());
        mediaGridFragmentId=context.getResources().getIdentifier("media_grid_fragment_container","id",context.getPackageName());
        galleryContainerId=context.getResources().getIdentifier("gallery_container","id",context.getPackageName());
        expressionsTrayId=context.getResources().getIdentifier("expressions_tray_view_id","id",context.getPackageName());
        expressionsRootId=context.getResources().getIdentifier("expressions_view_root","id",context.getPackageName());
        expressionsBrowserId=context.getResources().getIdentifier("browser_view","id",context.getPackageName());
        expressionsHeaderId=context.getResources().getIdentifier("header_container","id",context.getPackageName());
        expressionsFooterId=context.getResources().getIdentifier("tray_footer","id",context.getPackageName());
        installFeature("settings storage",() -> FeatureSettings.initialize(context));
        installFeature("retention metadata",() -> RetainedItems.initialize(context));
        installFeature("native navigation",() -> NativePages.install(loader));
        installFeature("native unread badges",() -> NativeBadges.install(loader));
        installFeature("WhatsApp palette",() -> WhatsAppPalette.install(context));
        installFeature("Updates ads",() -> UpdatesAds.install(loader));
        installFeature("deleted messages",() -> RetainedItems.installMessages(loader));
        installFeature("deleted statuses",() -> RetainedItems.installStatuses(loader));
        installFeature("view-once copies",() -> ViewOnceCopies.install(loader));
        if ("2.26.49.97".equals(version)) installFeature("view-once replay",() -> ViewOnceReplay.install(loader));
        installFeature("conversation filter chrome",() -> NativeFilterChrome.install(context));
        GroupSearch.initializeIds(context);
        installFeature("visual hooks",Entry::installVisualHooks);
        installFeature("attachment and sticker tray motion",Entry::installTrayMotion);
        installFeature("group navigation icon",() -> installGroupIconHook(loader));
    }
    private static void installFeature(String name,Runnable action) {
        try { action.run(); de.robv.android.xposed.XposedBridge.log("Nemotron: " + name + " ready"); }
        catch (Throwable t) { de.robv.android.xposed.XposedBridge.log("Nemotron: " + name + " unavailable (" + t.getClass().getSimpleName() + ")"); }
    }
    static void logStartup(String step) {
        if (startupStarted!=0) de.robv.android.xposed.XposedBridge.log("Nemotron startup: "+step+" +"+(android.os.SystemClock.uptimeMillis()-startupStarted)+"ms");
    }
    private static void installVisualHooks() {
        XposedHelpers.findAndHookMethod(View.class,"setLayoutParams",ViewGroup.LayoutParams.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (hooksEnabled) NativeFilterChrome.constrainHeight((View)p.thisObject,(ViewGroup.LayoutParams)p.args[0]);
            }
        });
        XposedHelpers.findAndHookMethod(View.class, "setVisibility", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                View view = (View) param.thisObject;
                try {
                    if (hooksEnabled && (unwantedAiControl(view) || NativeFilterChrome.blocked(view) || GroupSearch.duplicateHomeSearch(view) || GroupSearch.hideHomeSearchBar(view))) param.args[0] = View.GONE;
                } catch (RuntimeException ignored) { }
            }
        });
        installInsetsHook(View.class);
        installInsetsHook(ViewGroup.class);
        XposedHelpers.findAndHookMethod(View.class,"onAttachedToWindow",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (hooksEnabled) { View view=(View)p.thisObject; FloatingBar.prepare(view); WhatsAppPalette.onViewReady(view); applyAmoledNode(view); suppressAiControl(view); NativeFilterChrome.attached(view); GroupSearch.suppressDuplicateHomeSearch(view); if (GroupSearch.hideHomeSearchBar(view)) view.setVisibility(View.GONE); }
            }
        });
        XposedHelpers.findAndHookMethod(ViewGroup.class,"onViewAdded",View.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (hooksEnabled) GroupSearch.onToolbarChildAdded((View)p.args[0]);
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setId",int.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (hooksEnabled) { View view=(View)p.thisObject; FloatingBar.prepare(view); WhatsAppPalette.onViewReady(view); applyAmoledNode(view); suppressAiControl(view); NativeFilterChrome.attached(view); GroupSearch.suppressDuplicateHomeSearch(view); FloatingBar.tintHomeTitle(view); }
            }
        });
        XposedHelpers.findAndHookMethod(android.widget.ImageView.class,"setImageDrawable",android.graphics.drawable.Drawable.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (hooksEnabled) FloatingBar.tintHomeTitle((View)p.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setContentDescription",CharSequence.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (hooksEnabled) { View view=(View)p.thisObject; suppressAiControl(view); NativeFilterChrome.attached(view); GroupSearch.suppressDuplicateHomeSearch(view); }
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setAlpha",float.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (hooksEnabled && (FloatingBar.entranceMasked(view) || HomeChrome.listEntranceMasked(view))) p.args[0]=0f;
                if (hooksEnabled && ConversationChrome.fixedAlpha(view)) p.args[0]=1f;
            }
        });
        XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,"alpha",float.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)XposedHelpers.getObjectField(p.thisObject,"mView");
                if (hooksEnabled && (FloatingBar.entranceMasked(view) || HomeChrome.listEntranceMasked(view))) p.args[0]=0f;
                if (hooksEnabled && ConversationChrome.fixedAlpha(view)) p.args[0]=1f;
            }
        });
        XposedHelpers.findAndHookMethod(ViewGroup.class,"drawChild",android.graphics.Canvas.class,View.class,long.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (hooksEnabled && (unwantedAiControl((View)p.args[1]) || NativeFilterChrome.blocked((View)p.args[1]) || GroupSearch.duplicateHomeSearch((View)p.args[1]))) p.setResult(false);
            }
        });
        XposedHelpers.findAndHookMethod(android.widget.ImageView.class,"setImageMatrix",android.graphics.Matrix.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!hooksEnabled) return;
                android.graphics.Matrix matrix=FloatingBar.fabIconMatrix((View)p.thisObject);
                if (matrix!=null) p.args[0]=matrix;
            }
        });
        XposedHelpers.findAndHookMethod(android.widget.ImageView.class,"setScaleType",android.widget.ImageView.ScaleType.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (hooksEnabled && FloatingBar.fabScale((View)p.thisObject)!=null) p.args[0]=android.widget.ImageView.ScaleType.MATRIX;
            }
        });
        for (String axis : new String[]{"setScaleX","setScaleY"}) {
            XposedHelpers.findAndHookMethod(View.class,axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Float scale = FloatingBar.fabScale((View)p.thisObject);
                    if (hooksEnabled && scale != null) p.args[0] = scale;
                }
            });
        }
        for (String axis : new String[]{"scaleX","scaleY"}) {
            XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!hooksEnabled) return;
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
                    if (hooksEnabled && position!=null) p.args[0]=position;
                    if (hooksEnabled && "X".equals(axis)) {
                        Float fixed=ConversationChrome.fixedTranslationX((View)p.thisObject);
                        if (fixed!=null) p.args[0]=fixed;
                    }
                }
            });
            XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,"translation"+axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    View view=(View)XposedHelpers.getObjectField(p.thisObject,"mView");
                    Float position=FloatingBar.fabTranslation(view,axis);
                    if (hooksEnabled && position!=null) p.args[0]=position;
                    if (hooksEnabled && "X".equals(axis)) {
                        Float fixed=ConversationChrome.fixedTranslationX(view);
                        if (fixed!=null) p.args[0]=fixed;
                    }
                }
            });
            XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,"translation"+axis+"By",float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    View view=(View)XposedHelpers.getObjectField(p.thisObject,"mView");
                if (hooksEnabled && (FloatingBar.fabTranslation(view,axis)!=null || "X".equals(axis) && ConversationChrome.fixedTranslationX(view)!=null)) p.args[0]=0f;
                }
            });
        }
        XposedHelpers.findAndHookMethod(View.class,"performClick",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (hooksEnabled) FloatingBar.pinFab((View)p.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class,"dispatchTouchEvent",android.view.MotionEvent.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Activity activity = (Activity)p.thisObject;
                if (hooksEnabled && NativePages.enabled && "com.whatsapp.home.ui.HomeActivity".equals(activity.getClass().getName()) && FloatingBar.navTouch(activity,(android.view.MotionEvent)p.args[0])) p.setResult(true);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Activity activity = (Activity) param.thisObject;
                if (!"com.whatsapp".equals(activity.getPackageName())) return;
                if (!hooksEnabled) return;
                EdgeToEdge.apply(activity);
                applyAmoled(activity);
                if (ConversationChrome.isConversation(activity)) { ConversationChrome.bind(activity); }
                if (!NativePages.enabled || !"com.whatsapp.home.ui.HomeActivity".equals(activity.getClass().getName())) return;
                View root = activity.getWindow().getDecorView();
                if (XposedHelpers.getAdditionalInstanceField(root,"nemotron.layout.listener") == null) {
                XposedHelpers.setAdditionalInstanceField(root,"nemotron.layout.listener",true);
                    root.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                        boolean pending;
                        final Runnable refresh = () -> {
                            pending=false;
                            if (activity.isFinishing() || !root.isAttachedToWindow()) return;
                            FeatureSettings.bindEntry(activity,root);
                            FloatingBar.install(activity,root);
                        };
                        @Override public void onGlobalLayout() {
                            if (pending) return;
                            pending=true;
                            root.postDelayed(refresh,16L);
                        }
                    });
                }
                FloatingBar.install(activity,root);
                root.post(() -> { FloatingBar.install(activity, root); FloatingBar.resume(root); });
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class,"onCreate",android.os.Bundle.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Activity activity=(Activity)p.thisObject;
                if (hooksEnabled && "com.whatsapp".equals(activity.getPackageName())) EdgeToEdge.apply(activity);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Activity activity=(Activity)p.thisObject;
                if (hooksEnabled && "com.whatsapp".equals(activity.getPackageName())) {
                    EdgeToEdge.apply(activity);
                    if (ConversationChrome.isConversation(activity)) { ConversationChrome.bind(activity); }
                    if (NativePages.enabled && "com.whatsapp.home.ui.HomeActivity".equals(activity.getClass().getName())) prepareHomeFirstDraw(activity);
                }
            }
        });
    }
    private static void installTrayMotion() {
        XposedHelpers.findAndHookMethod(View.class,"onAttachedToWindow",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (hooksEnabled && isTrayEntranceRoot(view)) animateTrayEntrance(view);
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"onDetachedFromWindow",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (isTrayEntranceRoot(view)) XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.visible",false);
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setVisibility",int.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (!hooksEnabled || !isTrayEntranceRoot(view)) return;
                if ((Integer)p.args[0]==View.VISIBLE) animateTrayEntrance(view);
                else XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.visible",false);
            }
        });
        XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,"setDuration",long.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)XposedHelpers.getObjectField(p.thisObject,"mView");
                if (hooksEnabled && isAmoledTraySurface(view)) p.args[0]=Math.max(320L,(Long)p.args[0]);
            }
        });
        XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,"setInterpolator",android.animation.TimeInterpolator.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)XposedHelpers.getObjectField(p.thisObject,"mView");
                if (hooksEnabled && isAmoledTraySurface(view)) p.args[0]=new android.view.animation.DecelerateInterpolator(1.35f);
            }
        });
    }

    private static boolean isTrayEntranceRoot(View view) {
        if (view==null || !"com.whatsapp".equals(view.getContext().getPackageName())) return false;
        int id=view.getId();
        return id!=0 && id!=View.NO_ID && (id==mediaPickerPanelId || id==expressionsTrayId);
    }

    private static void animateTrayEntrance(View view) {
        if (view.getVisibility()!=View.VISIBLE || XposedHelpers.getAdditionalInstanceField(view,"nemotron.tray.visible")!=null
                && Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(view,"nemotron.tray.visible"))) return;
        XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.visible",true);
        view.post(() -> {
            if (!hooksEnabled || !view.isAttachedToWindow() || view.getVisibility()!=View.VISIBLE) return;
            float lift=18f*view.getResources().getDisplayMetrics().density;
            view.setAlpha(0f);
            view.setTranslationY(lift);
            view.animate().alpha(1f).translationY(0f).setDuration(280L)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.35f)).start();
        });
    }

    private static void prepareHomeFirstDraw(Activity activity) {
        View root=activity.getWindow().getDecorView();
        if (XposedHelpers.getAdditionalInstanceField(root,"nemotron.home.first.draw")!=null) return;
        XposedHelpers.setAdditionalInstanceField(root,"nemotron.home.first.draw",true);
        if (android.os.Build.VERSION.SDK_INT>=31) {
            activity.getSplashScreen().setOnExitAnimationListener(splash -> {
                // Let the platform hand off as soon as WhatsApp's first frame exists.
                // Waiting for list children and the floating bar added up to 700 ms
                // after that frame and made every cold launch feel stalled.
                splash.animate().alpha(0f).setDuration(0).withEndAction(splash::remove).start();
            });
        }
    }

    private static void installInsetsHook(Class<?> type) {
        XposedHelpers.findAndHookMethod(type,"dispatchApplyWindowInsets",android.view.WindowInsets.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!hooksEnabled) return;
                View view=(View)p.thisObject;
                if (!"com.whatsapp".equals(view.getContext().getPackageName())) return;
                p.args[0]=EdgeToEdge.withoutStatusBarTop((android.view.WindowInsets)p.args[0]);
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
            setBlackCanvas(activity.getWindow().getDecorView());
            int rootId = activity.getResources().getIdentifier("root_view", "id", "com.whatsapp");
            View root = activity.findViewById(rootId);
            if (root != null) setBlackCanvas(root);
            int dividerId = activity.getResources().getIdentifier("bottom_nav_divider", "id", "com.whatsapp");
            View divider = activity.findViewById(dividerId);
            if (divider != null && divider.getVisibility()!=View.GONE) divider.setVisibility(View.GONE);
        } catch (Throwable t) { de.robv.android.xposed.XposedBridge.log(t); }
    }
    private static void applyAmoledNode(View view) {
        try {
            if (!"com.whatsapp".equals(view.getContext().getPackageName())) return;
            // Keep the native attachment and sticker trays AMOLED black. These
            // are their actual full-width surfaces; leave the chat wallpaper,
            // composer and individual media/sticker cells untouched.
            int id=view.getId();
            if (isTransparentTraySurface(view)) {
                Drawable panel=view.getBackground();
                if (!(panel instanceof ColorDrawable) || ((ColorDrawable)panel).getColor()!=Color.TRANSPARENT)
                    view.setBackgroundColor(Color.TRANSPARENT);
                return;
            }
            if (isAmoledTraySurface(view)) {
                Drawable panel=view.getBackground();
                if (!(panel instanceof ColorDrawable) || ((ColorDrawable)panel).getColor()!=Color.BLACK)
                    view.setBackgroundColor(Color.BLACK);
                return;
            }
            View root=view.getRootView();
            Boolean home;
            synchronized (homeCanvasRoots) { home=homeCanvasRoots.get(root); }
            if (home==null) {
                Context context=root.getContext();
                while (context instanceof android.content.ContextWrapper && !(context instanceof Activity)) {
                    Context base=((android.content.ContextWrapper)context).getBaseContext();
                    if (base==null || base==context) break;
                    context=base;
                }
                home=context instanceof Activity && "com.whatsapp.home.ui.HomeActivity".equals(context.getClass().getName());
                synchronized (homeCanvasRoots) { homeCanvasRoots.put(root,home); }
            }
            if (!home) return;
            Drawable bg=view.getBackground();
            if (bg instanceof ColorDrawable && isDarkCanvas(((ColorDrawable)bg).getColor())) view.setBackgroundColor(Color.BLACK);
        } catch (Throwable ignored) { }
    }
    static boolean isAmoledTraySurface(View view) {
        if (view==null || !"com.whatsapp".equals(view.getContext().getPackageName())) return false;
        int id=view.getId();
        return id!=0 && id!=View.NO_ID && (id==mediaPickerPanelId || id==attachmentMediaGridId
                || id==mediaGridFragmentId || id==galleryContainerId || id==expressionsTrayId || id==expressionsRootId
                || id==expressionsBrowserId || id==expressionsHeaderId || id==expressionsFooterId);
    }
    static boolean isTransparentTraySurface(View view) {
        if (view==null || !"com.whatsapp".equals(view.getContext().getPackageName())) return false;
        int id=view.getId();
        return id!=0 && id!=View.NO_ID && (id==attachmentMediaGridId || id==mediaPickerContainerId);
    }
    private static boolean isDarkCanvas(int color) {
        return Color.alpha(color) == 255 && Color.red(color) <= 16 && Color.green(color) <= 24 && Color.blue(color) <= 32;
    }
    private static void setBlackCanvas(View view) {
        Drawable bg=view.getBackground();
        if (!(bg instanceof ColorDrawable) || ((ColorDrawable)bg).getColor()!=Color.BLACK) view.setBackgroundColor(Color.BLACK);
    }
    private static void forceDarkCanvases(View view) {
        Drawable bg = view.getBackground();
        if (bg instanceof ColorDrawable && ((ColorDrawable)bg).getColor()!=Color.BLACK && isDarkCanvas(((ColorDrawable)bg).getColor())) view.setBackgroundColor(Color.BLACK);
        if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++) forceDarkCanvases(((ViewGroup)view).getChildAt(i));
    }
}
