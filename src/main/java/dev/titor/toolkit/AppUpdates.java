package dev.titor.toolkit;

import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.*;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.view.View;
import android.widget.*;
import java.io.IOException;
import org.json.JSONException;

/** App-wide preferences, independent of which song library is open. */
final class AppUpdates {
    private final Toolkit app;
    private final SharedPreferences prefs;
    private final Runnable automatic=this::onOpen;
    private boolean foreground,checking,downloading;
    private int feedback;

    AppUpdates(Toolkit owner){
        app=owner;
        prefs=app.getSharedPreferences("updates",Context.MODE_PRIVATE);
    }

    void foreground(boolean active){
        foreground=active;
        app.main.removeCallbacks(automatic);
        if(active&&enabled())app.main.postDelayed(automatic,1800);
    }
    private boolean enabled(){return prefs.getBoolean("automatic",true);}
    private String available(){
        String version=prefs.getString("available","");
        return Take18Release.newer(version,BuildConfig.VERSION_NAME)?version:"";
    }
    private void onOpen(){
        if(!foreground||!enabled()||checking)return;
        long now=System.currentTimeMillis();
        if(Take18Release.due(now,prefs.getLong("checked",0)))check(false);
        else offer(false);
    }

    private void check(boolean manual){
        if(checking)return;
        checking=true;feedback=0;
        refresh();
        new Thread(()->{
            try{
                String version=Take18Release.check(BuildConfig.VERSION_NAME);
                app.main.post(()->complete(manual,version));
            }catch(IOException|JSONException|SecurityException ex){
                app.main.post(()->complete(manual,null));
            }
        },"Take18 updates").start();
    }

    private void complete(boolean manual,String version){
        checking=false;
        // Silence failed automatic requests and avoid repeating them on each resume.
        if(manual||enabled()){
            SharedPreferences.Editor change=prefs.edit().putLong("checked",System.currentTimeMillis());
            if(version!=null)change.putString("available",version);
            change.apply();
        }
        if(manual&&(version==null||version.isEmpty()))
            feedback=version==null?R.string.update_failed:R.string.update_current;
        refresh();
        Desk d=app.desk;
        if(!foreground||d==null||d.isFinishing()||d.isDestroyed())return;
        if(manual&&d.tab!=Desk.SETTINGS)return;
        if(version!=null&&!version.isEmpty())offer(manual);
    }

    private void offer(boolean manual){
        Desk d=app.desk;
        if(!foreground||d==null||!d.hasWindowFocus()||d.isFinishing()||d.isDestroyed())return;
        String version=available();
        if(version.isEmpty())return;
        if(!manual){
            if(!enabled()||version.equals(prefs.getString("shown","")))return;
            // Never interrupt a take, tuning, a paused session or writing.
            if(d.engine.mode!=Engine.Mode.IDLE||d.engine.timer.paused()||d.keyboard
                    ||d.tab==Desk.PITCH||d.getCurrentFocus() instanceof EditText)return;
        }
        new AlertDialog.Builder(d).setTitle(d.getString(R.string.update_ready,version))
            .setPositiveButton(R.string.update_download,(dialog,which)->download(version))
            .setNegativeButton(R.string.update_later,null).show();
        prefs.edit().putString("shown",version).apply();
    }
    private void download(String version){
        if(downloading||!Take18Release.newer(version,BuildConfig.VERSION_NAME))return;
        downloading=true;
        new Thread(()->{
            ApkDownload.Result result=ApkDownload.request(app,prefs,version);
            app.main.post(()->{
                downloading=false;
                Desk d=app.desk;
                if(!foreground||d==null||d.isFinishing()||d.isDestroyed())return;
                if(result==ApkDownload.Result.STARTED)d.toast(d.getString(R.string.update_downloading,version));
                else if(result==ApkDownload.Result.EXISTING){
                    try{d.startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));}
                    catch(ActivityNotFoundException|SecurityException missing){d.toast(d.getString(R.string.update_saved));}
                }else browser(d,version);
            });
        },"Take18 APK").start();
    }
    private void browser(Desk d,String version){
        String url=Take18Release.apk(version);
        try{
            d.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
        }catch(ActivityNotFoundException|SecurityException unavailable){
            ClipboardManager clipboard=d.getSystemService(ClipboardManager.class);
            clipboard.setPrimaryClip(ClipData.newPlainText("Take18.apk",url));
            d.toast(d.getString(R.string.update_copied));
        }
    }
    private void refresh(){
        Desk d=app.desk;
        if(d!=null&&d.refreshUpdates!=null)d.refreshUpdates.run();
    }
    void settings(Desk d,LinearLayout about){
        CheckBox auto=new CheckBox(d);
        auto.setText(R.string.update_auto);
        auto.setMinimumHeight(d.dp(48));auto.setTextColor(d.TEXT);
        auto.setButtonTintList(ColorStateList.valueOf(d.BRASS));
        auto.setChecked(enabled());
        auto.setOnCheckedChangeListener((box,on)->{
            prefs.edit().putBoolean("automatic",on).apply();
            if(on)onOpen();
            else app.main.removeCallbacks(automatic);
        });
        d.add(about,auto,6);
        Button check=d.button("",d.TILE,()->check(true));
        Button download=d.button("",d.BRASS,()->download(available()));
        TextView status=d.text("",14,d.MUTED,false);
        d.add(about,check,2);
        d.add(about,status,4);
        d.add(about,download,4);
        d.refreshUpdates=()->{
            check.setEnabled(!checking);
            check.setText(checking?R.string.update_checking:R.string.update_check);
            status.setVisibility(feedback==0?View.GONE:View.VISIBLE);
            if(feedback!=0)status.setText(feedback);
            String version=available();
            download.setVisibility(version.isEmpty()?View.GONE:View.VISIBLE);
            if(!version.isEmpty())download.setText(d.getString(R.string.update_version,version));
        };
        d.refreshUpdates.run();
    }
}
