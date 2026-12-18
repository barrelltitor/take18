package dev.titor.toolkit;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.Locale;
import static java.lang.Math.*;
import static dev.titor.toolkit.Desk.*;

final class Face extends View {
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Engine engine;
    private final Desk desk;
    private final boolean tuning;
    private float down,left;
    private boolean horizontal;
    private int initial;
    private boolean adjusting;
    public Face(Context context){this((Desk)context,false);}
    Face(Desk owner,boolean tuner){
        super(owner);desk=owner;engine=owner.engine;tuning=tuner;
        setContentDescription(tuning?"Pitch meter":"Tempo. Drag right or up to speed up, left or down to slow down. Tap to enter BPM.");
        if(!tuning)setClickable(true);
    }
    void label(Canvas c,String s,int color,int size,float y,boolean bold){
        brush.setColor(color);brush.setStyle(Paint.Style.FILL);brush.setTextSize(size);
        brush.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        brush.setTextAlign(Paint.Align.CENTER);c.drawText(s,0,y,brush);
    }
    public boolean onTouchEvent(MotionEvent e){
        if(tuning)return false;
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                adjusting=false;left=e.getRawX();down=e.getRawY();initial=engine.bpm;getParent().requestDisallowInterceptTouchEvent(true);return true;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                float dx=e.getRawX()-left,dy=down-e.getRawY();
                if(!adjusting&&max(abs(dx),abs(dy))>ViewConfiguration.get(desk).getScaledTouchSlop()){
                    horizontal=abs(dx)>abs(dy);
                    adjusting=true;
                }
                if(adjusting)desk.tempo(initial+round((horizontal?dx:dy)/desk.dp(2)));
                if(e.getActionMasked()==MotionEvent.ACTION_UP){
                    if(!adjusting)performClick();
                    adjusting=false;invalidate();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                if(adjusting)desk.tempo(initial);
                adjusting=false;invalidate();
                return true;
            default:return true;
        }
    }
    public boolean performClick(){super.performClick();desk.enterTempo();return true;}
    private final Typeface digits=Typeface.create("sans-serif-light",Typeface.NORMAL);
    private final Typeface caption=Typeface.create("serif",Typeface.ITALIC);

    private void readout(Canvas canvas,String value,int size,int baseline){
        brush.setTypeface(digits);
        brush.setTextSize(size);
        brush.setColor(desk.TEXT);
        brush.setTextAlign(Paint.Align.CENTER);
        brush.setStyle(Paint.Style.FILL);
        canvas.drawText(value,0,baseline,brush);
    }

