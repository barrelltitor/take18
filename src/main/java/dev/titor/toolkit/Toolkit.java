package dev.titor.toolkit;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import java.io.File;
import org.json.*;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import java.util.*;

import static dev.titor.toolkit.Engine.Mode.*;

/** Playback survives a stopped or recreated Activity. Only the main thread owns UI references. */
public final class Toolkit extends Application {
    String library(){return getSharedPreferences("libraries",0).getString("active","");}
    File takesFolder(){return new File(getFilesDir(),"takes"+library());}
    SharedPreferences store(String name){return getSharedPreferences(name+library(),0);}
    final Handler main=new Handler(Looper.getMainLooper());
    Desk desk;
    AppUpdates updates;
    PlaybackService player;
    int project;
    boolean playingInSong,songMixerExpanded;
    List<Timeline.Take> layers=Collections.emptyList();
    String title;
    final Engine engine=new Engine((take,error)->main.post(()->finished(take,error)));
    private int recordingMix;
    private static void appendRecording(JSONArray rows,Timeline.Take take)throws JSONException{
        // A pending recording may still be appended to a build 30 mix before its first edit.
        JSONArray next=Studio.encode(take);
        for(int i=0;i<rows.length();i++)if(rows.getJSONArray(i).optBoolean(10,false)){
            next.put(10,true);break;
        }
        rows.put(next);
    }
    void record(int mix,List<Timeline.Take> tracks,File file){
        if(!engineIdle())return;
        SharedPreferences state=store("desk");
        if(!state.edit().putString("pendingFile",file.getName()).putInt("pendingMix",mix).commit()){
            desk.toast("Could not save recording state. Check storage.");return;
        }
        try{startForegroundService(new Intent(this,RecordingService.class));}
        catch(IllegalStateException|SecurityException denied){state.edit().remove("pendingFile").remove("pendingMix").apply();desk.toast("Keep Take18 open to start recording.");return;}
        project=recordingMix=mix;
        engine.start(RECORD,tracks,file);
    }
    private void finished(Timeline.Take take,String error){
        if(engine.mode==CALIBRATE){
            engine.mode=IDLE;
            if(error==null&&!engine.stopped){
                String key=take.timingKey();
                store("desk").edit().putInt(key,take.offset)
                    .putInt(key+".base",take.measured).apply();
                error="Saved sync for this mic and output · "+take.offset+" ms";
            }
            if(take!=null)take.file.delete();
            if(desk!=null){desk.finished(error);if(desk.tab==Desk.SETTINGS)desk.show(Desk.SETTINGS);}
            return;
        }
        // Publish idle on the UI thread so a new session cannot overtake the old callback.
        engine.mode=IDLE;
        if(player!=null)player.finishPlayback();
        layers=Collections.emptyList();
        playingInSong=false;songMixerExpanded=false;
        int destination=recordingMix;
        recordingMix=0;
        if(take!=null&&take.frames()>0){
            SharedPreferences prefs=store("desk");
            take.noise=prefs.getInt("takeNoise",0);
            if(take.overdub){
                int unknown=OverdubTiming.UNKNOWN;
                String key=take.timingKey();
                int saved=take.timingPair.isEmpty()?unknown:prefs.getInt(key,unknown);
                int offset=OverdubTiming.aligned(take.measured,saved,prefs.getInt(key+".base",unknown));
                if(take.frames()+offset*48L>0)take.offset=offset;
                if(desk!=null&&error==null){
                    if(offset!=take.offset||saved==unknown&&take.measured==unknown)
                        desk.toast("Timing unavailable. Tap Sync to line up this take.");
                    else desk.toast((saved==unknown?"Auto sync  ":"Saved sync  ")+take.offset+" ms");
                }
            }
            if(desk!=null&&desk.studio.project==destination){
                desk.studio.accept(take);
            }else{
                // Android can destroy the recording screen while AudioRecord finishes.
                String key="mix"+destination;
                try{
                    JSONArray rows=new JSONArray(prefs.getString(key,"[]"));
                    appendRecording(rows,take);
                    prefs.edit().putString(key,rows.toString()).apply();
                    if(desk!=null)desk.studio.audioChanged(destination);
                }catch(JSONException badMix){
                    error="Recording saved under + Take. Could not open the original mix.";
                }
            }
        }
        if(destination>0){
            stopService(new Intent(this,RecordingService.class));
            store("desk").edit().remove("pendingFile").remove("pendingMix").apply();
        }
        if(desk!=null)desk.finished(error);
    }
    private boolean engineIdle(){return engine.mode==IDLE;}
    @Override public void onCreate(){
        super.onCreate();
        updates=new AppUpdates(this);
        SharedPreferences state=store("desk");
        String pending=state.getString("pendingFile","");
        if(!pending.isEmpty()){
            int mix=state.getInt("pendingMix",1);
            File file=new File(takesFolder(),pending);
            SharedPreferences.Editor change=state.edit().remove("pendingFile").remove("pendingMix");
            if(file.isFile()&&file.length()>=2)try{
                JSONArray rows=new JSONArray(state.getString("mix"+mix,"[]"));
                boolean found=false;
                for(int i=0;i<rows.length();i++)found|=pending.equals(rows.getJSONArray(i).getString(0));
                if(!found){
                    Timeline.Take recovered=new Timeline.Take(file);
                    recovered.noise=state.getInt("takeNoise",0);
                    appendRecording(rows,recovered);
                }
                change.putString("mix"+mix,rows.toString()).putInt("recovered",mix);
            }catch(JSONException invalid){change.putInt("recovered",-1);}
            // A temporarily missing volume must not erase the only recovery pointer.
            if(file.isFile())change.apply();
        }
        engine.audio=getSystemService(AudioManager.class);
        engine.selectedInput=MicInput.load(engine.audio,state);
        engine.repeat=store("desk").getBoolean("repeat",false);
    }
    boolean play(List<Timeline.Take> parts,int mix,String label){
        if(!engineIdle())return false;
        try{
            startForegroundService(new Intent(this,PlaybackService.class));
        }catch(IllegalStateException|SecurityException ex){
            desk.toast("Open Take18 to start playback.");return false;
        }
        project=mix;layers=new ArrayList<>(parts);title=label;
        playingInSong=mix>0&&desk.tab==3;
        songMixerExpanded=playingInSong&&desk.studio.expanded();
        engine.paused=true; // Wait for the service to acquire audio focus.
        if(mix==0)engine.preview(layers);
        else engine.start(PLAY,layers,null);
        return true;
    }
}
