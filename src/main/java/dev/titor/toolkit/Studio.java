package dev.titor.toolkit;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;
import static dev.titor.toolkit.Desk.*;
import static dev.titor.toolkit.Engine.Mode.*;
import static java.lang.Math.*;

final class Studio {
    final Desk d;
    final File folder;
    final List<Timeline.Take> tracks=new ArrayList<>();
    private final Map<String,float[]> previews=new HashMap<>();
    private final Set<String> loading=new HashSet<>();
    private Button record,play;
    private LinearLayout scrub;
    private SeekBar seek;
    private TextView clock;
    private boolean draggingHead;
    private long clockSecond=-1,clockLength=-1;
    private static String time(long frame){
        long seconds=frame/Signal.RATE;
        return String.format(Locale.US,"%d:%02d",seconds/60,seconds%60);
    }
    private void seekTo(long frame){
        if(d.app.player!=null)d.app.player.seekTo(frame);
        else d.engine.seek(frame);
        refresh();
    }
    private void seekControls(LinearLayout panel){
        scrub=d.row();draggingHead=false;clockSecond=-1;
        Button start=d.button("|◀",d.TILE,()->seekTo(0));
        start.setContentDescription("Back to start");d.pad(start,0,0);
        scrub.addView(start,d.dp(48),d.dp(48));
        seek=d.slider("Playback position",10000,0,v->{});
        clock=d.text("",12,d.MUTED,false);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){draggingHead=true;}
            public void onProgressChanged(SeekBar s,int progress,boolean user){
                if(!user)return;
                long end=d.engine.duration;
                long frame=end*progress/10000;
                clock.setText(d.getString(R.string.playback_time,time(frame),time(end)));
                if(!draggingHead)seekTo(frame);
            }
            public void onStopTrackingTouch(SeekBar s){
                draggingHead=false;clockSecond=-1;
                seekTo(d.engine.duration*s.getProgress()/10000);
            }
        });
        d.expand(scrub,seek);scrub.addView(clock);panel.addView(scrub);
        scrub.setVisibility(d.engine.mode==PLAY?View.VISIBLE:View.GONE);
    }
    private TextView counter,lastCounter;
    private long lastTick;
    private ProgressBar meter;
    private boolean exporting;
    final MixTransfer transfer;
    int exportProject;
    int project;
    private LinearLayout inline;
    private boolean expanded;
    boolean expanded(){return expanded;}
    private final List<Wave> waves=new ArrayList<>();
    boolean visible(){return d.tab==2||inline!=null;}
    void detach(){
        flush();waves.clear();inline=null;expanded=false;
        record=play=undo=redo=null;counter=lastCounter=clock=null;
        meter=null;scrub=null;seek=null;click=null;
    }
    void attach(LinearLayout host,int id){
        inline=host;
        if(d.app.playingInSong&&d.app.project==id)expanded=d.app.songMixerExpanded;
        if(project!=id){flush();project=id;load();expanded=false;}
        redraw();
    }
    void redraw(){
        if(inline==null){
            if(d.tab==2){
                if(d.engine.mode==PLAY){
                    // Rebuild just the mixer inside its existing scroll view.
                    waves.clear();d.book.resetButtons();d.body.removeAllViews();draw();
                }else d.show(2);
            }
            return;
        }
        waves.clear();d.book.resetButtons();inline.removeAllViews();
        LinearLayout panel=d.card(inline);d.pad(panel,10,5);
        counter=d.text("",14,d.MUTED,false);
        LinearLayout summary=d.row();
        Button mixButton=d.button("Mix "+project+"  ▾",d.TILE,()->d.book.chooseMix(inline));
        if(d.modern)d.pad(mixButton,12,2);
        summary.addView(mixButton);
        d.gap(summary,6);
        d.expand(summary,counter);
        Button toggle=d.button(expanded?"Hide mixer":"Mixer",d.TILE,()->{
            expanded=!expanded;
            if(d.app.playingInSong)d.app.songMixerExpanded=expanded;
            redraw();
        });
        summary.addView(compact(toggle));if(d.modern)d.pad(toggle,12,2);panel.addView(summary);
        bindClick();
        transport(panel);
        if(expanded){
            inputs(panel);
            LinearLayout actions=d.row();
            takeActions(actions);
            d.add(panel,actions,6);
            for(int i=0;i<tracks.size();i++)layer(inline,i,tracks.get(i));
        }else d.inputButton=null;
        d.book.refreshButtons();refresh();updateTransport();
    }
    Studio(Desk owner){
        d=owner;transfer=new MixTransfer(d);folder=d.app.takesFolder();
        if(!folder.isDirectory())folder.mkdirs();
        if(d.engine.mode==PLAY&&d.app.project>0){
            project=d.app.project;tracks.addAll(d.app.layers);
        }else{project=d.engine.mode==RECORD?d.app.project:d.prefs.getInt("project",1);load();}
    }
    // A drag updates the audio engine immediately. Coalesce only preference writes.
    private final Runnable commitLevels=this::save;
    private boolean dirty;
    private void levelsChanged(){
        d.ui.removeCallbacks(commitLevels);
        dirty=true;
        d.ui.postDelayed(commitLevels,180);
    }
    void flush(){if(dirty)save();}
    void load(){
        tracks.clear();
        tracks.addAll(readMix(project));
    }
    List<Timeline.Take> readMix(int id){
        List<Timeline.Take> result=new ArrayList<>();
        try{
            JSONArray list=new JSONArray(d.prefs.getString("mix"+id,"[]"));
            for(int i=0;i<list.length();i++){
                JSONArray row=list.getJSONArray(i);
                File f=new File(folder,row.getString(0));
                if(!f.isFile())continue;
                Timeline.Take take=new Timeline.Take(f);take.offset=row.getInt(1);
                take.gain=row.getInt(2);take.muted=row.getBoolean(3);take.pan=max(-100,min(100,row.optInt(4,0)));
                take.overdub=row.optBoolean(5,false);
                take.measured=row.optInt(6,OverdubTiming.UNKNOWN);
                take.timingPair=row.optString(7,"");
                result.add(take);
            }
        }catch(JSONException ex){d.toast("Open saved takes to recover individual files.");}
        return result;
    }
    static JSONArray encode(Timeline.Take t){
        return new JSONArray().put(t.file.getName()).put(t.offset).put(t.gain).put(t.muted).put(t.pan)
            .put(t.overdub).put(t.measured).put(t.timingPair);
    }
    private final Map<Integer,History> edits=new HashMap<>();
    private Button undo,redo;
    private History history(){return edits.computeIfAbsent(project,id->new History());}
    private void updateHistory(){
        if(undo==null)return;
        boolean back=history().available(false),forward=history().available(true);
        undo.setAlpha(back?1:.36f);
        redo.setAlpha(forward?1:.36f);
        if(d.modern){
            undo.setVisibility((back||forward)&&d.engine.mode==IDLE?View.VISIBLE:View.GONE);
            redo.setVisibility(undo.getVisibility());
        }
    }
    private void step(boolean forward){
        if(!idle())return;
        String key="mix"+project;
        if(!history().available(forward)){d.toast(forward?"Nothing to redo":"Nothing to undo");return;}
        String restored=history().move(d.prefs.getString(key,"[]"),forward);
        d.prefs.edit().putString(key,restored).apply();
        load();redraw();
    }
    void save(){
        dirty=false;
        d.ui.removeCallbacks(commitLevels);
        JSONArray list=new JSONArray();
        for(Timeline.Take t:tracks)list.put(encode(t));
        history().change(d.prefs.getString("mix"+project,"[]"),list.toString());
        d.prefs.edit().putString("mix"+project,list.toString()).apply();
        updateHistory();
    }
    void accept(Timeline.Take take){
        tracks.add(take);save();
        if(visible())redraw();
    }
    void stop(){d.engine.stop();}
    boolean idle(){
        flush();
        if(d.engine.mode==IDLE&&!exporting)return true;
        d.toast("Stop playback or wait for export to finish.");return false;
    }
    void start(boolean overdub){
        if(!idle())return;
        if(overdub)d.recordingPermission(()->{
            if(visible()&&idle()){
                File f=new File(folder,"Take "+System.currentTimeMillis()+".pcm");
                d.app.record(project,tracks,f);updateTransport();
            }
        });
        else{
            String name=d.book.mixTitle(project);
            d.app.play(tracks,project,("Link song".equals(name)?"":name+" · ")+"Mix "+project);
            updateTransport();
        }
    }
    void updateTransport(){
        if(record==null)return;
        updateHistory();
        boolean active=d.engine.mode==PLAY||d.engine.mode==RECORD;
        scrub.setVisibility(d.engine.mode==PLAY?View.VISIBLE:View.GONE);
        meter.setVisibility(d.engine.mode==RECORD?View.VISIBLE:View.GONE);
        record.setText(active?"■  Stop":d.engine.mode==CLICK?"Stop click":tracks.isEmpty()?"●  Record":"●  Overdub");
        play.setText(d.engine.mode==PLAY?(d.engine.paused?"Resume":"Pause"):"Play");
        play.setEnabled(d.engine.mode==PLAY||(!active&&!tracks.isEmpty()));play.setAlpha(play.isEnabled()?1f:.45f);d.sync();
    }
    void refresh(){
        if(counter==null)return;
        long ms=d.engine.position/48;
        if(d.engine.mode==PLAY&&!draggingHead&&seek!=null){
            long end=max(1,d.engine.duration),head=d.engine.position;
            seek.setProgress((int)min(10000,head*10000/end));
            if(clockSecond!=ms/1000||clockLength!=end){
                clockSecond=ms/1000;clockLength=end;
                clock.setText(d.getString(R.string.playback_time,time(head),time(end)));
            }
        }
        boolean active=d.engine.mode==PLAY||d.engine.mode==RECORD;
        if(inline==null&&d.modern){
            counter.setVisibility(d.engine.mode==RECORD?View.VISIBLE:View.GONE);
        }
        long tick=active?ms/100:-1;
        if(counter!=lastCounter||lastTick!=tick){
            lastCounter=counter;lastTick=tick;
            counter.setText(active?String.format(Locale.US,"%02d:%02d.%d",ms/60000,ms/1000%60,ms/100%10):(inline==null&&!d.modern?"Mix "+project+"   ·   ":"")+tracks.size()+(tracks.size()==1?" layer":" layers"));
        }
        if(d.engine.mode==RECORD)meter.setProgress(round(d.engine.level*100));
        if(d.modern&&!d.engine.paused)for(Wave wave:waves)if(wave.isShown()&&wave.getLocalVisibleRect(visibleBounds))wave.invalidate();
    }
    private final Rect visibleBounds=new Rect();
    private ClickEditor click;
    private void bindClick(){
        click=new ClickEditor(d,project,tracks);
        click.publish();
    }
    void monitorClick(){click.toggle();}
    void draw(){
        int last=d.prefs.getInt("project",1);
        if(d.engine.mode==IDLE&&last!=project){project=last;load();}
        bindClick();
        LinearLayout top=d.row();
        Button mix=d.button("Mix "+project+"  ▾",d.modern?d.BG:d.TILE,()->{
            if(!idle())return;
            int n=d.prefs.getInt("mixCount",1);
            String[] options=new String[n+2];
            for(int i=0;i<n;i++)options[i]="Mix "+(i+1);
            options[n]="+ New mix";options[n+1]="Import mix…";
            d.choose("Mixes",options,i->{
                if(i==n+1){transfer.pick();return;}
                flush();project=i+1;
                SharedPreferences.Editor change=d.prefs.edit().putInt("project",project);
                if(i==n)change.putInt("mixCount",project);
                change.apply();
                load();d.show(2);
            });
        });
        d.expand(top,d.modern?compact(mix):mix,1.2f);
        takeActions(top);
        d.body.addView(top);
        boolean foldInputs=d.modern&&!tracks.isEmpty()&&d.engine.monitor==null;
        LinearLayout panel=foldInputs?d.column():d.card();
        d.pad(panel,10,6);
        counter=d.text("",d.modern?14:23,d.TEXT,true);
        if(d.modern){
            d.mixDock.removeAllViews();
            counter.setGravity(Gravity.CENTER);
            d.mixDock.addView(counter);
            transport(d.mixDock);
        }else{
            panel.addView(counter);
            transport(panel);
        }
        LinearLayout writing=d.row();
        inputs(panel);
        Button link=d.button(d.book.mixTitle(project)+"  ▾",d.modern?d.BG:d.TILE,()->{
            if(idle())d.book.assignMix(project);
        });
        if(d.modern){
            link.setTextColor(d.BRASS);link.setSingleLine();link.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if(foldInputs){
                panel.setBackground(d.shape(d.PANEL,13));
                panel.setVisibility(View.GONE);
                Button setup=compact(d.button(d.getString(R.string.mic_collapsed),d.BG,()->{}));
                if(d.narrowLabels()){
                    d.pad(setup,2,2);
                    d.pad(link,2,2);link.setTextSize(13);
                }
                setup.setTextColor(d.MUTED);
                setup.setOnClickListener(v->{
                    boolean open=panel.getVisibility()==View.GONE;
                    panel.setVisibility(open?View.VISIBLE:View.GONE);
                    setup.setText(open?R.string.mic_expanded:R.string.mic_collapsed);
                });
                setup.setContentDescription("Recording settings, microphone and headphone click");
                d.expand(writing,setup,1.15f);
            }
            d.expand(writing,link);
            Button notes=d.book.notesButton("mix:"+project,project);
            d.pad(notes,d.narrowLabels()?5:9,2);notes.setTextSize(13);writing.addView(notes);
        }else{
            d.expand(writing,link);d.expand(writing,d.book.notesButton("mix:"+project,project));
        }
        d.add(d.modern?d.body:panel,writing,d.modern?4:6);
        if(foldInputs)d.add(d.body,panel,4);
        if(!d.modern||tracks.isEmpty())d.add(d.body,d.text(tracks.isEmpty()?"Record a part, then use headphones to overdub while it plays.":
            "Tap Sync to adjust timing while playing. Drag left for earlier or right for later.",14,d.MUTED,false),14);
        for(int i=0;i<tracks.size();i++)layer(d.body,i,tracks.get(i));
        d.book.refreshButtons();refresh();updateTransport();
    }
    private void takeActions(LinearLayout top){
        undo=d.button("↶",d.PANEL,()->step(false));
        redo=d.button("↷",d.PANEL,()->step(true));
        undo.setContentDescription("Undo mix edit");redo.setContentDescription("Redo mix edit");
        for(Button b:new Button[]{undo,redo}){
            b.setTextSize(23);d.pad(b,0,0);b.setMinimumWidth(0);top.addView(b,d.dp(44),d.dp(48));
        }
        updateHistory();
        d.expand(top,compact(d.button("+ Take",d.TILE,this::pick)));
        d.expand(top,compact(d.button("Share",d.modern?d.BG:d.TILE,transfer::menu)));
    }
    void saveWave(){
        if(!idle())return;
        if(tracks.stream().noneMatch(t->!t.muted&&t.gain>0&&t.start()+t.frames()>0)){d.toast("Add an audible layer first.");return;}
        exportProject=project;
        d.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/wav").putExtra(Intent.EXTRA_TITLE,"Take18 Mix "+project+".wav"),41);
    }
    private void transport(LinearLayout panel){
        meter=new ProgressBar(d,null,android.R.attr.progressBarStyleHorizontal);
        meter.setContentDescription("Microphone level");panel.addView(meter,MATCH,d.dp(10));
        // Put the seek row above the buttons in the dock. Play, Pause and
        // Resume then stay under the same finger when the position appears.
        if(panel==d.mixDock)seekControls(panel);
        LinearLayout transport=d.row();
        play=compact(d.button("Play",d.TILE,()->{
            if(d.engine.mode==PLAY){
                if(d.app.player!=null)d.app.player.pause(!d.engine.paused);
            }else start(false);
        }));
        if(d.modern){
            play.setBackground(d.shape(d.BRASS,12));play.setTextColor(d.BG);
        }
        d.expand(transport,play);
        CheckBox repeat=new CheckBox(d);repeat.setText(R.string.repeat_mix);repeat.setTextSize(13);
        if(d.modern)repeat.setButtonTintList(android.content.res.ColorStateList.valueOf(d.BRASS));
        repeat.setTextColor(d.TEXT);repeat.setChecked(d.engine.repeat);repeat.setMinimumHeight(d.dp(48));
        repeat.setOnCheckedChangeListener((b,on)->{
            d.engine.repeat=on;d.prefs.edit().putBoolean("repeat",on).apply();
        });
        record=d.button("",d.modern?d.TILE:d.TEXT,()->{if(d.engine.mode!=IDLE)stop();else start(true);});
        d.expand(transport,compact(record),1.25f);transport.addView(repeat);d.add(panel,transport,4);
        if(panel!=d.mixDock)seekControls(panel);
    }
    private void inputs(LinearLayout panel){
        LinearLayout row=d.row();
        click.controls(row);
        d.expand(row,compact(d.inputPicker()),1.12f);
        panel.addView(row);
    }
    private void pick(){
        if(!idle())return;
        File[] files=folder.listFiles(f->f.getName().endsWith(".pcm")&&f.length()>0);
        if(files==null||files.length==0){d.toast("No saved takes yet.");return;}
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());
        String[] names=new String[files.length];
        for(int i=0;i<names.length;i++)names[i]=android.text.format.DateFormat.format("MMM d, HH:mm:ss",files[i].lastModified())+"  ·  "+files[i].length()/96000+" s";
        d.choose("Saved takes",names,i->accept(new Timeline.Take(files[i])));
    }
    // Keep a 48 dp hit target while reducing the visual weight of mixer buttons.
    private Button compact(Button b){
        b.setTextSize(13);d.pad(b,5,2);
        if(d.modern)return b;
        b.setBackground(new android.graphics.drawable.InsetDrawable(b.getBackground(),0,d.dp(5),0,d.dp(5)));
        return b;
    }
    private boolean roomForStrip(){
        android.content.res.Configuration config=d.getResources().getConfiguration();
        return config.screenWidthDp>=360&&config.fontScale<=1.1f;
    }
    private String panLabel(int pan){
        return pan==0?"Center":(pan<0?"L ":"R ")+abs(pan)+"%";
    }
    private boolean canEditLayer(Timeline.Take t){
        if(!tracks.contains(t))return false;
        if(!exporting&&(d.engine.mode==IDLE||d.engine.mode==PLAY&&d.app.project==project&&d.app.layers.contains(t)))return true;
        d.toast("Finish recording, preview or export first.");return false;
    }
    private void removeLayer(Timeline.Take t){
        if(!canEditLayer(t))return;
        if(d.engine.mode==PLAY){
            // The render thread owns its open sources and consumes the flag next block.
            t.removed=true;
            d.app.layers.remove(t);
        }
        tracks.remove(t);save();
        if(d.engine.mode==PLAY&&tracks.stream().noneMatch(layer->!layer.muted&&layer.start()+layer.frames()>0))
            stop();
        redraw();
    }
    private void enterOffset(Wave wave){
        EditText input=d.field("Time in milliseconds",true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(String.valueOf(wave.t.offset));input.selectAll();
        new AlertDialog.Builder(d).setTitle("Layer timing (ms)").setMessage("Negative moves earlier. Positive moves later.")
            .setView(input).setPositiveButton("Set",(dialog,which)->{
                try{wave.shift(Integer.parseInt(input.getText().toString()));}
                catch(NumberFormatException e){d.toast("Enter a number.");}
            }).setNegativeButton("Cancel",null).show();
    }
    private void rememberTiming(Timeline.Take t){
        String key=t.timingKey();
        if(abs(t.offset)>1500){d.toast("Use a correction within 1.5 seconds.");return;}
        String detail=t.measured==OverdubTiming.UNKNOWN?
            "No stable device timing was reported. New overdubs will start at "+t.offset+" ms.":
            "Device timing was "+t.measured+" ms. Adjust future measurements by "+(t.offset-t.measured)+" ms.";
        AlertDialog.Builder dialog=new AlertDialog.Builder(d).setTitle("Remember sync for this setup?")
            .setMessage(detail+" This applies to the mic and output used for this recording.")
            .setPositiveButton("Remember",(a,b)->{
                d.prefs.edit().putInt(key,t.offset).putInt(key+".base",t.measured).apply();
                d.toast("Saved for future overdubs.");
            }).setNegativeButton("Cancel",null);
        if(d.prefs.contains(key))dialog.setNeutralButton("Forget",(a,b)->{
            d.prefs.edit().remove(key).remove(key+".base").apply();d.toast("Back to automatic timing.");
        });
        dialog.show();
    }
    private void layer(LinearLayout host,int i,Timeline.Take t){
        LinearLayout panel=d.card(host),title=d.row();d.pad(panel,9,3);
        d.expand(title,d.text("Layer "+(i+1)+"  ·  "+String.format(Locale.US,"%.1f s",t.frames()/48000.0),15,d.TEXT,true));
        Button notes=compact(d.book.notesButton(t.file.getName(),project));
        if(!d.modern){title.addView(notes);d.gap(title,4);}
        Button mute=compact(d.button(t.muted?"Unmute":"Mute",t.muted?d.BRASS:d.TILE,()->{}));
        title.addView(mute);
        d.gap(title,6);
        Button remove=d.button("−",d.TILE,()->{if(canEditLayer(t))new AlertDialog.Builder(d).setTitle("Remove layer "+(i+1)+" from mix?")
            .setMessage("The original stays under + Take.").setPositiveButton("Remove",(a,b)->removeLayer(t))
            .setNegativeButton("Cancel",null).show();});
        remove.setContentDescription("Remove layer "+(i+1));
        if(d.modern){
            Button more=d.button("•••",d.PANEL,()->d.choose("Layer "+(i+1),
                new String[]{notes.getText().toString(),"Remove from mix"},which->{
                    if(which==0)notes.performClick();else remove.performClick();
                }));
            more.setContentDescription("Layer "+(i+1)+" notes and removal");
            title.addView(more,d.dp(48),d.dp(48));
        }else title.addView(compact(remove));
        panel.addView(title);
        TextView amount=d.text("",14,d.TEXT,true);
        Wave wave=new Wave(t,amount);
        waves.add(wave);
        mute.setOnClickListener(v->{
            if(!canEditLayer(t))return;
            flush();
            t.muted=!t.muted;
            save();
            mute.setText(t.muted?"Unmute":"Mute");
            d.styleButton(mute,t.muted?d.BRASS:d.TILE);
            compact(mute);
            wave.invalidate();
        });
        if(d.modern){amount.setTextColor(d.BRASS);amount.setTypeface(Typeface.MONOSPACE);amount.setTextSize(12);}
        LinearLayout timing=d.row(),nudges=d.row(),options=d.row();
        Button sync=compact(d.button("Sync",d.TILE,()->{}));
        sync.setOnClickListener(v->{
            wave.editing=!wave.editing;
            sync.setText(wave.editing?"Done":"Sync");
            sync.setTextColor(wave.editing?d.BRASS:d.TEXT);
            nudges.setVisibility(wave.editing?View.VISIBLE:View.GONE);
            options.setVisibility(nudges.getVisibility());
            wave.setContentDescription(wave.editing?"Drag horizontally to adjust timing":"Waveform");
            wave.invalidate();
        });
        timing.addView(sync);
        timing.addView(wave,new LinearLayout.LayoutParams(0,d.dp(48),1));
        amount.setGravity(Gravity.CENTER);amount.setMinimumHeight(d.dp(48));
        amount.setOnClickListener(v->{if(wave.editing)enterOffset(wave);else sync.performClick();});
        timing.addView(amount,d.dp(78),WRAP);
        panel.addView(timing);nudges.setVisibility(View.GONE);
        for(int delta:new int[]{-10,-1,0,1,10}){
            if(delta==0){
                d.expand(nudges,compact(d.button("Reset 0 ms",d.TILE,()->wave.shift(0))),1.8f);
            }else d.expand(nudges,compact(d.button((delta>0?"+":"")+delta,d.TILE,()->wave.shift(t.offset+delta))));
        }
        panel.addView(nudges);
        d.expand(options,compact(d.button("Set ms",d.TILE,()->enterOffset(wave))));
        if(t.measured!=OverdubTiming.UNKNOWN){
            d.expand(options,compact(d.button("Auto "+t.measured+" ms",d.TILE,()->wave.shift(t.measured))),1.45f);
        }
        if(!t.timingPair.isEmpty()){
            d.expand(options,compact(d.button("Remember sync",d.TILE,()->rememberTiming(t))),1.8f);
        }
        panel.addView(options);options.setVisibility(View.GONE);
        LinearLayout volume=d.row();TextView value=d.text(t.gain+"%",14,d.MUTED,false);
        volume.addView(d.text("Vol",13,d.MUTED,false),d.dp(42),WRAP);
        SeekBar slider=d.slider("Layer volume",125,t.gain,v->{t.gain=v;value.setText(d.getString(R.string.percent,v));levelsChanged();});
        d.expand(volume,slider);
        value.setGravity(Gravity.CENTER);volume.addView(value,d.dp(64),WRAP);
        if(!d.modern)panel.addView(volume);
        LinearLayout pan=d.row();pan.addView(d.text("Pan",13,d.MUTED,false),d.dp(42),WRAP);
        Button center=compact(d.button(panLabel(t.pan),d.TILE,()->{}));
        SeekBar balance=d.slider("Layer "+(i+1)+" pan, left to right",200,t.pan+100,v->{
            t.pan=v-100;center.setText(panLabel(t.pan));levelsChanged();
        });
        center.setOnClickListener(v->{t.pan=0;balance.setProgress(100);center.setText(panLabel(0));save();});
        center.setContentDescription("Reset pan to center");
        if(d.modern){
            center.setOnLongClickListener(view->{
                EditText exact=d.field("−100 left to 100 right",true);
                exact.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
                exact.setText(String.valueOf(t.pan));exact.selectAll();
                new AlertDialog.Builder(d).setTitle("Pan · −100 left to 100 right").setView(exact)
                    .setPositiveButton("Set",(dialog,which)->{
                        try{
                            t.pan=max(-100,min(100,Integer.parseInt(exact.getText().toString())));
                            balance.setProgress(t.pan+100);center.setText(panLabel(t.pan));save();
                        }catch(NumberFormatException e){d.toast("Enter a number.");}
                    }).setNegativeButton("Cancel",null).show();
                return true;
            });

        }
        d.expand(pan,balance);pan.addView(center,d.dp(64),WRAP);
        if(d.modern&&roomForStrip()){
            slider.setPadding(d.dp(9),0,d.dp(9),0);balance.setPadding(d.dp(9),0,d.dp(9),0);
            LinearLayout strip=d.row();
            volume.removeView(value);
            volume.removeView(slider);
            pan.removeView(balance);pan.removeView(center);
            ((TextView)volume.getChildAt(0)).setTextSize(12);
            volume.getChildAt(0).getLayoutParams().width=d.dp(28);
            pan.getChildAt(0).getLayoutParams().width=d.dp(28);
            value.setTextSize(12);center.setTextSize(12);d.pad(center,0,0);
            d.expand(volume,slider);volume.addView(value,d.dp(36),WRAP);
            d.expand(pan,balance);pan.addView(center,d.dp(49),WRAP);
            d.expand(strip,volume);d.gap(strip,6);d.expand(strip,pan,1.16f);
            panel.addView(strip);
        }else{
            if(d.modern)panel.addView(volume);
            panel.addView(pan);
        }
    }
    final class Wave extends View {
        final Timeline.Take t;
        final TextView label;
        final long frames;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        float start,downY;
        boolean scrolling;
        boolean editing,dragging;
        int original;
        Wave(Timeline.Take t,TextView label){
            super(d);this.t=t;frames=t.frames();this.label=label;setContentDescription("Waveform");
            label.setText(d.getString(R.string.milliseconds,t.offset));
            String name=t.file.getName();
            if(!previews.containsKey(name)&&loading.add(name)){
                CompletableFuture.supplyAsync(()->{
                    try{return Waveform.read(t.file);}
                    catch(IOException unavailable){return null;}
                }).whenComplete((bins,error)->d.ui.post(()->{
                    loading.remove(name);
                    if(bins==null||d.isDestroyed())return;
                    previews.put(name,bins);
                    for(Wave wave:waves)if(wave.t.file.equals(t.file))wave.invalidate();
                }));
            }
        }
        private boolean canShift(){
            Engine.Mode mode=d.engine.mode;
            return !exporting&&(mode==IDLE||mode==PLAY);
        }
        private void applyOffset(int offset){
            t.offset=max(-60000,min(60000,offset));
            label.setText(d.getString(R.string.milliseconds,t.offset));
            invalidate();
        }
        void shift(int offset){
            if(!canShift()){d.toast("Finish recording or exporting before adjusting timing.");return;}
            applyOffset(offset);
            save();
        }
        public boolean onTouchEvent(MotionEvent e){
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    if(!editing||!canShift())return false;
                    dragging=false;scrolling=false;original=t.offset;start=e.getX();downY=e.getY();
                    break;
                case MotionEvent.ACTION_MOVE:
                    float dx=e.getX()-start;
                    if(!dragging){
                        float dy=abs(e.getY()-downY);
                        int slop=ViewConfiguration.get(d).getScaledTouchSlop();
                        if(dy>slop&&dy*2>=abs(dx))scrolling=true;
                        if(scrolling)break;
                        if(abs(dx)<=slop||abs(dx)<=dy*2)break;
                        dragging=true;getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if(canShift())applyOffset(original+round(1000*dx/getWidth()));
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    if(dragging&&e.getActionMasked()==MotionEvent.ACTION_CANCEL)applyOffset(original);
                    else if(dragging&&original!=t.offset)save();
                    dragging=false;
                    if(e.getActionMasked()==MotionEvent.ACTION_UP)performClick();
                    break;
            }
            return true;
        }
        public boolean performClick(){super.performClick();return true;}
        protected void onDraw(Canvas c){
            float[] values=previews.get(t.file.getName());
            if(values==null)return;
            float w=(float)getWidth()/values.length,h=getHeight()/2f;
            if(d.modern){
                long head=d.engine.mode==PLAY?d.engine.position-t.start():-1;
                float shift=getWidth()*.35f*(float)tanh(t.offset/400.0);
                float point=getWidth()*(head/(float)max(1L,frames))+shift;
                paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(w*1.25f);
                for(int i=0;i<values.length;i+=2){
                    float x=(i+1)*w+shift;
                    paint.setColor(t.muted?d.LINE:x<point||editing?d.BRASS:d.MUTED);
                    float y=max(1f,(float)sqrt(max(values[i],values[i+1]))*h*.9f);
                    c.drawLine(x,h-y,x,h+y,paint);
                }
                if(head>=0&&head<=frames){
                    paint.setColor(d.TEXT);paint.setStrokeWidth(d.dp(1));c.drawLine(point,3,point,2*h-3,paint);
                }
                return;
            }
            paint.setStrokeWidth(w*.7f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setColor(t.muted?d.LINE:editing?d.BRASS:d.MUTED);
            float shift=getWidth()*.35f*(float)tanh(t.offset/400.0);
            for(int i=0;i<values.length;i++){
                float x=(i+.5f)*w+shift;
                float y=max(1f,values[i]*h*.9f);c.drawLine(x,h-y,x,h+y,paint);
            }
            paint.setColor(d.BRASS);paint.setStrokeWidth(2);c.drawLine(getWidth()/2f,5,getWidth()/2f,2*h-5,paint);
        }
    }
    void export(Uri uri){
        // The document picker may outlive this Activity, especially from an inline song.
        if(exportProject<=0){d.toast("Select the mix again to export.");return;}
        List<Timeline.Take> snapshot=readMix(exportProject);
        exportProject=0;
        exporting=true;
        CompletableFuture.runAsync(()->{
            String msg="WAV saved";
            try(Timeline mix=new Timeline(snapshot);OutputStream out=d.getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException("Destination unavailable");mix.export(out);
            }catch(Exception e){msg="Export failed: "+e.getMessage();}
            String result=msg;
            d.ui.post(()->{exporting=false;d.toast(result);});
        });
    }
}
