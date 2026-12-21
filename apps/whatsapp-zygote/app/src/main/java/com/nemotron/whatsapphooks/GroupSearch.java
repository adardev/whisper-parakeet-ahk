package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import de.robv.android.xposed.XC_MethodHook;
import android.widget.TextView;
import java.util.WeakHashMap;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Search only the group page's own native conversation adapter. */
final class GroupSearch {
    private static final WeakHashMap<Activity, EditText> fields = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Object> fragments = new WeakHashMap<>();
    private static final WeakHashMap<Activity, View> roots = new WeakHashMap<>();
    private static volatile Object nameResolver;
    private static volatile Object contactStore;
    private static final WeakHashMap<Activity,String> terms = new WeakHashMap<>();
    static void installFilterHooks(ClassLoader loader) {
        Class<?> rowClass = XposedHelpers.findClass("X.1mw",loader);
        Class<?> groupJid = XposedHelpers.findClass("X.0CY",loader);
        XposedHelpers.findAndHookMethod("X.1s8",loader,"A0H",XposedHelpers.findClass("X.11Q",loader),XposedHelpers.findClass("X.0CL",loader),XposedHelpers.findClass("X.1tx",loader),XposedHelpers.findClass("com.whatsapp.ui.wds.components.profilephoto.WDSProfilePhoto",loader),String.class,String.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws Throwable {
                if (!NativePages.enabled || nameResolver != null) return;
                Object resolver = XposedHelpers.findField(XposedHelpers.findClass("X.1s6",loader),"A0H").get(p.thisObject);
                Object provider = XposedHelpers.getObjectField(p.thisObject,"A0b");
                contactStore = XposedHelpers.callMethod(XposedHelpers.getObjectField(provider,"A00"),"get"); nameResolver = resolver;
            }
        });
        XposedHelpers.findAndHookMethod("X.1d1",loader,"performFiltering",CharSequence.class,new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!NativePages.enabled) return;
                Object owner = XposedHelpers.getObjectField(p.thisObject,"A01");
                Object page = XposedHelpers.getObjectField(owner,"A06");
                if (NativePages.role(page) != NativePages.GROUPS) return;
                Object query = XposedHelpers.getObjectField(owner,"A00");
                String text = p.args[0] == null ? "" : p.args[0].toString();
                if (text.isEmpty()) return;
                p.setObjectExtra("groupSearch",text);
                p.setObjectExtra("groupQuery",query);
                NativePages.filter(query,NativePages.GROUPS);
                XposedHelpers.setObjectField(query,"A02",null);
                p.args[0] = "";
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                String term = (String)p.getObjectExtra("groupSearch");
                if (term == null) return;
                Object query = p.getObjectExtra("groupQuery");
                XposedHelpers.setObjectField(query,"A02",term);
                if (p.getResult() == null) return;
                Object result = p.getResult();
                Object resultQuery = XposedHelpers.getObjectField(result,"A00");
                XposedHelpers.setObjectField(resultQuery,"A02",term);
                Object original = XposedHelpers.getObjectField(result,"A01");
                if (!(original instanceof List)) return;
                List<?> rows = (List<?>)original;
                ArrayList<Object> matches = new ArrayList<>();
                for (Object row : rows) {
                    if (!rowClass.isInstance(row)) continue;
                    Object jid = XposedHelpers.callMethod(row,"getJid");
                    if (jid == null || !Boolean.TRUE.equals(XposedHelpers.callStaticMethod(groupJid,"A0m",jid))) continue;
                    try {
                        Object contact = XposedHelpers.callMethod(contactStore,"A0C",jid);
                        if (contact == null) continue;
                        String name = (String)XposedHelpers.callMethod(nameResolver,"A0h",contact,14);
                        if (name != null && normalized(name).contains(normalized(term))) matches.add(row);
                    } catch (Throwable t) { XposedBridge.log(t); }
                }
                XposedHelpers.setObjectField(result,"A01",matches);
                XposedHelpers.setIntField(result,"count",matches.size());
                XposedBridge.log("Nemotron group name matches " + matches.size() + " of " + rows.size());
            }
        });
    }
    private static String normalized(String text) {
        return java.text.Normalizer.normalize(text,java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT);
    }
    static void register(Object fragment, View root) {
        Activity a = (Activity)XposedHelpers.callMethod(fragment,"requireActivity"); fragments.put(a,fragment); roots.put(a,root); install(fragment,root);
    }
    static void unregister(Object fragment) {
        Activity activity = (Activity)XposedHelpers.callMethod(fragment,"requireActivity");
        if (fragments.get(activity)==fragment) { fields.remove(activity); roots.remove(activity); fragments.remove(activity); terms.remove(activity); }
    }
    static void install(Object fragment, View root) {
        int textId = root.getResources().getIdentifier("search_text", "id", root.getContext().getPackageName());
        View old = root.findViewById(textId);
        if (!(old instanceof TextView) || old instanceof EditText || !(old.getParent() instanceof ViewGroup)) return;
        TextView label = (TextView)old;
        ViewGroup parent = (ViewGroup)old.getParent();
        Activity activity = (Activity)XposedHelpers.callMethod(fragment,"requireActivity");
        EditText edit = new EditText(root.getContext());
        edit.setId(textId);
        edit.setSingleLine(true);
        edit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, label.getTextSize());
        edit.setTypeface(label.getTypeface());
        edit.setTextColor(Color.WHITE);
        edit.setHintTextColor(label.getCurrentTextColor());
        edit.setHint("Search group chats");
        edit.setPadding(label.getPaddingLeft(),0,label.getPaddingRight(),0);
        edit.setBackgroundColor(Color.TRANSPARENT);
        edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        edit.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        edit.setFocusableInTouchMode(true);
        edit.setSelectAllOnFocus(false);
        int index = parent.indexOfChild(old);
        ViewGroup.LayoutParams params = old.getLayoutParams();
        parent.removeView(old);
        parent.addView(edit,index,params);
        parent.setContentDescription("Search group chats");
        parent.setOnClickListener(v -> focus(activity));
        fields.put(activity,edit);
        String saved = terms.get(activity); if (saved != null && !saved.isEmpty()) edit.setText(saved);
        edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
            public void onTextChanged(CharSequence s,int start,int before,int count) {
                try {
                    terms.put(activity,s.toString());
                    Object adapter = XposedHelpers.getObjectField(fragment,"A05");
                    if (adapter == null) return;
                    Object q = XposedHelpers.callMethod(fragment,"A1i");
                    q = XposedHelpers.callMethod(q,"A00");
                    XposedHelpers.setObjectField(q,"A02",s.toString());
                    NativePages.filter(q,NativePages.GROUPS);
                    XposedHelpers.callMethod(fragment,"ABi",q);
                } catch (Throwable t) { XposedBridge.log(t); }
            }
            public void afterTextChanged(Editable s) { }
        });
        edit.setOnEditorActionListener((v,action,event) -> {
            ((InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(edit.getWindowToken(),0);
            edit.clearFocus(); return true;
        });
    }
    static boolean focus(Activity activity) {
        EditText edit = fields.get(activity);
        if (edit == null || !edit.isAttachedToWindow()) return false;
        edit.requestFocus();
        edit.post(() -> ((InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(edit,InputMethodManager.SHOW_IMPLICIT));
        return true;
    }
    static void bindToolbar(Activity activity,View root) {
        if (XposedHelpers.getIntField(activity,"A01") != NativePages.GROUPS) return;
        Object page = fragments.get(activity); View pageRoot = roots.get(activity);
        if (page != null && pageRoot != null && pageRoot.isAttachedToWindow()) install(page,pageRoot);
        int id = root.getResources().getIdentifier("menuitem_search","id",activity.getPackageName());
        View icon = root.findViewById(id);
        if (icon != null && icon.getVisibility() != View.GONE) icon.setVisibility(View.GONE);
    }
}