    private final Typeface boldDigits=Typeface.create("sans-serif",Typeface.BOLD);
    private void arc(Canvas canvas,float radius,float begin,float sweep,int steps,float ratio){
        brush.setStyle(Paint.Style.STROKE);brush.setStrokeCap(Paint.Cap.ROUND);
        for(int i=0;i<=steps;i++){
            boolean major=i%5==0;
            float fraction=i/(float)steps;
            float a=(float)toRadians(begin+sweep*fraction);
            float x=(float)cos(a),y=(float)sin(a);
            brush.setColor(fraction<=ratio?desk.BRASS:major?desk.MUTED:desk.LINE);
            brush.setStrokeWidth(major?2.7f:1.55f);
            float inner=radius-(major?13:7);
            canvas.drawLine(inner*x,inner*y,radius*x,radius*y,brush);
        }
        brush.setStrokeCap(Paint.Cap.BUTT);brush.setStyle(Paint.Style.FILL);
    }
    // Both gestures belong to the whole readout. Keep the cue inside its existing bounds.
    private void dragCue(Canvas canvas,float x,float y,float captionY){
        brush.setStrokeCap(Paint.Cap.ROUND);
        for(int side=-1;side<=1;side+=2){
            for(int direction=-1;direction<=1;direction+=2){
                boolean active=adjusting&&!horizontal&&(initial-engine.bpm)*direction>0;
                brush.setColor(!adjusting||active?desk.BRASS:desk.LINE);
                brush.setStrokeWidth(active?3:2);
                float tip=y+direction*(active?19:16);
                canvas.drawLine(side*x-5,tip-direction*5,side*x,tip,brush);
                canvas.drawLine(side*x+5,tip-direction*5,side*x,tip,brush);
            }
            boolean active=adjusting&&horizontal&&(engine.bpm-initial)*side>0;
            brush.setColor(!adjusting||active?desk.BRASS:desk.LINE);
            brush.setStrokeWidth(active?3:2);
            float tip=side*(x+(active?7:4));
            canvas.drawLine(tip-side*5,y-5,tip,y,brush);
            canvas.drawLine(tip-side*5,y+5,tip,y,brush);
        }
        brush.setStrokeCap(Paint.Cap.BUTT);
        label(canvas,"Drag in any direction",desk.BRASS,13,captionY,false);
    }
    private void dial(Canvas canvas,String marking){
        canvas.save();canvas.translate(0,12);
        float rate=(engine.bpm-30)/230f;
        arc(canvas,117,145,250,80,rate);
        double angle=toRadians(145+250*rate);
        brush.setColor(desk.BRASS);canvas.drawCircle((float)cos(angle)*96,(float)sin(angle)*96,4,brush);
        label(canvas,"B P M",desk.MUTED,12,-45,true);
        brush.setTypeface(boldDigits);brush.setTextSize(69);brush.setLetterSpacing(-.05f);
        brush.setColor(desk.TEXT);canvas.drawText(Integer.toString(engine.bpm),0,17,brush);
        brush.setLetterSpacing(0);
        label(canvas,marking,desk.MUTED,15,39,false);
        dragCue(canvas,75,-8,61);
        float stride=min(29f,143f/engine.beats);
        for(int i=0;i<engine.beats;i++){
            boolean live=engine.beat==i;
            float x=(i-(engine.beats-1)*.5f)*stride;
            brush.setColor(live?desk.BRASS:(engine.mask&(1<<i))!=0?desk.TEXT:desk.LINE);
            canvas.drawCircle(x,83,live?5:3.5f,brush);
        }
        canvas.restore();
    }
    private void tempoFace(Canvas canvas){
        int bpm=engine.bpm;
        int count=engine.beats;
        String marking=bpm<60?"Largo":bpm<76?"Adagio":bpm<108?"Andante":bpm<120?"Moderato":bpm<168?"Allegro":"Presto";
        if(engine.silentBar)marking="Keep time";
        if(desk.modern){dial(canvas,marking);return;}
        label(canvas,"BPM",desk.MUTED,12,-71,true);
        readout(canvas,Integer.toString(bpm),104,19);
        brush.setTypeface(caption);brush.setTextSize(20);brush.setColor(desk.MUTED);
        canvas.drawText(marking,0,46,brush);
        dragCue(canvas,112,-18,68);
        float spacing=min(52f,292f/count);
        for(int i=0;i<count;i++){
            boolean active=engine.beat==i;
            boolean accented=(engine.mask&(1<<i))!=0;
            float x=(i-(count-1)/2f)*spacing;
            brush.setColor(active?desk.BRASS:accented?desk.TEXT:desk.LINE);
            float h=active?4:2;
            canvas.drawRoundRect(x-spacing*.42f,86-h,x+spacing*.42f,86+h,2,2,brush);
        }
    }

    private final Path wire=new Path();
    private void diagram(Canvas c,int target,boolean valid,int cents,double hz){
        float w=getWidth(),top=desk.dp(106),height=getHeight()-top;
        int[] notes=desk.strings();
        float step=height/notes.length;
        boolean centered=valid&&abs(cents)<=3;
        float unit=min(w/320f,top/106);
        c.save();
        c.translate(w/2,0);c.scale(unit,unit);
        String note=target<0?"—":Signal.name(target,desk.flat());
        readout(c,note,note.length()>2?47:60,65);
        String guide=!valid?(desk.lock<0?"Play a string":"Locked"):centered?"In tune":cents<0?"Tune up ↑":"Tune down ↓";
        label(c,guide,valid?desk.BRASS:desk.MUTED,16,96,true);
        c.translate(-112,0);
        label(c,valid?String.format(Locale.US,"%+.0f ¢",(double)cents):desk.lock<0?"Auto":"Target",desk.MUTED,15,51,false);
        c.translate(224,0);
        label(c,hz>0?String.format(Locale.US,"%.1f Hz",hz):target>=0?String.format(Locale.US,"%.1f Hz",Signal.hz(target,desk.reference)):"— Hz",desk.MUTED,14,51,false);
        c.restore();
        float r=min(w*.38f,height*.46f),cy=top+height/2;
        brush.setStyle(Paint.Style.FILL);brush.setColor(desk.modern?desk.TILE:desk.PANEL);c.drawCircle(w/2,cy,r,brush);
        brush.setColor(desk.modern?desk.BG:0xff10100f);c.drawCircle(w/2,cy,r*.84f,brush);
        brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(unit);brush.setColor(desk.LINE);
        c.drawCircle(w/2,cy,r,brush);c.drawCircle(w/2,cy,r*.84f,brush);
        if(desk.modern){
            brush.setColor(desk.MUTED);brush.setStrokeWidth(unit*.65f);
            c.drawCircle(w/2,cy,r*.93f,brush);c.drawCircle(w/2,cy,r*.9f,brush);
        }
        for(int i=0;i<notes.length;i++){
            int n=notes[i];
            boolean active=n==target;
            float y=top+step*(i+.5f);
            float x=47*unit;
            float bend=active&&valid&&!centered?max(-1f,min(1f,cents/50f))*step*.85f:0;
            if(desk.modern&&active){
                brush.setColor(0x24ffaf72);brush.setStyle(Paint.Style.FILL);
                c.drawRoundRect(0,y-step*.45f,w,y+step*.45f,9*unit,9*unit,brush);
            }
            brush.setColor(active?desk.BRASS:desk.modern?desk.MUTED:0xff77756f);
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(unit*(active?2.8f:n<44?1.8f:n<55?1.4f:1f));
            wire.rewind();wire.moveTo(x,y);wire.quadTo((x+w)/2,y-2*bend,w,y);c.drawPath(wire,brush);
            c.save();c.translate(20*unit,y);c.scale(unit,unit);
            label(c,Signal.name(n,desk.flat()),active?desk.BRASS:desk.TEXT,16,6,active);c.restore();
        }
    }

