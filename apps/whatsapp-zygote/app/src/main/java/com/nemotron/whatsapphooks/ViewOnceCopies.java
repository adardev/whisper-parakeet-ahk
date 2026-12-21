package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.Toast;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** Preserve a local copy of received view-once media as its native viewer closes. */
final class ViewOnceCopies {
    private static final String VIEWER="com.whatsapp.viewonce.ui.messaging.ViewOnceViewerActivity";
    static void install(ClassLoader loader) {
        Class<?> viewer=XposedHelpers.findClass(VIEWER,loader);
        XposedHelpers.findAndHookMethod(viewer,"onDestroy",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Activity activity=(Activity)p.thisObject;
                try {
                    Object messageKey=XposedHelpers.getObjectField(activity,"A01");
                    Object service=XposedHelpers.getObjectField(activity,"A09");
                    Object message=XposedHelpers.callStaticMethod(XposedHelpers.findClass("X.2Gx",loader),"A0N",service,messageKey);
                    if (message==null || !isViewOnce(message)) return;
                    File file=findMediaFile(message,4);
                    if (file==null || !file.isFile() || file.length()==0) return;
                    FileInputStream source=new FileInputStream(file);
                    Context app=activity.getApplicationContext();
                    new Thread(() -> save(app,file,source),"Nemotron-view-once-copy").start();
                } catch (Throwable error) {
                    XposedBridge.log("Nemotron view-once copy unavailable: "+error.getClass().getSimpleName());
                }
            }
        });
    }

    private static boolean isViewOnce(Object message) {
        try {
            int type=XposedHelpers.getIntField(message,"A0i");
            return type==42 || type==43 || type==82;
        } catch (Throwable ignored) { return false; }
    }

    private static File findMediaFile(Object value,int depth) {
        return findMediaFile(value,depth,java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()),new int[]{0});
    }
    private static File findMediaFile(Object value,int depth,java.util.Set<Object> seen,int[] inspected) {
        if (value==null || depth<0 || inspected[0]++>220 || seen.contains(value)) return null;
        seen.add(value);
        if (value instanceof File) {
            File file=(File)value;
            return file.isFile() && file.length()>0 ? file : null;
        }
        Class<?> type=value.getClass();
        String name=type.getName();
        if (type.isPrimitive() || name.startsWith("java.") || name.startsWith("android.") || name.startsWith("androidx.") || name.startsWith("kotlin.")) return null;
        for (Class<?> current=type;current!=null && current!=Object.class;current=current.getSuperclass()) {
            for (Field field:current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                try {
                    field.setAccessible(true);
                    Object child=field.get(value);
                    if (child instanceof File) {
                        File file=(File)child;
                        if (file.isFile() && file.length()>0) return file;
                    }
                    if (child!=null && (child.getClass().getName().startsWith("X.") || child.getClass().getName().startsWith("com.whatsapp."))) {
                        File found=findMediaFile(child,depth-1,seen,inspected);
                        if (found!=null) return found;
                    }
                } catch (Throwable ignored) { }
            }
        }
        return null;
    }

    private static void save(Context context,File source,FileInputStream input) {
        Uri uri=null;
        try (FileInputStream stream=input) {
            if (Build.VERSION.SDK_INT<29) return;
            String extension="";
            String filename=source.getName();
            int dot=filename.lastIndexOf('.');
            if (dot>=0) extension=filename.substring(dot).replaceAll("[^A-Za-z0-9.]","");
            if (extension.isEmpty()) extension=".bin";
            String mime=mime(extension);
            ContentValues values=new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME,"View-once-"+System.currentTimeMillis()+extension);
            values.put(MediaStore.Downloads.MIME_TYPE,mime);
            values.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Nemotron View Once");
            values.put(MediaStore.Downloads.IS_PENDING,1);
            uri=context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
            if (uri==null) throw new IllegalStateException("Download item was not created");
            try (OutputStream output=context.getContentResolver().openOutputStream(uri,"w")) {
                if (output==null) throw new IllegalStateException("Download stream unavailable");
                byte[] buffer=new byte[32768]; int count;
                while ((count=stream.read(buffer))!=-1) output.write(buffer,0,count);
            }
            ContentValues ready=new ContentValues(); ready.put(MediaStore.Downloads.IS_PENDING,0);
            context.getContentResolver().update(uri,ready,null,null);
            new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(context,"View-once copy saved in Downloads",Toast.LENGTH_LONG).show());
        } catch (Throwable error) {
            try { input.close(); } catch (Throwable ignored) { }
            if (uri!=null) try { context.getContentResolver().delete(uri,null,null); } catch (Throwable ignored) { }
            XposedBridge.log("Nemotron view-once copy failed: "+error.getClass().getSimpleName());
        }
    }

    private static String mime(String extension) {
        String ext=extension.toLowerCase(java.util.Locale.ROOT);
        if (ext.equals(".jpg") || ext.equals(".jpeg")) return "image/jpeg";
        if (ext.equals(".png")) return "image/png";
        if (ext.equals(".webp")) return "image/webp";
        if (ext.equals(".heic")) return "image/heic";
        if (ext.equals(".mp4")) return "video/mp4";
        if (ext.equals(".3gp")) return "video/3gpp";
        if (ext.equals(".m4a")) return "audio/mp4";
        if (ext.equals(".ogg")) return "audio/ogg";
        return "application/octet-stream";
    }
}
