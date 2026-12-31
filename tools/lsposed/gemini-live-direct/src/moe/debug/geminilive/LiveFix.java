package moe.debug.geminilive;

import android.app.Activity;
import android.app.AndroidAppHelper;
import android.app.KeyguardManager;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.SystemClock;
import android.view.View;
import android.view.KeyEvent;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Gemini Live tweaks for the Google app (GSA), scoped to
 * com.google.android.googlequicksearchbox only.
 *
 * - Locked Live: fake the keyguard-dismiss callback for GSA's lockscreen
 *   AuthenticationActivity and briefly treat the keyguard as dismissed.
 * - Default Live: launch the Live MainActivity directly when a hotword wake
 *   creates the FloatyActivity.
 * - Auto exit: close the Gemini task when LiveService is destroyed (voice
 *   "end session" and the X/close button both stop it).
 *
 * All lock-screen handling is gated by the "锁屏进入 Live" switch. With it
 * off, a locked hotword wake stays on the native, unlock-requiring path even
 * when "默认进入 Live" is on.
 *
 * Settings are stored in the module app and exposed by SettingsProvider.
 * Features default to enabled when the setting is missing.
 *
 * Tested on: OnePlus 15R (CPH2769), OxygenOS 16.0.5.701, Android 16,
 * Google app 17.68.28.ve.arm64.
 */
public final class LiveFix implements IXposedHookLoadPackage {
    private static final String TAG = "[GeminiLiveTweaks] ";
    private static final String TARGET_PKG = "com.google.android.googlequicksearchbox";
    private static final String CAR_PKG = "com.google.android.projection.gearhead";

    private static final String MAIN_ACTIVITY =
            "com.google.android.apps.search.assistant.surfaces.voice.robin.main.MainActivity";
    private static final String CAR_GHOST_ACTIVITY =
            "com.google.android.apps.auto.client.activity.ghost.GhostActivity";
    private static final Uri CAR_CONNECTION_URI =
            Uri.parse("content://androidx.car.app.connection");
    private static final String CAR_CONNECTION_STATE = "CarConnectionState";
    private static final String AUTH_ACTIVITY =
            "com.google.android.apps.search.assistant.surfaces.voice.lockscreen.keyguard"
                    + ".authenticationactivity.AuthenticationActivity";
    private static final String LIVE_SERVICE =
            "com.google.android.apps.search.assistant.surfaces.voice.robin.ui"
                    + ".conversationmode.service.LiveService";
    private static final String ROUTER_ARGS_CONVERSATION_MODE =
            "com.google.android.apps.search.assistant.surfaces.voice.robin.routing"
                    + ".RobinRouterArgs$FullScreen$ConversationMode";

    private static final long SPOOF_MS = 10000L;
    private static final long CONFIG_REFRESH_MS = 1000L;
    private static final long LIVE_STARTUP_GUARD_MS = 3500L;

    private static volatile long spoofUntil = 0L;
    private static volatile long liveStartedAt = 0L;
    private static volatile boolean liveActive = false;
    private static volatile boolean exitScheduled = false;
    private static volatile WeakReference<Activity> liveActivity = new WeakReference<>(null);
    private static volatile ClassLoader gsaLoader;

