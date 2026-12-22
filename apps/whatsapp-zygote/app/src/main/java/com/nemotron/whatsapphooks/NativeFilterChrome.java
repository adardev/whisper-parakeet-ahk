package com.nemotron.whatsapphooks;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import java.util.WeakHashMap;

/** Hide the native inbox chip strip at its actual view lifecycle. */
final class NativeFilterChrome {
    private static int inboxId, recyclerId;
    private static final WeakHashMap<View, Boolean> wrappers = new WeakHashMap<>();

    static void install(Context context) {
        inboxId = context.getResources().getIdentifier("conversations_inbox_filters_container", "id", context.getPackageName());
        recyclerId = context.getResources().getIdentifier("conversations_swipe_to_reveal_filter_recycler_view", "id", context.getPackageName());
    }

    static boolean blocked(View view) {
        if (!NativePages.enabled) return false;
        int id = view.getId();
        return id != 0 && id != View.NO_ID && (id == inboxId || id == recyclerId)
                || wrappers.containsKey(view);
    }

    static void attached(View view) {
        if (!blocked(view)) return;
        if (view.getVisibility() != View.GONE) view.setVisibility(View.GONE);
        if (view.getId() != recyclerId || !(view.getParent() instanceof FrameLayout)) return;
        FrameLayout wrapper = (FrameLayout) view.getParent();
        // Both native layouts inflate an anonymous FrameLayout around the chip
        // RecyclerView. The outer swipe header also contains Locked Chats and
        // other rows, so only suppress this immediate, dedicated wrapper.
        if (wrapper.getId() != View.NO_ID) return;
        wrappers.put(wrapper, true);
        if (wrapper.getVisibility() != View.GONE) wrapper.setVisibility(View.GONE);
    }
}
