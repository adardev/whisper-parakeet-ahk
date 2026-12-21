package com.nemotron.whatsapphooks;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/** Disable the native advertising eligibility gate while retaining its normal failure path. */
final class UpdatesAds {
    static void install(ClassLoader loader) {
        Class<?> gate = XposedHelpers.findClass("X.1RD", loader);
        Class<?> config = XposedHelpers.findClass("X.07Q", loader);
        Class<?> account = XposedHelpers.findClass("X.083", loader);
        XC_MethodHook disabled = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (FeatureSettings.enabled(FeatureSettings.ADS)) p.setResult(false);
            }
        };
        // A02 checks the Wamo AB property and account eligibility. Callers already
        // support false, including WamoGatingManager's ordinary disabled result.
        XposedHelpers.findAndHookMethod(gate,"A02",config,account,disabled);
        // The insertion controller separately checks whether a cached status-ad
        // candidate can be delivered. Prevent insertion even if it was cached.
        XposedHelpers.findAndHookMethod("com.whatsapp.wamo.status.insertion.WamoStatusAdLevelInsertionController",loader,
            "A04",XposedHelpers.findClass("X.ItN",loader),disabled);
        // This is the native Wamo-only promoted-channel presentation list. Its
        // ordinary no-promotions result is null; followed channels use a different list.
        Class<?> promotions = XposedHelpers.findClass("X.HTW",loader);
        XposedHelpers.findAndHookMethod(promotions,"A02",promotions,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (FeatureSettings.enabled(FeatureSettings.ADS)) p.setResult(null);
            }
        });
        // Independent status-fetch eligibility used in addition to the Wamo gate.
        Class<?> statusFetcher = XposedHelpers.findClass("com.whatsapp.wamo.status.WamoStatusFetcherImpl",loader);
        XposedHelpers.findAndHookMethod(statusFetcher,"A04",statusFetcher,disabled);
        FeatureSettings.adsAvailable = true;
    }
}
