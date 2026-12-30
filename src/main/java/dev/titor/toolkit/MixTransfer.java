package dev.titor.toolkit;

import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.widget.*;
import androidx.core.content.FileProvider;
import androidx.core.content.IntentCompat;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.JSONArray;

final class MixTransfer {
    static final int OPEN=42;
    private final Desk d;
    private boolean busy;
    MixTransfer(Desk desk){d=desk;}

    void menu(){
        int total=d.studio.tracks.size();
        long count=d.studio.tracks.stream().filter(Timeline.Take::included).count();
        String selection=count<total?" · "+count+"/"+total+" tracks":"";
        d.choose("Share mix",new String[]{"Audio · M4A"+selection,"Editable mix · .mtmix","Save WAV"+selection+"…","Import mix…"},choice->{
            if(choice==3){pick();return;}
            if(choice==2){d.studio.saveWave();return;}
            if(d.engine.mode==Engine.Mode.RECORD){d.toast("Finish recording first.");return;}
            Studio studio=d.studio;
            studio.flush();
            MixFile mix=new MixFile();
            for(Timeline.Take t:studio.readMix(studio.project))mix.add(t);
            if(mix.layers.isEmpty()){d.toast("Record or add a layer first.");return;}
            d.book.collect(mix,studio.project);
            if(choice==0){
                if(Timeline.duration(mix.layers,true)==0){
                    d.toast("Unmute a layer and turn up its volume first.");return;
                }
                mix.notes.clear();
                send(mix,false);return;
            }
            new ClickEditor(d,studio.project,studio.tracks).collect(mix);
            String message="Includes all original recordings, even parts you can’t hear in the mix.";
            if(mix.needsLayerSettings())message+="\n\nOlder versions of Take18 can’t open this mix.";
            AlertDialog.Builder confirm=new AlertDialog.Builder(d).setTitle("Share editable mix?")
                .setMessage(message);
            CheckBox notes=new CheckBox(d);
            if(!mix.notes.isEmpty()){
                notes.setText(d.getString(R.string.include_notes,mix.notes.size()));
                LinearLayout row=d.row();d.pad(row,20,6);row.addView(notes);confirm.setView(row);
            }
            confirm.setPositiveButton("Share",(dialog,which)->{
                if(!notes.isChecked())mix.notes.clear();
                send(mix,true);
            }).setNegativeButton("Cancel",null).show();
        });
    }
    private void send(MixFile mix,boolean editable){
        String name=mix.title.isEmpty()?"Take18 Mix "+d.studio.project:mix.title;
        String cleaned=name.replaceAll("[^\\p{L}\\p{N} _-]"," ").trim();
        if(cleaned.isEmpty())cleaned="Take18 Mix";
        String base=cleaned.substring(0,cleaned.offsetByCodePoints(0,Math.min(48,cleaned.codePointCount(0,cleaned.length()))));
        work(editable?"Packing editable mix…":"Mixing audio…",()->{
            File folder=new File(d.getCacheDir(),"outgoing");
            expireCache(folder);
            File dir=new File(folder,UUID.randomUUID().toString());
            if(!dir.mkdirs())throw new IOException("Cannot prepare the share folder.");
            File file=new File(dir,base+(editable?".mtmix":".m4a"));
            try{
                if(editable)try(OutputStream out=new FileOutputStream(file)){mix.write(out);}
                else ListeningCopy.write(mix.layers,file);
                return FileProvider.getUriForFile(d,d.getPackageName()+".share",file);
            }catch(Exception e){file.delete();dir.delete();throw e;}
        },uri->{
            Intent send=new Intent(Intent.ACTION_SEND).setType(editable?SharedFiles.MIX:"audio/mp4")
                .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newUri(d.getContentResolver(),name,uri));
            d.startActivity(Intent.createChooser(send,editable?"Share editable mix":"Share audio"));
        });
    }
    private static void expireCache(File root){
        File[] dirs=root.listFiles();
        if(dirs==null)return;
        long cutoff=System.currentTimeMillis()-48*60*60*1000L;
        for(File dir:dirs){
            if(!dir.getName().matches("[a-f0-9-]{36}")||dir.lastModified()>=cutoff)continue;
            File[] files=dir.listFiles();
            if(files==null)continue;
            for(File f:files)if(f.lastModified()<cutoff&&(f.getName().endsWith(".m4a")||f.getName().endsWith(".mtmix")))f.delete();
            dir.delete();
        }
    }
    void pick(){
        if(!d.studio.idle())return;
        d.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE),OPEN);
    }
    static boolean incoming(Intent intent){
        return intent!=null&&(intent.getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)==0&&
            (Intent.ACTION_VIEW.equals(intent.getAction())||Intent.ACTION_SEND.equals(intent.getAction()));
    }
    void receive(Intent intent){
        if(!incoming(intent))return;
        if(Intent.ACTION_VIEW.equals(intent.getAction()))offer(intent.getData());
        if(Intent.ACTION_SEND.equals(intent.getAction()))offer(IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri.class));
    }
    void offer(Uri uri){
        if(uri==null||!"content".equals(uri.getScheme())){d.toast("Choose a .mtmix file in Tracks.");return;}
        if(!d.studio.idle()||busy)return;
        new AlertDialog.Builder(d).setTitle("Import Take18 mix?")
            .setMessage("Add the recordings, settings and any attached notes as a new mix. Your existing mixes stay unchanged.")
            .setPositiveButton("Import",(dialog,which)->{
                if(!d.studio.idle())return;
                work("Importing mix…",()->{
                    try(InputStream in=d.getContentResolver().openInputStream(uri)){
                        if(in==null)throw new IOException("Cannot open this file.");
                        File folder=d.studio.folder;
                        return MixFile.read(in,folder,new android.os.StatFs(folder.getPath()).getAvailableBytes());
                    }
                },this::install);
            }).setNegativeButton("Cancel",null).show();
    }
    private void install(MixFile mix){
        int id=d.prefs.getInt("mixCount",1)+1;
        while(d.prefs.contains("mix"+id))id++;
        JSONArray tracks=new JSONArray();
        for(Timeline.Take t:mix.layers)tracks.put(Studio.encode(t));
        SharedPreferences.Editor change=d.prefs.edit().putString("mix"+id,tracks.toString())
            .putInt("mixCount",id).putInt("project",id);
        ClickEditor.restore(change,id,mix);
        for(Timeline.Take take:mix.layers)Studio.rememberLabel(change,take);
        change.apply();
        Desk active=d.app.desk;
        (active==null?d:active).book.importNotes(mix,id);
        if(active!=null&&!active.isDestroyed()&&active.engine.mode==Engine.Mode.IDLE){
            active.show(2);active.toast("Imported as Mix "+id);
        }
    }
    private <T> void work(String message,Callable<T> action,Consumer<T> finish){
        if(busy)return;
        busy=true;
        LinearLayout row=d.row();d.pad(row,22,18);row.setGravity(android.view.Gravity.CENTER);
        row.addView(new ProgressBar(d));
        AlertDialog dialog=new AlertDialog.Builder(d).setTitle(message).setView(row).setCancelable(false).show();
        CompletableFuture.supplyAsync(()->{
            try{return action.call();}catch(Exception e){throw new CompletionException(e);}
        }).whenComplete((value,error)->d.ui.post(()->{
            busy=false;
            if(!d.isDestroyed())dialog.dismiss();
            if(error!=null){
                Throwable cause=error.getCause()==null?error:error.getCause();
                String reason=cause instanceof java.util.zip.ZipException||cause instanceof EOFException?
                    "Choose a complete .mtmix file.":cause.getMessage();
                d.toast(reason==null?"File could not be processed.":reason);
            }else if(value instanceof MixFile||!d.isDestroyed()&&!d.isFinishing()){
                finish.accept(value);
            }
        }));
    }
}