    private void pitchFace(Canvas canvas){
        double hz=engine.pitch;
        int ref=desk.reference;
        double note=hz>0?Signal.note(hz,ref):0;
        int target=desk.lock>=0?desk.lock:hz>0?Signal.nearest(note,desk.strings()):-1;
        int cents=(int)round(100*(note-target));
        boolean valid=hz>0&&abs(cents)<=600;
        boolean centered=valid&&abs(cents)<=3;
        if(desk.stringView&&desk.strings().length>0){
            diagram(canvas,target,valid,cents,hz);
            return;
        }
        if(desk.modern){
            canvas.save();canvas.translate(0,71);
            arc(canvas,164,215,110,50,-1);
            float a=(float)toRadians(270+(valid?max(-50,min(50,cents))*1.1:0));
            brush.setColor(desk.BRASS);brush.setStrokeWidth(3.2f);
            canvas.drawLine((float)cos(a)*165,(float)sin(a)*165,(float)cos(a)*135,(float)sin(a)*135,brush);
            canvas.restore();
            canvas.save();canvas.translate(-131,0);label(canvas,"♭",desk.MUTED,19,3,false);canvas.restore();
            canvas.save();canvas.translate(131,0);label(canvas,"♯",desk.MUTED,19,3,false);canvas.restore();
            String noteLabel=target<0?"—":Signal.name(target,desk.flat());
            label(canvas,noteLabel,desk.TEXT,64,10,true);
            String state=valid?(centered?"In tune":cents<0?"Tune up":"Tune down"):desk.lock<0?"Play a note":"Play the selected string";
            label(canvas,state,valid?desk.BRASS:desk.TEXT,16,45,true);
            String detail=valid?String.format(Locale.US,"%.1f Hz    %+.0f ¢",hz,(double)cents):
                target>=0?String.format(Locale.US,"Target  %.1f Hz",Signal.hz(target,ref)):"Auto";
            label(canvas,detail,desk.MUTED,14,76,false);
            return;
        }
        for(int i=-25;i<=25;i++){
            int length=i==0?34:i%5==0?19:9;
            brush.setColor(i==0?desk.BRASS:i%5==0?desk.MUTED:desk.LINE);
            brush.setStrokeWidth(i==0?2:1);
            canvas.drawLine(i*6,-94,i*6,-94+length,brush);
        }
        if(valid){
            float x=3*max(-50,min(50,cents));
            brush.setStrokeWidth(4);brush.setColor(centered?desk.BRASS:desk.TEXT);
            canvas.drawLine(x,-106,x,-64,brush);
        }
        canvas.save();canvas.translate(-141,0);label(canvas,"−50",desk.MUTED,12,-49,false);canvas.restore();
        canvas.save();canvas.translate(141,0);label(canvas,"+50",desk.MUTED,12,-49,false);canvas.restore();
        readout(canvas,target<0?"—":Signal.name(target,desk.flat()),72,21);
        String guide=!valid?(desk.lock<0?"Play a note":"Play the selected string"):
                centered?"In tune":cents<0?"Tune up":"Tune down";
        label(canvas,valid?String.format(Locale.US,"%s   %+.0f ¢",guide,(double)cents):guide,centered?desk.BRASS:desk.TEXT,17,56,false);
        String input=hz>0?String.format(Locale.US,"Input %.1f Hz",hz):"";
        String goal=target>=0?String.format(Locale.US,"Target %.1f Hz",Signal.hz(target,ref)):"";
        label(canvas,input+(!input.isEmpty()&&!goal.isEmpty()?"   /   ":"")+goal,desk.MUTED,14,87,false);
    }

    @Override protected void onDraw(Canvas canvas){
        if(tuning&&desk.stringView&&desk.strings().length>0){pitchFace(canvas);return;}
        float unit=min(getWidth()/320f,getHeight()/(tuning?240f:desk.modern?230f:200f));
        canvas.translate(getWidth()/2f,getHeight()/2f);canvas.scale(unit,unit);
        if(tuning)pitchFace(canvas);else tempoFace(canvas);
    }
}
