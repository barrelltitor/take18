package dev.titor.toolkit;

import android.app.AlertDialog;
import android.widget.*;
import org.json.*;
import java.util.*;

final class Tuning {
    static int[] parse(String raw){
        String[] parts=raw.trim().toUpperCase(Locale.ROOT).replace('♭','B').replace('♯','#').split("[, ]+");
        if(parts.length>12)throw new IllegalArgumentException();
        int[] notes=new int[parts.length];
        for(int i=0;i<notes.length;i++){
            String p=parts[i];
            if(!p.matches("[A-G][#B]?[0-8]"))throw new IllegalArgumentException();
            int key="C D EF G A B".indexOf(p.charAt(0));
            if(p.length()==3)key+=p.charAt(1)=='#'?1:-1;
            notes[i]=12*(1+p.charAt(p.length()-1)-'0')+key;
            if(notes[i]<21||notes[i]>112)throw new IllegalArgumentException();
        }
        return notes;
    }
    private final Desk d;
    private JSONArray custom;
    Tuning(Desk owner){
        d=owner;
        try{custom=new JSONArray(d.prefs.getString("tunings","[]"));}
        catch(JSONException e){custom=new JSONArray();}
        reload();
    }
    void reload(){
        int base=Desk.DEFAULTS.length;
        d.TUNINGS=Arrays.copyOf(Desk.DEFAULTS,base+custom.length());
        d.NOTES=Arrays.copyOf(Desk.STANDARD,base+custom.length());
        for(int i=0;i<custom.length();i++){
            JSONArray row=custom.optJSONArray(i);
            d.TUNINGS[base+i]=row.optString(0);
            d.NOTES[base+i]=parse(row.optString(1));
        }
        if(d.preset<0||d.preset>=d.NOTES.length)d.preset=1;
    }
    void select(int i){
        d.preset=i;d.lock=-1;
        d.prefs.edit().putInt("preset",i).putString("tunings",custom.toString()).apply();
        d.show(1);
    }
    void edit(){
        if(d.preset<Desk.DEFAULTS.length)editor(-1);
        else d.choose("Custom tuning",new String[]{"Edit this tuning","Save as new tuning"},i->editor(i==0?d.preset-Desk.DEFAULTS.length:-1));
    }
    void editor(int index){
        LinearLayout form=d.column();d.pad(form,20,8);
        EditText name=d.field("Tuning name",false),notes=d.field("E2 A2 D3 G3 B3 E4",false);
        if(index>=0)name.setText(d.TUNINGS[d.preset]);
        StringBuilder text=new StringBuilder();
        for(int n:d.strings())text.append(Signal.name(n,d.flat())).append(' ');
        notes.setText(text.toString().trim());
        name.setSingleLine();notes.setSingleLine();
        form.addView(name);d.add(form,notes,8);
        d.add(form,d.text("Enter 1–12 notes in string order, including octaves. Use # or b for accidentals.",14,d.MUTED,false),9);
        AlertDialog.Builder builder=new AlertDialog.Builder(d).setTitle(index<0?"New tuning":"Edit tuning")
            .setView(form).setNegativeButton("Cancel",null).setPositiveButton("Save",null);
        if(index>=0)builder.setNeutralButton("Delete",(a,b)->new AlertDialog.Builder(d)
            .setMessage("Delete this tuning?").setNegativeButton("Cancel",null).setPositiveButton("Delete",(x,y)->{
                custom.remove(index);reload();select(1);
            }).show());
        AlertDialog dialog=builder.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String title=name.getText().toString().trim(),value=notes.getText().toString().trim();
            if(title.isEmpty()){name.setError("Name your tuning");return;}
            try{parse(value);}catch(IllegalArgumentException ex){notes.setError("Use notes from A0 to E8, e.g. D2 A2 D3 G3 A3 D4");return;}
            int pos=index>=0?index:custom.length();
            try{custom.put(pos,new JSONArray().put(title).put(value));}catch(JSONException e){return;}
            reload();dialog.dismiss();select(Desk.DEFAULTS.length+pos);
        });
    }
    void tone(){
        if(d.engine.mode!=Engine.Mode.IDLE){d.toast("Stop listening before playing a tone.");return;}
        int[] pitches=d.strings().length==0?new int[]{69}:d.strings();
        String[] names=new String[pitches.length];
        for(int i=0;i<names.length;i++)names[i]=Signal.name(pitches[i],d.flat());
        d.choose("Play reference tone",names,i->d.engine.tone(Signal.hz(pitches[i],d.reference)));
    }
}
