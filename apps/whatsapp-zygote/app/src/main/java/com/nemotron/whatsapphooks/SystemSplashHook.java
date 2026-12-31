package com.nemotron.whatsapphooks;

import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Recolors only WhatsApp's original splash artwork in the SystemUI starting-window renderer. */
final class SystemSplashHook {
    private static final int BRAND_GREEN=0xff25d366;
    private static boolean installed;
    private static final ThreadLocal<Boolean> WHATSAPP_SPLASH = new ThreadLocal<>();

    static synchronized void install(ClassLoader loader) {
        if (installed) return;
        Class<?> drawer=XposedHelpers.findClass("com.android.wm.shell.startingsurface.SplashscreenContentDrawer",loader);
        XposedBridge.hookAllMethods(drawer,"getWindowAttrs",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!Boolean.TRUE.equals(WHATSAPP_SPLASH.get()) || p.args.length<2 || p.args[1]==null) return;
                try {
                    Object attrs=p.args[1];
                    int icon=tintDrawableField(attrs,"mSplashScreenIcon");
                    int branding=tintBranding(attrs,(android.content.Context)p.args[0]);
                    XposedBridge.log("Nemotron: WhatsApp splash source tint #25D366 icon="+icon+" branding="+branding);
                } catch (Throwable t) {
                    XposedBridge.log("Nemotron: WhatsApp splash source tint skipped ("+t.getClass().getSimpleName()+")");
                }
            }
        });
        XposedBridge.hookAllMethods(drawer,"makeSplashScreenContentView",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                boolean target=false;
                try {
                    if (p.args.length>1 && p.args[1]!=null) {
                        Object task=XposedHelpers.getObjectField(p.args[1],"taskInfo");
                        Object top=XposedHelpers.getObjectField(task,"topActivity");
                        target=top!=null && "com.whatsapp".equals(XposedHelpers.callMethod(top,"getPackageName"));
                    }
                } catch (Throwable ignored) { }
                WHATSAPP_SPLASH.set(target);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    if (!(p.getResult() instanceof android.window.SplashScreenView) || p.args.length<2) return;
                    if (!Boolean.TRUE.equals(WHATSAPP_SPLASH.get())) return;
                    android.window.SplashScreenView splash=(android.window.SplashScreenView)p.getResult();
                    View icon=splash.getIconView();
                    View branding=(View)XposedHelpers.callMethod(splash,"getBrandingView");
                    int iconCount=tint(icon);
                    int brandingCount=0;
                    XposedBridge.log("Nemotron: WhatsApp splash view tint #25D366 icon="+className(icon)+"/"+iconCount+" branding="+className(branding)+"/"+brandingCount);
                } catch (Throwable t) {
                    XposedBridge.log("Nemotron: WhatsApp system splash tint skipped ("+t.getClass().getSimpleName()+")");
                } finally {
                    WHATSAPP_SPLASH.remove();
                }
            }
        });
        installed=true;
    }

    private static String className(View view) { return view==null?"null":view.getClass().getName(); }
    private static int tintBranding(Object owner,android.content.Context context) {
        Drawable original=(Drawable)XposedHelpers.getObjectField(owner,"mBrandingImage");
        if (original==null) return 0;
        int width=original.getIntrinsicWidth(),height=original.getIntrinsicHeight();
        if (width<=0 || height<=0 || width>2048 || height>2048) return 0;
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        Drawable copy=original.getConstantState()!=null?original.getConstantState().newDrawable(context.getResources()).mutate():original;
        android.graphics.Rect oldBounds=new android.graphics.Rect(copy.getBounds());
        copy.setBounds(0,0,width,height);
        copy.draw(new Canvas(bitmap));
        copy.setBounds(oldBounds);
        int[] pixels=new int[width*height];
        bitmap.getPixels(pixels,0,width,0,0,width,height);
        int top=height,bottom=-1;
        for (int y=0;y<height;y++) for (int x=0;x<width;x++) {
            if ((pixels[y*width+x]>>>24)!=0) { top=Math.min(top,y); bottom=Math.max(bottom,y); }
        }
        if (bottom<=top) return 0;
        int split=top+Math.round((bottom-top)*0.46f);
        for (int y=split;y<=bottom;y++) for (int x=0;x<width;x++) {
            int i=y*width+x;
            pixels[i]=(pixels[i]&0xff000000)|(BRAND_GREEN&0x00ffffff);
        }
        bitmap.setPixels(pixels,0,width,0,0,width,height);
        BitmapDrawable result=new BitmapDrawable(context.getResources(),bitmap);
        result.setTargetDensity(context.getResources().getDisplayMetrics());
        result.setGravity(android.view.Gravity.CENTER);
        XposedHelpers.setObjectField(owner,"mBrandingImage",result);
        return 1;
    }
    private static int tintDrawableField(Object owner,String fieldName) {
        Drawable drawable=(Drawable)XposedHelpers.getObjectField(owner,fieldName);
        if (drawable==null) return 0;
        Drawable tinted=drawable.mutate();
        tinted.setColorFilter(new PorterDuffColorFilter(BRAND_GREEN,PorterDuff.Mode.SRC_IN));
        if (tinted!=drawable) XposedHelpers.setObjectField(owner,fieldName,tinted);
        return 1;
    }
    private static int tint(View view) {
        if (view==null) return 0;
        int count=0;
        if (view instanceof ImageView) {
            Drawable drawable=((ImageView)view).getDrawable();
            if (drawable!=null) {
                Drawable tinted=drawable.mutate();
                tinted.setColorFilter(new PorterDuffColorFilter(BRAND_GREEN,PorterDuff.Mode.SRC_IN));
                if (tinted!=drawable) ((ImageView)view).setImageDrawable(tinted);
                count++;
            }
        }
        Drawable background=view.getBackground();
        if (background!=null) {
            Drawable tinted=background.mutate();
            tinted.setColorFilter(new PorterDuffColorFilter(BRAND_GREEN,PorterDuff.Mode.SRC_IN));
            if (tinted!=background) view.setBackground(tinted);
            count++;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) count+=tint(group.getChildAt(i));
        }
        return count;
    }
}
