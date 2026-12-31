package com.nemotron.whatsapphooks;


import android.content.res.ColorStateList;
import android.content.Context;
import android.content.res.Resources;

import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;



/** Applies the reviewed palette to WhatsApp's native resource and drawing paths. */
final class WhatsAppPalette {
    private static final int OLD_BLUE=0xff53bdeb, BLUE=0xff0091ff;
    private static final int OLD_OUTGOING=0xff005c4b, OUTGOING=0xff1dab59;
    private static final int OLD_UNREAD=0xff00a884, UNREAD=0xff25d366;
    private static final int OLD_CANVAS=0xff0b141a, OLD_CANVAS_ALT=0xff0a1014, OLD_INPUT_SURFACE=0xff20272b, AMOLED=0xff000000;
    private static volatile int quoteAccentId, quotedBubbleId, dateWrapperId, stickerRowId, statusId, typingBubbleId;
    private static volatile boolean loggedSentBubble;

    static void install(Context context) {
        guard("native outgoing bubble",() -> XposedHelpers.findAndHookMethod("X.MHg",context.getClassLoader(),"getOrCreateBubbleDrawState",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Object message=XposedHelpers.callMethod(p.thisObject,"getFMessage");
                    if (message==null) return;
                    Object key=XposedHelpers.getObjectField(message,"A0j");
                    Object state=p.getResult();
                    if (state==null) return;
                    Drawable drawable=(Drawable)XposedHelpers.getObjectField(state,"A05");
                    Object tinted=XposedHelpers.getAdditionalInstanceField(state,"nemotron.outgoing.tint");
                    boolean outgoing=XposedHelpers.getBooleanField(key,"A02");
                    // Keep WhatsApp's native incoming-message fill. Only sent
                    // bubbles use the chosen Nemotron palette color.
                    if (!outgoing) return;
                    int color=OUTGOING;
                    Object priorColor=XposedHelpers.getAdditionalInstanceField(state,"nemotron.bubble.color");
                    if (drawable==tinted && Integer.valueOf(color).equals(priorColor)) return;
                    if (drawable==tinted) {
                        Object original=XposedHelpers.getAdditionalInstanceField(state,"nemotron.outgoing.original");
                        if (original instanceof Drawable) drawable=(Drawable)original;
                    }
                    if (drawable==null) return;
                    Drawable.ConstantState original=drawable.getConstantState();
                    if (original==null) return;
                    XposedHelpers.setAdditionalInstanceField(state,"nemotron.outgoing.original",drawable);
                    drawable=original.newDrawable(((View)p.thisObject).getResources()).mutate();
                    drawable.setColorFilter(new android.graphics.PorterDuffColorFilter(color,PorterDuff.Mode.SRC_IN));
                    XposedHelpers.setObjectField(state,"A05",drawable);
                    XposedHelpers.setAdditionalInstanceField(state,"nemotron.outgoing.tint",drawable);
                    XposedHelpers.setAdditionalInstanceField(state,"nemotron.bubble.color",color);
                    if (!loggedSentBubble) {
                        loggedSentBubble=true;
                        de.robv.android.xposed.XposedBridge.log("Nemotron: native message bubble palette active");
                    }
                } catch (Throwable ignored) { }
            }
        }));
        quoteAccentId=context.getResources().getIdentifier("quoted_color","id",context.getPackageName());
        quotedBubbleId=context.getResources().getIdentifier("bubble_quoted_message_frame","id",context.getPackageName());
        dateWrapperId=context.getResources().getIdentifier("date_wrapper","id",context.getPackageName());
        stickerRowId=context.getResources().getIdentifier("conversation_row_sticker","id",context.getPackageName());
        statusId=context.getResources().getIdentifier("status","id",context.getPackageName());
        typingBubbleId=context.getResources().getIdentifier("typing_indicator_bubble","id",context.getPackageName());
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
                View view=(View)p.thisObject;
                p.args[0]=(isQuotedBubble(view)||isTypingBubble(view))?AMOLED:map((Integer)p.args[0]);
            }
        }));
        guard("quoted reply accent",() -> XposedHelpers.findAndHookMethod(View.class,"setBackground",Drawable.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (isQuoteAccent(view)) p.args[0]=new android.graphics.drawable.ColorDrawable(BLUE);
                else if (isTypingBubble(view)) p.args[0]=typingBubbleBackground(view);
                else if (isQuotedBubble(view)) p.args[0]=quotedBubbleBackground(view);
            }
        }));
        guard("quoted reply resource background",() -> XposedHelpers.findAndHookMethod(View.class,"setBackgroundResource",int.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View view=(View)p.thisObject;
                if (isQuotedBubble(view)) {
                    view.setBackground(quotedBubbleBackground(view));
                    p.setResult(null);
                }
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
        if (rgb==(OLD_CANVAS&0x00ffffff)) return alpha|(AMOLED&0x00ffffff);
        if (rgb==(OLD_CANVAS_ALT&0x00ffffff)) return alpha|(AMOLED&0x00ffffff);
        if (rgb==(OLD_INPUT_SURFACE&0x00ffffff)) return alpha|(AMOLED&0x00ffffff);
        if (rgb==(OLD_OUTGOING&0x00ffffff)) return alpha|(OUTGOING&0x00ffffff);
        if (rgb==(OLD_UNREAD&0x00ffffff)) return alpha|(UNREAD&0x00ffffff);
        return color;
    }

    static void onViewReady(View view) {
        if (isQuoteAccent(view)) view.setBackgroundColor(BLUE);
        if (isTypingBubble(view)) view.setBackground(typingBubbleBackground(view));
        if (isQuotedBubble(view)) view.setBackground(quotedBubbleBackground(view));
        if (dateWrapperId!=0 && view.getId()==dateWrapperId && "com.whatsapp".equals(view.getContext().getPackageName())
                && XposedHelpers.getAdditionalInstanceField(view,"nemotron.sticker.date.listener")==null) {
            XposedHelpers.setAdditionalInstanceField(view,"nemotron.sticker.date.listener",true);
            view.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> tintStickerDate(v));
            view.post(() -> tintStickerDate(view));
        }
    }

    private static boolean isTypingBubble(View view) {
        return typingBubbleId!=0 && view.getId()==typingBubbleId
                && "com.whatsapp".equals(view.getContext().getPackageName());
    }

    private static boolean isQuotedBubble(View view) {
        return quotedBubbleId!=0 && view.getId()==quotedBubbleId
                && "com.whatsapp".equals(view.getContext().getPackageName());
    }

    private static Drawable quotedBubbleBackground(View view) {
        GradientDrawable background=new GradientDrawable();
        background.setColor(AMOLED);
        background.setCornerRadius(dp(view,14));
        return background;
    }

    private static Drawable typingBubbleBackground(View view) {
        GradientDrawable background=new GradientDrawable();
        background.setColor(AMOLED);
        float radius=view.getHeight()>0?view.getHeight()/2f:dp(view,24);
        background.setCornerRadius(radius);
        return background;
    }

    private static float dp(View view,float value) {
        return value*view.getResources().getDisplayMetrics().density;
    }

    private static void tintStickerDate(View date) {
        try {
            View parent=date;
            while (parent!=null && parent.getId()!=stickerRowId) {
                android.view.ViewParent next=parent.getParent();
                parent=next instanceof View?(View)next:null;
            }
            if (parent==null) return;
            View status=date.findViewById(statusId);
            boolean outgoing=status!=null && status.getVisibility()==View.VISIBLE;
            if (outgoing) {
                if (XposedHelpers.getAdditionalInstanceField(date,"nemotron.sticker.date.tinted")==null) {
                    XposedHelpers.setAdditionalInstanceField(date,"nemotron.sticker.date.original",date.getBackgroundTintList());
                    XposedHelpers.setAdditionalInstanceField(date,"nemotron.sticker.date.tinted",true);
                }
                date.setBackgroundTintList(ColorStateList.valueOf(OUTGOING));
            } else if (XposedHelpers.getAdditionalInstanceField(date,"nemotron.sticker.date.tinted")!=null) {
                date.setBackgroundTintList((ColorStateList)XposedHelpers.getAdditionalInstanceField(date,"nemotron.sticker.date.original"));
                XposedHelpers.removeAdditionalInstanceField(date,"nemotron.sticker.date.tinted");
                XposedHelpers.removeAdditionalInstanceField(date,"nemotron.sticker.date.original");
            }
        } catch (Throwable ignored) { }
    }

    private static boolean isQuoteAccent(View view) {
        return quoteAccentId!=0 && view.getId()==quoteAccentId && "com.whatsapp".equals(view.getContext().getPackageName());
    }
}
