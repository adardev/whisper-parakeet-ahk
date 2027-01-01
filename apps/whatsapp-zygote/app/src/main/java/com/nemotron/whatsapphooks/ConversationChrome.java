package com.nemotron.whatsapphooks;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RelativeLayout;
import java.util.WeakHashMap;
import de.robv.android.xposed.XposedHelpers;

/** Keep the real conversation controls and draw their chrome around the native layout. */
final class ConversationChrome {
    private static final WeakHashMap<View, int[]> listInsets = new WeakHashMap<>();
    private static final WeakHashMap<View, Runnable> pendingChromeRestore = new WeakHashMap<>();
    private static final WeakHashMap<View, Float> fixedTranslationX = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> fixedAlpha = new WeakHashMap<>();
    static boolean isConversation(Activity activity) {
        return "com.whatsapp.Conversation".equals(activity.getClass().getName());
    }

    static void bind(Activity activity) {
        View root = activity.getWindow().getDecorView();
        if (XposedHelpers.getAdditionalInstanceField(root,"nemotron.conversation.chrome") != null) return;
        XposedHelpers.setAdditionalInstanceField(root,"nemotron.conversation.chrome",true);
        root.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            boolean pending;
            @Override public void onGlobalLayout() {
                // WhatsApp resizes the conversation while the native trays
                // are dragged. Reapplying toolbar/list chrome on every drag
                // frame competes with that animation and adds avoidable work.
                if (Entry.isTrayVisible(root)) return;
                if (pending) return;
                pending=true;
                root.postOnAnimation(() -> {
                    pending=false;
                    if (root.isAttachedToWindow() && !activity.isFinishing() && !Entry.isTrayVisible(root)) apply(root);
                });
            }
        });
        // The Activity can create the toolbar after super.onCreate. Let its
        // first layout finish, then settle the modified geometry before draw.
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            int passes;
            @Override public boolean onPreDraw() {
                View toolbar=find(root,"toolbar");
                View contact=find(root,"conversation_contact");
                if (toolbar==null || contact==null || toolbar.getWidth()==0) return true;
                apply(root);
                if (passes++<3 && (root.isLayoutRequested() || toolbar.isLayoutRequested() || contact.getWidth()==0)) {
                    root.postInvalidateOnAnimation();
                    return false;
                }
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                return true;
            }
        });
        apply(root);
    }

    private static void apply(View root) {
        ComposerChrome.apply(root);
        View conversation = find(root,"conversation_root_layout");
        View toolbar = find(root,"toolbar");
        View header = find(root,"search_fragment_and_toolbar_holder");
        View contact = find(root,"conversation_contact");
        View list = root.findViewById(android.R.id.list);
        if (conversation == null || !(toolbar instanceof ViewGroup) || header == null || list == null) return;
        // Keep the chat capsule attached throughout Activity transitions. A
        // temporary isShown()==false while the native contact view is being
        // rebound used to remove and recreate only the left capsule, while the
        // action capsule stayed visible.
        // Build the left chrome as soon as the conversation toolbar exists,
        // even while WhatsApp keeps the contact subtree GONE during entry.
        Chrome chrome = (Chrome)XposedHelpers.getAdditionalInstanceField(toolbar,"nemotron.chrome");
        boolean normal = contact != null && toolbar.getWidth() > 0 && (contact.getVisibility()!=View.GONE || chrome==null);
        if (normal) {
            Runnable pending=pendingChromeRestore.remove(toolbar);
            if (pending!=null) toolbar.removeCallbacks(pending);
            if (chrome == null) {
                chrome = new Chrome((ViewGroup)toolbar,contact);
                XposedHelpers.setAdditionalInstanceField(toolbar,"nemotron.chrome",chrome);
            }
            if (chrome.contact!=contact) {
                unpinContactTree(chrome.contact);
                unpinAlphaTree(chrome.contact);
                chrome.contact=contact;
            }
            if (toolbar.getBackground() != chrome) toolbar.setBackground(chrome);
            clear(contact);
            clear(header);
            chrome.hideDivider();
            View nameHolder=find(contact,"conversation_contact_name_holder");
            if (nameHolder==null) nameHolder=contact;
            ((ViewGroup)toolbar).setClipChildren(false); ((ViewGroup)toolbar).setClipToPadding(false);
            if (contact instanceof ViewGroup) { ((ViewGroup)contact).setClipChildren(false); ((ViewGroup)contact).setClipToPadding(false); }
            if (nameHolder instanceof ViewGroup) { ((ViewGroup)nameHolder).setClipChildren(false); ((ViewGroup)nameHolder).setClipToPadding(false); }
            Integer originalPadding=(Integer)XposedHelpers.getAdditionalInstanceField(nameHolder,"nemotron.name.start.padding");
            if (originalPadding==null) {
                originalPadding=nameHolder.getPaddingStart();
                XposedHelpers.setAdditionalInstanceField(nameHolder,"nemotron.name.start.padding",originalPadding);
            }
            int namePadding=Math.max(0,originalPadding-dp(nameHolder,9));
            if (nameHolder.getPaddingStart()!=namePadding)
                nameHolder.setPaddingRelative(namePadding,nameHolder.getPaddingTop(),nameHolder.getPaddingEnd(),nameHolder.getPaddingBottom());
            View back = find(toolbar,"whatsapp_toolbar_home");
            if (back != null && back.getVisibility() != View.GONE) back.setVisibility(View.GONE);
            chrome.hideNavigationIcon();
            int inset = dp(toolbar,5);
            if (toolbar.getPaddingStart()!=inset || toolbar.getPaddingEnd()!=inset)
                toolbar.setPaddingRelative(inset,toolbar.getPaddingTop(),inset,toolbar.getPaddingBottom());
            alignPills((ViewGroup)toolbar,contact);
            if (contact.getVisibility()!=View.GONE && contact.getWidth()>0) {
                alignContactText((ViewGroup)toolbar,contact);
                constrainContactText((ViewGroup)toolbar,contact);
                pinContactTree(contact);
                pinAlphaTree(contact);
                View photo=find(toolbar,"conversation_contact_photo");
                pinContactTree(photo);
                pinAlphaTree(photo);
            }
            chrome.invalidateSelf();
        } else if (chrome != null) {
            if (!pendingChromeRestore.containsKey(toolbar)) {
                Chrome restoreChrome=chrome;
                Runnable restore=() -> {
                    pendingChromeRestore.remove(toolbar);
                    if (!root.isAttachedToWindow() || contact!=null && contact.getVisibility()!=View.GONE && toolbar.getWidth()>0) return;
                    if (toolbar.getBackground()==restoreChrome) {
                        toolbar.setBackground(restoreChrome.original);
                        toolbar.setPaddingRelative(restoreChrome.startPadding,toolbar.getPaddingTop(),restoreChrome.endPadding,toolbar.getPaddingBottom());
                        restoreChrome.restoreNavigationIcon();
                        restoreChrome.restoreDivider();
                    }
                    View photo=find(toolbar,"conversation_contact_photo");
                    unpinContactTree(contact);
                    unpinAlphaTree(contact);
                    unpinContactTree(photo);
                    unpinAlphaTree(photo);
                    resetPillPosition(contact);
                    resetPillPosition(photo);
                    resetPillPosition(findActionMenu((ViewGroup)toolbar));
                };
                pendingChromeRestore.put(toolbar,restore);
                toolbar.postDelayed(restore,400L);
            }
            return;
        }

        View footer = find(root,"footer");
        View entry = find(root,"edit_layout");
        View container = find(root,"footer_container");
        View layout = find(root,"conversation_layout");
        View bannerContainer=find(root,"banner_container");
        View bannerContent=find(root,"banner_content");
        View readOnlyContainer=find(root,"read_only_chat_info_container");
        View readOnlyContent=find(root,"read_only_chat_info_content");
        clear(layout);
        clear(find(root,"header"));
        clear(find(root,"toolbar_container"));
        clear(header);
        clear(bannerContainer);
        clear(bannerContent);
        clear(readOnlyContainer);
        clear(readOnlyContent);
        if (bannerContainer instanceof ViewGroup) {
            ((ViewGroup)bannerContainer).setClipChildren(false);
            ((ViewGroup)bannerContainer).setClipToPadding(false);
        }
        if (bannerContent instanceof ViewGroup) {
            ((ViewGroup)bannerContent).setClipChildren(false);
            ((ViewGroup)bannerContent).setClipToPadding(false);
        }
        if (readOnlyContainer instanceof ViewGroup) {
            ViewGroup readOnlyGroup=(ViewGroup)readOnlyContainer;
            readOnlyGroup.setClipChildren(false);
            readOnlyGroup.setClipToPadding(false);
            // The native footer has an anonymous, full-width hairline above its content.
            for (int i=0;i<readOnlyGroup.getChildCount();i++) {
                View child=readOnlyGroup.getChildAt(i);
                if (child.getClass()==View.class && child.getHeight()>0 && child.getHeight()<=dp(child,2)
                        && child.getWidth()==readOnlyGroup.getWidth()) child.setVisibility(View.GONE);
            }
        }
        if (readOnlyContent instanceof ViewGroup) {
            ((ViewGroup)readOnlyContent).setClipChildren(false);
            ((ViewGroup)readOnlyContent).setClipToPadding(false);
        }
        for (View view : new View[]{footer,container,find(root,"emoji_popup_anchor"),entry}) clear(view);

        int top = normal ? toolbar.getHeight() : 0, bottom = 0;
        View coordinator=find(root,"coordinator");
        View background=find(root,"conversation_background");
        if (background!=null && background.getLayoutParams()!=null) {
            Integer originalHeight=(Integer)XposedHelpers.getAdditionalInstanceField(background,"nemotron.conversation.background.layout.height");
            Float originalY=(Float)XposedHelpers.getAdditionalInstanceField(background,"nemotron.conversation.background.translationY");
            if (originalHeight==null && background.getHeight()>0) {
                originalHeight=background.getLayoutParams().height;
                XposedHelpers.setAdditionalInstanceField(background,"nemotron.conversation.background.layout.height",originalHeight);
            }
            if (originalY==null) {
                originalY=background.getTranslationY();
                XposedHelpers.setAdditionalInstanceField(background,"nemotron.conversation.background.translationY",originalY);
            }
            if (originalHeight!=null) {
                int height=top==0?originalHeight:(originalHeight==ViewGroup.LayoutParams.MATCH_PARENT && coordinator!=null?coordinator.getHeight()+top:originalHeight>=0?originalHeight+top:background.getHeight());
                if (background.getLayoutParams().height!=height) {
                    ViewGroup.LayoutParams params=background.getLayoutParams(); params.height=height; background.setLayoutParams(params);
                }
                float y=originalY-top;
                if (background.getTranslationY()!=y) background.setTranslationY(y);
                if (top>0) unclipAncestors(background,conversation);
            }
        }
        if (normal && header.getElevation()<dp(header,16)) {
            header.setElevation(dp(header,16));
        }
        View content = list.getParent() instanceof View ? (View)list.getParent() : null;
        if (content != null && content.getLayoutParams() instanceof RelativeLayout.LayoutParams) {
            RelativeLayout.LayoutParams params = (RelativeLayout.LayoutParams)content.getLayoutParams();
            Integer originalTop=(Integer)XposedHelpers.getAdditionalInstanceField(content,"nemotron.conversation.list.base.top.margin");
            if (originalTop==null) {
                originalTop=params.topMargin;
                XposedHelpers.setAdditionalInstanceField(content,"nemotron.conversation.list.base.top.margin",originalTop);
            }
            int topMargin=originalTop-top;
            boolean changed=params.topMargin!=topMargin;
            if (changed) params.topMargin=topMargin;
            int anchorId=params.getRule(RelativeLayout.ABOVE);
            boolean aboveComposer=container!=null && anchorId==container.getId();
            // A read-only footer has no composer, but its entire height is available
            // for scrolling behind the notice. Keep equivalent bottom list padding
            // so the final message can still be read above the pill.
            boolean readOnly=normal && footer!=null && footer.isShown() && readOnlyContainer!=null && readOnlyContainer.isShown() && content.getParent()==layout;
            int[] nativeRules=(int[])XposedHelpers.getAdditionalInstanceField(content,"nemotron.conversation.list.native.rules");
            if (readOnly) {
                if (nativeRules==null) {
                    nativeRules=new int[]{anchorId,params.getRule(RelativeLayout.ALIGN_PARENT_BOTTOM),params.height};
                    XposedHelpers.setAdditionalInstanceField(content,"nemotron.conversation.list.native.rules",nativeRules);
                }
                if (anchorId!=0 || params.getRule(RelativeLayout.ALIGN_PARENT_BOTTOM)==0 || params.height!=ViewGroup.LayoutParams.MATCH_PARENT) {
                    params.removeRule(RelativeLayout.ABOVE);
                    params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
                    params.height=ViewGroup.LayoutParams.MATCH_PARENT;
                    changed=true;
                }
                bottom=footer.getHeight();
                footer.setElevation(dp(footer,17));
            } else {
                if (nativeRules!=null) {
                    params.addRule(RelativeLayout.ABOVE,nativeRules[0]);
                    params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM,nativeRules[1]);
                    params.height=nativeRules[2];
                    XposedHelpers.removeAdditionalInstanceField(content,"nemotron.conversation.list.native.rules");
                    aboveComposer=container!=null && nativeRules[0]==container.getId();
                    changed=true;
                }
                if (entry!=null && aboveComposer) bottom=entry.isShown() ? Math.min(entry.getHeight(),dp(entry,60)) : 0;
            }
            Integer originalBottom=(Integer)XposedHelpers.getAdditionalInstanceField(content,"nemotron.conversation.list.base.bottom.margin");
            if (originalBottom==null) {
                originalBottom=params.bottomMargin;
                XposedHelpers.setAdditionalInstanceField(content,"nemotron.conversation.list.base.bottom.margin",originalBottom);
            }
            int bottomMargin=readOnly ? 0 : originalBottom-bottom;
            if (params.bottomMargin!=bottomMargin) { params.bottomMargin=bottomMargin; changed=true; }
            if (changed) content.setLayoutParams(params);
            if (top>0 || bottom>0) unclipAncestors(content,conversation);
        }
        int[] base = listInsets.get(list);
        if (base == null) {
            base = new int[]{list.getPaddingTop(),list.getPaddingBottom()};
            listInsets.put(list,base);
        }
        if (list.getPaddingTop()!=base[0] || list.getPaddingBottom()!=base[1]+bottom)
            list.setPadding(list.getPaddingLeft(),base[0],list.getPaddingRight(),base[1]+bottom);
        if (list instanceof ViewGroup && ((ViewGroup)list).getClipToPadding()) ((ViewGroup)list).setClipToPadding(false);
        floatNotices(root,toolbar,normal);
        positionStickyDate(root,toolbar,normal);
    }

    private static void positionStickyDate(View root,View toolbar,boolean normal) {
        // The row divider belongs to the message adapter and must scroll with its row.
        View date=find(root,"date_divider_header");
        if (date==null || !date.isShown()) return;
        float translation=date.getTranslationY();
        Float lastTarget=(Float)XposedHelpers.getAdditionalInstanceField(date,"nemotron.sticky.date.target");
        Float lastOffset=(Float)XposedHelpers.getAdditionalInstanceField(date,"nemotron.sticky.date.offset");
        float previousOffset=lastTarget!=null && lastOffset!=null && Math.abs(translation-lastTarget)<0.5f ? lastOffset : 0f;
        float nativeTranslation=translation-previousOffset;
        float offset=0f;
        if (normal) {
            int[] barLocation=new int[2],dateLocation=new int[2];
            toolbar.getLocationOnScreen(barLocation);
            date.getLocationOnScreen(dateLocation);
            int minimumTop=barLocation[1]+toolbar.getHeight();
            View pinned=find(root,"pinnedMessagesBanner");
            if (pinned==null) pinned=find(root,"newsletterPinnedUpdateBanner");
            if (pinned!=null && pinned.isShown()) {
                int[] pinnedLocation=new int[2];
                pinned.getLocationOnScreen(pinnedLocation);
                minimumTop=Math.max(minimumTop,pinnedLocation[1]+pinned.getHeight());
            }
            offset=Math.max(0f,minimumTop-(dateLocation[1]-previousOffset));
        }
        float target=nativeTranslation+offset;
        XposedHelpers.setAdditionalInstanceField(date,"nemotron.sticky.date.target",target);
        XposedHelpers.setAdditionalInstanceField(date,"nemotron.sticky.date.offset",offset);
        if (Math.abs(translation-target)>0.5f) date.setTranslationY(target);
    }

    /** Keep native pinned-message and read-only notices visible above the immersive chrome. */
    private static void floatNotices(View root,View toolbar,boolean normal) {
        View pinned=find(root,"pinnedMessagesBanner");
        if (pinned==null) pinned=find(root,"newsletterPinnedUpdateBanner");
        if (pinned!=null && pinned.isShown()) {
            setPillBackground(pinned,0xfa191b1d,dp(pinned,18));
            setMargins(pinned,dp(pinned,10),0,dp(pinned,6));
            pinned.setClipToOutline(true);
            pinned.setElevation(dp(pinned,20));
            unclipAncestors(pinned,root);
            if (normal && toolbar.getHeight()>0) {
                int[] bar=new int[2],banner=new int[2];
                toolbar.getLocationOnScreen(bar); pinned.getLocationOnScreen(banner);
                Object base=XposedHelpers.getAdditionalInstanceField(pinned,"nemotron.pinned.base.translationY");
                if (!(base instanceof Float)) {
                    base=pinned.getTranslationY();
                    XposedHelpers.setAdditionalInstanceField(pinned,"nemotron.pinned.base.translationY",base);
                }
                float untransformedTop=banner[1]-pinned.getTranslationY();
                float desired=Math.max(0,bar[1]+toolbar.getHeight()-untransformedTop);
                float translated=(Float)base+desired;
                if (Math.abs(pinned.getTranslationY()-translated)>0.5f) pinned.setTranslationY(translated);
            }
        }

        View restriction=find(root,"cag_non_admin_footer_disclaimer");
        if (restriction==null) restriction=find(root,"read_only_chat_info");
        if (restriction!=null && restriction.isShown()) {
            setPillBackground(restriction,0xfa191b1d,dp(restriction,20));
            setMargins(restriction,dp(restriction,12),dp(restriction,8));
            restriction.setElevation(dp(restriction,18));
            int horizontal=dp(restriction,14),vertical=dp(restriction,8);
            if (restriction.getPaddingLeft()!=horizontal || restriction.getPaddingRight()!=horizontal ||
                    restriction.getPaddingTop()!=vertical || restriction.getPaddingBottom()!=vertical)
                restriction.setPadding(horizontal,vertical,horizontal,vertical);
            View footer=find(root,"footer");
            if (footer!=null && footer.isShown() && restriction.getHeight()>0 && footer.getHeight()>0) {
                int[] footerPosition=new int[2],noticePosition=new int[2];
                footer.getLocationOnScreen(footerPosition);
                restriction.getLocationOnScreen(noticePosition);
                int gap=footerPosition[1]+footer.getHeight()-noticePosition[1]-restriction.getHeight();
                float translation=restriction.getTranslationY()+gap-dp(restriction,5);
                if (Math.abs(restriction.getTranslationY()-translation)>0.5f) restriction.setTranslationY(translation);
            }
        }
    }

    private static void unclipAncestors(View child,View root) {
        for (View view=child.getParent() instanceof View?(View)child.getParent():null;view!=null;view=view.getParent() instanceof View?(View)view.getParent():null) {
            if (view instanceof ViewGroup) {
                ((ViewGroup)view).setClipChildren(false);
                ((ViewGroup)view).setClipToPadding(false);
            }
            if (view==root) break;
        }
    }

    private static void setPillBackground(View view,int color,float radius) {
        Object saved=XposedHelpers.getAdditionalInstanceField(view,"nemotron.notice.background");
        GradientDrawable bg=saved instanceof GradientDrawable?(GradientDrawable)saved:new GradientDrawable();
        bg.setColor(color); bg.setCornerRadius(radius); bg.setStroke(1,0x1fffffff);
        if (!(saved instanceof GradientDrawable)) XposedHelpers.setAdditionalInstanceField(view,"nemotron.notice.background",bg);
        if (view.getBackground()!=bg) view.setBackground(bg);
    }

    private static void setMargins(View view,int horizontal,int vertical) {
        setMargins(view,horizontal,vertical,vertical);
    }

    private static void setMargins(View view,int horizontal,int top,int bottom) {
        if (!(view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
        ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)view.getLayoutParams();
        if (lp.getMarginStart()==horizontal && lp.getMarginEnd()==horizontal && lp.topMargin==top && lp.bottomMargin==bottom) return;
        lp.setMarginStart(horizontal); lp.setMarginEnd(horizontal); lp.topMargin=top; lp.bottomMargin=bottom; view.setLayoutParams(lp);
    }

    private static View find(View root,String name) {
        if (root == null) return null;
        int id = root.getResources().getIdentifier(name,"id",root.getContext().getPackageName());
        return id == 0 ? null : root.findViewById(id);
    }
    private static int dp(View view,int value) { return Math.round(value*view.getResources().getDisplayMetrics().density); }
    private static View findActionMenu(ViewGroup toolbar) {
        for (int i=0;i<toolbar.getChildCount();i++) {
            View child=toolbar.getChildAt(i);
            if (child.getClass().getName().contains("ActionMenuView")) return child;
        }
        return null;
    }
    private static float baseTranslation(View view) {
        Object value=XposedHelpers.getAdditionalInstanceField(view,"nemotron.pill.base.translation");
        if (value instanceof Float) return (Float)value;
        float base=view.getTranslationX();
        XposedHelpers.setAdditionalInstanceField(view,"nemotron.pill.base.translation",base);
        return base;
    }
    private static void resetPillPosition(View view) {
        if (view==null) return;
        Object value=XposedHelpers.getAdditionalInstanceField(view,"nemotron.pill.base.translation");
        if (value instanceof Float) translateX(view,(Float)value);
    }
    private static float localX(View ancestor,View child) {
        float x=0f;
        View view=child;
        while (view!=ancestor && view.getParent() instanceof View) {
            View parent=(View)view.getParent();
            x+=view.getLeft()+view.getTranslationX()-parent.getScrollX();
            view=parent;
        }
        return x;
    }
    private static void translateX(View view,float value) {
        if (fixedTranslationX.containsKey(view)) fixedTranslationX.put(view,value);
        if (Math.abs(view.getTranslationX()-value)>0.5f) view.setTranslationX(value);
    }
    static Float fixedTranslationX(View view) { return fixedTranslationX.get(view); }
    static boolean fixedAlpha(View view) { return fixedAlpha.containsKey(view); }
    private static void pinContactTree(View view) {
        if (view==null) return;
        if (!fixedTranslationX.containsKey(view)) {
            view.animate().cancel(); view.clearAnimation();
            fixedTranslationX.put(view,view.getTranslationX());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) pinContactTree(group.getChildAt(i));
        }
    }
    private static void pinAlphaTree(View view) {
        if (view==null) return;
        if (!fixedAlpha.containsKey(view)) fixedAlpha.put(view,Boolean.TRUE);
        if (view.getVisibility()!=View.GONE && view.getAlpha()!=1f) view.setAlpha(1f);
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) pinAlphaTree(group.getChildAt(i));
        }
    }
    private static void unpinContactTree(View view) {
        if (view==null) return;
        fixedTranslationX.remove(view);
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) unpinContactTree(group.getChildAt(i));
        }
    }
    private static void unpinAlphaTree(View view) {
        if (view==null) return;
        fixedAlpha.remove(view);
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) unpinAlphaTree(group.getChildAt(i));
        }
    }
    private static void alignContactText(ViewGroup toolbar,View contact) {
        View photo=find(toolbar,"conversation_contact_photo");
        if (photo==null || !photo.isShown()) return;
        float photoRight=localX(toolbar,photo)+photo.getWidth();
        float gap=dp(toolbar,4);
        for (String name : new String[]{"conversation_contact_name","conversation_contact_status","conversation_contact_subtitle"}) {
            View text=find(contact,name);
            if (text==null || !text.isShown()) continue;
            Object saved=XposedHelpers.getAdditionalInstanceField(text,"nemotron.name.base.translation");
            float base=saved instanceof Float?(Float)saved:0f;
            if (!(saved instanceof Float)) XposedHelpers.setAdditionalInstanceField(text,"nemotron.name.base.translation",base);
            float nativeX=localX(toolbar,text)-text.getTranslationX()+base;
            translateX(text,base+photoRight+gap-nativeX);
        }
    }
    private static boolean alignPills(ViewGroup toolbar,View contact) {
        if (toolbar.getWidth()==0 || contact.getWidth()==0) return false;
        View actions=findActionMenu(toolbar);
        if (actions==null || actions.getWidth()==0) return false;
        View photo=find(toolbar,"conversation_contact_photo");
        baseTranslation(contact);
        if (photo!=null) baseTranslation(photo);
        float contactBase=0f,photoBase=0f,actionsBase=baseTranslation(actions);
        float start=localX(toolbar,contact)-contact.getTranslationX()+contactBase;
        if (photo!=null && photo.isShown()) {
            start=Math.min(start,localX(toolbar,photo)-photo.getTranslationX()+photoBase);
        }
        float actionX=localX(toolbar,actions)-actions.getTranslationX()+actionsBase;
        float leftEdge=Math.max(start-dp(toolbar,5),dp(toolbar,1));
        float rightEdge=Math.min(actionX+actions.getWidth()+dp(toolbar,3),toolbar.getWidth()-dp(toolbar,1));
        float leftMargin=leftEdge;
        float rightMargin=toolbar.getWidth()-rightEdge;
        float targetMargin=Math.min(leftMargin,rightMargin);
        float contactShift=targetMargin-leftMargin;
        translateX(contact,contactBase+contactShift);
        if (photo!=null) translateX(photo,photoBase+contactShift);
        translateX(actions,actionsBase+rightMargin-targetMargin);
        return true;
    }
    private static void constrainContactText(ViewGroup toolbar,View contact) {
        float right=localX(toolbar,contact)+contact.getWidth();
        for (int i=0;i<toolbar.getChildCount();i++) {
            View child=toolbar.getChildAt(i);
            if (child.isShown() && child.getClass().getName().contains("ActionMenuView")) {
                right=Math.min(right,localX(toolbar,child)-dp(toolbar,6));
            }
        }
        for (String name : new String[]{"conversation_contact_name","conversation_contact_status","conversation_contact_subtitle"}) {
            View child=find(contact,name);
            if (!(child instanceof android.widget.TextView)) continue;
            android.widget.TextView text=(android.widget.TextView)child;
            int available=Math.max(0,Math.round(right-localX(toolbar,text)-dp(toolbar,18)));
            if (available==0) continue;
            if (text.getMaxWidth()!=available) text.setMaxWidth(available);
            if (text.getEllipsize()!=android.text.TextUtils.TruncateAt.END) text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (text.getMaxLines()!=1) text.setSingleLine(true);
            if (XposedHelpers.getAdditionalInstanceField(text,"nemotron.text.constrained")==null) {
                text.setHorizontallyScrolling(false);
                XposedHelpers.setAdditionalInstanceField(text,"nemotron.text.constrained",true);
            }
        }
    }
    private static void clear(View view) {
        if (view == null || view.getBackground() == null) return;
        if (!(view.getBackground() instanceof ColorDrawable) || ((ColorDrawable)view.getBackground()).getColor() != Color.TRANSPARENT)
            view.setBackgroundColor(Color.TRANSPARENT);
    }

    private static final class Chrome extends Drawable {
        final ViewGroup toolbar;
        View contact;
        final Drawable original;
        final int startPadding, endPadding;
        Drawable navigationIcon;
        Object originalDividerVisibility;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF bounds = new RectF();

        Chrome(ViewGroup toolbar,View contact) {
            this.toolbar=toolbar; this.contact=contact; original=toolbar.getBackground();
            startPadding=toolbar.getPaddingStart(); endPadding=toolbar.getPaddingEnd();
            paint.setColor(0xff000000);
            borderPaint.setColor(0x1fffffff);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(1f);
            // The native toolbar is created at the correct location before its first draw.
            // Do not hide it while waiting for layout stability: that makes the pills pop in.
            toolbar.setAlpha(1f);
        }
        void cancelEntrance() {
            toolbar.setAlpha(1f);
        }
        void hideNavigationIcon() {
            try {
                Drawable current=(Drawable)XposedHelpers.callMethod(toolbar,"getNavigationIcon");
                if (current != null) {
                    navigationIcon=current;
                    XposedHelpers.callMethod(toolbar,"setNavigationIcon",new Class<?>[]{Drawable.class},(Object)null);
                }
            } catch (Throwable ignored) { }
        }
        void restoreNavigationIcon() {
            try {
                if (navigationIcon != null && XposedHelpers.callMethod(toolbar,"getNavigationIcon")==null)
                    XposedHelpers.callMethod(toolbar,"setNavigationIcon",new Class<?>[]{Drawable.class},navigationIcon);
            } catch (Throwable ignored) { }
        }
        void hideDivider() {
            try {
                Object current=XposedHelpers.callMethod(toolbar,"getDividerVisibility");
                if (!(current instanceof Enum) || "GONE".equals(((Enum<?>)current).name())) return;
                for (Object value:current.getClass().getEnumConstants()) {
                    if ("GONE".equals(((Enum<?>)value).name())) {
                        originalDividerVisibility=current;
                        XposedHelpers.callMethod(toolbar,"setDividerVisibility",value);
                        break;
                    }
                }
            } catch (Throwable ignored) { }
        }
        void restoreDivider() {
            if (originalDividerVisibility==null) return;
            try { XposedHelpers.callMethod(toolbar,"setDividerVisibility",originalDividerVisibility); }
            catch (Throwable ignored) { }
            originalDividerVisibility=null;
        }
        @Override public void draw(Canvas canvas) {
            View actions = null;
            for (int i=0;i<toolbar.getChildCount();i++) {
                View child=toolbar.getChildAt(i);
                if (child.isShown() && child.getClass().getName().contains("ActionMenuView") && child.getWidth()>0) { actions=child; break; }
            }
            float start=dp(toolbar,1), end=start;
            View photo=find(toolbar,"conversation_contact_photo");
            if (photo!=null && photo.getVisibility()==View.VISIBLE) end=Math.max(end,localX(toolbar,photo)+photo.getWidth());
            for (String name:new String[]{"conversation_contact_name","conversation_contact_status","conversation_contact_subtitle"}) {
                View child=find(contact,name);
                if (!(child instanceof android.widget.TextView) || child.getVisibility()!=View.VISIBLE) continue;
                android.widget.TextView text=(android.widget.TextView)child;
                android.text.Layout layout=text.getLayout();
                if (layout==null || layout.getLineCount()==0) continue;
                float right=localX(toolbar,text)+text.getTotalPaddingLeft()+layout.getLineRight(0);
                if ("conversation_contact_name".equals(name)) {
                    android.graphics.drawable.Drawable[] endDrawables=text.getCompoundDrawablesRelative();
                    android.graphics.drawable.Drawable endDrawable=endDrawables==null?null:endDrawables[2];
                    if (endDrawable==null) endDrawable=text.getCompoundDrawables()[2];
                    if (endDrawable!=null) right=Math.max(right,localX(toolbar,text)+text.getWidth()-text.getPaddingRight());
                }
                end=Math.max(end,right+dp(toolbar,8));
            }
            float gap=dp(toolbar,3), outer=dp(toolbar,1);
            if (actions != null) {
                float left=localX(toolbar,actions), right=left+actions.getWidth();
                end=Math.min(end,left-gap);
                pill(canvas,Math.max(left-dp(toolbar,3),outer),Math.min(right+dp(toolbar,3),toolbar.getWidth()-outer));
            }
            float leftTarget=Math.max(start-dp(toolbar,5),outer);
            float rightTarget=Math.min(end,toolbar.getWidth()-outer);
            // The visible name and subtitle determine the capsule width.
            pill(canvas,leftTarget,rightTarget);
        }
        private void pill(Canvas canvas,float left,float right) {
            float inset=dp(toolbar,4);
            if (right<=left || toolbar.getHeight()<=inset*2) return;
            bounds.set(left,inset,right,toolbar.getHeight()-inset);
            float radius=bounds.height()/2;
            canvas.drawRoundRect(bounds,radius,radius,paint);
            RectF borderBounds=new RectF(bounds);
            borderBounds.inset(0.5f,0.5f);
            canvas.drawRoundRect(borderBounds,radius,radius,borderPaint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
