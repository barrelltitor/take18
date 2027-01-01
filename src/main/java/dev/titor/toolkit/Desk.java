package dev.titor.toolkit;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.AudioManager;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.util.function.IntConsumer;
import static dev.titor.toolkit.Engine.Mode.*;
import static java.lang.Math.*;

public final class Desk extends Activity {
    int BG,PANEL,TILE,TEXT,MUTED,LINE,BRASS;
    boolean modern;
    private void palette(boolean studioLook){
        modern=studioLook;
        BG=modern?0xff111315:0xff191918;
        PANEL=modern?0xff1c1f22:0xff222221;
        TILE=modern?0xff292d31:0xff30302e;
        TEXT=modern?0xfff6f2ea:0xfff0ede6;
        MUTED=modern?0xffaeb4b9:0xffb6b3ac;
        LINE=modern?0xff373c40:0xff42413e;
        BRASS=modern?0xffffaf72:0xffd4b886;
    }
    private void appearance(boolean studioLook){
        if(modern==studioLook)return;
        prefs.edit().putBoolean("studioLook",studioLook).apply();
        palette(studioLook);
        root.setBackgroundColor(BG);nav.setBackgroundColor(BG);
        library.styleChanged();
        show(SETTINGS);
    }
    void heading(TextView v){
        v.setTypeface(modern?Typeface.create("sans-serif",Typeface.BOLD):Typeface.SERIF);
        if(modern)v.setLetterSpacing(-.035f);
    }
    ImageButton iconAction(int icon,String label,Runnable action){
        ImageButton b=new ImageButton(this);
        b.setImageResource(icon);
        b.setContentDescription(label);b.setTooltipText(label);
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),
                null,shape(TEXT,24)));
        b.setColorFilter(TEXT);pad(b,0,0);
        b.setMinimumWidth(dp(48));b.setMinimumHeight(dp(48));
        b.setOnClickListener(v->action.run());
        return b;
    }
    TextView eyebrow(String label){
        TextView v=text(label.toUpperCase(Locale.ROOT),12,MUTED,true);
        v.setLetterSpacing(.13f);return v;
    }
    static final int MATCH=-1,WRAP=-2;
    String[] TUNINGS; int[][] NOTES; Tuning tuning;
    static final String[] DEFAULTS={"Chromatic · Piano & more","Guitar · Standard","Guitar · Drop D","Guitar · E♭","Guitar · D standard",
        "Guitar · Drop C","DADGAD","Guitar · Open G","Guitar · Open D","September Ends","7-string","7-string · Drop A",
        "Bass","Bass · Drop D","Bass · E♭","5-string bass","Ukulele · High G","Ukulele · Low G","Baritone ukulele",
        "Violin","Viola","Cello","Mandolin","Banjo · Open G","Banjo · Double C"};
    static final int[][] STANDARD={{},{40,45,50,55,59,64},{38,45,50,55,59,64},{39,44,49,54,58,63},{38,43,48,53,57,62},
        {36,43,48,53,57,62},{38,45,50,55,57,62},{38,43,50,55,59,62},{38,45,50,54,57,62},{34,41,46,50,55,62},
        {35,40,45,50,55,59,64},{33,40,45,50,55,59,64},{28,33,38,43},{26,33,38,43},{27,32,37,42},{23,28,33,38,43},
        {67,60,64,69},{55,60,64,69},{50,55,59,64},{55,62,69,76},{48,55,62,69},{36,43,50,57},{55,62,69,76},
        {67,50,55,59,62},{67,48,55,60,62}};
    static final int PITCH=5, SETTINGS=6;
    Navigation navigation;
    boolean keyboard;
    void updateBar(){
        nav.setVisibility(keyboard||engine.mode==RECORD?View.GONE:View.VISIBLE);
    }
    void rule(LinearLayout parent){
        View line=new View(this);line.setBackgroundColor(LINE);parent.addView(line,MATCH,1);
    }
    SharedPreferences prefs;
    LinearLayout root,body,nav,mixDock;
    FrameLayout stage;
    int tab,preset,reference,lock=-1;
    Face face;
    boolean stringView,strobe;
    int tolerance;
    PitchPage pitchPage;
    Button transport,inputButton;
    private TimerControl timer;
    Runnable refreshUpdates;
    final Handler ui=new Handler(Looper.getMainLooper());
    Toolkit app;
    Engine engine;
    Studio studio;
    Library library;
    Notebook book;
    Journal journal;
    private Runnable permissionAction;
    private boolean resumed, pendingTunerStart;
    private Intent pendingMix;
    private final Runnable tunerPermission=()->{
        if(tab==1){
            pendingTunerStart=true;
            startTunerIfReady();
        }
    };
    private final ArrayDeque<Long> taps=new ArrayDeque<>();
    private boolean front;
    private final BroadcastReceiver unplugged=new BroadcastReceiver(){
        @Override public void onReceive(Context ctx,Intent event){
            if(engine.mode==PLAY||!AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(event.getAction()))return;
            if(engine.mode==CLICK)engine.pauseOrStopClick();
            else engine.stop();
        }
    };
    private Engine.Mode refreshMode;
    private String displayedRoute;
    private final Runnable refresh=new Runnable(){
        public void run(){
            if(!front)return;
            refreshMode=engine.mode;
            if(inputButton!=null&&engine.route!=displayedRoute)updateInput();
            if(face!=null&&engine.mode!=IDLE)face.invalidate();
            if(timer!=null&&engine.mode==CLICK)timer.refresh();
            if(studio.visible()&&(engine.mode==PLAY||engine.mode==RECORD))studio.refresh();
            if(tab==4)journal.refresh();
            ui.postDelayed(this,engine.mode==IDLE||engine.paused?300:engine.mode==TUNE?16:40);
        }
    };
    public void onCreate(Bundle b){
        super.onCreate(b);
        prefs=((Toolkit)getApplication()).store("desk");
        ((Toolkit)getApplication()).engine.repeat=prefs.getBoolean("repeat",false);
        palette(prefs.getBoolean("studioLook",true));
        app=(Toolkit)getApplication();app.desk=this;engine=app.engine;
        engine.bpm=prefs.getInt("tempo",100);engine.beats=prefs.getInt("beats",4);
        engine.voice=prefs.getInt("voice",0);engine.division=prefs.getInt("division",1);
        engine.volume=prefs.getInt("volume",75);engine.mask=prefs.getInt("mask",1);
        stringView=prefs.getBoolean("stringView",false);
        strobe=prefs.getBoolean("strobe",false);
        tolerance=prefs.getInt("tolerance",3);
        preset=prefs.getInt("preset",1);reference=prefs.getInt("reference",440);
        tuning=new Tuning(this);engine.gap=prefs.getInt("gap",0);
        engine.countIn=prefs.getInt("countIn",0);
        if(engine.mode!=CLICK&&!engine.timer.paused())engine.timer.set(prefs.getInt("timerSeconds",0),0);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        root=column(); root.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                view.setPadding(i.left,i.top,i.right,i.bottom);
                keyboard=insets.isVisible(WindowInsets.Type.ime());updateBar();
            }
            return insets;
        });
        stage=new FrameLayout(this);root.addView(stage,new LinearLayout.LayoutParams(MATCH,0,1));
        nav=row();pad(nav,0,1);nav.setBackgroundColor(BG);root.addView(nav);
        setContentView(root);
        studio=new Studio(this);book=new Notebook(this);library=new Library(this);journal=new Journal(this);
        if(b!=null)studio.exportProject=b.getInt("exportProject");
        navigation=new Navigation(this);
        if(prefs.contains("recovered")){
            int mix=prefs.getInt("recovered",0);
            toast(mix>0?"Recovered interrupted recording in Mix "+mix+". Check sync.":"Open + Take to recover your recording.");
            prefs.edit().remove("recovered").apply();
        }
        if(engine.mode==RECORD)show(2);
        else if(engine.mode==PLAY){
            show(app.playingInSong&&book.restorePlayingSong(app.project)?3:2);
        }else if(b==null&&MixTransfer.incoming(getIntent()))show(2);
        else navigation.launch();
        if(b==null)studio.transfer.receive(getIntent());
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(tab==1&&MixTransfer.incoming(intent)){
            // Opening a shared mix must not resume listening underneath the import dialog.
            show(2);
            if(engine.mode==TUNE){
                pendingMix=intent;
                return;
            }
        }
        studio.transfer.receive(intent);
    }
    void show(int target){
        if((engine.mode==RECORD||engine.mode==PLAY)&&stage.getChildCount()>0){toast("Stop the transport before switching tools.");return;}
        if(engine.mode==CALIBRATE&&target!=SETTINGS){
            toast("Finish or cancel calibration first.");return;
        }
        if(tab!=target)pendingTunerStart=target==1&&autoTuner();
        if(engine.mode==TUNE&&target!=1)engine.stop();
        if(target==PITCH&&pitchPage!=null){
            new AlertDialog.Builder(this).setTitle("Reload PitchTrace?").setMessage("This will close the current exercise.")
                .setPositiveButton(R.string.reload_pitchtrace,(a,b)->pitchPage.reload()).setNegativeButton("Cancel",null).show();
            return;
        }
        if(target==1||target==2||target==PITCH)engine.pauseOrStopClick();
        if(pitchPage!=null){pitchPage.close();pitchPage=null;}
        studio.detach();book.detach();
        inputButton=null;tab=target;face=null;transport=null;mixDock=null;timer=null;refreshUpdates=null;
        stage.removeAllViews();
        navigation.draw();
        if(tab==PITCH){pitchPage=new PitchPage(this);pitchPage.open();sync();return;}
        if(tab==3){book.open();sync();return;}
        ScrollView scroll=new ScrollView(this);
        body=column();pad(body,18,10);scroll.addView(body);
        if((tab==1||tab==0||tab==2)&&modern){
            // Keep transport reachable while scrolling strings, layers or settings.
            LinearLayout page=column();
            scroll.setFillViewport(true);
            page.addView(scroll,new LinearLayout.LayoutParams(MATCH,0,1));
            stage.addView(page);
            if(tab==2){
                pad(body,12,6);
                mixDock=column();pad(mixDock,12,4);
                rule(page);page.addView(mixDock);
                studio.draw();
            }else if(tab==1){
                pad(body,12,compactHeight()?2:8);
                tuner();
                page.addView(listeningBar());
            }else{
                if(compactHeight())pad(body,12,2);
                metronome();
                LinearLayout footer=row();
                pad(footer,12,compactHeight()?2:6);
                expand(footer,transport,1.15f);expand(footer,countInButton(),1.25f);expand(footer,timer.button);
                page.addView(footer);
            }
            sync();return;
        }
        stage.addView(scroll);
        switch(tab){
            case 0:metronome();break;
            case 1:tuner();break;
            case 2:studio.draw();break;
            case 4:journal.draw();break;
            case SETTINGS:settings();break;
        }
        sync();
    }
    void sync(){
        updateBar();
        boolean running=engine.mode!=IDLE;
        // Don't wait for the next idle poll when the microphone or transport starts.
        if(front&&refreshMode!=engine.mode){
            ui.removeCallbacks(refresh);
            ui.post(refresh);
        }
        if(library!=null)library.syncTempo();
        if(timer!=null)timer.refresh();
        if(transport!=null){
            if(tab==1)transport.setText(engine.mode==TUNE?"Stop listening":"Start microphone");
            else{
                String action=clickLabel();
                transport.setText(narrowLabels()?action:getString(R.string.click_action,clickSymbol(),action));
                transport.setContentDescription(getString(R.string.click_description,action));
            }
        }
        root.setKeepScreenOn(running&&engine.mode!=PLAY);
        if(face!=null)face.invalidate();
    }
    void finished(String error){
        if(isDestroyed())return;
        book.finished();
        if(stage.getChildCount()==0)navigation.launch();
        if(error!=null)toast(error);
        // A click or a previous mic session may have been winding down on entry.
        startTunerIfReady();
        if(pendingMix!=null){
            Intent incoming=pendingMix;
            pendingMix=null;
            if(tab==2&&!isFinishing())studio.transfer.receive(incoming);
        }
        sync();
        if(studio.visible()){studio.refresh();studio.updateTransport();}
    }
    String clickSymbol(){
        return engine.mode!=CLICK?"▶":engine.timer.duration()>0?"Ⅱ":"■";
    }
    String clickLabel(){
        if(engine.mode==CLICK)return getString(engine.timer.duration()>0?R.string.click_pause:R.string.click_stop);
        return getString(engine.timer.paused()?R.string.click_resume:R.string.click_start);
    }
    void click(){
        if(engine.mode==CLICK)engine.pauseOrStopClick();
        else if(engine.mode==IDLE){engine.start(CLICK,Collections.emptyList(),null);sync();}
    }
    // A foreground process can die before onStop. Coalesce only continuous drags.
    private final Runnable saveControls=()->{
        prefs.edit().putInt("tempo",engine.bpm).putInt("beats",engine.beats).putInt("mask",engine.mask)
            .putInt("voice",engine.voice).putInt("volume",engine.volume).putInt("division",engine.division)
            .putInt("reference",reference).putInt("preset",preset).apply();
    };
    private void saveAfterDrag(){
        ui.removeCallbacks(saveControls);
        ui.postDelayed(saveControls,180);
    }
    private void refreshRhythm(){
        saveControls.run();
        show(0);
    }
    void tempo(int bpm){
        engine.bpm=min(260,max(30,bpm));saveAfterDrag();sync();
    }
    void enterTempo(){enterTempo(engine.bpm,this::tempo);}
    void enterTempo(int current,IntConsumer apply){
        EditText input=field("30 to 260 BPM",true);input.setText(String.valueOf(current));input.selectAll();
        new AlertDialog.Builder(this).setTitle("Tempo in BPM").setView(input)
            .setPositiveButton("Set",(d,w)->{try{apply.accept(min(260,max(30,Integer.parseInt(input.getText().toString()))));}catch(NumberFormatException e){toast("Enter a number.");}})
            .setNegativeButton("Cancel",null).show();
    }
    private Button accent(int index){
        return accent(index,engine.mask,modern?PANEL:TILE,bit->{engine.mask^=bit;saveControls.run();face.invalidate();});
    }
    Button accent(int index,int mask,int off,IntConsumer toggle){
        int bit=1<<index;
        boolean on=(mask&bit)!=0;
        Button beat=button(Integer.toString(index+1),on?BRASS:off,()->{});
        beat.setContentDescription("Accent beat "+(index+1));beat.setSelected(on);
        beat.setOnClickListener(v->{
            toggle.accept(bit);
            boolean selected=!beat.isSelected();
            beat.setSelected(selected);
            styleButton(beat,selected?BRASS:off);
        });
        return beat;
    }
    private LinearLayout clickVolume(boolean compact){
        LinearLayout volume=row();
        TextView level=text(engine.volume+"%",compact?13:14,MUTED,true);
        volume.addView(text(compact?"Vol":"Volume",compact?13:14,MUTED,false));
        expand(volume,slider("Click volume",100,engine.volume,
            v->{engine.volume=v;saveAfterDrag();level.setText(getString(R.string.percent,v));}));
        volume.addView(level);
        return volume;
    }
    void metronome(){
        timer=new TimerControl(this);
        transport=button("",modern?BRASS:TEXT,this::click);
        pad(transport,3,2);
        transport.setMaxLines(1);
        transport.setAutoSizeTextTypeUniformWithConfiguration(11,modern?14:15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout card=body;
        if(modern){
            LinearLayout top=row();
            if(compactHeight())expand(top,clickVolume(true));
            else expand(top,eyebrow("Metronome"));
            Button list=button("Song tempos   ›",BG,()->{library.browser=false;book.page=Notebook.FRETBOOK;show(3);});
            if(compactHeight()){list.setTextSize(14);pad(list,6,2);}
            list.setTextColor(BRASS);top.addView(list);body.addView(top);
        }
        face=new Face(this,false);
        if(modern)card.addView(face,new LinearLayout.LayoutParams(MATCH,dp(compactHeight()?96:232),1));
        else card.addView(face,MATCH,dp(206));
        LinearLayout controls=row();
        expand(controls,button("− 1",TILE,()->tempo(engine.bpm-1)));
        expand(controls,button("Tap tempo",TILE,()->{
            long now=SystemClock.elapsedRealtime();
            if(!taps.isEmpty()&&now-taps.getLast()>2100)taps.clear();
            taps.add(now);if(taps.size()>6)taps.removeFirst();
            if(taps.size()>1&&now>taps.getFirst())tempo(round(60000f*(taps.size()-1)/(now-taps.getFirst())));
        }),1.65f);
        expand(controls,button("+ 1",TILE,()->tempo(engine.bpm+1)));
        card.addView(controls);
        if(modern){
            LinearLayout rhythm=row();
            expand(rhythm,button(engine.beats+" beats   ▾",PANEL,()->choose("Beats per bar",new String[]{"1","2","3","4","5","6","7","8","9","10","11","12"},i->{engine.beats=i+1;refreshRhythm();})));
            expand(rhythm,button(Signal.VOICES[engine.voice]+"   ▾",PANEL,()->choose("Click sound",Signal.VOICES,i->{engine.voice=i;refreshRhythm();})),1.25f);
            add(body,rhythm,compactHeight()?3:12);
            LinearLayout accents=row();
            boolean wide=engine.beats*52>getResources().getConfiguration().screenWidthDp-36;
            for(int i=0;i<engine.beats;i++){
                Button beat=accent(i);
                if(wide){accents.addView(beat,dp(48),dp(48));gap(accents,4);}else expand(accents,beat);
            }
            if(wide)horizontal(body,accents);else body.addView(accents);
            if(!compactHeight())add(body,clickVolume(false),6);
            LinearLayout practice=row();
            expand(practice,subdivisions());
            expand(practice,practiceButton());
            add(body,practice,2);
            return;
        }
        LinearLayout play=row();
        Button songs=button("Song tempos",TILE,()->{library.browser=false;book.page=Notebook.FRETBOOK;show(3);});
        songs.setTextSize(13);pad(songs,3,2);
        expand(play,transport);expand(play,timer.button);expand(play,songs,1.2f);
        add(body,play,10);
        section("Rhythm");
        LinearLayout rhythm=row();
        expand(rhythm,button(engine.beats+" beats  ▾",TILE,()->choose("Beats per bar",new String[]{"1","2","3","4","5","6","7","8","9","10","11","12"},i->{engine.beats=i+1;refreshRhythm();})));
        expand(rhythm,subdivisions());
        body.addView(rhythm);
        LinearLayout accents=row();
        for(int i=0;i<engine.beats;i++){
            accents.addView(accent(i),dp(48),dp(48));gap(accents,5);
        }
        horizontal(body,accents);
        LinearLayout lead=row();
        expand(lead,text("Tap a beat to accent it.",13,MUTED,false));expand(lead,countInButton());
        add(body,lead,6);
        section("Click sound");
        add(body,button(Signal.VOICES[engine.voice]+"  ▾",TILE,()->choose("Click sound",Signal.VOICES,i->{engine.voice=i;refreshRhythm();})),0);
        body.addView(slider("Click volume",100,engine.volume,v->{engine.volume=v;saveAfterDrag();}));practice();
    }
    private Button subdivisions(){
        Button choice=button(getString(R.string.subdivisions,engine.division),modern?BG:TILE,()->
            choose("Clicks per beat",Signal.DIVISIONS,i->{engine.division=i+1;refreshRhythm();}));
        if(narrowLabels())choice.setTextSize(13);
        pad(choice,3,2);
        return choice;
    }
    private Button countInButton(){
        String[] labels={"Off","1 bar","2 bars","3 bars","4 bars"};
        String text="Count-in"+(narrowLabels()?" ":" · ")+labels[engine.countIn].replace(' ','\u00a0')+"\u00a0▾";
        return timer.countIn(text,()->choose("Count-in before Start",labels,i->{
            engine.countIn=i;
            prefs.edit().putInt("countIn",i).apply();
            if(engine.mode==CLICK)toast("Count-in applies on the next start.");
            show(0);
        }));
    }
    void practice(){add(body,practiceButton(),8);}
    Button practiceButton(){
        String[] values={"Continuous","1 bar on · 1 silent","2 bars on · 1 silent","3 bars on · 1 silent","4 bars on · 1 silent"};
        String caption=modern?(engine.gap==0?"Timing practice":values[engine.gap]):"Timing practice   ·   "+values[engine.gap];
        return button(caption+"  ▾",modern?BG:TILE,()->choose("Keep playing through the silent bar",values,i->{
            engine.gap=i;prefs.edit().putInt("gap",i).apply();show(0);
        }));
    }
    int[] strings(){return NOTES[preset];}
    boolean flat(){return TUNINGS[preset].contains("♭");}
    void settings(){
        TextView title=text("Settings",30,TEXT,false);
        heading(title);add(body,title,modern?4:12);
        section("Interface");
        LinearLayout styles=row();
        expand(styles,button("Studio",modern?BRASS:TILE,()->appearance(true)));
        expand(styles,button("Classic",modern?TILE:BRASS,()->appearance(false)));
        body.addView(styles);
        add(body,button("Customize navigation",TILE,navigation::customize),14);
        section("Microphone");
        add(body,inputPicker(),0);
        add(body,text("Tune and Tracks share this input. PitchTrace has its own microphone selector.",14,MUTED,false),9);
        CheckBox automatic=new CheckBox(this);
        automatic.setText(R.string.tuner_auto_start);
        automatic.setTextColor(TEXT);automatic.setMinimumHeight(dp(48));
        automatic.setButtonTintList(android.content.res.ColorStateList.valueOf(BRASS));
        automatic.setChecked(autoTuner());
        automatic.setOnCheckedChangeListener((b,on)->setAutoTuner(on));
        add(body,automatic,4);
        Button reduction=button("",TILE,()->{});
        Runnable label=()->reduction.setText(getString(R.string.take_noise,RoomNoise.LEVELS[prefs.getInt("takeNoise",0)]));
        label.run();
        reduction.setOnClickListener(v->choose("Noise reduction for new takes",RoomNoise.LEVELS,level->{
            prefs.edit().putInt("takeNoise",level).apply();
            label.run();
        }));
        add(body,reduction,8);
        add(body,text("Applies to new takes. Change it per layer in •••. The original audio stays untouched.",14,MUTED,false),5);
        add(body,button(engine.mode==CALIBRATE?"Cancel calibration":"Calibrate overdub sync",TILE,()->{
            if(engine.mode==CALIBRATE){engine.stop();return;}
            if(engine.mode!=IDLE){toast("Stop audio first.");return;}
            new AlertDialog.Builder(this).setTitle("Measure audio delay")
                .setMessage("Remove your headphones and hold one earpiece next to the selected microphone. Set a moderate volume. Three short tones will measure the delay and replace saved sync for this pair.")
                .setNegativeButton("Cancel",null).setPositiveButton("Play tones",(a,b)->microphone(()->{
                    if(engine.mode!=IDLE||tab!=SETTINGS)return;
                    engine.start(CALIBRATE,Collections.emptyList(),new File(getCacheDir(),"calibration.pcm"));
                    show(SETTINGS);
                })).show();
        }),8);
        section("Tuner reference");
        add(body,referenceButton(),0);
        section("Library backup");
        LinearLayout backups=row();
        expand(backups,button("Back up",TILE,()->Backup.pick(this,false)));
        expand(backups,button("Restore",TILE,()->Backup.pick(this,true)));
        body.addView(backups);Backup.libraries(this);
        add(body,text("All takes, mixes, songs, notes, lyrics and settings. Keep the file somewhere private.",14,MUTED,false),6);
        section("About");
        LinearLayout about=card();
        LinearLayout identity=row();
        ImageView logo=new ImageView(this);
        logo.setImageResource(R.drawable.take18);
        logo.setContentDescription(getString(R.string.app_name));
        logo.setBackground(shape(getColor(R.color.logo_background),12));
        logo.setClipToOutline(true);
        identity.addView(logo,dp(80),dp(80));
        TextView version=text("Version "+BuildConfig.VERSION_NAME+"   ·   Build "+BuildConfig.VERSION_CODE,16,BRASS,false);
        version.setPaddingRelative(dp(12),0,0,0);
        expand(identity,version);
        about.addView(identity);
        app.updates.settings(this,about);
        if(modern){
            add(about,button("Piano credits",PANEL,()->new AlertDialog.Builder(this).setTitle("Piano credits")
                .setMessage("Salamander Grand Piano by Alexander Holm via Tone.js. Trimmed, retuned and faded.\nhttps://tonejs.github.io/audio/salamander/\nhttps://creativecommons.org/licenses/by/3.0/")
                .setPositiveButton("Done",null).show()),4);
            return;
        }
        add(about,text("Salamander Grand Piano by Alexander Holm via Tone.js. Trimmed, retuned and faded.\n"+
            "https://tonejs.github.io/audio/salamander/\nhttps://creativecommons.org/licenses/by/3.0/",13,MUTED,false),10);
    }
    Button referenceButton(){
        return button("A "+reference+"  ▾",TILE,this::chooseReference);
    }
    private void chooseReference(){
        String[] values=new String[41];for(int i=0;i<41;i++)values[i]=(420+i)+" Hz";
        choose("Reference pitch",values,i->{reference=420+i;saveControls.run();show(tab);});
    }
    boolean compactHeight(){return modern&&getResources().getConfiguration().screenHeightDp<700;}
    boolean narrowLabels(){
        android.content.res.Configuration config=getResources().getConfiguration();
        return config.screenWidthDp<286*config.fontScale;
    }
    int diagramHeader(){return dp(compactHeight()?72:106);}
    private static final String[] DISPLAYS={"Meter","Strings","Strobe"};
    private void selectDisplay(int index){
        if(index==1&&strings().length==0){
            choose("Choose a string tuning",TUNINGS,i->{
                preset=i;lock=-1;prefs.edit().putInt("preset",i).apply();
                selectDisplay(i==0?0:1);
            });
            return;
        }
        strobe=index==2;stringView=index==1;
        prefs.edit().putBoolean("stringView",stringView).putBoolean("strobe",strobe).apply();
        show(1);
    }
    void tuner(){
        engine.setTarget(reference,lock,strings());
        startTunerIfReady();
        boolean diagram=stringView&&strings().length>0;
        LinearLayout opts=row();
        String name=TUNINGS[preset];
        if(compactHeight()&&narrowLabels())name=name.replace(" · ","\n");
        Button instrument=button(name+"\u00a0▾",modern?BG:TILE,()->choose("Instrument and tuning",TUNINGS,tuning::select));
        instrument.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        instrument.setMaxLines(2);instrument.setEllipsize(TextUtils.TruncateAt.END);
        if(modern){instrument.setTextSize(compactHeight()?15:18);pad(instrument,2,0);}
        expand(opts,instrument,2);
        int selected=strobe?2:diagram?1:0;
        if(modern){
            if(compactHeight()){
                Button display=button(DISPLAYS[selected]+" ▾",PANEL,
                    ()->choose("Tuner display",DISPLAYS,this::selectDisplay));
                display.setTextSize(14);display.setTextColor(BRASS);pad(display,9,2);
                display.setMinimumWidth(dp(78));
                opts.addView(display);
            }
            Button tools=button(compactHeight()?"•••":"Options  ▾",BG,this::tunerOptions);
            tools.setContentDescription("Tuner options");
            tools.setTextColor(BRASS);opts.addView(tools);
        }else expand(opts,referenceButton());
        body.addView(opts);
        if(!compactHeight()){
            LinearLayout modes=row();
            modes.setBackground(shape(PANEL,13));
            for(int i=0;i<DISPLAYS.length;i++){
                int index=i;
                mode(modes,DISPLAYS[i],i==selected,()->selectDisplay(index));
            }
            add(body,modes,4);
        }
        face=new Face(this,true);
        if(diagram){
            LinearLayout panel=column();
            // The background and touch rows must fill the same bounds as the drawing.
            panel.addView(new Space(this),MATCH,diagramHeader());
            for(int n:strings()){
                Button hit=button("",Color.TRANSPARENT,()->{lock=lock==n?-1:n;show(1);});
                hit.setContentDescription(Signal.name(n,flat())+(lock==n?", locked. Tap for automatic detection":", tap to lock"));
                hit.setSelected(lock==n);
                panel.addView(hit,new LinearLayout.LayoutParams(MATCH,dp(48),1));
            }
            FrameLayout diagramBox=new FrameLayout(this);
            diagramBox.setBackground(shape(PANEL,18));
            diagramBox.addView(panel,MATCH,MATCH);
            diagramBox.addView(face,MATCH,MATCH);
            // The face draws the strings. The rows underneath supply matching touch targets.
            int minHeight=diagramHeader()+dp(48)*strings().length;
            LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(MATCH,minHeight,modern?1:0);
            box.topMargin=dp(compactHeight()?3:8);body.addView(diagramBox,box);
        }else{
            face.setMinimumHeight(dp(modern?188:263));
            LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(MATCH,modern?dp(188):dp(263),modern?1:0);
            layout.topMargin=dp(8);
            body.addView(face,layout);
            if(strings().length>0)targets();
        }
        if(modern){
            if(!diagram){
                face.setBackground(shape(PANEL,18));face.setClipToOutline(true);
                if(getResources().getConfiguration().screenHeightDp<620&&!strobe)return;
            }
            if(diagram&&compactHeight())return;
            String hint=strobe?"Left · tune up      Right · tune down":diagram?
                (lock<0?"Tap a string to lock it":"Tap the same string for Auto"):
                "A "+reference+" Hz    ·    ±"+tolerance+" cents";
            TextView guidance=text(hint,13,MUTED,false);
            guidance.setGravity(Gravity.CENTER);
            add(body,guidance,8);
            return;
        }
        add(body,listeningBar(),8);
        LinearLayout tools=row();
        expand(tools,button(preset>=DEFAULTS.length?"Edit tuning":"+ Tuning",TILE,tuning::edit));
        expand(tools,button("♪  Reference",TILE,tuning::tone));
        add(body,tools,6);
        add(body,button("In tune   ±"+tolerance+" cents   ▾",TILE,this::chooseTolerance),4);
        add(body,text(strobe?"Moving left? Tune up. Moving right? Tune down. Aim for a steady pattern.":diagram?(lock<0?"Auto · Tap a string to lock it.":"Locked · Tap the same string for Auto."):"Play one note at a time.",14,MUTED,false),12);
    }
    private void mode(LinearLayout modes,String label,boolean selected,Runnable action){
        Button b=button(label,modern?(selected?TILE:PANEL):(selected?BRASS:TILE),action);
        if(modern)b.setTextColor(selected?BRASS:MUTED);
        b.setSelected(selected);expand(modes,b);
    }
    private void targets(){
        LinearLayout row=row();
        int count=strings().length+1;
        int available=getResources().getConfiguration().screenWidthDp-(modern?24:36);
        int cell=max(48,round(46*getResources().getConfiguration().fontScale));
        // Wrap instead of hiding the highest string beyond the edge of the screen.
        int perRow=max(1,available/cell);
        int rows=(count+perRow-1)/perRow;
        int cols=(count+rows-1)/rows;
        for(int i=0;i<count;i++){
            int n=i==0?-1:strings()[i-1];
            if(i%cols==0){row=row();add(body,row,i==0?8:0);}
            Button b=button(i==0?"Auto":Signal.name(n,flat()),n==lock?BRASS:modern?BG:TILE,
                    ()->{lock=n==lock?-1:n;show(1);});
            b.setSelected(n==lock);pad(b,0,0);
            row.addView(b,new LinearLayout.LayoutParams(0,WRAP,1));
        }
    }
    private boolean autoTuner(){return prefs.getBoolean("tunerAutoStart",true);}
    private void setAutoTuner(boolean on){
        prefs.edit().putBoolean("tunerAutoStart",on).apply();
        if(tab!=1)return;
        pendingTunerStart=on&&(engine.mode!=TUNE||engine.stopped);
        if(!on&&engine.mode==TUNE)engine.stop();
        if(on)startTunerIfReady();
    }
    // A request belongs to one visit, not to each redraw of the tuner.
    private void startTunerIfReady(){
        if(!pendingTunerStart||!resumed||tab!=1||isFinishing()||app.desk!=this||
                engine.mode!=IDLE||permissionAction!=null)return;
        pendingTunerStart=false;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){
            engine.start(TUNE,Collections.emptyList(),null);
            sync();
        }else if(!prefs.getBoolean("tunerMicDenied",false)&&!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)){
            microphone(tunerPermission);
        }
    }
    private LinearLayout listeningBar(){
        transport=button("Start microphone",TEXT,()->{
            pendingTunerStart=false;
            if(engine.mode==TUNE)engine.stop();
            else if(engine.mode==IDLE&&permissionAction==null)microphone(tunerPermission);
        });
        LinearLayout listen=row();
        if(modern)pad(listen,compactHeight()?9:16,compactHeight()?2:6);
        expand(listen,inputPicker());
        expand(listen,transport,1.3f);
        return listen;
    }
    private void tunerOptions(){
        choose("Tuner options",new String[]{"Reference pitch   ·   A "+reference+" Hz","In tune   ·   ±"+tolerance+" cents",
                "Play reference tone",preset>=DEFAULTS.length?"Edit tuning":"New tuning",
                getString(autoTuner()?R.string.tuner_auto_on:R.string.tuner_auto_off)},i->{
            if(i==0)chooseReference();
            if(i==1)chooseTolerance();
            if(i==2)tuning.tone();
            if(i==3)tuning.edit();
            if(i==4)setAutoTuner(!autoTuner());
        });
    }
    private void chooseTolerance(){
        int[] values={1,2,3,5,10};
        choose("In-tune range",new String[]{"±1 cent","±2 cents","±3 cents","±5 cents","±10 cents"},i->{
            tolerance=values[i];prefs.edit().putInt("tolerance",tolerance).apply();show(1);
        });
    }
    private void updateInput(){
        String route=engine.route;
        displayedRoute=route;
        String label=route==null?"Mic · "+engine.selectedInput.label+" ▾":
            (engine.selectedInput.focus()?route:"Using "+route)+(tab==1?" ▾":"");
        if(!label.contentEquals(inputButton.getText()))inputButton.setText(label);
        inputButton.setTooltipText(label);
    }
    Button inputPicker(){
        inputButton=button("",TILE,()->{
            if(engine.mode!=IDLE&&engine.mode!=TUNE){toast("Stop audio to change the microphone.");return;}
            List<MicInput> choices=MicInput.choices(engine.audio);
            String[] names=new String[choices.size()];
            for(int i=0;i<names.length;i++){
                MicInput choice=choices.get(i);
                names[i]=choice.title+(choice.matches(engine.selectedInput)?"   ✓":"");
            }
            choose("Microphone",names,i->{
                if(engine.mode!=IDLE&&engine.mode!=TUNE)return;
                MicInput choice=choices.get(i);
                if(choice.matches(engine.selectedInput)&&choice.id==engine.selectedInput.id)return;
                boolean restart=tab==1&&engine.mode==TUNE&&!engine.stopped;
                engine.selectedInput=choice;
                choice.save(prefs);
                if(restart){pendingTunerStart=true;engine.stop();}
                updateInput();
            });
        });
        inputButton.setMaxLines(2);inputButton.setEllipsize(TextUtils.TruncateAt.END);
        updateInput();return inputButton;
    }
    void recordingPermission(Runnable action){
        microphone(()->{
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!prefs.getBoolean("askedNotice",false)){
                prefs.edit().putBoolean("askedNotice",true).apply();
                permissionAction=action;
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},11);
            }else action.run();
        });
    }
    void microphone(Runnable action){
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)action.run();
        else{permissionAction=action;requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},10);}
    }
    public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        Runnable action=permissionAction;permissionAction=null;
        if(code==11){if(action!=null)action.run();return;}
        if(code==10&&action==tunerPermission){
            boolean denied=results.length==0||results[0]!=PackageManager.PERMISSION_GRANTED;
            prefs.edit().putBoolean("tunerMicDenied",denied).apply();
        }
        if(code==10&&action!=null&&results.length>0&&results[0]==0)action.run();
        else {
            if(pitchPage!=null)pitchPage.deny();
            toast("Enable microphone access in Android settings to use this tool.");
        }
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putInt("exportProject",studio.exportProject);
    }
    protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if((code==81||code==82)&&result==RESULT_OK&&data!=null&&data.getData()!=null)
            Backup.run(this,data.getData(),code==82);
        if(code==MixTransfer.OPEN&&result==RESULT_OK&&data!=null)studio.transfer.offer(data.getData());
        if(code==41){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null)studio.export(data.getData());
            else studio.exportProject=0;
        }
    }
    protected void onStart(){
        super.onStart();if(tab==PITCH&&pitchPage==null)show(PITCH);front=true;ui.post(refresh);
        IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(unplugged,filter,RECEIVER_NOT_EXPORTED);
        else registerReceiver(unplugged,filter);
    }
    @Override protected void onResume(){
        super.onResume();resumed=true;
        startTunerIfReady();
        app.updates.foreground(true);
    }
    @Override protected void onPause(){
        app.updates.foreground(false);
        resumed=false;super.onPause();
    }
    protected void onStop(){
        if(tab==1&&engine.mode==TUNE&&!engine.stopped)pendingTunerStart=autoTuner();
        if(pitchPage!=null){pitchPage.close();pitchPage=null;}
        book.flush();studio.flush();
        front=false;ui.removeCallbacks(refresh);unregisterReceiver(unplugged);
        if(engine.mode==CLICK)engine.pauseOrStopClick();
        else if(engine.mode!=PLAY&&engine.mode!=RECORD)engine.stop();
        ui.removeCallbacks(saveControls);
        saveControls.run();
        super.onStop();
    }
    protected void onDestroy(){navigation.close();if(app.desk==this)app.desk=null;library.destroy();super.onDestroy();}
    int dp(int n){return round(n*getResources().getDisplayMetrics().density);}
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    GradientDrawable shape(int color,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;
    }
    LinearLayout card(){return card(body);}
    LinearLayout card(LinearLayout parent){
        LinearLayout c=column();pad(c,14,modern?10:14);c.setBackground(shape(PANEL,modern?16:9));add(parent,c,modern?8:10);return c;
    }
    void add(LinearLayout parent,View child,int margin){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH,WRAP);p.topMargin=dp(margin);parent.addView(child,p);
    }
    void expand(LinearLayout row,View child){expand(row,child,1);}
    void expand(LinearLayout row,View child,float weight){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,child instanceof SeekBar?dp(48):WRAP,weight);p.setMargins(dp(2),0,dp(2),0);row.addView(child,p);
    }
    void gap(LinearLayout row,int width){row.addView(new Space(this),dp(width),1);}
    void horizontal(LinearLayout parent,View child){
        HorizontalScrollView h=new HorizontalScrollView(this);h.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_INSET);h.addView(child);add(parent,h,9);
    }
    TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    void section(String s){
        TextView t=modern?eyebrow(s):text(s,16,TEXT,true);
        pad(t,2,modern?6:8);add(body,t,modern?12:10);
    }
    Button button(String s,int color,Runnable action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setMinWidth(0);b.setMinimumWidth(dp(48));
        b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));pad(b,9,7);b.setTextSize(15);
        if(modern){b.setTextSize(14);pad(b,9,3);}
        styleButton(b,color);
        b.setTypeface(Typeface.create(modern||color==TEXT?"sans-serif-medium":"sans-serif",Typeface.NORMAL));b.setStateListAnimator(null);b.setOnClickListener(v->action.run());return b;
    }
    void styleButton(Button b,int color){
        int fill=modern&&color==TEXT?BRASS:color;
        Drawable bg=shape(fill,modern?12:7);
        if(modern&&color!=Color.TRANSPARENT)bg=new InsetDrawable(bg,0,dp(3),0,dp(3));
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),bg,null));
        b.setTextColor(color==TEXT||color==BRASS?BG:TEXT);
    }
    SeekBar slider(String label,int max,int value,IntConsumer change){
        SeekBar s=new SeekBar(this);s.setMax(max);s.setProgress(value);s.setMinimumHeight(dp(48));s.setContentDescription(label);s.setThumbTintList(android.content.res.ColorStateList.valueOf(TEXT));s.setProgressTintList(android.content.res.ColorStateList.valueOf(modern?BRASS:MUTED));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int v,boolean user){if(user)change.accept(v);}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });return s;
    }
    EditText field(String hint,boolean numeric){
        EditText e=new EditText(this);e.setSingleLine();e.setHint(hint);e.setTextColor(TEXT);e.setHintTextColor(MUTED);
        if(modern){
            e.setBackground(shape(PANEL,12));pad(e,14,9);e.setTextSize(16);e.setMinimumHeight(dp(48));
        }
        if(numeric)e.setInputType(InputType.TYPE_CLASS_NUMBER);
        return e;
    }
    void choose(String title,String[] names,IntConsumer select){
        if(modern){
            Dialog sheet=new Dialog(this,android.R.style.Theme_Material_Dialog_NoActionBar);
            LinearLayout panel=column();panel.setBackground(shape(PANEL,22));pad(panel,16,12);
            LinearLayout bar=row();expand(bar,eyebrow(title));bar.addView(button("Close",PANEL,sheet::dismiss));panel.addView(bar);
            ListView list=new ListView(this);
            list.setDivider(new ColorDrawable(LINE));list.setDividerHeight(1);
            list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,names){
                @Override public View getView(int index,View recycled,ViewGroup parent){
                    TextView item=recycled==null?text("",16,TEXT,false):(TextView)recycled;
                    item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                    item.setMinimumHeight(dp(48));pad(item,9,5);
                    item.setText(getItem(index));
                    return item;
                }
            });
            list.setOnItemClickListener((parent,item,i,id)->{sheet.dismiss();select.accept(i);});
            panel.addView(list,new LinearLayout.LayoutParams(MATCH,WRAP,1));
            sheet.setContentView(panel);Window w=sheet.getWindow();
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setGravity(Gravity.BOTTOM);
            sheet.setCanceledOnTouchOutside(true);sheet.show();
            w.setLayout(MATCH,names.length>7?(int)(getResources().getDisplayMetrics().heightPixels*.77):WRAP);
            return;
        }
        new AlertDialog.Builder(this).setTitle(title).setItems(names,(d,i)->select.accept(i)).show();
    }
    void toast(String message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
}
