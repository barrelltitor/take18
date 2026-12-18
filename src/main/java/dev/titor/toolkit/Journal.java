package dev.titor.toolkit;

import android.os.SystemClock;
import android.widget.*;
import org.json.*;
import java.util.*;
import static dev.titor.toolkit.Desk.*;

final class Journal {
    final Desk d;
    private JSONArray entries;
    private TextView clock;
    private long start,elapsed;
    private EditText title;
    Journal(Desk d){
        this.d=d;
        try{entries=new JSONArray(d.prefs.getString("sessions","[]"));}
        catch(JSONException e){entries=new JSONArray();}
    }
    long duration(){return elapsed+(start>0?SystemClock.elapsedRealtime()-start:0);}
    void refresh(){
        if(clock==null)return;
        long sec=duration()/1000;
        clock.setText(String.format(Locale.US,"%02d:%02d",sec/60,sec%60));
    }
    void draw(){
        long week=0,all=0;
        for(int i=0;i<entries.length();i++){
            JSONArray row=entries.optJSONArray(i);
            long n=row.optLong(1);all+=n;
            if(System.currentTimeMillis()-row.optLong(0)<604800000L)week+=n;
        }
        if(d.modern){
            TextView titleView=d.text("Practice log",28,d.TEXT,true);d.heading(titleView);d.add(d.body,titleView,6);
            d.section("Last seven days");
        }else d.section("Practice log");
        d.body.addView(d.text(week/60000+" min this week",26,d.TEXT,true));
        d.add(d.body,d.text(entries.length()+(entries.length()==1?" session   ·   ":" sessions   ·   ")+all/60000+" min total",15,d.MUTED,false),5);
        LinearLayout c=d.card();
        clock=d.text("",48,d.TEXT,false);clock.setTypeface(android.graphics.Typeface.create("sans-serif-light",android.graphics.Typeface.NORMAL));clock.setFontFeatureSettings("tnum");c.addView(clock);refresh();
        String draft=title==null?"":title.getText().toString();
        title=d.field("Song, exercise or notes",false);title.setText(draft);c.addView(title);
        LinearLayout buttons=d.row();
        d.expand(buttons,d.button(start>0?"Pause":elapsed>0?"Resume":"Start timer",d.TILE,()->{
            if(start==0)start=SystemClock.elapsedRealtime();
            else{elapsed=duration();start=0;}
            d.show(4);
        }));
        d.expand(buttons,d.button("Save session",d.TEXT,()->{
            long n=duration();if(n<1000){d.toast("Start the timer first.");return;}
            String name=title.getText().toString().trim();
            entries.put(new JSONArray().put(System.currentTimeMillis()).put(n).put(name.isEmpty()?"Practice":name).put(d.engine.bpm));
            d.prefs.edit().putString("sessions",entries.toString()).apply();
            title=null;elapsed=start=0;d.show(4);
        }));
        d.add(c,buttons,10);
        if(!d.modern)d.add(d.body,d.text("The timer keeps running when you switch tools. Save when you finish.",14,d.MUTED,false),12);
        d.section("Recent sessions");
        for(int i=entries.length()-1;i>=Math.max(0,entries.length()-50);i--){
            JSONArray row=entries.optJSONArray(i);
            LinearLayout item=d.card();
            item.addView(d.text(row.optString(2),17,d.TEXT,true));
            long seconds=row.optLong(1)/1000;
            item.addView(d.text(android.text.format.DateFormat.format("MMM d, HH:mm",row.optLong(0))+"  ·  "+seconds/60+"m "+seconds%60+"s  ·  "+row.optInt(3)+" BPM",14,d.MUTED,false));
        }
    }
}
