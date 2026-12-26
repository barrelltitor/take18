package dev.titor.toolkit;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.*;
import android.media.session.*;
import android.os.*;

public final class PlaybackService extends Service {
    private static final String CHANNEL="mix_playback";
    private static final int NOTICE=2;
    private Toolkit app;
    private Engine engine;
    private MediaSession session;
    private Bitmap artwork;
    private Bitmap cardArtwork;
    private AudioFocusRequest focus;
    private PowerManager.WakeLock wake;
    private boolean focused;
    private long publishedDuration;
    private int publishedLoop;
    // The system player extrapolates continuously from the last position. Correct
    // it at loop boundaries and whenever an edit changes the length of the mix.
    private final Runnable followTimeline=new Runnable(){
        public void run(){
            if(!session.isActive()||engine.mode!=Engine.Mode.PLAY||engine.stopped||engine.paused)return;
            if(publishedDuration!=engine.duration||publishedLoop!=engine.loops)publishPosition();
            app.main.postDelayed(this,250);
        }
    };
    private final Runnable renew=new Runnable(){
        public void run(){
            if(engine.mode!=Engine.Mode.PLAY||engine.paused||engine.stopped)return;
            wake.acquire(10*60_000L);
            app.main.postDelayed(this,8*60_000L);
        }
    };
    private final BroadcastReceiver unplug=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent intent){
            if(AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()))engine.stop();
        }
    };
    public IBinder onBind(Intent intent){return null;}
    @Override public void onCreate(){
        super.onCreate();
        app=(Toolkit)getApplication();engine=app.engine;app.player=this;
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Mix playback",NotificationManager.IMPORTANCE_LOW));
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Take18:Mix");
        wake.setReferenceCounted(false);
        session=new MediaSession(this,"Take18");
        artwork=BitmapFactory.decodeResource(getResources(),R.drawable.take18);
        // Android crops the album art to a wide card. Leave room for the title and controls.
        cardArtwork=Bitmap.createBitmap(640,320,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(cardArtwork);
        canvas.drawColor(getColor(R.color.logo_background));
        canvas.drawBitmap(artwork,null,new Rect(272,50,480,258),new Paint(Paint.FILTER_BITMAP_FLAG));
        session.setCallback(new MediaSession.Callback(){
            @Override public void onPause(){pause(true);}
            @Override public void onPlay(){pause(false);}
            @Override public void onStop(){engine.stop();}
            @Override public void onSeekTo(long ms){seekTo(ms*48);}
        });
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(change->{
                if(change<0&&engine.mode==Engine.Mode.PLAY){
                    if(change==AudioManager.AUDIOFOCUS_LOSS)engine.stop();
                    else pause(true);
                }
            }).build();
        IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(unplug,filter,RECEIVER_NOT_EXPORTED);
        else registerReceiver(unplug,filter);
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(engine.mode!=Engine.Mode.PLAY||engine.stopped){stopSelf(id);return START_NOT_STICKY;}
        publishedDuration=-1;
        session.setActive(true);
        String action=intent==null?null:intent.getAction();
        if("stop".equals(action))engine.stop();
        else{
            if(action==null)startForeground(NOTICE,notification());
            pause("pause".equals(action));
        }
        return START_NOT_STICKY;
    }
    private PendingIntent command(String action){
        return PendingIntent.getService(this,0,new Intent(this,PlaybackService.class).setAction(action),PendingIntent.FLAG_IMMUTABLE);
    }
    private Notification notification(){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Desk.class)
            .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        boolean paused=engine.paused;
        return new Notification.Builder(this,CHANNEL).setContentTitle(app.title).setContentIntent(open)
            .setSmallIcon(R.drawable.take18_ink).setLargeIcon(artwork).setOnlyAlertOnce(true).setOngoing(true)
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0,1))
            .addAction(new Notification.Action.Builder(paused?android.R.drawable.ic_media_play:android.R.drawable.ic_media_pause,
                paused?"Play":"Pause",command(paused?"play":"pause")).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_delete,"Stop",command("stop")).build()).build();
    }
    void pause(boolean paused){
        if(engine.mode!=Engine.Mode.PLAY||engine.stopped)return;
        if(!paused&&!focused){
            focused=engine.audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if(!focused){engine.stop();if(app.desk!=null)app.desk.toast("Audio is in use.");return;}
        }
        engine.setPaused(paused);
        app.main.removeCallbacks(followTimeline);
        if(paused)releaseAudio();
        else{
            if(!wake.isHeld())renew.run();
            app.main.postDelayed(followTimeline,250);
        }
        publishPosition();
        startForeground(NOTICE,notification());
        if(app.desk!=null)app.desk.studio.updateTransport();
    }
    void seekTo(long frame){
        engine.seek(frame);
        publishPosition();
    }
    private void publishPosition(){
        long duration=engine.duration;
        if(duration!=publishedDuration){
            session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,app.title)
                .putLong(MediaMetadata.METADATA_KEY_DURATION,duration/48)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,cardArtwork).build());
            publishedDuration=duration;
        }
        publishedLoop=engine.loops;
        boolean paused=engine.paused;
        session.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_SEEK_TO|PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_STOP)
            .setState(paused?PlaybackState.STATE_PAUSED:PlaybackState.STATE_PLAYING,engine.position/48,paused?0:1).build());
    }
    private void releaseAudio(){
        app.main.removeCallbacks(renew);
        app.main.removeCallbacks(followTimeline);
        if(wake.isHeld())wake.release();
        if(focused)engine.audio.abandonAudioFocusRequest(focus);
        focused=false;
    }
    void finishPlayback(){
        releaseAudio();session.setActive(false);
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){
        if(app.player==this){
            app.player=null;
            if(engine.mode==Engine.Mode.PLAY&&session.isActive())engine.stop();
        }
        unregisterReceiver(unplug);releaseAudio();session.release();
        super.onDestroy();
    }
}
