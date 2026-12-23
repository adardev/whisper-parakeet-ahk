package com.nemotron.whatsapphooks;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/** Keeps the incoming view-once state available in the supported WhatsApp build. */
final class ViewOnceReplay {
    static void install(ClassLoader loader) {
        Class<?> message=XposedHelpers.findClass("X.17N",loader);
        int installed=0;
        for (String name:new String[]{"X.FEA","X.FER","X.7xp","X.Mlq"}) {
            Class<?> type=XposedHelpers.findClass(name,loader);
            if (!message.isAssignableFrom(type)) continue;
            XposedHelpers.findAndHookMethod(type,"Cv8",int.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!FeatureSettings.enabled(FeatureSettings.VIEW_ONCE) || !Integer.valueOf(1).equals(p.args[0])) return;
                    try {
                        Object key=XposedHelpers.getObjectField(p.thisObject,"A0j");
                        if (key!=null && !XposedHelpers.getBooleanField(key,"A02")) p.args[0]=0;
                    } catch (Throwable ignored) { }
                }
            });
            installed++;
        }
        if (installed==0) throw new IllegalStateException("View-once message setters unavailable");
        FeatureSettings.viewOnceAvailable=true;
    }
}
