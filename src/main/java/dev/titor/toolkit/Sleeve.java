package dev.titor.toolkit;

import android.graphics.*;
import android.view.View;

/** Deterministic record-sleeve art, derived locally from the song title. */
final class Sleeve extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int key;
    public Sleeve(android.content.Context c){super(c);key=0;}
    Sleeve(Desk d,String title){super(d);key=title.hashCode();}
    @Override protected void onDraw(Canvas c){
        float unit=getWidth()/60f;
        c.scale(unit,unit);
        p.setStyle(Paint.Style.FILL);p.setColor(((key>>>16)&3)==2?0xffdc925b:0xffe6c6a1);
        c.drawRoundRect(0,0,60,60,9,9,p);
        p.setColor(0xff191b1d);
        switch((key>>>16)&3){
            case 0:
                for(int i=0;i<5;i++){
                    p.setStrokeWidth(4);c.drawLine(9+i*8,49,19+i*8,11,p);
                }
                return;
            case 1:
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.6f);
                for(int i=0;i<5;i++){
                    float y=12+i*8;c.drawArc(6,y,30,y+14,0,180,false,p);
                    c.drawArc(30,y,54,y+14,180,180,false,p);
                }
                p.setStyle(Paint.Style.FILL);return;
            case 2:
                c.drawCircle(30,26,17,p);
                p.setColor(0xffdc925b);c.drawRect(0,29,60,48,p);
                p.setColor(0xff191b1d);
                for(int i=0;i<4;i++)c.drawRect(9+3*i,31+i*5,51-3*i,34+i*5,p);
                return;
            default:break;
        }
        float x=30,y=30;
        c.drawCircle(x,y,22,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.8f);p.setColor(0xff505052);
        for(int i=10;i<22;i+=3)c.drawCircle(x,y,i,p);
        p.setStyle(Paint.Style.FILL);p.setColor(0xffffb877);c.drawCircle(x,y,7,p);
        p.setColor(0xff191b1d);c.drawCircle(x,y,2,p);
    }
}
