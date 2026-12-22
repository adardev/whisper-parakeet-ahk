package com.nemotron.whatsapphooks;

import android.content.Context;
import android.os.Message;
import android.util.SparseIntArray;
import java.util.Set;
import java.util.WeakHashMap;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/** Partition WhatsApp's unread-conversation set, then use its native badges. */
final class NativeBadges {
    private static final class Counts {
        final int chats, groups;
        Counts(int chats, int groups) { this.chats=chats; this.groups=groups; }
    }
    private static final class Refresh {
        final Object delegate;
        Counts counts;
        Refresh(Object delegate) { this.delegate=delegate; }
    }
    private static final ThreadLocal<Refresh> refresh=new ThreadLocal<>();
    private static final ThreadLocal<Context> rendering=new ThreadLocal<>();
    private static final WeakHashMap<Object,Counts> current=new WeakHashMap<>();

    static void install(ClassLoader loader) {
        Class<?> delegate=XposedHelpers.findClass("X.1Bt",loader);
        Class<?> groupJid=XposedHelpers.findClass("com.whatsapp.infra.core.jid.GroupJid",loader);
        Class<?> badgeModel=XposedHelpers.findClass("X.Vm5",loader);
        Class<?> visible=XposedHelpers.findClass("X.VZc",loader);
        Class<?> number=XposedHelpers.findClass("X.VZZ",loader);
        Object empty=XposedHelpers.getStaticObjectField(XposedHelpers.findClass("X.VZd",loader),"A00");

        XposedHelpers.findAndHookMethod("X.GMm",loader,"handleMessage",Message.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!NativePages.enabled || ((Message)p.args[0]).what!=0) return;
                Object owner=XposedHelpers.getObjectField(p.thisObject,"A00");
                if (!delegate.isInstance(owner)) return;
                p.setObjectExtra("previousRefresh",refresh.get());
                p.setObjectExtra("badgeRefresh",Boolean.TRUE);
                refresh.set(new Refresh(owner));
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!Boolean.TRUE.equals(p.getObjectExtra("badgeRefresh"))) return;
                Refresh previous=(Refresh)p.getObjectExtra("previousRefresh");
                if (previous==null) refresh.remove(); else refresh.set(previous);
            }
        });
        XposedHelpers.findAndHookMethod("X.0lt",loader,"A0d",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Refresh state=refresh.get();
                if (state==null || !(p.getResult() instanceof Set)) return;
                Set<?> unread=(Set<?>)p.getResult();
                int groups=0;
                for (Object jid:unread) if (groupJid.isInstance(jid)) groups++;
                state.counts=new Counts(unread.size()-groups,groups);
            }
        });
        XposedHelpers.findAndHookMethod(delegate,"A09",delegate,int.class,int.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!NativePages.enabled) return;
                int tab=(Integer)p.args[1];
                if (tab!=NativePages.CHATS && tab!=NativePages.GROUPS) return;
                Object owner=p.args[0];
                Object renderer=XposedHelpers.getObjectField(owner,"A0R");
                Refresh state=refresh.get();
                if (tab==NativePages.CHATS && state!=null && state.delegate==owner && state.counts!=null) {
                    Counts counts=state.counts;
                    synchronized (current) { current.put(renderer,counts); }
                    p.args[2]=counts.chats;
                    // The same native publication path updates the Groups tab.
                    XposedHelpers.callStaticMethod(delegate,"A09",owner,NativePages.GROUPS,counts.groups);
                } else if (tab==NativePages.GROUPS) {
                    Counts counts;
                    synchronized (current) { counts=current.get(renderer); }
                    if (counts!=null) p.args[2]=counts.groups;
                }
            }
        });
        XposedHelpers.findAndHookMethod("X.12r",loader,"A0A",Context.class,badgeModel,int.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!NativePages.enabled) return;
                SparseIntArray positions=(SparseIntArray)XposedHelpers.getObjectField(p.thisObject,"A00");
                int position=(Integer)p.args[2];
                if (positions==null || position<0) return;
                boolean groups=position==positions.get(NativePages.GROUPS,-1);
                boolean chats=position==positions.get(NativePages.CHATS,-1);
                if (!chats && !groups) return;
                Counts counts;
                synchronized (current) { counts=current.get(p.thisObject); }
                if (groups) {
                    int count=counts==null?0:counts.groups;
                    p.args[1]=count==0?empty:XposedHelpers.newInstance(visible,
                            XposedHelpers.newInstance(number,count),null);
                }
                p.setObjectExtra("previousRender",rendering.get());
                p.setObjectExtra("badgeRender",Boolean.TRUE);
                rendering.set((Context)p.args[0]);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!Boolean.TRUE.equals(p.getObjectExtra("badgeRender"))) return;
                Context previous=(Context)p.getObjectExtra("previousRender");
                if (previous==null) rendering.remove(); else rendering.set(previous);
            }
        });
        // Native badge offsets are in pixels. Keep the anchor, appearance,
        // accessibility, animation and lifetime owned by WhatsApp.
        for (String method:new String[]{"A08","A09"}) {
            XposedHelpers.findAndHookMethod("X.1TI",loader,method,int.class,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Context context=rendering.get();
                    if (context==null) return;
                    boolean horizontal="A08".equals(method);
                    int offset=Math.round((horizontal?2f:9f)*context.getResources().getDisplayMetrics().density);
                    Object state=XposedHelpers.getObjectField(XposedHelpers.getObjectField(p.thisObject,"A08"),"A03");
                    if (Integer.valueOf(offset).equals(XposedHelpers.getObjectField(state,horizontal?"A0D":"A0F"))
                            && Integer.valueOf(offset).equals(XposedHelpers.getObjectField(state,horizontal?"A0E":"A0G"))) {
                        p.setResult(null);
                    } else p.args[0]=offset;
                }
            });
        }
    }
}