    private static volatile long configCheckedAt = 0L;
    private static volatile boolean cfgDefaultLive = true;
    private static volatile boolean cfgAutoAuth = true;
    private static volatile boolean cfgAutoExit = true;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (CAR_PKG.equals(lp.packageName)) {
            hookCarVoiceTrigger(lp.classLoader, lp.processName);
            return;
        }
        if (!TARGET_PKG.equals(lp.packageName)) {
            return;
        }
        gsaLoader = lp.classLoader;
        hookActivities(lp.classLoader);
        hookKeyguard(lp.classLoader);
        hookLiveService(lp.classLoader);
        hookCarIntentDiagnostics(lp.classLoader);
        XposedBridge.log(TAG + "active in " + lp.processName);
    }

    private static void hookCarVoiceTrigger(ClassLoader cl, String process) {
        try {
            Class<?> controller = XposedHelpers.findClass("mtf", cl);
            XposedBridge.hookAllMethods(controller, "ac", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Object config = param.args.length == 1 ? param.args[0] : null;
                        if (config == null || !config.getClass().getName().equals(
                                "com.google.android.gearhead.sdk.assistant.VoiceSessionConfig")) return;
                        int trigger = XposedHelpers.getIntField(config, "f");
                        Bundle data = (Bundle) XposedHelpers.getObjectField(config, "h");
                        XposedBridge.log(TAG + "car voice session trigger=" + trigger
                                + "; metadata=" + describeBundle(data));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "car trigger unavailable: " + t.getClass().getSimpleName());
                    }
                }
            });
            XposedBridge.hookAllMethods(controller, "G", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args.length > 0 && param.args[0] instanceof Integer) {
                        Bundle data = param.args.length > 1 && param.args[1] instanceof Bundle
                                ? (Bundle) param.args[1] : null;
                        XposedBridge.log(TAG + "car voice request trigger=" + param.args[0]
                                + "; metadata=" + describeBundle(data));
                    }
                }
            });
            Class<?> events = XposedHelpers.findClass("spz", cl);
            XposedBridge.hookAllMethods(events, "f", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Object event = param.args.length == 1 ? param.args[0] : null;
                        if (event == null || !event.getClass().getName().equals(
                                "com.google.android.gearhead.sdk.assistant.CarAssistantEvent")) return;
                        XposedBridge.log(TAG + "car assistant event type="
                                + XposedHelpers.getIntField(event, "a") + "; reason="
                                + XposedHelpers.getIntField(event, "c") + "; metadata="
                                + describeBundle((Bundle) XposedHelpers.getObjectField(event, "d")));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "car assistant event unavailable: "
                                + t.getClass().getSimpleName());
                    }
                }
            });
            XposedBridge.log(TAG + "car voice diagnostics active in " + process);
        } catch (Throwable ignored) {
            // The controller is obfuscated and may not exist in other versions.
        }
    }

    /** Log only key names and primitive fields; never text or serialized content. */
    private static String describeBundle(Bundle bundle) {
        return describeBundle(bundle, 0);
    }

    private static String describeBundle(Bundle bundle, int depth) {
        if (bundle == null) return "[]";
        StringBuilder out = new StringBuilder("{");
        boolean first = true;
        for (String key : bundle.keySet()) {
            if (!first) out.append(", ");
            first = false;
            Object value;
            try {
                value = bundle.get(key);
            } catch (Throwable ignored) {
                out.append(key).append("=<unreadable>");
                continue;
            }
            out.append(key).append('=');
            if (value instanceof KeyEvent) {
                KeyEvent event = (KeyEvent) value;
                out.append("KeyEvent{code=").append(event.getKeyCode())
                        .append(", action=").append(event.getAction())
                        .append(", repeat=").append(event.getRepeatCount())
                        .append(", longPress=").append(event.isLongPress())
                        .append(", downTime=").append(event.getDownTime())
                        .append(", eventTime=").append(event.getEventTime()).append('}');
            } else if (value instanceof Bundle && depth < 2) {
                out.append(describeBundle((Bundle) value, depth + 1));
            } else if (value instanceof Integer || value instanceof Long
                    || value instanceof Boolean || value instanceof Float
                    || value instanceof Double) {
                out.append(value);
            } else if (value == null) {
                out.append("null");
            } else {
                out.append('<').append(value.getClass().getSimpleName()).append('>');
            }
        }
        return out.append('}').toString();
    }

    /** Log only event metadata, never transcript or serialized event contents. */
    private static void hookCarIntentDiagnostics(ClassLoader cl) {
        try {
            Class<?> carHost = XposedHelpers.findClass("dgws", cl);
            XposedBridge.hookAllMethods(carHost, "aa", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Intent i = param.args.length > 0 && param.args[0] instanceof Intent
                                ? (Intent) param.args[0] : null;
                        Object event = param.args.length > 1 ? param.args[1] : null;
                        byte[] encoded = event == null ? null
                                : (byte[]) XposedHelpers.callMethod(event, "e");
                        Bundle extras = i == null ? null : i.getExtras();
                        XposedBridge.log(TAG + "car intent metadata action="
                                + (i == null ? null : i.getAction())
                                + "; keys=" + (extras == null ? "[]" : extras.keySet())
                                + "; eventBytes=" + (encoded == null ? -1 : encoded.length)
                                + "; eventHash=" + (encoded == null ? 0 : java.util.Arrays.hashCode(encoded)));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "car intent metadata unavailable: " + t.getClass().getSimpleName());
                    }
                }
            });
        } catch (Throwable ignored) {
            // Obfuscated class names can change between Google versions.
        }
    }

    private static void hookActivities(ClassLoader cl) {
        try {
            Class<?> activityClass = XposedHelpers.findClass("android.app.Activity", cl);

            XposedBridge.hookAllMethods(activityClass, "onCreate", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Activity activity = (Activity) param.thisObject;
                        if (!activity.getClass().getName().contains(MAIN_ACTIVITY)) {
                            return;
                        }
                        if (!isLiveIntent(activity.getIntent())) {
                            return;
                        }
                        if (!autoAuthEnabled()) {
                            return;
                        }
                        spoofUntil = SystemClock.uptimeMillis() + SPOOF_MS;
                        setShowWhenLocked(activity);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "early showWhenLocked failed: " + t);
                    }
                }
            });

            XposedBridge.hookAllMethods(activityClass, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Activity activity = (Activity) param.thisObject;
                        String name = activity.getClass().getName();
                        Intent incoming = activity.getIntent();
                        if (incoming != null && (isVoiceAssistAction(incoming.getAction())
                                || isVoiceCommandAction(incoming.getAction())
                                || incoming.hasExtra("triggerType"))) {
                            XposedBridge.log(TAG + "voice entry in " + name
                                    + "; action=" + incoming.getAction()
                                    + "; triggerType=" + incoming.getIntExtra("triggerType", -1)
                                    + "; androidAuto=" + isAndroidAutoConnected(activity));
                        }
                        maybeLaunchLiveFromVoiceCommand(activity, incoming);
                        if (name.contains(MAIN_ACTIVITY)) {
                            liveActivity = new WeakReference<>(activity);
                            exitScheduled = false;
                            maybeShowOverKeyguard(activity, activity.getIntent());
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "onCreate handling failed: " + t);
                    }
                }
            });

            XposedBridge.hookAllMethods(activityClass, "onNewIntent", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Activity activity = (Activity) param.thisObject;
                        Intent intent = param.args.length > 0 && param.args[0] instanceof Intent
                                ? (Intent) param.args[0] : activity.getIntent();
                        maybeLaunchLiveFromVoiceCommand(activity, intent);
                        if (!activity.getClass().getName().contains(MAIN_ACTIVITY)) {
                            return;
                        }
                        if (isLiveIntent(intent)) {
                            if (!liveActive) {
                                liveStartedAt = SystemClock.uptimeMillis();
                            }
                            liveActive = true;
                            liveActivity = new WeakReference<>(activity);
                            exitScheduled = false;
                            applyImmersiveLive(activity);
                        }
                        maybeShowOverKeyguard(activity, intent);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "onNewIntent handling failed: " + t);
                    }
                }
            });

            XposedBridge.hookAllMethods(activityClass, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Activity activity = (Activity) param.thisObject;
                        if (activity.getClass().getName().equals(CAR_GHOST_ACTIVITY)) {
                            XposedBridge.log(TAG + "car ghost resumed; display="
                                    + activity.getDisplay().getDisplayId()
                                    + "; intentAction=" + activity.getIntent().getAction());
                        }
                        if (!activity.getClass().getName().contains(MAIN_ACTIVITY)) {
                            return;
                        }
                        Intent intent = activity.getIntent();
                        if (isLiveIntent(intent)) {
                            if (!liveActive) {
                                liveStartedAt = SystemClock.uptimeMillis();
                            }
                            liveActive = true;
                            liveActivity = new WeakReference<>(activity);
                            applyImmersiveLive(activity);
                        }
                        maybeShowOverKeyguard(activity, intent);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "onResume handling failed: " + t);
                    }
                }
            });

        } catch (Throwable t) {
            XposedBridge.log(TAG + "activity hooks failed: " + t);
        }
    }

    /** Route the observed Android Auto long-press event into Gemini Live.
     * Short presses and the normal Gemini path remain untouched.
     */
    private static void maybeLaunchLiveFromVoiceCommand(final Activity activity,
                                                        final Intent voiceIntent) {
        try {
            if (!defaultLiveEnabled() || voiceIntent == null
                    || !isCarLongPress(voiceIntent)
                    || !isAndroidAutoConnected(activity)) {
                return;
            }
            final boolean allowLocked = autoAuthEnabled();
            if (isLocked(activity) && !allowLocked) {
                XposedBridge.log(TAG + "Android Auto long press ignored while locked; AutoAuth disabled");
                return;
            }
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (activity.isFinishing() || activity.isDestroyed()
                            || !isAndroidAutoConnected(activity)
                            || (isLocked(activity) && !allowLocked)) {
                        return;
                    }
                    try {
                        if (liveActive) {
                            long activeFor = SystemClock.uptimeMillis() - liveStartedAt;
                            if (liveStartedAt != 0L && activeFor < LIVE_STARTUP_GUARD_MS) {
                                XposedBridge.log(TAG + "ignoring repeated car long press during Live startup; activeFor="
                                        + activeFor + "ms");
                                return;
                            }
                            closeLiveFromCar(activity);
                            return;
                        }
                        activity.startActivity(buildLiveIntent(activity, voiceIntent));
                        // MainActivity is singleTop: startActivity can deliver the
                        // Live intent back to this same instance. Finishing it
                        // here would immediately close the destination as well.
                        if (!activity.getClass().getName().contains(MAIN_ACTIVITY)) {
                            activity.finish();
                        }
                        XposedBridge.log(TAG + "Android Auto long press routed to Gemini Live; triggerType="
                                + voiceIntent.getIntExtra("triggerType", -1));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "voice-command to Live failed: " + t);
                    }
                }
            }, 120L);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "voice-command routing failed: " + t);
        }
    }

    private static boolean isCarLongPress(Intent intent) {
        // triggerType=14 also occurs for phone launches and was never observed
        // at the real steering-wheel entry point. Do not redirect it.
        return isVoiceCommandAction(intent.getAction());
    }

    /** A further long press ends the current Live task instead of reopening it. */
    private static void closeLiveFromCar(Activity voiceActivity) {
        Activity currentLive = liveActivity.get();
        try {
            XposedBridge.log(TAG + "Android Auto long press while Live is active; closing Live");
            if (currentLive != null && !currentLive.isFinishing() && !currentLive.isDestroyed()) {
                currentLive.finishAndRemoveTask();
            }
            if (currentLive != voiceActivity && !voiceActivity.isFinishing()
                    && !voiceActivity.isDestroyed()) {
                voiceActivity.finish();
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "closing Live from car failed: " + t);
        }
    }

    private static boolean isVoiceAssistAction(String action) {
        return "android.intent.action.VOICE_ASSIST".equals(action);
    }

    private static boolean isVoiceCommandAction(String action) {
        return "android.intent.action.VOICE_COMMAND".equals(action);
    }

    /** Android Auto publishes projection state through the CarConnection provider. */
    private static boolean isAndroidAutoConnected(Activity activity) {
        Cursor cursor = null;
        try {
            cursor = activity.getContentResolver().query(
                    CAR_CONNECTION_URI,
                    new String[]{CAR_CONNECTION_STATE},
                    null, null, null);
            if (cursor == null || !cursor.moveToFirst()) {
                return false;
            }
            int column = cursor.getColumnIndex(CAR_CONNECTION_STATE);
            return column >= 0 && cursor.getInt(column) == 2;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "car connection query failed: " + t);
            return false;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private static Intent buildLiveIntent(Activity activity, Intent src) {
        Intent intent = new Intent();
        intent.setClassName(TARGET_PKG, MAIN_ACTIVITY);

        String locale = src == null ? null : src.getStringExtra("primary_locale");
        if (locale == null) {
            locale = "en-US";
        }
        int account = src == null ? 2 : src.getIntExtra("account_id", 2);

        ClassLoader loader = gsaLoader != null ? gsaLoader : activity.getClassLoader();
        Class<?> conversationMode = XposedHelpers.findClass(
                ROUTER_ARGS_CONVERSATION_MODE, loader);
        Object routerArgs = XposedHelpers.newInstance(conversationMode);

        intent.putExtra("primary_locale", locale);
        intent.putExtra("lumi_t", true);
        intent.putExtra("account_id", account);
        intent.putExtra("robin_router_args", (Parcelable) routerArgs);
        intent.putExtra("ROBIN_DEEPLINK_CONVERSATION", false);
        intent.putExtra("showFullScreen", true);
        intent.putExtra("tracing_intent_id", System.nanoTime());
        intent.putExtra("$tiktok$account_id_owned", true);
        intent.addFlags(0x14008000);
        return intent;
    }

    private static void maybeShowOverKeyguard(Activity activity, Intent intent) {
        try {
            if (!autoAuthEnabled() || !isLiveIntent(intent)) {
                return;
            }
            // Keep treating the device as unlocked while Live is on screen.
            spoofUntil = SystemClock.uptimeMillis() + SPOOF_MS;
            setShowWhenLocked(activity);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "showWhenLocked failed: " + t);
        }
    }

    private static boolean isLocked(Activity activity) {
        try {
            KeyguardManager manager = activity.getSystemService(KeyguardManager.class);
            return manager != null
                    && (manager.isKeyguardLocked() || manager.isDeviceLocked());
        } catch (Throwable t) {
            return false;
        }
    }

    private static void setShowWhenLocked(Activity activity) {
        if (Build.VERSION.SDK_INT >= 27) {
            activity.setShowWhenLocked(true);
            activity.setTurnScreenOn(true);
        }
        activity.getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
    }

    /** Keep the phone-side Live surface edge-to-edge and hide the system bars. */
    private static void applyImmersiveLive(Activity activity) {
        try {
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            View decor = activity.getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            flags |= View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            decor.setSystemUiVisibility(flags);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "immersive Live bars failed: " + t);
        }
    }

    private static void hookKeyguard(ClassLoader cl) {
        try {
            Class<?> keyguard = XposedHelpers.findClass("android.app.KeyguardManager", cl);

            for (final String method : new String[]{"isKeyguardLocked", "isDeviceLocked"}) {
                XposedBridge.hookAllMethods(keyguard, method, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (Boolean.TRUE.equals(param.getResult())
                                    && SystemClock.uptimeMillis() < spoofUntil
                                    && autoAuthEnabled()) {
                                param.setResult(false);
                            }
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + "keyguard spoof failed: " + t);
                        }
                    }
                });
            }

            XposedBridge.hookAllMethods(keyguard, "requestDismissKeyguard", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (!autoAuthEnabled()) {
                            return;
                        }
                        if (param.args.length < 2 || !(param.args[0] instanceof Activity)) {
                            return;
                        }
                        Activity activity = (Activity) param.args[0];
                        if (!activity.getClass().getName().contains(AUTH_ACTIVITY)) {
                            return;
                        }
                        final Object callback = param.args[1];
                        if (callback == null) {
                            return;
                        }
                        spoofUntil = SystemClock.uptimeMillis() + SPOOF_MS;
                        new Handler(Looper.getMainLooper()).post(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    XposedHelpers.callMethod(callback, "onDismissSucceeded");
                                } catch (Throwable t) {
                                    XposedBridge.log(TAG + "keyguard callback failed: " + t);
                                }
                            }
                        });
                        param.setResult(null);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "keyguard handling failed: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "keyguard hooks failed: " + t);
        }
    }

    private static void hookLiveService(ClassLoader cl) {
        try {
            Class<?> liveService = XposedHelpers.findClass(LIVE_SERVICE, cl);
            XposedBridge.hookAllMethods(liveService, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    liveStartedAt = SystemClock.uptimeMillis();
                    liveActive = true;
                    XposedBridge.log(TAG + "LiveService started");
                }
            });
            XposedBridge.hookAllMethods(liveService, "onDestroy", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    handleLiveEnded();
                    liveActive = false;
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "LiveService hook failed: " + t);
        }
    }

    private static void handleLiveEnded() {
        try {
            if (!autoExitEnabled() || !liveActive) {
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (liveStartedAt != 0L && now - liveStartedAt < 1000L) {
                return;
            }
            if (exitScheduled) {
                return;
            }
            final Activity activity = liveActivity.get();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            exitScheduled = true;
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!activity.isFinishing() && !activity.isDestroyed()) {
                            activity.finishAndRemoveTask();
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "auto-exit failed: " + t);
                    }
                }
            }, 350L);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "auto-exit handling failed: " + t);
        }
    }

    private static boolean isLiveIntent(Intent intent) {
        Bundle extras = intent == null ? null : intent.getExtras();
        return extras != null && extras.containsKey("robin_router_args");
    }

    private static void refreshConfig() {
        long now = SystemClock.uptimeMillis();
        if (now - configCheckedAt < CONFIG_REFRESH_MS) {
            return;
        }
        configCheckedAt = now;
        boolean defaultLive = Config.DEFAULT_LIVE_ENABLED;
        boolean autoAuth = Config.DEFAULT_AUTO_AUTH_ENABLED;
        boolean autoExit = Config.DEFAULT_AUTO_EXIT_ENABLED;
        try {
            android.app.Application app = AndroidAppHelper.currentApplication();
            if (app != null) {
                Bundle values = app.getContentResolver().call(
                        Config.CONTENT_URI, "get", null, null);
                if (values != null) {
                    defaultLive = values.getBoolean(
                            Config.KEY_DEFAULT_LIVE, Config.DEFAULT_LIVE_ENABLED);
                    autoAuth = values.getBoolean(
                            Config.KEY_AUTO_AUTH, Config.DEFAULT_AUTO_AUTH_ENABLED);
                    autoExit = values.getBoolean(
                            Config.KEY_AUTO_EXIT, Config.DEFAULT_AUTO_EXIT_ENABLED);
                }
            }
        } catch (Throwable ignored) {
            // Provider unavailable: keep the defaults (all enabled).
        }
        cfgDefaultLive = defaultLive;
        cfgAutoAuth = autoAuth;
        cfgAutoExit = autoExit;
    }

    private static boolean defaultLiveEnabled() {
        refreshConfig();
        return cfgDefaultLive;
    }

    private static boolean autoAuthEnabled() {
        refreshConfig();
        return cfgAutoAuth;
    }

    private static boolean autoExitEnabled() {
        refreshConfig();
        return cfgAutoExit;
    }
}
