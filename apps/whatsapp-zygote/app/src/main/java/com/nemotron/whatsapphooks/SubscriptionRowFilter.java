package com.nemotron.whatsapphooks;

import android.content.Context;
import android.view.View;

/** Hides the Subscriptions entry from WhatsApp's native You page. */
final class SubscriptionRowFilter {
    private static int subscriptionsRowId;

    static void install(Context context) {
        subscriptionsRowId = context.getResources().getIdentifier(
                "subscriptions_row_item", "id", context.getPackageName());
        if (subscriptionsRowId == 0) throw new IllegalStateException("Subscriptions row ID missing");
    }

    static boolean isSubscriptionsRow(View view) {
        return view != null && subscriptionsRowId != 0 && view.getId() == subscriptionsRowId;
    }

    static void hideIfSubscriptionsRow(View view) {
        if (isSubscriptionsRow(view) && view.getVisibility() != View.GONE) {
            view.setVisibility(View.GONE);
        }
    }
}
