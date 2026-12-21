package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/** Private, local settings exposed from WhatsApp's own overflow menu. */
final class FeatureSettings {
    private static final int MENU_ID = 0x6e6d0001;
    private static final String PREFS = "nemotron_features_v1";
    static final String ADS = "hide_ads";
    static final String MESSAGES = "retain_deleted_messages";
    static final String STATUSES = "retain_deleted_statuses";
    private static SharedPreferences prefs;
    static volatile boolean adsAvailable, messagesAvailable, statusesAvailable;

    static void initialize(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    static boolean enabled(String key) {
        return prefs != null && prefs.getBoolean(key, true);
    }
    static void installMenu(ClassLoader loader) {
        Class<?> home = XposedHelpers.findClass("com.whatsapp.home.ui.HomeActivity", loader);
        XC_MethodHook menuHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Menu menu = (Menu)p.args[0];
                if (menu.findItem(MENU_ID) != null) return;
                Activity activity = (Activity)p.thisObject;
                MenuItem item = menu.add(Menu.NONE, MENU_ID, Menu.NONE, "Nemotron");
                item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                item.setOnMenuItemClickListener(ignored -> { show(activity); return true; });
            }
        };
        XposedHelpers.findAndHookMethod(home,"onCreateOptionsMenu",Menu.class,menuHook);
        XposedHelpers.findAndHookMethod(home,"onPrepareOptionsMenu",Menu.class,menuHook);
    }
    private static void show(Activity activity) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = (int)(24 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding/2, padding, 0);
        toggle(content,"Hide ads in Updates",ADS,adsAvailable);
        toggle(content,"Keep deleted incoming messages",MESSAGES,messagesAvailable);
        toggle(content,"Keep deleted statuses until they expire",STATUSES,statusesAvailable);
        TextView info = new TextView(activity);
        info.setText("Retained items stay in WhatsApp and have a ⊘ marker by the time. Normal expiration and your own deletions still apply. Reopen WhatsApp after changing ad settings.");
        info.setTextSize(13);
        info.setPadding(0,padding/2,0,padding/2);
        content.addView(info);
        new AlertDialog.Builder(activity).setTitle("Nemotron").setView(content)
            .setPositiveButton("Done",null).show();
    }
    private static void toggle(LinearLayout parent,String title,String key,boolean available) {
        CheckBox check = new CheckBox(parent.getContext());
        check.setText(available ? title : title + " (unavailable on this build)");
        check.setEnabled(available);
        check.setChecked(available && enabled(key));
        check.setOnCheckedChangeListener((button,value) -> {
            prefs.edit().putBoolean(key,value).apply();
            if (ADS.equals(key)) Toast.makeText(parent.getContext(),"Reopen WhatsApp to refresh Updates",Toast.LENGTH_SHORT).show();
        });
        parent.addView(check);
    }
}
