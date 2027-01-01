package com.nemotron.whatsapphooks;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.content.res.ColorStateList;
import android.content.Context;
import android.view.View;
import android.widget.ImageView;
import de.robv.android.xposed.XposedHelpers;

/** Arranges the existing composer controls without replacing their actions. */
final class ComposerChrome {
    private static volatile int cameraButtonId;
    private static volatile int attachButtonId;
    private static volatile int composerLayoutId;

    static void initialize(Context context) {
        cameraButtonId=context.getResources().getIdentifier("camera_btn","id",context.getPackageName());
        attachButtonId=context.getResources().getIdentifier("input_attach_button","id",context.getPackageName());
        composerLayoutId=context.getResources().getIdentifier("text_entry_layout","id",context.getPackageName());
    }

    static boolean hideCameraButton(View view) {
        return cameraButtonId!=0 && view!=null && view.getId()==cameraButtonId
                && "com.whatsapp".equals(view.getContext().getPackageName());
    }

    static boolean isAttachButton(View view) {
        return attachButtonId!=0 && view!=null && view.getId()==attachButtonId
                && "com.whatsapp".equals(view.getContext().getPackageName());
    }

    static boolean isInsideComposer(View view) {
        if (view==null || composerLayoutId==0 || !"com.whatsapp".equals(view.getContext().getPackageName())) return false;
        View current=view;
        for (int depth=0;depth<12 && current!=null;depth++) {
            if (current.getId()==composerLayoutId) return true;
            android.view.ViewParent parent=current.getParent();
            current=parent instanceof View?(View)parent:null;
        }
        return false;
    }

    static boolean isCameraResource(View view,int resourceId) {
        if (!isInsideComposer(view) || resourceId==0) return false;
        try { return view.getResources().getResourceEntryName(resourceId).toLowerCase(java.util.Locale.ROOT).contains("camera"); }
        catch (RuntimeException ignored) { return false; }
    }

    static Drawable plusDrawable(View view) { return new PlusDrawable(view); }

    static void setPlusIcon(ImageView button) {
        if (button!=null && isAttachButton(button) && !(button.getDrawable() instanceof PlusDrawable))
            button.setImageDrawable(plusDrawable(button));
    }

    static void onViewAttached(View view) {
        if (hideCameraButton(view) && view.getVisibility()!=View.GONE) view.setVisibility(View.GONE);
    }

    static void apply(View root) {
        View attach=find(root,"input_attach_button");
        View emoji=find(root,"emoji_picker_btn");
        View camera=find(root,"camera_btn");
        View microphone=find(root,"voice_note_btn");
        View sendContainer=find(root,"send_container");
        View actionButton=find(root,"conversation_entry_action_button");
        if (!(attach instanceof ImageView) || !(emoji instanceof ImageView)
                || attach.getParent()!=emoji.getParent()) return;
        if (attach.getParent() instanceof View) addComposerOutline((View)attach.getParent());
        if (camera!=null) onViewAttached(camera);
        boolean recordingButton=microphone!=null && microphone.getVisibility()==View.VISIBLE;
        for (View target:new View[]{microphone,sendContainer,actionButton}) {
            if (target==null) continue;
            if (recordingButton && target.getBackground()!=null) {
                if (XposedHelpers.getAdditionalInstanceField(target,"nemotron.microphone.tint.saved")==null) {
                    XposedHelpers.setAdditionalInstanceField(target,"nemotron.microphone.tint.original",target.getBackgroundTintList());
                    XposedHelpers.setAdditionalInstanceField(target,"nemotron.microphone.tint.saved",true);
                }
                ColorStateList tint=target.getBackgroundTintList();
                if (tint==null || tint.getDefaultColor()!=0xff1dab59)
                    target.setBackgroundTintList(ColorStateList.valueOf(0xff1dab59));
            } else if (!recordingButton && XposedHelpers.getAdditionalInstanceField(target,"nemotron.microphone.tint.saved")!=null) {
                target.setBackgroundTintList((ColorStateList)XposedHelpers.getAdditionalInstanceField(target,"nemotron.microphone.tint.original"));
                XposedHelpers.removeAdditionalInstanceField(target,"nemotron.microphone.tint.saved");
                XposedHelpers.removeAdditionalInstanceField(target,"nemotron.microphone.tint.original");
            }
        }
        setPlusIcon((ImageView)attach);
        if (attach.getWidth()>0 && emoji.getWidth()>0) {
            float distance=attach.getLeft()-emoji.getLeft();
            if (attach.getTranslationX()!=-distance) attach.setTranslationX(-distance);
            if (emoji.getTranslationX()!=distance) emoji.setTranslationX(distance);
        }
    }

    private static View find(View root,String name) {
        int id=root.getResources().getIdentifier(name,"id",root.getContext().getPackageName());
        return id==0?null:root.findViewById(id);
    }

    private static void addComposerOutline(View composer) {
        if (XposedHelpers.getAdditionalInstanceField(composer,"nemotron.composer.outline")!=null) return;
        OutlineDrawable outline=new OutlineDrawable();
        composer.getOverlay().add(outline);
        XposedHelpers.setAdditionalInstanceField(composer,"nemotron.composer.outline",outline);
        outline.setBounds(0,0,composer.getWidth(),composer.getHeight());
        composer.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom) ->
                outline.setBounds(0,0,right-left,bottom-top));
    }

    private static final class OutlineDrawable extends Drawable {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds=new RectF();
        OutlineDrawable() {
            paint.setColor(0x1fffffff);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
        }
        @Override public void draw(Canvas canvas) {
            android.graphics.Rect rect=getBounds();
            bounds.set(rect);
            bounds.inset(0.5f,0.5f);
            float radius=bounds.height()/2f;
            canvas.drawRoundRect(bounds,radius,radius,paint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class PlusDrawable extends Drawable {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int size;
        PlusDrawable(View host) {
            size=Math.round(24*host.getResources().getDisplayMetrics().density);
            paint.setColor(0xffaeb7bb);
            paint.setStrokeWidth(Math.max(2f,2.1f*host.getResources().getDisplayMetrics().density));
            paint.setStrokeCap(Paint.Cap.ROUND);
        }
        @Override public void draw(Canvas canvas) {
            android.graphics.Rect b=getBounds();
            float x=b.exactCenterX(),y=b.exactCenterY(),half=Math.min(b.width(),b.height())*0.30f;
            canvas.drawLine(x-half,y,x+half,y,paint);
            canvas.drawLine(x,y-half,x,y+half,paint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
    }
}
