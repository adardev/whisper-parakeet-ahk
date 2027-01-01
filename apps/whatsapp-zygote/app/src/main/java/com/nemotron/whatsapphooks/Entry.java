package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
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
        ComposerChrome.initialize(context);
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
                View view=(View)p.thisObject;
                if (hooksEnabled && !isTransientTrayChild(view)) NativeFilterChrome.constrainHeight(view,(ViewGroup.LayoutParams)p.args[0]);
            }
        });
        XposedHelpers.findAndHookMethod(View.class, "setVisibility", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                View view = (View) param.thisObject;
                try {
                    if (hooksEnabled && ComposerChrome.hideCameraButton(view)) {
                        param.args[0]=View.GONE;
                        return;
                    }
                    if (hooksEnabled && isTransientTrayChild(view)) return;
                    if (hooksEnabled && (unwantedAiControl(view) || NativeFilterChrome.blocked(view) || GroupSearch.hideHomeSearchBar(view))) param.args[0] = View.GONE;
                } catch (RuntimeException ignored) { }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (!hooksEnabled || !isTrayEntranceRoot(view)) return;
                if ((Integer)p.args[0]==View.VISIBLE) animateTrayEntrance(view);
                else XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.visible",false);
            }
        });
        installInsetsHook(View.class);
        installInsetsHook(ViewGroup.class);
        XposedHelpers.findAndHookMethod(View.class,"onAttachedToWindow",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (hooksEnabled) { View view=(View)p.thisObject; ComposerChrome.onViewAttached(view); if (refreshTransientTrayChild(view)) return; FloatingBar.prepare(view); WhatsAppPalette.onViewReady(view); applyAmoledNode(view); suppressAiControl(view); NativeFilterChrome.attached(view); if (GroupSearch.hideHomeSearchBar(view)) view.setVisibility(View.GONE); if (isTrayEntranceRoot(view)) animateTrayEntrance(view); }
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"onDetachedFromWindow",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                XposedHelpers.removeAdditionalInstanceField(view,"nemotron.tray.child");
                if (isTrayEntranceRoot(view)) XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.visible",false);
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setId",int.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (hooksEnabled) { View view=(View)p.thisObject; if (ComposerChrome.isAttachButton(view)) ComposerChrome.setPlusIcon((ImageView)view); if (isTransientTrayChild(view)) return; FloatingBar.prepare(view); WhatsAppPalette.onViewReady(view); applyAmoledNode(view); suppressAiControl(view); NativeFilterChrome.attached(view); FloatingBar.tintHomeTitle(view); }
            }
        });
        XposedHelpers.findAndHookMethod(android.widget.ImageView.class,"setImageDrawable",android.graphics.drawable.Drawable.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!hooksEnabled) return;
                ImageView view=(ImageView)p.thisObject;
                if (ComposerChrome.isAttachButton(view)) p.args[0]=ComposerChrome.plusDrawable(view);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (hooksEnabled && !isTransientTrayChild(view)) FloatingBar.tintHomeTitle(view);
            }
        });
        XposedHelpers.findAndHookMethod(android.widget.ImageView.class,"setImageResource",int.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!hooksEnabled) return;
                ImageView view=(ImageView)p.thisObject;
                if (ComposerChrome.isAttachButton(view)) {
                    view.setImageDrawable(ComposerChrome.plusDrawable(view));
                    p.setResult(null);
                } else if (ComposerChrome.isCameraResource(view,(Integer)p.args[0])) {
                    p.setResult(null);
                }
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setContentDescription",CharSequence.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (hooksEnabled) { View view=(View)p.thisObject; if (isTransientTrayChild(view)) return; suppressAiControl(view); NativeFilterChrome.attached(view); }
            }
        });
        XposedHelpers.findAndHookMethod(View.class,"setAlpha",float.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (hooksEnabled && isTransientTrayChild(view)) return;
                if (hooksEnabled && (FloatingBar.entranceMasked(view) || HomeChrome.listEntranceMasked(view))) p.args[0]=0f;
                if (hooksEnabled && ConversationChrome.fixedAlpha(view)) p.args[0]=1f;
            }
        });
        XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,"alpha",float.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)XposedHelpers.getObjectField(p.thisObject,"mView");
                if (hooksEnabled && isTransientTrayChild(view)) return;
                if (hooksEnabled && (FloatingBar.entranceMasked(view) || HomeChrome.listEntranceMasked(view))) p.args[0]=0f;
                if (hooksEnabled && ConversationChrome.fixedAlpha(view)) p.args[0]=1f;
            }
        });
        XposedHelpers.findAndHookMethod(ViewGroup.class,"drawChild",android.graphics.Canvas.class,View.class,long.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View child=(View)p.args[1];
                if (hooksEnabled && !isTransientTrayChild(child) && (unwantedAiControl(child) || NativeFilterChrome.blocked(child))) p.setResult(false);
            }
        });
        XposedHelpers.findAndHookMethod(android.widget.ImageView.class,"setImageMatrix",android.graphics.Matrix.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                ImageView view=(ImageView)p.thisObject;
                if (!hooksEnabled || isTransientTrayChild(view)) return;
                android.graphics.Matrix matrix=FloatingBar.fabIconMatrix(view);
                if (matrix!=null) p.args[0]=matrix;
            }
        });
        XposedHelpers.findAndHookMethod(android.widget.ImageView.class,"setScaleType",android.widget.ImageView.ScaleType.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (hooksEnabled && !isTransientTrayChild(view) && FloatingBar.fabScale(view)!=null) p.args[0]=android.widget.ImageView.ScaleType.MATRIX;
            }
        });
        for (String axis : new String[]{"setScaleX","setScaleY"}) {
            XposedHelpers.findAndHookMethod(View.class,axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    View view=(View)p.thisObject;
                    if (hooksEnabled && isTransientTrayChild(view)) return;
                    Float scale = FloatingBar.fabScale(view);
                    if (hooksEnabled && scale != null) p.args[0] = scale;
                }
            });
        }
        for (String axis : new String[]{"scaleX","scaleY"}) {
            XposedHelpers.findAndHookMethod(android.view.ViewPropertyAnimator.class,axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!hooksEnabled) return;
                    View view = (View)XposedHelpers.getObjectField(p.thisObject,"mView");
                    if (isTransientTrayChild(view)) return;
                    Float scale = FloatingBar.fabScale(view);
                    if (scale != null) p.args[0] = scale;
                }
            });
        }
        for (String axis : new String[]{"X","Y"}) {
            XposedHelpers.findAndHookMethod(View.class,"setTranslation"+axis,float.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    View view=(View)p.thisObject;
                    if (hooksEnabled && isTransientTrayChild(view)) return;
                    Float position=FloatingBar.fabTranslation(view,axis);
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
                    if (hooksEnabled && isTransientTrayChild(view)) return;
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
                    if (hooksEnabled && isTransientTrayChild(view)) return;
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
                            GroupSearch.ensureHomeSearchWhenReady(activity,root);
                        };
                        @Override public void onGlobalLayout() {
                            if (pending) return;
                            pending=true;
                            root.postDelayed(refresh,16L);
                        }
                    });
                }
                FloatingBar.install(activity,root);
                root.post(() -> { FloatingBar.install(activity, root); FloatingBar.resume(root); GroupSearch.ensureHomeSearchWhenReady(activity,root); });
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
    private static boolean isTrayEntranceRoot(View view) {
        if (view==null || !"com.whatsapp".equals(view.getContext().getPackageName())) return false;
        int id=view.getId();
        return id!=0 && id!=View.NO_ID && (id==mediaPickerPanelId || id==expressionsTrayId);
    }

    private static void animateTrayEntrance(View view) {
        if (view.getVisibility()!=View.VISIBLE || XposedHelpers.getAdditionalInstanceField(view,"nemotron.tray.visible")!=null
                && Boolean.TRUE.equals(XposedHelpers.getAdditionalInstanceField(view,"nemotron.tray.visible"))) return;
        XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.visible",true);
        if (!hooksEnabled || !view.isAttachedToWindow()) return;
        // Set the initial offset before the first visible frame. Posting both
        // operations let the tray flash in place and then jump, especially on
        // the first sticker-grid inflate.
        float lift=10f*view.getResources().getDisplayMetrics().density;
        view.setTranslationY(lift);
        view.animate().cancel();
        view.animate().translationY(0f).setDuration(180L)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.15f)).start();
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
    private static boolean isTransientTrayChild(View view) {
        if (view==null || isAmoledTraySurface(view)) return false;
        Object cached=XposedHelpers.getAdditionalInstanceField(view,"nemotron.tray.child");
        if (cached instanceof Boolean) return (Boolean)cached;
        View current=view;
        for (int depth=0;depth<16 && current!=null;depth++) {
            android.view.ViewParent parent=current.getParent();
            if (!(parent instanceof View)) break;
            current=(View)parent;
            if (isAmoledTraySurface(current)) {
                XposedHelpers.setAdditionalInstanceField(current,"nemotron.tray.child",true);
                XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.child",true);
                return true;
            }
            Object parentCached=XposedHelpers.getAdditionalInstanceField(current,"nemotron.tray.child");
            if (Boolean.TRUE.equals(parentCached)) {
                XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.child",true);
                return true;
            }
            if (Boolean.FALSE.equals(parentCached)) {
                XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.child",false);
                return false;
            }
        }
        XposedHelpers.setAdditionalInstanceField(view,"nemotron.tray.child",false);
        return false;
    }

    private static boolean refreshTransientTrayChild(View view) {
        if (view==null) return false;
        XposedHelpers.removeAdditionalInstanceField(view,"nemotron.tray.child");
        return isTransientTrayChild(view);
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
    static boolean isTrayVisible(View root) {
        if (root==null) return false;
        View stickers=expressionsTrayId==0?null:root.findViewById(expressionsTrayId);
        if (stickers!=null && stickers.getVisibility()==View.VISIBLE && stickers.getHeight()>0) return true;
        View attachments=mediaPickerPanelId==0?null:root.findViewById(mediaPickerPanelId);
        return attachments!=null && attachments.getVisibility()==View.VISIBLE && attachments.getHeight()>0;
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
