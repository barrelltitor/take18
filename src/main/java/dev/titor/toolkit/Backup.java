package dev.titor.toolkit;

import android.app.*;
import android.content.*;
import android.net.Uri;
import java.io.*;
import java.util.*;
import org.json.*;

final class Backup {
    static void pick(Desk d,boolean restore){
        if(!d.studio.idle())return;
        Intent intent=new Intent(restore?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(restore?"*/*":"application/octet-stream");
        if(!restore)intent.putExtra(Intent.EXTRA_TITLE,"Take18-"+System.currentTimeMillis()+".take18");
        try{d.startActivityForResult(intent,restore?82:81);}
        catch(ActivityNotFoundException e){d.toast("No file picker installed.");}
    }
    static void run(Desk d,Uri uri,boolean restore){
        if(!restore){transfer(d,uri,false);return;}
        new AlertDialog.Builder(d).setTitle("Restore library?")
            .setMessage("Open this backup as a separate library. Your current library stays on this device. Only open backups you trust.")
            .setPositiveButton("Restore",(a,b)->transfer(d,uri,true)).setNegativeButton("Cancel",null).show();
    }
    static void switchTo(Desk d,String id){
        if(!d.studio.idle())return;
        if(!d.app.getSharedPreferences("libraries",0).edit().putString("active",id).commit()){
            d.toast("Could not switch libraries.");return;
        }
        d.engine.selectedInput=MicInput.load(d.engine.audio,d.app.store("desk"));
        d.engine.timer.set(d.app.store("desk").getInt("timerSeconds",0),0);
        d.recreate();
    }
    static void libraries(Desk d){
        File[] folders=d.getFilesDir().listFiles(f->f.isDirectory()&&f.getName().startsWith("takes-")&&new File(f,"complete").exists());
        if(folders==null||folders.length==0)return;
        List<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        ids.add("");labels.add("Original library");
        for(File f:folders){
            ids.add(f.getName().substring(5));
            labels.add("Restored "+android.text.format.DateFormat.format("MMM d, yyyy · HH:mm:ss",new File(f,"complete").lastModified()));
        }
        int index=ids.indexOf(d.app.library());
        if(index>=0)labels.set(index,"✓ "+labels.get(index));
        d.add(d.body,d.button("Switch library",d.TILE,()->d.choose("On this device",labels.toArray(new String[0]),i->switchTo(d,ids.get(i)))),6);
    }
    private static void transfer(Desk d,Uri uri,boolean restore){
        if(!d.studio.idle())return;
        d.book.flush();
        AlertDialog busy=new AlertDialog.Builder(d).setMessage(restore?"Checking backup…":"Saving library…").setCancelable(false).show();
        String id="-"+UUID.randomUUID();
        Toolkit app=d.app;
        new Thread(()->{
            File stage=new File(app.getFilesDir(),"takes"+id);
            try{
                if(restore){
                    if(!stage.mkdir())throw new IOException();
                    String json;
                    try(InputStream in=app.getContentResolver().openInputStream(uri)){json=Archive.read(in,stage);}
                    JSONObject root=new JSONObject(json);
                    save(app,"desk",id,root.getJSONObject("desk"),stage);
                    save(app,"songbook",id,root.getJSONObject("songbook"),stage);
                    if(!new File(stage,"complete").createNewFile())throw new IOException();
                }else{
                    JSONObject root=new JSONObject();
                    for(String name:new String[]{"desk","songbook"})
                        root.put(name,new JSONObject(app.store(name).getAll()));
                    try(OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){
                        Archive.write(out,d.studio.folder,root.toString());
                    }
                }
                app.main.post(()->{
                    if(d.isDestroyed())return;
                    busy.dismiss();d.toast(restore?"Library restored":"Backup saved");
                    if(restore)switchTo(d,id);
                });
            }catch(Exception e){
                if(restore){
                    File[] partial=stage.listFiles();
                    if(partial!=null)for(File f:partial)f.delete();
                    stage.delete();
                    app.deleteSharedPreferences("desk"+id);app.deleteSharedPreferences("songbook"+id);
                }
                app.main.post(()->{if(!d.isDestroyed()){
                    busy.dismiss();d.toast("Backup failed. "+(e instanceof IOException&&e.getMessage()!=null?e.getMessage():"Check the file and available storage."));
                }});
            }
        },"Take18 library").start();
    }
    private static void validate(String key,Object value)throws IOException{
        String field=key.startsWith("click.")?key.substring(key.lastIndexOf('.')+1):key;
        boolean valid=switch(field){
            case "tempo","bpm" -> value instanceof Integer n&&n>=30&&n<=260;
            case "voice" -> value instanceof Integer n&&n>=0&&n<Signal.VOICES.length;
            case "beats" -> value instanceof Integer n&&n>=1&&n<=12;
            case "division" -> value instanceof Integer n&&n>=1&&n<=Signal.DIVISIONS.length;
            case "volume" -> value instanceof Integer n&&n>=0&&n<=100;
            case "tolerance" -> value instanceof Integer n&&n>=1&&n<=10;
            case "countIn","gap" -> value instanceof Integer n&&n>=0&&n<=4;
            case "timerSeconds" -> value instanceof Integer n&&n>=0&&n<=MetronomeTimer.MAX_SECONDS;
            case "takeNoise" -> value instanceof Integer n&&n>=0&&n<RoomNoise.LEVELS.length;
            case "reference" -> value instanceof Integer n&&n>=420&&n<=460;
            case "project","mixCount" -> value instanceof Integer n&&n>0&&n<=100000;
            case "mask","anchor","preset" -> value instanceof Integer;
            case "tunerAutoStart","strobe","enabled","repeat","phoneMic","askedNotice","stringView","studioLook","navLabels" -> value instanceof Boolean;
            case "phoneMicChoice" -> value instanceof String s&&s.matches("(|screen|back|mic-[0-9a-f]{1,8})");
            case "navPins","sessions","tunings" -> value instanceof String;
            default -> key.startsWith("takeLabel:")?value instanceof String:key.startsWith("overdub.")?value instanceof Integer:
                !key.matches("mix[0-9]+")||value instanceof String;
        };
        if(!valid)throw new IOException("Invalid setting in backup.");
    }
    private static void save(Toolkit app,String name,String id,JSONObject values,File stage)throws Exception{
        SharedPreferences.Editor change=app.getSharedPreferences(name+id,0).edit();
        Iterator<String> keys=values.keys();
        while(keys.hasNext()){
            String key=keys.next();Object value=values.get(key);
            if(name.equals("desk")){
                validate(key,value);
                if(key.startsWith("pending")||key.equals("recovered")||key.equals("tunerMicDenied"))continue;
                if(key.matches("mix[0-9]+")){
                    JSONArray rows=new JSONArray(values.getString(key));
                    for(int i=0;i<rows.length();i++){
                        String file=rows.getJSONArray(i).getString(0);
                        if(!file.matches("Take [0-9a-fA-F-]{1,64}[.]pcm")||!new File(stage,file).isFile())
                            throw new IOException("Missing recording.");
                    }
                }
                if(key.equals("tunings")){
                    JSONArray tunings=new JSONArray(values.getString(key));
                    for(int i=0;i<tunings.length();i++)Tuning.parse(tunings.getJSONArray(i).getString(1));
                }
            }else if(key.startsWith("selected:")?!(value instanceof Integer):!(value instanceof String)){
                throw new IOException("Invalid song data.");
            }
            if(value instanceof Integer)change.putInt(key,(Integer)value);
            else if(value instanceof Boolean)change.putBoolean(key,(Boolean)value);
            else if(value instanceof String)change.putString(key,(String)value);
            else throw new IOException();
        }
        if(!change.commit())throw new IOException("Cannot save library.");
    }
}
