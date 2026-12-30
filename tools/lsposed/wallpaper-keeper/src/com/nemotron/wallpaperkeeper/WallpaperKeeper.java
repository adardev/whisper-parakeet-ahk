package com.nemotron.wallpaperkeeper;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Samsung Device Care saves the current wallpaper and replaces it with a 20x20
 * black bitmap while Maximum power saving is active. Keep its backup/restore
 * bookkeeping intact, but skip only that all-black placeholder assignment.
 */
public final class WallpaperKeeper implements IXposedHookLoadPackage {
    private static final String TAG = "[NemotronWallpaper] ";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.samsung.android.lool".equals(lpparam.packageName)) return;
        try {
            Class<?> manager = XposedHelpers.findClass("android.app.WallpaperManager", XposedBridge.BOOTCLASSLOADER);
            hook(manager, "setBitmap", Bitmap.class, Rect.class, boolean.class);
            hook(manager, "setBitmap", Bitmap.class, Rect.class, boolean.class, int.class);
            XposedBridge.log(TAG + "hooked Samsung Device Care wallpaper writes");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook setup failed: " + t);
        }
    }

    private static void hook(Class<?> owner, String name, Object... parametersAndCallback) {
        Object[] params = parametersAndCallback;
        Object[] args = new Object[params.length + 1];
        System.arraycopy(params, 0, args, 0, params.length);
        args[params.length] = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    Object value = param.args[0];
                    if (!(value instanceof Bitmap)) return;
                    Bitmap bitmap = (Bitmap) value;
                    if (bitmap.getWidth() != 20 || bitmap.getHeight() != 20) return;
                    for (int y = 0; y < 20; y++) {
                        for (int x = 0; x < 20; x++) {
                            if (bitmap.getPixel(x, y) != Color.BLACK) return;
                        }
                    }
                    param.setResult(0);
                    XposedBridge.log(TAG + "skipped Device Care's 20x20 black wallpaper placeholder");
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "wallpaper check failed safely: " + t);
                }
            }
        };
        XposedHelpers.findAndHookMethod(owner, name, args);
    }
}
