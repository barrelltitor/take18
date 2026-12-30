package dev.titor.toolkit;

import android.app.*;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import static dev.titor.toolkit.Desk.*;
import static java.lang.Math.*;

/** Per-mix monitor settings. Only an immutable snapshot crosses to the audio thread. */
final class ClickEditor {
    private final Desk d;
    private final String key;
    private final List<Timeline.Take> tracks;
    private final ArrayDeque<Long> taps=new ArrayDeque<>();
    private boolean enabled;
    private int bpm,voice,volume,beats,division,mask,anchorMs;
    private CheckBox toggle,switchInPanel;
    private Button summary,tempo,sound,meter,divide,detect;
    private Button indicator;
    private TextView level,origin;

    ClickEditor(Desk desk,int project,List<Timeline.Take> tracks){
        d=desk;key="click."+project+".";this.tracks=tracks;
        SharedPreferences p=d.prefs;
        enabled=p.getBoolean(key+"enabled",false);
        bpm=p.getInt(key+"bpm",d.engine.bpm);
        voice=p.getInt(key+"voice",d.engine.voice);
        volume=p.getInt(key+"volume",d.engine.volume);
        beats=p.getInt(key+"beats",d.engine.beats);
        division=p.getInt(key+"division",d.engine.division);
        mask=p.getInt(key+"mask",d.engine.mask);
        anchorMs=p.getInt(key+"anchor",0);
    }
    void collect(MixFile mix){
        mix.click=enabled;mix.voice=voice;mix.bpm=bpm;mix.beats=beats;mix.division=division;
        mix.mask=mask;mix.volume=volume;mix.anchor=anchorMs;
    }
    static void restore(SharedPreferences.Editor prefs,int id,MixFile mix){
        String key="click."+id+".";
        prefs.putBoolean(key+"enabled",mix.click).putInt(key+"bpm",mix.bpm)
            .putInt(key+"voice",mix.voice).putInt(key+"volume",mix.volume).putInt(key+"beats",mix.beats)
            .putInt(key+"division",mix.division).putInt(key+"mask",mix.mask).putInt(key+"anchor",mix.anchor);
    }
    void publish(){
        d.engine.monitor=enabled?new Signal.Monitor(bpm,beats,division,voice,mask,volume,anchorMs*48L):null;
    }
    private boolean volumePending;
    private final Runnable saveVolume=this::persistVolume;
    private void persistVolume(){
        volumePending=false;
        d.prefs.edit().putInt(key+"volume",volume).apply();
    }
    private void changed(){
        volumePending=false;d.ui.removeCallbacks(saveVolume);
        publish();
        d.prefs.edit().putBoolean(key+"enabled",enabled).putInt(key+"bpm",bpm)
            .putInt(key+"voice",voice).putInt(key+"volume",volume).putInt(key+"beats",beats)
            .putInt(key+"division",division).putInt(key+"mask",mask).putInt(key+"anchor",anchorMs).apply();
        refresh();
    }
    void toggle(){enabled=!enabled;changed();}
    private CheckBox check(String label){
        CheckBox box=new CheckBox(d);box.setText(label);box.setTextColor(d.TEXT);
        box.setTextSize(13);box.setMinimumHeight(d.dp(48));
        box.setButtonTintList(android.content.res.ColorStateList.valueOf(d.BRASS));
        box.setOnClickListener(v->toggle());
        return box;
    }
    void controls(LinearLayout row){
        toggle=check("Click");toggle.setContentDescription("Headphone click");
        row.addView(toggle);
        summary=d.button("",d.TILE,this::open);
        d.pad(summary,3,2);summary.setTextSize(13);
        d.expand(row,summary);
        refresh();
    }
    void indicator(Button button){indicator=button;refresh();}
    private void refresh(){
        if(indicator!=null){
            indicator.setTextColor(enabled?d.BRASS:d.MUTED);
            indicator.setContentDescription(enabled?"Mic and click, "+bpm+" BPM":"Mic and click, off");
        }
        if(summary!=null){
            toggle.setChecked(enabled);
            summary.setText(d.getString(R.string.mix_tempo,bpm));
            summary.setTextColor(d.BRASS);
            summary.setContentDescription("Edit headphone click, "+bpm+" BPM");
        }
        if(switchInPanel==null)return;
        switchInPanel.setChecked(enabled);
        tempo.setText(d.getString(R.string.mix_tempo,bpm));
        sound.setText(d.getString(R.string.mix_voice,Signal.VOICES[voice]));
        meter.setText(String.format(Locale.ROOT,"%d beats ▾",beats));
        divide.setText(d.getString(R.string.subdivisions,division));
        level.setText(d.getString(R.string.percent,volume));
        origin.setText(d.getString(R.string.beat_offset,anchorMs));
    }
    private void setTempo(int value){
        bpm=min(260,max(30,value));changed();
    }
    private void tap(){
        long now=SystemClock.elapsedRealtime();
        if(!taps.isEmpty()&&now-taps.getLast()>2100)taps.clear();
        taps.add(now);if(taps.size()>6)taps.removeFirst();
        if(taps.size()>1&&now>taps.getFirst())setTempo(round(60000f*(taps.size()-1)/(now-taps.getFirst())));
    }
    private void populateAccents(LinearLayout row){
        row.removeAllViews();
        for(int i=0;i<beats;i++){
            row.addView(d.accent(i,mask,d.TILE,bit->{mask^=bit;changed();}),d.dp(48),d.dp(48));
            d.gap(row,4);
        }
    }
    private void open(){
        Dialog sheet=new Dialog(d,android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout panel=d.column();d.pad(panel,16,12);panel.setBackground(d.shape(d.PANEL,18));
        LinearLayout title=d.row();
        switchInPanel=check("Headphone click");switchInPanel.setTextSize(17);
        d.expand(title,switchInPanel);
        Button done=d.button("Done",d.PANEL,sheet::dismiss);done.setTextColor(d.BRASS);
        title.addView(done);panel.addView(title);
        LinearLayout timing=d.row();
        timing.addView(d.button("−1",d.TILE,()->setTempo(bpm-1)));
        tempo=d.button("",d.BRASS,()->d.enterTempo(bpm,this::setTempo));tempo.setTextSize(18);
        d.expand(timing,tempo);
        timing.addView(d.button("+1",d.TILE,()->setTempo(bpm+1)));
        d.add(panel,timing,6);
        LinearLayout sources=d.row();
        d.expand(sources,d.button("Tap tempo",d.TILE,this::tap));
        detect=d.button(d.getString(R.string.detect_tempo),d.TILE,()->pick(sheet));
        detect.setEnabled(!tracks.isEmpty());detect.setAlpha(tracks.isEmpty()?.5f:1f);
        d.expand(sources,detect,1.48f);d.add(panel,sources,5);
        if(tracks.isEmpty())d.add(panel,d.text("Record or add a layer to detect tempo.",13,d.MUTED,false),5);
        LinearLayout offset=d.row();
        origin=d.text("",14,d.MUTED,false);d.expand(offset,origin);
        offset.addView(d.button("−10",d.PANEL,()->{anchorMs-=10;changed();}));
        offset.addView(d.button("Reset",d.PANEL,()->{anchorMs=0;changed();}));
        offset.addView(d.button("+10",d.PANEL,()->{anchorMs+=10;changed();}));
        panel.addView(offset);d.rule(panel);
        LinearLayout rhythm=d.row(),accents=d.row();
        sound=d.button("",d.TILE,()->d.choose("Click sound",Signal.VOICES,i->{voice=i;changed();}));
        meter=d.button("",d.TILE,()->d.choose("Beats per bar",new String[]{"1","2","3","4","5","6","7","8","9","10","11","12"},i->{beats=i+1;populateAccents(accents);changed();}));
        divide=d.button("",d.TILE,()->d.choose("Clicks per beat",Signal.DIVISIONS,i->{division=i+1;changed();}));
        d.pad(divide,3,2);divide.setTextSize(13);
        d.expand(rhythm,sound,1.12f);d.expand(rhythm,meter);
        if(!d.narrowLabels())d.expand(rhythm,divide,1.32f);
        d.add(panel,rhythm,10);
        if(d.narrowLabels())d.add(panel,divide,4);
        LinearLayout beatRow=d.row();
        beatRow.addView(d.text("Accents  ",14,d.MUTED,false));
        populateAccents(accents);
        d.horizontal(beatRow,accents);
        d.add(panel,beatRow,6);
        LinearLayout loudness=d.row();
        loudness.addView(d.text("Volume",14,d.MUTED,false));
        level=d.text("",14,d.MUTED,true);
        SeekBar volumeBar=d.slider("Headphone click volume",100,volume,v->{
            volume=v;volumePending=true;publish();level.setText(d.getString(R.string.percent,v));
            d.ui.removeCallbacks(saveVolume);d.ui.postDelayed(saveVolume,180);
        });
        loudness.addView(volumeBar,new LinearLayout.LayoutParams(0,d.dp(48),1));
        loudness.addView(level);panel.addView(loudness);
        d.add(panel,d.text("Saved for this mix. The click stays out of WAV exports.",13,d.MUTED,false),4);
        refresh();
        ScrollView scroll=new ScrollView(d);scroll.addView(panel);sheet.setContentView(scroll);
        Window window=sheet.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.setGravity(Gravity.BOTTOM);
        sheet.setCanceledOnTouchOutside(true);
        sheet.setOnDismissListener(x->{
            if(volumePending){d.ui.removeCallbacks(saveVolume);persistVolume();}
            switchInPanel=null;taps.clear();
        });
        sheet.show();window.setLayout(MATCH,WRAP);
    }
    private void pick(Dialog sheet){
        if(tracks.size()==1){analyze(sheet,tracks.get(0));return;}
        String[] names=new String[tracks.size()];
        for(int i=0;i<names.length;i++){
            Timeline.Take t=tracks.get(i);
            String label=LayerTags.description(t);
            names[i]=String.format(Locale.ROOT,"%s   ·   %.1f s",label.isEmpty()?t.label(i):label,t.frames()/48000.0);
        }
        d.choose("Detect from layer",names,i->analyze(sheet,tracks.get(i)));
    }
    private void analyze(Dialog sheet,Timeline.Take take){
        detect.setEnabled(false);detect.setText(R.string.analyzing);
        CompletableFuture.supplyAsync(()->{
            try{return TempoDetector.detect(take.file);}
            catch(java.io.IOException e){return null;}
        }).whenComplete((result,error)->d.ui.post(()->{
            if(!sheet.isShowing()||d.isDestroyed()||d.isFinishing())return;
            detect.setEnabled(true);detect.setText(R.string.detect_tempo);
            if(result==null){
                d.toast("No steady beat found. Try a longer rhythmic layer or tap tempo.");return;
            }
            int[] options={result.bpm,max(30,round(result.bpm/2f)),min(260,result.bpm*2)};
            java.util.ArrayList<String> labels=new java.util.ArrayList<>();
            java.util.ArrayList<Integer> values=new java.util.ArrayList<>();
            for(int i=0;i<3;i++){
                if(i==1&&result.bpm<60||i==2&&result.bpm>130)continue;
                values.add(options[i]);labels.add(options[i]+" BPM"+(i==0?"  ·  Estimate":i==1?"  ·  Half time":"  ·  Double time"));
            }
            d.choose("Apply tempo to click",labels.toArray(new String[0]),i->{
                bpm=values.get(i);enabled=true;
                anchorMs=result.beatMs+take.offset;
                changed();
            });
        }));
    }
}
