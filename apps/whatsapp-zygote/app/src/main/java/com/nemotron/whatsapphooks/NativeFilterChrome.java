package com.nemotron.whatsapphooks;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.widget.FrameLayout;
import java.util.WeakHashMap;

/** Hide the native inbox chip strip at its actual view lifecycle. */
final class NativeFilterChrome {
    private static int inboxId, recyclerId, swipeId, comboId;
    private static final WeakHashMap<View, Boolean> wrappers = new WeakHashMap<>();

    static void install(Context context) {
        inboxId = context.getResources().getIdentifier("conversations_inbox_filters_container", "id", context.getPackageName());
        recyclerId = context.getResources().getIdentifier("conversations_swipe_to_reveal_filter_recycler_view", "id", context.getPackageName());
        swipeId = context.getResources().getIdentifier("conversations_swipe_to_reveal_container", "id", context.getPackageName());
        comboId = context.getResources().getIdentifier("conversations_swipe_to_reveal_header_combo", "id", context.getPackageName());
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
        for (View parent=wrapper;parent!=null;parent=parent.getParent() instanceof View?(View)parent.getParent():null) {
            ViewGroup.LayoutParams params=parent.getLayoutParams();
            if (params!=null && constrainHeight(parent,params)) parent.setLayoutParams(params);
        }
    }
    /** Native swipe animations keep explicit pixel heights on both containers. */
    static boolean constrainHeight(View view, ViewGroup.LayoutParams params) {
        int id=view.getId();
        if (!NativePages.enabled || id==View.NO_ID || id==0 || (id!=swipeId && id!=comboId) || params==null || params.height<=0) return false;
        View combo=id==comboId?view:view.findViewById(comboId);
        if (!(combo instanceof ViewGroup)) return false;
        ViewGroup group=(ViewGroup)combo;
        int otherHeight=0;
        for (int i=0;i<group.getChildCount();i++) {
            View child=group.getChildAt(i);
            if (child.getVisibility()!=View.VISIBLE || child instanceof ViewStub || blocked(child) || child.findViewById(recyclerId)!=null) continue;
            ViewGroup.LayoutParams childParams=child.getLayoutParams();
            otherHeight+=childParams!=null && childParams.height>=0?childParams.height:child.getMeasuredHeight();
        }
        if (params.height<=otherHeight) return false;
        params.height=otherHeight;
        return true;
    }
}
