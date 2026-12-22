package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import java.util.WeakHashMap;
import java.util.ArrayDeque;

/** Applies the reviewed palette to WhatsApp's native resource and drawing paths. */
final class WhatsAppPalette {
    private static final int OLD_BLUE=0xff53bdeb, BLUE=0xff0091ff;
    private static final int OLD_OUTGOING=0xff005c4b, OUTGOING=0xff25d366;
    private static final int OLD_UNREAD=0xff00a884, UNREAD=0xff25d366;
    private static volatile int quoteAccentId;
    private static volatile int bubbleContainerId;
    private static final WeakHashMap<View,Drawable.ConstantState> originalBubbleDrawables=new WeakHashMap<>();
    private static volatile boolean loggedSentBubble;

    static void install(Context context) {
        quoteAccentId=context.getResources().getIdentifier("quoted_color","id",context.getPackageName());
        bubbleContainerId=context.getResources().getIdentifier("main_layout","id",context.getPackageName());
        de.robv.android.xposed.XposedBridge.log("Nemotron: palette quoteId="+quoteAccentId+" bubbleId="+bubbleContainerId);
        hookColorResource("getColor",int.class);
        hookColorResource("getColor",int.class,Resources.Theme.class);
        hookColorListResource("getColorStateList",int.class);
        hookColorListResource("getColorStateList",int.class,Resources.Theme.class);

        guard("TextView.setTextColor(int)",() -> XposedHelpers.findAndHookMethod(TextView.class,"setTextColor",int.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0]=map((Integer)p.args[0]);
            }
        }));
        guard("TextView.setTextColor(ColorStateList)",() -> XposedHelpers.findAndHookMethod(TextView.class,"setTextColor",ColorStateList.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0]=map((ColorStateList)p.args[0]);
            }
        }));
        guard("ForegroundColorSpan",() -> XposedHelpers.findAndHookMethod(ForegroundColorSpan.class,"getForegroundColor",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                p.setResult(map((Integer)p.getResult()));
            }
        }));
        guard("View.setBackgroundColor",() -> XposedHelpers.findAndHookMethod(View.class,"setBackgroundColor",int.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0]=map((Integer)p.args[0]);
            }
        }));
        guard("quoted reply accent",() -> XposedHelpers.findAndHookMethod(View.class,"setBackground",Drawable.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (isQuoteAccent((View)p.thisObject)) p.args[0]=new android.graphics.drawable.ColorDrawable(BLUE);
            }
        }));
        guard("Paint.setColor",() -> XposedHelpers.findAndHookMethod(Paint.class,"setColor",int.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0]=map((Integer)p.args[0]);
            }
        }));
        guard("Drawable.setTint",() -> XposedHelpers.findAndHookMethod(Drawable.class,"setTint",int.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0]=map((Integer)p.args[0]);
            }
        }));
        guard("Drawable.setTintList",() -> XposedHelpers.findAndHookMethod(Drawable.class,"setTintList",ColorStateList.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0]=map((ColorStateList)p.args[0]);
            }
        }));
        guard("Drawable.setColorFilter",() -> XposedHelpers.findAndHookMethod(Drawable.class,"setColorFilter",int.class,PorterDuff.Mode.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0]=map((Integer)p.args[0]);
            }
        }));
    }

    private static void hookColorResource(String method,Class<?>... signature) {
        guard(method+" resources",() -> {
            Object[] args=hookArgs(signature,new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.getResult() instanceof Integer) p.setResult(map((Integer)p.getResult()));
                }
            });
            XposedHelpers.findAndHookMethod(Resources.class,method,args);
        });
    }

    private static void hookColorListResource(String method,Class<?>... signature) {
        guard(method+" resources",() -> {
            Object[] args=hookArgs(signature,new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.getResult() instanceof ColorStateList) p.setResult(map((ColorStateList)p.getResult()));
                }
            });
            XposedHelpers.findAndHookMethod(Resources.class,method,args);
        });
    }

    private static void guard(String name,Runnable hook) {
        try { hook.run(); }
        catch (Throwable t) { de.robv.android.xposed.XposedBridge.log("Nemotron: palette "+name+" unavailable ("+t.getClass().getSimpleName()+")"); }
    }

    private static Object[] hookArgs(Class<?>[] signature,XC_MethodHook callback) {
        Object[] args=new Object[signature.length+1];
        System.arraycopy(signature,0,args,0,signature.length);
        args[signature.length]=callback;
        return args;
    }

    private static ColorStateList map(ColorStateList colors) {
        if (colors==null) return null;
        try {
            int[] values=(int[])XposedHelpers.getObjectField(colors,"mColors");
            int[][] states=(int[][])XposedHelpers.getObjectField(colors,"mStateSpecs");
            int[] mapped=new int[values.length];
            boolean changed=false;
            for (int i=0;i<values.length;i++) { mapped[i]=map(values[i]); changed|=mapped[i]!=values[i]; }
            return changed?new ColorStateList(states,mapped):colors;
        } catch (Throwable ignored) {
            int color=map(colors.getDefaultColor());
            return color==colors.getDefaultColor()?colors:new ColorStateList(new int[][]{new int[0]},new int[]{color});
        }
    }

    private static int map(int color) {
        int alpha=color&0xff000000;
        int rgb=color&0x00ffffff;
        if (rgb==(OLD_BLUE&0x00ffffff)) return alpha|(BLUE&0x00ffffff);
        int red=(color>>>16)&255,green=(color>>>8)&255,blue=color&255;
        if (blue>=60 && blue>green*0.94f && blue-red>=28 && green>=red*0.65f) return alpha|(BLUE&0x00ffffff);
        if (rgb==(OLD_OUTGOING&0x00ffffff)) return alpha|(OUTGOING&0x00ffffff);
        if (rgb==(OLD_UNREAD&0x00ffffff)) return alpha|(UNREAD&0x00ffffff);
        return color;
    }

    static void onViewReady(View view) {
        if (isQuoteAccent(view)) view.setBackgroundColor(BLUE);
    }

    static void tintOutgoingMessage(View row,Object message) {
        if (row==null || message==null || bubbleContainerId==0) return;
        try {
            Object key=XposedHelpers.getObjectField(message,"A0j");
            boolean outgoing=XposedHelpers.getBooleanField(key,"A02");
            View bubble=row.findViewById(bubbleContainerId);
            if (bubble!=null) tintBubble(bubble,outgoing);
        } catch (Throwable ignored) { }
    }

    static void bindConversation(Activity activity) {
        View root=activity.getWindow().getDecorView();
        if (XposedHelpers.getAdditionalInstanceField(root,"nemotron.palette.conversation")!=null) return;
        XposedHelpers.setAdditionalInstanceField(root,"nemotron.palette.conversation",Boolean.TRUE);
        root.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            private boolean pending;
            private final Runnable refresh=() -> { pending=false; if (root.isAttachedToWindow()) refreshVisibleBubbles(root); };
            @Override public void onGlobalLayout() {
                if (pending) return;
                pending=true;
                root.postDelayed(refresh,48L);
            }
        });
        root.post(() -> refreshVisibleBubbles(root));
    }

    private static void refreshVisibleBubbles(View root) {
        if (bubbleContainerId==0) return;
        int[] rootPosition=new int[2];
        root.getLocationOnScreen(rootPosition);
        float middle=rootPosition[0]+root.getWidth()/2f;
        ArrayDeque<View> pending=new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            View view=pending.pop();
            if (view.getId()==bubbleContainerId && view.getWidth()>0 && view.getVisibility()==View.VISIBLE) {
                int[] position=new int[2];
                view.getLocationOnScreen(position);
                tintBubble(view,position[0]+view.getWidth()/2f>middle);
            }
            if (view instanceof android.view.ViewGroup) {
                android.view.ViewGroup group=(android.view.ViewGroup)view;
                for (int i=0;i<group.getChildCount();i++) {
                    View child=group.getChildAt(i);
                    if (child!=null) pending.push(child);
                }
            }
        }
    }

    private static void tintBubble(View bubble,boolean outgoing) {
        synchronized (originalBubbleDrawables) {
            Drawable background=bubble.getBackground();
            if (outgoing) {
                if (background==null) return;
                if (!originalBubbleDrawables.containsKey(bubble)) {
                    Drawable.ConstantState original=background.getConstantState();
                    if (original==null) return;
                    originalBubbleDrawables.put(bubble,original);
                }
                background=background.mutate();
                background.setTint(OUTGOING);
                background.setTintMode(PorterDuff.Mode.SRC_IN);
                if (background!=bubble.getBackground()) bubble.setBackground(background);
                if (!loggedSentBubble) {
                    loggedSentBubble=true;
                    de.robv.android.xposed.XposedBridge.log("Nemotron: native outgoing bubble drawable tinted");
                }
            } else {
                Drawable.ConstantState original=originalBubbleDrawables.remove(bubble);
                if (original!=null) bubble.setBackground(original.newDrawable(bubble.getResources()).mutate());
            }
        }
    }

    private static boolean isQuoteAccent(View view) {
        return quoteAccentId!=0 && view.getId()==quoteAccentId && "com.whatsapp".equals(view.getContext().getPackageName());
    }
}
