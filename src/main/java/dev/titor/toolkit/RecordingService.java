package dev.titor.toolkit;

import android.app.*;
import android.content.*;
import android.os.*;
import static dev.titor.toolkit.Engine.Mode.RECORD;

public final class RecordingService extends Service {
    private PowerManager.WakeLock wake;
    private Toolkit app;
    public IBinder onBind(Intent intent){return null;}
    public void onCreate(){
        super.onCreate();
        app=(Toolkit)getApplication();
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("capture","Recording",NotificationManager.IMPORTANCE_LOW));
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Take18:Recording");
        wake.setReferenceCounted(false);
    }
    private final Runnable renew=new Runnable(){
        public void run(){
            if(app.engine.mode!=RECORD)return;
            wake.acquire(600000);
            app.main.postDelayed(this,480000);
        }
    };
    public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&"stop".equals(intent.getAction())){
            if(app.engine.mode==RECORD)app.engine.stop();
            else stopSelf();
            return START_NOT_STICKY;
        }
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Desk.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,0,new Intent(this,RecordingService.class)
            .setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        Notification notice=new Notification.Builder(this,"capture").setSmallIcon(R.drawable.take18_ink)
            .setContentTitle("Recording · Mix "+app.project).setUsesChronometer(true).setOngoing(true)
            .setContentIntent(open).addAction(new Notification.Action.Builder(null,"Stop & save",stop).build())
            .build();
        try{
            startForeground(3,notice);
            if(app.engine.mode!=RECORD)stopSelf();
            else renew.run();
        }catch(IllegalStateException|SecurityException ex){
            if(app.engine.mode==RECORD)app.engine.stop();
            stopSelf();
        }
        return START_NOT_STICKY;
    }
    public void onDestroy(){
        app.main.removeCallbacks(renew);
        if(wake.isHeld())wake.release();
        super.onDestroy();
    }
}
