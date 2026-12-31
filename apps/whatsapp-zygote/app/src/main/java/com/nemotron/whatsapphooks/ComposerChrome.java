package com.nemotron.whatsapphooks;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;

/** Arranges the existing composer controls without replacing their actions. */
final class ComposerChrome {
    static void apply(View root) {
        View attach=find(root,"input_attach_button");
        View emoji=find(root,"emoji_picker_btn");
        View camera=find(root,"camera_btn");
        if (!(attach instanceof ImageView) || !(emoji instanceof ImageView)
                || attach.getParent()!=emoji.getParent()) return;
        if (camera!=null && camera.getVisibility()!=View.GONE) camera.setVisibility(View.GONE);
        ImageView button=(ImageView)attach;
        if (!(button.getDrawable() instanceof PlusDrawable)) button.setImageDrawable(new PlusDrawable(button));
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
