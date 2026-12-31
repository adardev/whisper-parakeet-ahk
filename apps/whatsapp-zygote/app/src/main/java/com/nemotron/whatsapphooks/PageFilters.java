package com.nemotron.whatsapphooks;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Enforce the role at the native query, model construction and publication boundaries. */
final class PageFilters {
    private static Class<?> rowType;
    private static Class<?> groupJid;
    private static Class<?> privateJid;
    private static final WeakHashMap<Object, Snapshot> presented = new WeakHashMap<>();
    private static final class Snapshot {
        final List<?> rows;
        final int size;
        Snapshot(List<?> rows) { this.rows = rows; size = rows.size(); }
    }

    static void install(ClassLoader loader,Class<?> fragment,Class<?> query) {
        rowType = XposedHelpers.findClass("X.1mw",loader);
        groupJid = XposedHelpers.findClass("com.whatsapp.infra.core.jid.GroupJid",loader);
        privateJid = XposedHelpers.findClass("com.whatsapp.infra.core.jid.UserJid",loader);
        Class<?> nativeAdapter = XposedHelpers.findClass("X.1d0",loader);
        // All native refreshes using A1m (including a return from a conversation)
        // get the right list even if the query object was reset to All.
        XposedHelpers.findAndHookMethod(fragment,"A1m",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                int role = role(p.thisObject);
                if (role != 0 && p.getResult() instanceof List) p.setResult(onlyRole((List<?>)p.getResult(),role));
            }
        });
        XposedHelpers.findAndHookMethod(nativeAdapter,"Cph",query,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { NativePages.filter(p.args[0],adapterRole(p.thisObject)); }
        });
        XposedHelpers.findAndHookMethod("X.1d3",loader,"Cph",query,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                NativePages.filter(p.args[0],adapterRole(XposedHelpers.getObjectField(p.thisObject,"A04")));
            }
        });
        XposedHelpers.findAndHookMethod(nativeAdapter,"Aol",new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) { NativePages.filter(p.getResult(),adapterRole(p.thisObject)); }
        });
        // Higher priority: normalize before GroupSearch; verify results after it.
        XposedHelpers.findAndHookMethod("X.1d1",loader,"performFiltering",CharSequence.class,new XC_MethodHook(100) {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Object owner = XposedHelpers.getObjectField(p.thisObject,"A01");
                NativePages.filter(XposedHelpers.getObjectField(owner,"A00"),adapterRole(owner));
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Object owner = XposedHelpers.getObjectField(p.thisObject,"A01");
                filterResult(p.getResult(),adapterRole(owner));
            }
        });
        XposedHelpers.findAndHookMethod("X.1d1",loader,"publishResults",CharSequence.class,
            XposedHelpers.findClass("android.widget.Filter$FilterResults",loader),new XC_MethodHook(100) {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Object owner = XposedHelpers.getObjectField(p.thisObject,"A01");
                    int role = adapterRole(owner);
                    NativePages.filter(XposedHelpers.getObjectField(owner,"A00"),role);
                    filterResult(p.args[1],role);
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Object owner = XposedHelpers.getObjectField(p.thisObject,"A01");
                    ensurePresented(owner);
                }
            });
        // Extremely cheap guard: only rescan when a different native list is
        // assigned, or its length changes. Handles refreshes outside Filter.
        XposedHelpers.findAndHookMethod(nativeAdapter,"getCount",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { ensurePresented(p.thisObject); }
        });
        XposedHelpers.findAndHookMethod(android.widget.BaseAdapter.class,"notifyDataSetChanged",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!nativeAdapter.isInstance(p.thisObject)) return;
                synchronized (presented) { presented.remove(p.thisObject); }
                ensurePresented(p.thisObject);
            }
        });
    }

    private static int role(Object page) { return NativePages.enabled ? NativePages.role(page) : 0; }
    private static int adapterRole(Object owner) {
        return owner == null ? 0 : role(XposedHelpers.getObjectField(owner,"A06"));
    }
    private static void filterResult(Object result,int role) {
        if (role == 0 || result == null) return;
        try {
            NativePages.filter(XposedHelpers.getObjectField(result,"A00"),role);
            Object rows = XposedHelpers.getObjectField(result,"A01");
            if (!(rows instanceof List)) return; // native null fallback is A1m()
            List<?> filtered = onlyRole((List<?>)rows,role);
            if (filtered != rows) {
                XposedHelpers.setObjectField(result,"A01",filtered);
                XposedHelpers.setIntField(result,"count",filtered.size());
            }
        } catch (Throwable t) { XposedBridge.log("Nemotron list result: " + t.getClass().getSimpleName()); }
    }
    private static void ensurePresented(Object owner) {
        int role = adapterRole(owner);
        if (role == 0) return;
        Object page = XposedHelpers.getObjectField(owner,"A06");
        Object value = XposedHelpers.getObjectField(page,"A0H");
        if (!(value instanceof List)) return;
        List<?> list = (List<?>)value;
        synchronized (presented) {
            Snapshot previous = presented.get(owner);
            if (previous != null && previous.rows == list && previous.size == list.size()) return;
            List<?> filtered = onlyRole(list,role);
            if (filtered != list) XposedHelpers.setObjectField(page,"A0H",filtered);
            presented.put(owner,new Snapshot(filtered));
        }
    }
    private static List<?> onlyRole(List<?> rows,int role) {
        ArrayList<Object> filtered = null;
        int size = rows.size();
        for (int i=0;i<size;i++) {
            Object row = rows.get(i);
            if (!allowed(row,role)) {
                if (filtered == null) filtered = new ArrayList<>(rows.subList(0,i));
            } else if (filtered != null) filtered.add(row);
        }
        return filtered == null ? rows : filtered;
    }
    private static boolean allowed(Object row,int role) {
        if (!rowType.isInstance(row)) return true;
        try {
            Object jid = XposedHelpers.callMethod(row,"getJid");
            if (jid == null) return true; // native headers, empty rows and archive controls
            if (groupJid.isInstance(jid)) return role == NativePages.GROUPS;
            if (privateJid.isInstance(jid)) return role == NativePages.CHATS;
            String raw = (String)XposedHelpers.callMethod(jid,"getRawString");
            if (raw == null) return true;
            if (role == NativePages.GROUPS) return raw.endsWith("@g.us");
            // Chats is the catch-all for non-group conversations. WhatsApp has
            // added verified/service JID formats beyond UserJid over time; an
            // allowlist here hid legitimate accounts (including OTP senders).
            return role == NativePages.CHATS && !raw.endsWith("@g.us");
        } catch (Throwable ignored) { return true; } // non-conversation adapter entries
    }
}
