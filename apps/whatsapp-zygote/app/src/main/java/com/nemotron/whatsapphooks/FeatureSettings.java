package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import de.robv.android.xposed.XposedHelpers;

/** Private, local settings available from a long-press on Home's overflow button. */
final class FeatureSettings {
    private static final String PREFS = "nemotron_features_v1";
    static final String ADS = "hide_ads";
    static final String MESSAGES = "retain_deleted_messages";
    static final String STATUSES = "retain_deleted_statuses";
    static final String VIEW_ONCE = "replay_incoming_view_once";
    private static SharedPreferences prefs;
    static volatile boolean adsAvailable, messagesAvailable, statusesAvailable, viewOnceAvailable;

    static void initialize(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    static void bindEntry(Activity activity,View root) {
        int id = activity.getResources().getIdentifier("menuitem_overflow","id",activity.getPackageName());
        View more = id == 0 ? null : root.findViewById(id);
        if (more == null || XposedHelpers.getAdditionalInstanceField(more,"nemotron.settings.entry") != null) return;
        XposedHelpers.setAdditionalInstanceField(more,"nemotron.settings.entry",true);
        more.setOnLongClickListener(view -> { show(activity); return true; });
    }
    static boolean enabled(String key) {
        return prefs != null && prefs.getBoolean(key, true);
    }
    private static void show(Activity activity) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = (int)(24 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding/2, padding, 0);
        toggle(content,"Hide ads in Updates",ADS,adsAvailable);
        toggle(content,"Keep deleted incoming messages",MESSAGES,messagesAvailable);
        toggle(content,"Keep deleted statuses until they expire",STATUSES,statusesAvailable);
        toggle(content,"Replay received view-once media",VIEW_ONCE,viewOnceAvailable);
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
