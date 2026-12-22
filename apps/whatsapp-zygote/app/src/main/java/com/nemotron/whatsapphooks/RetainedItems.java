package com.nemotron.whatsapphooks;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.text.SpannableStringBuilder;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/** Mark explicit inbound revocations while retaining only already-stored ordinary items. */
final class RetainedItems {
    private static final long DAY = 86400000L;
    private static final String MARKER = "  ⊘";
    private static final String LEGACY_MARKER = " · Deleted";
    private static SharedPreferences markers;

    static void initialize(Context context) {
        markers = context.getSharedPreferences("nemotron_revocation_markers_v1",Context.MODE_PRIVATE);
    }

    static void installMessages(ClassLoader loader) {
        Class<?> store = XposedHelpers.findClass("X.1B1",loader);
        Class<?> message = XposedHelpers.findClass("X.17N",loader);
        Class<?> revoke = XposedHelpers.findClass("X.1zt",loader);
        // FEI (admin revoke) shadows A01 with a UserJid. Resolve the original
        // message ID from the declaring base class, not from the subclass.
        final java.lang.reflect.Field revokedMessageId;
        try {
            revokedMessageId=revoke.getDeclaredField("A01");
            revokedMessageId.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Revoked message ID field unavailable",e);
        }
        Class<?> keyClass = XposedHelpers.findClass("X.1yK",loader);
        Class<?> resultClass = XposedHelpers.findClass("X.Fzy",loader);
        Class<?> noAckClass = XposedHelpers.findClass("X.OMf",loader);
        Class<?> rowClass = XposedHelpers.findClass("X.MHg",loader);
        // The adapter returns a bound native conversation bubble with getFMessage().
        XposedHelpers.findAndHookMethod("X.5zy",loader,"getView",int.class,View.class,ViewGroup.class,
            new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (!rowClass.isInstance(p.getResult())) return;
                    View row = (View)p.getResult();
                    try {
                        Object msg = XposedHelpers.callMethod(row,"getFMessage");
                        if (msg == null) return;

                        Object key = XposedHelpers.getObjectField(msg,"A0j");
                        String marker = messageMarker(key);
                        int dateId = row.getResources().getIdentifier("date","id",row.getContext().getPackageName());
                        View date = row.findViewById(dateId);
                        if (date instanceof TextView) decorate((TextView)date, FeatureSettings.enabled(FeatureSettings.MESSAGES) && marked(marker,false));
                    } catch (Throwable ignored) { }
                }
            });
        // Resolve the exact preceding message using the store's native key lookup.
        // If the original is absent, unknown, outgoing or view-once, the native
        // revoke path is allowed to run normally.
        XposedHelpers.findAndHookMethod(store,"A01",store,message,int.class,boolean.class,boolean.class,
            new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!FeatureSettings.enabled(FeatureSettings.MESSAGES) || !revoke.isInstance(p.args[1])) return;
                    try {
                        Object notification = p.args[1];
                        Object receivedKey = XposedHelpers.getObjectField(notification,"A0j");
                        if (XposedHelpers.getBooleanField(receivedKey,"A02")) return;
                        Object chat = XposedHelpers.getObjectField(receivedKey,"A00");
                        String remote = raw(chat);
                        if (!isConversation(remote)) return;
                        Object targetId = revokedMessageId.get(notification);
                        if (!(targetId instanceof String) || ((String)targetId).isEmpty()) return;
                        Object key = XposedHelpers.newInstance(keyClass,chat,targetId,false);
                        Object provider = XposedHelpers.getObjectField(p.args[0],"A02");
                        Object accessor = XposedHelpers.callMethod(provider,"get");
                        Object db = XposedHelpers.getObjectField(accessor,"A02");
                        Object original = XposedHelpers.callMethod(db,"Axd",key);
                        if (!message.isInstance(original) || revoke.isInstance(original) || !ordinaryIncoming(original,remote,(String)targetId)) return;
                        Object originalKey = XposedHelpers.getObjectField(original,"A0j");
                        String mark = messageMarker(originalKey);
                        Object none = XposedHelpers.getStaticObjectField(noAckClass,"A00");
                        Object result = XposedHelpers.newInstance(resultClass,none,false);
                        if (remember(mark)) p.setResult(result);
                    } catch (Throwable t) { logFailure("message revoke",t); }
                }
            });
        FeatureSettings.messagesAvailable = true;
    }

    static void installStatuses(ClassLoader loader) {
        Class<?> manager = XposedHelpers.findClass("X.GLq",loader);
        Class<?> keyClass = XposedHelpers.findClass("X.FE2",loader);
        Class<?> actorClass = XposedHelpers.findClass("X.0Cd",loader);
        Class<?> statusClass = XposedHelpers.findClass("X.Ga3",loader);
        Class<?> resultClass = XposedHelpers.findClass("X.FQq",loader);
        Object didntStore = null;
        for (Object candidate : resultClass.getEnumConstants()) {
            if (candidate instanceof Enum && "DIDNT_STORE".equals(((Enum<?>)candidate).name())) didntStore = candidate;
        }
        if (didntStore == null) throw new IllegalStateException("Native status result missing");
        final Object nativeNoWrite = didntStore;
        Class<?> playback = XposedHelpers.findClass("com.whatsapp.status.playback.fragment.StatusPlaybackContactFragment",loader);
        XposedHelpers.findAndHookMethod(playback,"A0E",statusClass,playback,long.class,new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!FeatureSettings.enabled(FeatureSettings.STATUSES) || !(p.getResult() instanceof String)) return;
                try {
                    Object key = XposedHelpers.callMethod(p.args[0],"A0C");
                    if (marked(statusMarker(key),true)) p.setResult(p.getResult()+MARKER);
                } catch (Throwable ignored) { }
            }
        });
        // A03 handles explicit status revocation for the stored FStatus key. Its
        // ordinary expiry and cleanup paths are separate and are not hooked.
        XposedHelpers.findAndHookMethod(manager,"A03",actorClass,keyClass,keyClass,manager,String.class,boolean.class,boolean.class,
            new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!FeatureSettings.enabled(FeatureSettings.STATUSES)) return;
                    try {
                        Object revokeKey = p.args[1], targetKey = p.args[2];
                        if (revokeKey == null || targetKey == null || !Boolean.TRUE.equals(p.args[6])) return;
                        if (XposedHelpers.getBooleanField(revokeKey,"A03") || XposedHelpers.getBooleanField(targetKey,"A03")) return;
                        if (!"status@broadcast".equals(raw(XposedHelpers.getObjectField(targetKey,"A00")))) return;
                        Object author = XposedHelpers.getObjectField(targetKey,"A01");
                        if (author == null || !author.equals(XposedHelpers.getObjectField(revokeKey,"A01"))) return;
                        Object provider = XposedHelpers.getObjectField(p.args[3],"A02");
                        Object statusStore = XposedHelpers.callMethod(provider,"get");
                        Object original = XposedHelpers.callMethod(statusStore,"A0T",targetKey);
                        if (!statusClass.isInstance(original)) return;
                        Object state = XposedHelpers.getObjectField(original,"A0X");
                        if (!(state instanceof Enum)) return;
                        String stateName = ((Enum<?>)state).name();
                        if (!"RECEIVED".equals(stateName) && !"VIEWING".equals(stateName) && !"VIEWED".equals(stateName)) return;
                        Object storedKey = XposedHelpers.callMethod(original,"A0C");
                        if (XposedHelpers.getBooleanField(storedKey,"A03")) return;
                        if (remember(statusMarker(storedKey))) p.setResult(nativeNoWrite);
                    } catch (Throwable t) { logFailure("status revoke",t); }
                }
            });
        FeatureSettings.statusesAvailable = true;
    }

    private static boolean ordinaryIncoming(Object message,String remote,String id) {
        Object key = XposedHelpers.getObjectField(message,"A0j");
        if (XposedHelpers.getBooleanField(key,"A02") || !remote.equals(raw(XposedHelpers.getObjectField(key,"A00"))) || !id.equals(XposedHelpers.getObjectField(key,"A01"))) return false;
        int type = XposedHelpers.getIntField(message,"A0i");
        // The explicit revoke and exact existing message key establish eligibility
        // across content formats. Leave system entries and view-once types native.
        return type >= 0 && type != 7 && type != 15 && type != 42 && type != 43 && type != 78 && type != 82;
    }
    private static boolean isConversation(String remote) {
        return remote != null && (remote.endsWith("@s.whatsapp.net") || remote.endsWith("@lid") || remote.endsWith("@g.us"));
    }
    private static String raw(Object jid) {
        return jid == null ? null : (String)XposedHelpers.callMethod(jid,"getRawString");
    }
    private static String messageMarker(Object key) {
        return hash("m",raw(XposedHelpers.getObjectField(key,"A00")),(String)XposedHelpers.getObjectField(key,"A01"));
    }
    private static String statusMarker(Object key) {
        return hash("s",raw(XposedHelpers.getObjectField(key,"A00")),raw(XposedHelpers.getObjectField(key,"A01")),(String)XposedHelpers.getObjectField(key,"A02"));
    }
    private static String hash(String kind,String... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(kind.getBytes(StandardCharsets.UTF_8));
            for (String part : parts) { if (part == null || part.isEmpty()) return null; digest.update((byte)0); digest.update(part.getBytes(StandardCharsets.UTF_8)); }
            StringBuilder output = new StringBuilder(kind);
            for (byte b : digest.digest()) output.append(String.format(Locale.ROOT,"%02x",b & 255));
            return output.toString();
        } catch (Exception ignored) { return null; }
    }
    private static boolean remember(String hash) {
        if (markers == null || hash == null) return false;
        if (markers.contains(hash)) return true;
        // Record a marker before keeping the item: if metadata cannot be written,
        // do not suppress the native revoke. Contents are not copied to this store.
        return markers.edit().putLong(hash,System.currentTimeMillis()).commit();
    }
    private static boolean marked(String hash,boolean status) {
        if (markers == null || hash == null) return false;
        long timestamp = markers.getLong(hash,0);
        return timestamp > 0 && (!status || System.currentTimeMillis()-timestamp <= DAY);
    }
    private static void decorate(TextView label,boolean retained) {
        CharSequence current = label.getText();
        if (current == null) return;
        if (current.toString().endsWith(LEGACY_MARKER)) {
            current=current.subSequence(0,current.length()-LEGACY_MARKER.length());
            label.setText(current);
        }
        boolean decorated = current.toString().endsWith(MARKER);
        if (retained && !decorated) label.setText(new SpannableStringBuilder(current).append(MARKER));
        else if (!retained && decorated) label.setText(current.subSequence(0,current.length()-MARKER.length()));
    }
    private static void logFailure(String name,Throwable e) {
        // Exceptions from WhatsApp may include contact/message identifiers.
        XposedBridge.log("Nemotron: " + name + " skipped (" + e.getClass().getSimpleName() + ")");
    }
}
