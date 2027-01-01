package dev.titor.toolkit;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.Locale;

/** The same timer sits beside Start in both metronome layouts. */
final class TimerControl {
    final Button button;
    private final Desk d;
    private final Engine engine;
    private Button lead;
    private String leadLabel;
    private int shown=-1;

    TimerControl(Desk desk){
        d=desk;engine=d.engine;
        button=d.button("",d.TILE,this::open);
        button.setTextSize(13);d.pad(button,3,2);
    }

    Button countIn(String label,Runnable edit){
        leadLabel=label;
        lead=d.button(label,d.TILE,()->{
            if(engine.timer.paused()){
                engine.timer.restart();
                d.sync();
            }else edit.run();
        });
        lead.setTextSize(13);d.pad(lead,3,2);
        return lead;
    }

    void refresh(){
        MetronomeTimer timer=engine.timer;
        if(lead!=null){
            String label=timer.paused()?d.getString(R.string.timer_reset):leadLabel;
            if(!label.contentEquals(lead.getText()))lead.setText(label);
        }
        int seconds=timer.paused()||engine.mode==Engine.Mode.CLICK&&engine.position>0
                ?timer.secondsLeft(engine.position):timer.duration();
        if(seconds==shown)return;
        shown=seconds;
        String value=timer.duration()==0?d.getString(R.string.timer_off):MetronomeTimer.time(seconds);
        button.setText(d.getString(R.string.timer_button,value));
        button.setTextColor(seconds==0?d.TEXT:d.BRASS);
        button.setContentDescription(d.getString(R.string.timer_description,value));
    }

    private void apply(Dialog sheet,int seconds){
        sheet.dismiss();
        engine.timer.set(seconds,engine.mode==Engine.Mode.CLICK?engine.position:0);
        d.prefs.edit().putInt("timerSeconds",seconds).apply();
        d.sync();
    }

    private EditText field(LinearLayout row,int title,int value){
        LinearLayout column=d.column();
        String unit=d.getString(title);
        column.addView(d.text(unit,14,d.MUTED,false));
        EditText input=d.field("0",true);
        input.setContentDescription(unit);input.setSelectAllOnFocus(true);
        input.setBackground(d.shape(d.TILE,10));d.pad(input,12,6);
        input.setMinimumHeight(d.dp(48));input.setTextSize(21);
        if(value!=0)input.setText(String.format(Locale.getDefault(),"%d",value));
        d.add(column,input,4);d.expand(row,column);
        return input;
    }

    private void invalid(EditText input,int message){
        input.requestFocus();
        input.selectAll();
        input.setError(d.getString(message));
    }

    private void open(){
        Dialog sheet=new Dialog(d,android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout panel=d.column();d.pad(panel,16,12);panel.setBackground(d.shape(d.PANEL,18));
        LinearLayout title=d.row();
        d.expand(title,d.text(d.getString(R.string.timer_title),19,d.TEXT,true));
        title.addView(d.button(d.getString(android.R.string.cancel),d.PANEL,sheet::dismiss));
        panel.addView(title);

        int duration=engine.timer.duration();
        LinearLayout fields=d.row();
        EditText minutes=field(fields,R.string.timer_minutes,duration/60);
        EditText seconds=field(fields,R.string.timer_seconds,duration%60);
        d.add(panel,fields,6);
        LinearLayout presets=d.row();
        for(int m:new int[]{1,5,10}){
            d.expand(presets,d.button(d.getString(R.string.timer_preset,m),d.PANEL,()->apply(sheet,m*60)));
        }
        d.add(panel,presets,6);

        LinearLayout actions=d.row();
        d.expand(actions,d.button(d.getString(R.string.timer_off),d.TILE,()->apply(sheet,0)));
        Button set=d.button(d.getString(R.string.timer_set),d.BRASS,()->{
            String m=minutes.getText().toString(),s=seconds.getText().toString();
            int total=MetronomeTimer.parse(m,s);
            if(total<0){
                if(MetronomeTimer.parse(m,"")<0)invalid(minutes,R.string.timer_minutes_error);
                else invalid(seconds,R.string.timer_seconds_error);
            }else if(total==0)invalid(minutes,R.string.timer_empty);
            else apply(sheet,total);
        });
        d.expand(actions,set,1.6f);d.add(panel,actions,4);
        minutes.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        seconds.setImeOptions(EditorInfo.IME_ACTION_DONE);
        seconds.setOnEditorActionListener((v,action,event)->action==EditorInfo.IME_ACTION_DONE&&set.performClick());
        ScrollView scroll=new ScrollView(d);scroll.addView(panel);sheet.setContentView(scroll);
        Window w=sheet.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setGravity(Gravity.BOTTOM);
        sheet.setCanceledOnTouchOutside(true);sheet.show();w.setLayout(Desk.MATCH,Desk.WRAP);
    }
}
