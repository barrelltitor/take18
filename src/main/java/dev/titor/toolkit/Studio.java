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
    private boolean expanded,showInputs,multipleMixes;
    private String instrument;
    private int filterProject;
    private final List<Runnable> layerStyles=new ArrayList<>();
    private final Set<Timeline.Take> analyzing=new HashSet<>();
    private final Map<Integer,Boolean> audioPresent=new HashMap<>();
    boolean expanded(){return expanded;}
    private final List<Wave> waves=new ArrayList<>();
    boolean visible(){return d.tab==2||inline!=null;}
    void detach(){
        flush();waves.clear();layerStyles.clear();inline=null;expanded=showInputs=false;
        record=play=undo=redo=null;counter=lastCounter=clock=null;
        meter=null;scrub=null;seek=null;click=null;
    }
    void attach(LinearLayout host,int id,boolean multiple){
        inline=host;
        multipleMixes=multiple;showInputs=false;
        if(d.app.playingInSong&&d.app.project==id)expanded=d.app.songMixerExpanded;
        if(project!=id){flush();project=id;load();expanded=false;}
        redraw();
    }
    void redraw(){
        layerStyles.clear();
        if(inline==null){
            if(d.tab==2){
                if(d.engine.mode==PLAY||d.engine.mode==IDLE){
                    // Rebuild just the mixer inside its existing scroll view.
                    waves.clear();d.book.resetButtons();d.body.removeAllViews();draw();
                }else d.show(2);
            }
            return;
        }
        waves.clear();d.book.resetButtons();inline.removeAllViews();
        LinearLayout panel=d.card(inline);d.pad(panel,8,4);
        counter=d.text("",12,d.MUTED,false);counter.setSingleLine();
        LinearLayout summary=d.row();
        if(multipleMixes){
            summary.addView(compact(d.button("Mix "+project+" ▾",d.PANEL,()->d.book.chooseMix(inline))));
        }else{
            TextView mixName=d.text("Mix "+project,14,d.TEXT,true);
            d.pad(mixName,6,0);summary.addView(mixName);
        }
        d.expand(summary,counter);
        bindClick();
        LinearLayout setup=d.column();
        inputs(setup);
        setup.setVisibility(showInputs?View.VISIBLE:View.GONE);
        Button mic=compact(d.button("",d.PANEL,()->{}));
        mic.setText(showInputs?R.string.mic_expanded:R.string.mic_collapsed);
        mic.setOnClickListener(v->{
            showInputs=!showInputs;
            setup.setVisibility(showInputs?View.VISIBLE:View.GONE);
            mic.setText(showInputs?R.string.mic_expanded:R.string.mic_collapsed);
        });
        click.indicator(mic);
        Button toggle=compact(d.button(expanded?"Mixer ▴":"Mixer ▾",d.PANEL,()->{
            expanded=!expanded;
            if(d.app.playingInSong)d.app.songMixerExpanded=expanded;
            redraw();
        }));
        toggle.setTextColor(expanded?d.BRASS:d.TEXT);
        toggle.setContentDescription(expanded?"Hide mixer":"Show mixer");
        if(stackControls()||(multipleMixes&&d.narrowLabels())){
            panel.addView(summary);
            summary=d.row();
            d.expand(summary,mic);d.expand(summary,toggle);
        }else{
            summary.addView(mic);summary.addView(toggle);
        }
        panel.addView(summary);panel.addView(setup);
        transport(panel);
        if(expanded)layers(inline);
        d.book.refreshButtons();refresh();updateTransport();
    }
    void mixOptions(LinkedHashMap<String,Runnable> options){
        flush();
        if(!tracks.isEmpty()&&d.engine.mode!=RECORD)options.put("Share mix",transfer::menu);
        if(d.engine.mode!=IDLE)return;
        if(history().available(false))options.put("Undo mix edit",()->step(false));
        if(history().available(true))options.put("Redo mix edit",()->step(true));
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
        audioPresent.clear();
        tracks.clear();
        tracks.addAll(readMix(project));
    }
    boolean hasAudio(int id){
        if(id<=0||id>d.prefs.getInt("mixCount",1)||!d.prefs.contains("mix"+id))return false;
        if(id==project)return !tracks.isEmpty();
        return audioPresent.computeIfAbsent(id,key->!readMix(key).isEmpty());
    }
    void audioChanged(int id){
        audioPresent.remove(id);
        d.book.refreshWriting();
    }
    List<Timeline.Take> readMix(int id){
        List<Timeline.Take> result=new ArrayList<>();
        BitSet legacySolos=new BitSet();
        try{
            JSONArray list=new JSONArray(d.prefs.getString("mix"+id,"[]"));
            for(int i=0;i<list.length();i++){
                JSONArray row=list.getJSONArray(i);
                File f=new File(folder,row.getString(0));
                if(!f.isFile()||f.length()<2)continue;
                Timeline.Take take=new Timeline.Take(f);take.offset=row.getInt(1);
                take.gain=row.getInt(2);take.muted=row.getBoolean(3);take.pan=max(-100,min(100,row.optInt(4,0)));
                take.overdub=row.optBoolean(5,false);
                take.measured=row.optInt(6,OverdubTiming.UNKNOWN);
                take.timingPair=row.optString(7,"");
                take.name=LayerTags.clean(row.optString(8,""),LayerTags.NAME_LIMIT);
                take.instrument=LayerTags.clean(row.optString(9,""),LayerTags.INSTRUMENT_LIMIT);
                if(row.optBoolean(10,false))legacySolos.set(result.size());
                take.solo=row.optBoolean(12,false);
                take.noise=max(0,min(RoomNoise.LEVELS.length-1,row.optInt(11,0)));
                result.add(take);
            }
        }catch(JSONException ex){d.toast("Open saved takes to recover individual files.");}
        Timeline.restoreLegacySolos(result,legacySolos);
        return result;
    }
    static JSONArray encode(Timeline.Take t){
        // Keep the old solo mask (index 10) empty so older readers respect each mute.
        return new JSONArray().put(t.file.getName()).put(t.offset).put(t.gain).put(t.muted).put(t.pan)
            .put(t.overdub).put(t.measured).put(t.timingPair).put(t.name).put(t.instrument).put(false).put(t.noise).put(t.solo);
    }
    static void rememberLabel(SharedPreferences.Editor change,Timeline.Take t){
        change.putString("takeLabel:"+t.file.getName(),labelValue(t));
    }
    private static String labelValue(Timeline.Take t){
        return t.name.isEmpty()&&t.instrument.isEmpty()?null:new JSONArray().put(t.name).put(t.instrument).toString();
    }
    Timeline.Take savedTake(File file){
        Timeline.Take t=new Timeline.Take(file);
        String key="takeLabel:"+file.getName();
        try{
            JSONArray label=new JSONArray(d.prefs.getString(key,"[]"));
            t.name=LayerTags.clean(label.optString(0,""),LayerTags.NAME_LIMIT);
            t.instrument=LayerTags.clean(label.optString(1,""),LayerTags.INSTRUMENT_LIMIT);
        }catch(JSONException ignored){}
        return t;
    }
    private final Map<Integer,History> edits=new HashMap<>();
    private Button undo,redo;
    private History history(){return edits.computeIfAbsent(project,id->new History());}
    private void updateHistory(){
        if(undo==null)return;
        boolean back=history().available(false),forward=history().available(true);
        undo.setAlpha(back?1:.36f);
        redo.setAlpha(forward?1:.36f);
        if(d.modern||stackControls()){
            undo.setEnabled(back);redo.setEnabled(forward);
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
        load();redraw();d.book.refreshWriting();
    }
    void save(){save(null);}
    private void save(Timeline.Take renamed){
        dirty=false;
        d.ui.removeCallbacks(commitLevels);
        JSONArray list=new JSONArray();
        for(Timeline.Take t:tracks)list.put(encode(t));
        String key="mix"+project,old=d.prefs.getString(key,"[]"),next=list.toString();
        SharedPreferences.Editor change=d.prefs.edit().putString(key,next);
        if(renamed!=null&&!old.equals(next)){
            String tag="takeLabel:"+renamed.file.getName();
            String before=d.prefs.getString(tag,null),after=labelValue(renamed);
            change.putString(tag,after);
            history().change(old,next,forward->{
                // Another mix can label the same original after this edit.
                if(Objects.equals(d.prefs.getString(tag,null),forward?before:after))
                    d.prefs.edit().putString(tag,forward?after:before).apply();
            });
        }else history().change(old,next);
        change.apply();
        updateHistory();
    }
    void accept(Timeline.Take take){
        instrument=null;
        tracks.add(take);save();
        if(visible())redraw();
        d.book.refreshWriting();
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
        // Playback already has an elapsed time next to the seek bar.
        boolean recording=d.engine.mode==RECORD;
        if(inline==null&&d.modern){
            counter.setVisibility(recording?View.VISIBLE:View.GONE);
        }
        long tick=recording?ms/100:-1;
        if(counter!=lastCounter||lastTick!=tick){
            lastCounter=counter;lastTick=tick;
            counter.setText(recording?String.format(Locale.US,"%02d:%02d.%d",ms/60000,ms/1000%60,ms/100%10):(inline==null&&!d.modern?"Mix "+project+"   ·   ":"")+tracks.size()+(tracks.size()==1?" layer":" layers"));
        }
        if(recording)meter.setProgress(round(d.engine.level*100));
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
        if(stackControls()){mix.setTextSize(13);d.pad(mix,2,2);}
        d.expand(top,d.modern?compact(mix):mix,1.2f);
        boolean foldInputs=d.modern&&!tracks.isEmpty()&&d.engine.monitor==null;
        boolean separateLink=foldInputs&&stackControls();
        if(!separateLink)historyButtons(top);
        takeActions(top);
        d.body.addView(top);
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
            // At large font sizes a song link between two buttons has room for only a few letters.
            if(separateLink){
                LinearLayout song=d.row();
                d.expand(song,link);historyButtons(song);d.body.addView(song);
            }else d.expand(writing,link);
            Button notes=d.book.notesButton("mix:"+project,project);
            d.pad(notes,d.narrowLabels()?5:9,2);notes.setTextSize(13);
            if(separateLink)d.expand(writing,notes);else writing.addView(notes);
        }else{
            d.expand(writing,link);d.expand(writing,d.book.notesButton("mix:"+project,project));
        }
        d.add(d.modern?d.body:panel,writing,d.modern?4:6);
        if(foldInputs)d.add(d.body,panel,4);
        if(tracks.isEmpty())d.add(d.body,d.text("Record a part, then use headphones to overdub while it plays.",14,d.MUTED,false),14);
        layers(d.body);
        d.book.refreshButtons();refresh();updateTransport();
    }
    private void historyButtons(LinearLayout row){
        undo=d.button("↶",d.modern?d.BG:d.PANEL,()->step(false));
        redo=d.button("↷",d.modern?d.BG:d.PANEL,()->step(true));
        undo.setContentDescription("Undo mix edit");redo.setContentDescription("Redo mix edit");
        for(Button b:new Button[]{undo,redo}){
            b.setTextSize(23);d.pad(b,0,0);row.addView(b,d.dp(48),d.dp(48));
            b.setTooltipText(b.getContentDescription());
        }
        updateHistory();
    }
    private void takeActions(LinearLayout top){
        Button take=compact(d.button("+ Take",d.modern?d.BG:d.TILE,()->pick(this::accept)));
        Button share=compact(d.button("Share",d.modern?d.BG:d.TILE,transfer::menu));
        if(d.modern){
            take.setTextColor(d.BRASS);
            d.pad(take,1,2);d.pad(share,1,2);
        }
        d.expand(top,take);d.expand(top,share);
    }
    void saveWave(){
        if(!idle())return;
        if(Timeline.duration(tracks,true)==0){d.toast("Add an audible layer first.");return;}
        exportProject=project;
        d.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/wav").putExtra(Intent.EXTRA_TITLE,"Take18 Mix "+project+".wav"),41);
    }
    private void controlIcon(Button button,int image,String label,boolean active){
        android.graphics.drawable.Drawable icon=d.getDrawable(image).mutate();
        icon.setTint(active?d.BRASS:d.MUTED);
        button.setForeground(icon);button.setForegroundGravity(Gravity.CENTER);
        button.setContentDescription(label);button.setTooltipText(label);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33ffffff),
            active?new android.graphics.drawable.InsetDrawable(d.shape(0x20ffaf72,12),d.dp(5)):null,d.shape(d.TEXT,24)));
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
            d.styleButton(play,d.TEXT);
        }
        d.expand(transport,play);
        CheckBox repeat=new CheckBox(d);repeat.setTextSize(13);
        if(d.modern){
            repeat.setButtonDrawable(null);d.pad(repeat,0,0);
            controlIcon(repeat,R.drawable.loop,d.getString(R.string.repeat_mix),d.engine.repeat);
        }else repeat.setText(R.string.repeat_mix);
        repeat.setTextColor(d.TEXT);repeat.setChecked(d.engine.repeat);repeat.setMinimumHeight(d.dp(48));
        repeat.setOnCheckedChangeListener((b,on)->{
            d.engine.repeat=on;d.prefs.edit().putBoolean("repeat",on).apply();
            if(d.modern)controlIcon(repeat,R.drawable.loop,d.getString(R.string.repeat_mix),on);
        });
        record=d.button("",d.modern?d.TILE:d.TEXT,()->{if(d.engine.mode!=IDLE)stop();else start(true);});
        d.expand(transport,compact(record),1.15f);
        if(d.modern)transport.addView(repeat,d.dp(48),d.dp(48));else transport.addView(repeat);
        d.add(panel,transport,inline==null?4:0);
        if(panel!=d.mixDock)seekControls(panel);
    }
    private void inputs(LinearLayout panel){
        LinearLayout row=d.row();
        click.controls(row);
        Button mic=compact(d.inputPicker());
        if(!stackControls())d.expand(row,mic,1.12f);
        panel.addView(row);
        if(stackControls())panel.addView(mic);
    }
    void pick(java.util.function.Consumer<Timeline.Take> add){
        if(!idle())return;
        File[] files=folder.listFiles(f->f.getName().endsWith(".pcm")&&f.length()>0);
        if(files==null||files.length==0){d.toast("No saved takes yet.");return;}
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());
        List<Timeline.Take> saved=new ArrayList<>();
        for(File f:files)saved.add(savedTake(f));
        pickSaved(saved,null,add);
    }
    private void pickSaved(List<Timeline.Take> saved,String filter,java.util.function.Consumer<Timeline.Take> add){
        List<String> groups=LayerTags.instruments(saved);
        List<Timeline.Take> visible=new ArrayList<>();
        List<String> names=new ArrayList<>();
        boolean options=groups.size()>1;
        if(options)names.add(LayerTags.caption(filter)+"  ▾");
        for(Timeline.Take t:saved)if(LayerTags.matches(t,filter)){
            visible.add(t);
            String label=LayerTags.description(t);
            String time=android.text.format.DateFormat.format("MMM d, HH:mm:ss",t.file.lastModified()).toString();
            names.add((label.isEmpty()?"":label+"\n")+time+String.format(Locale.ROOT,"  ·  %.1f s",t.frames()/48000.0));
        }
        d.choose("Saved takes",names.toArray(new String[0]),i->{
            if(options&&i==0){chooseFilter(groups,choice->pickSaved(saved,choice,add));return;}
            if(idle())add.accept(visible.get(options?i-1:i));
        });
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
    private boolean stackControls(){
        android.content.res.Configuration config=d.getResources().getConfiguration();
        return config.screenWidthDp<250*config.fontScale;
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
        tracks.remove(t);
        if(t.solo)Timeline.unmuteAll(tracks);
        save();
        if(d.engine.mode==PLAY&&Timeline.duration(tracks,false)==0)
            stop();
        redraw();d.book.refreshWriting();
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
    private void chooseFilter(List<String> groups,java.util.function.Consumer<String> done){
        String[] names=new String[groups.size()+1];
        names[0]=LayerTags.caption(null);
        for(int i=0;i<groups.size();i++)names[i+1]=LayerTags.caption(groups.get(i));
        d.choose("Show instruments",names,i->done.accept(i==0?null:groups.get(i-1)));
    }
    private void refreshLayerStyles(){
        for(Runnable update:layerStyles)update.run();
    }
    private void layers(LinearLayout host){
        if(filterProject!=project){filterProject=project;instrument=null;}
        if(tracks.isEmpty()){instrument=null;return;}
        List<String> groups=LayerTags.instruments(tracks);
        if(instrument!=null&&groups.stream().noneMatch(instrument::equalsIgnoreCase))instrument=null;
        boolean tagged=groups.size()>1||!groups.get(0).isEmpty();
        LinearLayout row=d.row();
        Button filter=compact(d.button(tagged?LayerTags.caption(instrument)+"  ▾":"Tag instruments…",d.BG,()->{
            if(tagged){
                chooseFilter(groups,choice->{instrument=choice;redraw();});
            }else if(tracks.size()==1)details(tracks.get(0),0);
            else{
                String[] names=new String[tracks.size()];
                for(int i=0;i<names.length;i++)names[i]=tracks.get(i).label(i);
                d.choose("Choose a layer",names,i->details(tracks.get(i),i));
            }
        }));
        filter.setTextColor(instrument==null?d.MUTED:d.BRASS);
        filter.setSingleLine();filter.setEllipsize(android.text.TextUtils.TruncateAt.END);
        filter.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        d.expand(row,filter);
        Button clear=compact(d.button(d.getString(R.string.unmute_all),d.BG,()->{
            if(tracks.isEmpty()||!canEditLayer(tracks.get(0)))return;
            flush();Timeline.unmuteAll(tracks);save();refreshLayerStyles();
        }));
        clear.setTextColor(d.BRASS);row.addView(clear);
        layerStyles.add(()->clear.setVisibility(tracks.stream().anyMatch(t->t.muted||t.solo)?View.VISIBLE:View.GONE));
        host.addView(row);
        for(int i=0;i<tracks.size();i++){
            Timeline.Take t=tracks.get(i);
            if(LayerTags.matches(t,instrument))layer(host,i,t);
        }
        refreshLayerStyles();
    }
    private void details(Timeline.Take t,int index){
        if(!canEditLayer(t))return;
        LinearLayout form=d.column();d.pad(form,20,6);
        EditText name=d.field("Track name",false),tag=d.field("Instrument",false);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(LayerTags.NAME_LIMIT)});
        tag.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(LayerTags.INSTRUMENT_LIMIT)});
        name.setText(t.name);tag.setText(t.instrument);
        name.setContentDescription("Track name");tag.setContentDescription("Instrument");
        form.addView(name);
        LinearLayout row=d.row();d.expand(row,tag);
        Button list=d.button("▾",d.TILE,()->{
            Set<String> choices=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            choices.addAll(Arrays.asList("Guitar","Bass","Piano","Drums","Vocals","Keys","Percussion","Strings"));
            choices.addAll(LayerTags.instruments(tracks));choices.remove("");
            List<String> tags=new ArrayList<>(choices);
            tags.add(0,"Untagged");
            d.choose("Instrument",tags.toArray(new String[0]),i->tag.setText(i==0?"":tags.get(i)));
        });
        list.setContentDescription("Choose instrument");row.addView(list,d.dp(48),d.dp(48));
        d.add(form,row,8);
        new AlertDialog.Builder(d).setTitle("Layer "+(index+1)).setView(form)
            .setNegativeButton("Cancel",null).setPositiveButton("Save",(a,b)->{
                if(!canEditLayer(t))return;
                flush();
                t.name=LayerTags.clean(name.getText().toString(),LayerTags.NAME_LIMIT);
                t.instrument=LayerTags.clean(tag.getText().toString(),LayerTags.INSTRUMENT_LIMIT);
                if(!LayerTags.matches(t,instrument))instrument=null;
                save(t);redraw();d.book.refreshWriting();
            }).show();
    }
    private void noise(Timeline.Take t){
        if(!canEditLayer(t))return;
        int levels=RoomNoise.LEVELS.length;
        String[] names=Arrays.copyOf(RoomNoise.LEVELS,levels+(tracks.size()>1?1:0));
        names[t.noise]+="   ✓";
        if(names.length>levels)names[levels]="Set for all "+tracks.size()+" layers…";
        d.choose("Noise reduction · playback and export",names,level->{
            if(level==levels){
                List<Timeline.Take> all=new ArrayList<>(tracks);
                d.choose("Noise reduction · all layers",RoomNoise.LEVELS,i->setNoise(all,i));
            }else setNoise(Collections.singletonList(t),level);
        });
    }
    private void setNoise(List<Timeline.Take> selected,int level){
        List<Timeline.Take> changes=new ArrayList<>();
        for(Timeline.Take t:selected){
            if(!canEditLayer(t))return;
            if(analyzing.contains(t)){d.toast("Still checking the recording.");return;}
            if(t.noise!=level)changes.add(t);
        }
        if(changes.isEmpty())return;
        Runnable apply=()->{
            flush();
            for(Timeline.Take t:changes)t.noise=level;
            save();redraw();
        };
        if(level==0){apply.run();return;}
        // Profile each recording separately. One edit restores the whole mix.
        analyzing.addAll(changes);
        CompletableFuture.runAsync(()->{
            try{for(Timeline.Take t:changes)t.profile();}
            catch(IOException e){throw new CompletionException(e);}
        }).whenComplete((unused,error)->d.ui.post(()->{
            analyzing.removeAll(changes);
            if(d.isDestroyed()||d.isFinishing()||d.app.desk!=d)return;
            for(Timeline.Take t:changes)if(!canEditLayer(t))return;
            if(error!=null){d.toast("Could not read the recording.");return;}
            apply.run();
        }));
    }
    private void styleMute(Button mute,int index,boolean muted){
        if(d.modern){
            controlIcon(mute,muted?R.drawable.speaker_off:R.drawable.speaker_on,
                (muted?"Unmute layer ":"Mute layer ")+(index+1),muted);
        }else{
            mute.setText(muted?"Unmute":"Mute");
            d.styleButton(mute,muted?d.BRASS:d.TILE);compact(mute);
        }
    }
    private void layer(LinearLayout host,int i,Timeline.Take t){
        LinearLayout panel=d.card(host),title=d.row();d.pad(panel,9,3);
        boolean levelsTogether=d.modern&&roomForStrip();
        boolean strip=levelsTogether&&t.name.isEmpty()&&t.instrument.isEmpty()&&t.noise==0;
        String layerName=t.label(i),length=String.format(Locale.US,"%.1f s",t.frames()/48000.0);
        TextView amount=d.text("",14,d.TEXT,true);
        Wave wave=new Wave(t,amount);waves.add(wave);
        LinearLayout preview=d.row();
        Button sync=compact(d.button("Sync",d.modern?d.PANEL:d.TILE,()->{}));
        LinearLayout label=d.column();
        TextView name=d.text(layerName,14,d.TEXT,true);
        String description=(t.noise>0?"NR · ":"")+(t.instrument.isEmpty()?"":t.instrument+" · ")+length;
        TextView meta=d.text(description,12,d.MUTED,false);
        for(TextView text:new TextView[]{name,meta}){
            text.setSingleLine();text.setEllipsize(android.text.TextUtils.TruncateAt.END);label.addView(text);
        }
        label.setGravity(Gravity.CENTER_VERTICAL);label.setMinimumHeight(d.dp(48));
        label.setContentDescription("Rename "+layerName+" or set instrument, "+description);
        label.setOnClickListener(v->details(t,i));label.setFocusable(true);
        if(strip){
            title.addView(label,d.dp(60),WRAP);d.gap(title,4);
            d.expand(title,preview);
            preview.addView(wave,MATCH,d.dp(48));
            sync.setText(d.getString(R.string.sync_amount,t.offset));sync.setTextSize(12);
            sync.setTextColor(d.BRASS);d.pad(sync,2,0);
            title.addView(sync,d.dp(60),d.dp(48));
        }else d.expand(title,label);
        Button notes=compact(d.book.notesButton(t.file.getName(),project));
        ToggleButton solo=new ToggleButton(d);
        solo.setTextOn("Solo");solo.setTextOff("Solo");solo.setAllCaps(false);
        solo.setTextSize(13);d.pad(solo,0,0);solo.setStateListAnimator(null);
        title.addView(solo,d.dp(48),d.dp(48));
        Button mute=d.button("",d.TILE,()->{});
        if(d.modern)title.addView(mute,d.dp(48),d.dp(48));
        else{d.gap(title,4);title.addView(mute);}
        Button remove=d.button("−",d.TILE,()->{if(canEditLayer(t))new AlertDialog.Builder(d).setTitle("Remove layer "+(i+1)+" from mix?")
            .setMessage(inline==null?"The original stays under + Take.":"The original stays in Saved takes.").setPositiveButton("Remove",(a,b)->removeLayer(t))
            .setNegativeButton("Cancel",null).show();});
        remove.setContentDescription("Remove layer "+(i+1));
        ImageButton more=d.iconAction(R.drawable.more,layerName+" options",()->d.choose(layerName,
            new String[]{"Rename / instrument","Noise reduction · "+RoomNoise.LEVELS[t.noise],
                notes.getText().toString(),"Remove from mix"},which->{
                if(which==0)details(t,i);
                else if(which==1)noise(t);
                else if(which==2)notes.performClick();
                else remove.performClick();
            }));
        title.addView(more,d.dp(48),d.dp(48));
        panel.addView(title);
        layerStyles.add(()->{
            solo.setChecked(t.solo);
            String action=t.solo?d.getString(R.string.unmute_all):"Solo "+layerName;
            solo.setContentDescription(action);solo.setTooltipText(action);
            d.styleButton(solo,t.solo?d.TEXT:d.TILE);
            styleMute(mute,i,t.muted);
            name.setTextColor(t.included()?d.TEXT:d.MUTED);
            wave.invalidate();
        });
        solo.setOnClickListener(v->{
            if(!canEditLayer(t)){solo.setChecked(t.solo);return;}
            flush();Timeline.toggleSolo(tracks,t);save();refreshLayerStyles();
        });
        mute.setOnClickListener(v->{
            if(!canEditLayer(t))return;
            flush();t.muted=!t.muted;save();refreshLayerStyles();
        });
        if(d.modern){amount.setTextColor(d.BRASS);amount.setTypeface(Typeface.MONOSPACE);amount.setTextSize(12);}
        LinearLayout timing=d.row(),nudges=d.row(),options=d.row();
        sync.setOnClickListener(v->{
            wave.editing=!wave.editing;
            if(strip){
                // Use the entire row when timing a layer; a wave in the header is read-only.
                if(wave.editing){
                    preview.removeView(wave);
                    timing.addView(wave,0,new LinearLayout.LayoutParams(0,d.dp(48),1));
                    sync.setText(R.string.sync_done);
                }else{
                    timing.removeView(wave);
                    preview.addView(wave,MATCH,d.dp(48));
                    sync.setText(d.getString(R.string.sync_amount,t.offset));
                }
                timing.setVisibility(wave.editing?View.VISIBLE:View.GONE);
            }else{
                sync.setText(wave.editing?R.string.sync_done:R.string.sync_edit);
                sync.setTextColor(wave.editing?d.BRASS:d.TEXT);
            }
            if(d.modern){
                int underline=Paint.UNDERLINE_TEXT_FLAG;
                amount.setPaintFlags(wave.editing?amount.getPaintFlags()|underline:amount.getPaintFlags()&~underline);
                amount.setTooltipText(d.getString(wave.editing?R.string.sync_enter:R.string.sync_edit));
            }
            nudges.setVisibility(wave.editing?View.VISIBLE:View.GONE);
            options.setVisibility(nudges.getVisibility());
            wave.setContentDescription(wave.editing?"Drag horizontally to adjust timing":"Waveform");
            wave.invalidate();
        });
        if(strip)timing.setVisibility(View.GONE);
        else{
            timing.addView(sync);
            timing.addView(wave,new LinearLayout.LayoutParams(0,d.dp(48),1));
        }
        amount.setGravity(Gravity.CENTER);amount.setMinimumHeight(d.dp(48));
        amount.setOnClickListener(v->{if(wave.editing)enterOffset(wave);else sync.performClick();});
        // Keep the drag area fixed as the value changes sign or gains digits.
        int valueWidth=max(d.dp(78),(int)ceil(amount.getPaint().measureText(d.getString(R.string.milliseconds,-60000))));
        timing.addView(amount,valueWidth,WRAP);
        panel.addView(timing);nudges.setVisibility(View.GONE);
        if(d.modern)nudges.setBackground(new android.graphics.drawable.InsetDrawable(d.shape(d.TILE,12),0,d.dp(3),0,d.dp(3)));
        for(int delta:new int[]{-10,-1,0,1,10}){
            String nudge=delta==0?d.getString(R.string.sync_reset):(delta>0?"+":"")+delta;
            Button step=compact(d.button(nudge,d.TILE,()->wave.shift(delta==0?0:t.offset+delta)));
            d.pad(step,1,0);
            if(delta==0){
                step.setContentDescription(d.getString(R.string.sync_reset_description));
                step.setTooltipText(step.getContentDescription());
            }
            d.expand(nudges,step,delta==0?1.35f:1f);
        }
        panel.addView(nudges);
        // The underlined time itself opens the number pad in the compact layout.
        if(!d.modern)d.expand(options,compact(d.button("Set ms",d.TILE,()->enterOffset(wave))));
        int optionFill=d.modern?d.PANEL:d.TILE;
        if(t.measured!=OverdubTiming.UNKNOWN){
            d.expand(options,compact(d.button("Auto "+t.measured+" ms",optionFill,()->wave.shift(t.measured))),1.45f);
        }
        if(!t.timingPair.isEmpty()){
            d.expand(options,compact(d.button("Remember sync",optionFill,()->rememberTiming(t))),1.8f);
        }
        if(options.getChildCount()>0)panel.addView(options);
        options.setVisibility(View.GONE);
        LinearLayout volume=d.row(),pan=d.row();
        int labelWidth=d.dp(levelsTogether?28:42);
        volume.addView(d.text("Vol",levelsTogether?12:13,d.MUTED,false),labelWidth,WRAP);
        pan.addView(d.text("Pan",levelsTogether?12:13,d.MUTED,false),labelWidth,WRAP);
        TextView value=d.text(t.gain+"%",levelsTogether?12:14,d.MUTED,false);
        SeekBar slider=d.slider(layerName+" volume",125,t.gain,v->{t.gain=v;value.setText(d.getString(R.string.percent,v));levelsChanged();});
        d.expand(volume,slider);
        Button center=compact(d.button(panLabel(t.pan),d.modern?d.PANEL:d.TILE,()->{}));
        if(levelsTogether)center.setTextSize(12);
        d.pad(center,0,0);
        int side=max(d.dp(64),(int)ceil(max(center.getPaint().measureText(panLabel(100)),center.getPaint().measureText(panLabel(0)))));
        value.setGravity(Gravity.CENTER);volume.addView(value,levelsTogether?d.dp(36):side,WRAP);
        SeekBar balance=d.slider(layerName+" pan, left to right",200,t.pan+100,v->{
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
        d.expand(pan,balance);pan.addView(center,levelsTogether?d.dp(49):side,WRAP);
        if(levelsTogether){
            slider.setPadding(d.dp(9),0,d.dp(9),0);balance.setPadding(d.dp(9),0,d.dp(9),0);
            LinearLayout levels=d.row();
            d.expand(levels,volume);d.gap(levels,6);d.expand(levels,pan,1.16f);
            panel.addView(levels);
        }else{
            panel.addView(volume);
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
                    paint.setColor(!t.included()?d.LINE:x<point||editing?d.BRASS:d.MUTED);
                    float y=max(1f,(float)sqrt(max(values[i],values[i+1]))*h*.9f);
                    c.drawLine(x,h-y,x,h+y,paint);
                }
                if(head>=0&&head<=frames){
                    paint.setColor(d.TEXT);paint.setStrokeWidth(d.dp(1));c.drawLine(point,3,point,2*h-3,paint);
                }
                return;
            }
            paint.setStrokeWidth(w*.7f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setColor(!t.included()?d.LINE:editing?d.BRASS:d.MUTED);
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
