package com.cos.common;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Small line icons on a common 24-unit grid. */
final class NavIcon extends Drawable {
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String label;

    NavIcon(String label, int color, int size) {
        this.label = label;
        setBounds(0,0,size,size);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.8f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setColor(color);
    }

    @Override public void draw(Canvas c) {
        c.save();
        c.scale(getBounds().width()/24f, getBounds().height()/24f);
        switch (label) {
            case "人设":
                c.drawCircle(12,7,4,pen);
                c.drawArc(4,14,20,27,180,180,false,pen);
                break;
            case "成员":
                c.drawCircle(9,8,3.6f,pen);
                c.drawArc(2,14,16,26,180,180,false,pen);
                c.drawArc(12,4,20,12,-70,140,false,pen);
                c.drawArc(11,14,22,26,-65,65,false,pen);
                break;
            case "剧情簿":
                c.drawRoundRect(3,3,21,21,4,4,pen);
                c.drawLine(8,3,8,21,pen);
                c.drawLine(12,3,12,12,pen);
                c.drawLine(12,12,15,10,pen);
                c.drawLine(15,10,18,12,pen);
                c.drawLine(18,12,18,3,pen);
                break;
            case "日记":
                c.drawRoundRect(4,3,20,21,3,3,pen);
                c.drawLine(8,3,8,21,pen);
                c.drawLine(12,8,16,8,pen);
                c.drawLine(12,12,15,12,pen);
                break;
            case "新对话":
                c.drawRoundRect(3,3,21,19,6,6,pen);
                c.drawLine(9,19,6,22,pen);
                c.drawLine(12,7,12,15,pen);
                c.drawLine(8,11,16,11,pen);
                break;
            case "存档":
                c.drawRoundRect(4,7,20,21,2,2,pen);
                c.drawRoundRect(2,3,22,7,1,1,pen);
                c.drawLine(10,12,14,12,pen);
                break;
            case "设置":
                for (int i=0; i<3; i++) {
                    int y=5+i*7, x=i==1 ? 15 : 9;
                    c.drawLine(3,y,x-3,y,pen);
                    c.drawCircle(x,y,2.5f,pen);
                    c.drawLine(x+3,y,21,y,pen);
                }
                break;
        }
        c.restore();
    }
    @Override public void setAlpha(int a) { pen.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter filter) { pen.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
