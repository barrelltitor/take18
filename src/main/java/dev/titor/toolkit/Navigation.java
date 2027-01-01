package dev.titor.toolkit;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import static dev.titor.toolkit.Desk.*;
import static dev.titor.toolkit.Engine.Mode.*;

final class Navigation {
    private static final String[] NAMES={"Tempo","Tune","Tracks","Songs","Log","PitchTrace","Settings","Notes","Lyrics","Fretbook","More"};
    private static final int[] ICONS={R.drawable.tempo,R.drawable.tune,R.drawable.tracks,R.drawable.songs,
        R.drawable.log,R.drawable.pitchtrace,R.drawable.settings,R.drawable.note,R.drawable.lyrics,R.drawable.fretbook,R.drawable.more};
    private static final int MORE=Pins.COUNT;
    private final Desk d;
    private final Pins pins;
    private Dialog sheet;
    private LinearLayout content;

    Navigation(Desk owner){
        d=owner;
        pins=new Pins(d.prefs.getString("navPins",""),d.prefs.getBoolean("navLabels",true));
    }
    void launch(){go(pins.get(0));}
    private void go(int id){
        if(d.engine.mode==PLAY||d.engine.mode==RECORD){d.toast("Stop playback or recording first.");return;}
        if(id==9){
            d.show(3);
            d.library.browser=true;
            d.library.open();
        }else if(id==3||id==7||id==8){
            d.book.selectPage(id==3?Notebook.SONGS:id==7?Notebook.NOTES:Notebook.LYRICS);
            d.show(3);
        }else d.show(id);
    }
    private int selected(){
        if(d.tab!=3)return d.tab;
        if(d.book.page==Notebook.NOTES&&pins.has(7))return 7;
        if(d.book.page==Notebook.LYRICS&&pins.has(8))return 8;
        return 3;
    }
    private Drawable icon(int id,int color){
        Drawable drawable=d.getDrawable(ICONS[id]).mutate();
        drawable.setTint(color);return drawable;
    }
    void draw(){
        d.nav.removeAllViews();if(d.modern)d.nav.setBackgroundColor(d.PANEL);
        int selected=selected();
        for(int i=0;i<=pins.size();i++){
            int slot=i,id=i==pins.size()?MORE:pins.get(i);
            boolean active=id==MORE?!pins.has(selected):id==selected;
            int color=active?d.BRASS:d.MUTED;
            Button b=d.button(pins.labels?NAMES[id]:"",d.modern?d.PANEL:d.BG,()->{if(id==MORE)more();else go(id);});
            if(d.modern&&active){
                GradientDrawable pill=d.shape(0x20ffaf72,14);
                b.setBackground(new InsetDrawable(pill,d.dp(3),d.dp(3),d.dp(3),d.dp(3)));
            }
            b.setSelected(active);b.setTextColor(color);b.setContentDescription(NAMES[id]);

            b.setPadding(0,d.modern&&pins.labels?d.dp(6):0,0,0);
            if(pins.labels){
                b.setCompoundDrawablesWithIntrinsicBounds(null,icon(id,color),null,null);
                b.setCompoundDrawablePadding(d.dp(d.modern?1:3));
                b.setSingleLine();
                b.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            }else{
                b.setForeground(icon(id,color));
                b.setForegroundGravity(Gravity.CENTER);
            }
            b.setOnLongClickListener(v->{if(id==MORE)customize();else choose(slot,false);return true;});
            d.nav.addView(b,new LinearLayout.LayoutParams(0,d.dp(pins.labels?56:48),1));
        }
    }
    private void open(String title){
        if(sheet!=null)sheet.dismiss();
        sheet=new Dialog(d,android.R.style.Theme_Material_Dialog_NoActionBar);
        ScrollView scroll=new ScrollView(d);
        content=d.column();d.pad(content,16,12);
        content.setBackground(d.shape(d.PANEL,18));
        scroll.addView(content);
        sheet.setContentView(scroll);
        Window window=sheet.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);window.setDimAmount(.5f);
        window.setWindowAnimations(android.R.style.Animation_InputMethod);
        sheet.setCanceledOnTouchOutside(true);
        sheet.show();
        window.setLayout(MATCH,WRAP);
        LinearLayout row=d.row();
        TextView heading=d.text(title,24,d.TEXT,false);
        d.heading(heading);d.expand(row,heading);
        Button done=d.button("Done",d.PANEL,this::close);done.setTextColor(d.BRASS);row.addView(done);
        content.addView(row);
    }
    void close(){if(sheet!=null)sheet.dismiss();sheet=null;content=null;}
    private Button tool(int id,Runnable action){
        Button b=d.button(NAMES[id],d.TILE,action);
        b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        b.setCompoundDrawablesWithIntrinsicBounds(icon(id,d.BRASS),null,null,null);
        if(d.modern)d.pad(b,12,2);b.setCompoundDrawablePadding(d.dp(9));return b;
    }
    private void more(){
        open("More");
        LinearLayout line=null;
        int count=0;
        for(int id:pins.others()){
            if(count++%2==0){line=d.row();d.add(content,line,6);}
            d.expand(line,tool(id,()->{close();go(id);}));
        }
        if(count%2!=0)d.expand(line,new Space(d));
        String label=d.engine.mode==CLICK||d.engine.mode==IDLE&&d.engine.timer.paused()&&d.tab!=2?
            d.getString(R.string.click_description,d.clickLabel()):
            d.engine.mode!=IDLE?"Stop audio":d.tab==2?"Toggle headphone click":"▶  "+d.engine.bpm+" BPM";
        d.add(content,d.button(label,d.PANEL,()->{
            close();
            if(d.engine.mode==CLICK)d.click();
            else if(d.engine.mode!=IDLE)d.engine.stop();
            else if(d.tab==2)d.studio.monitorClick();
            else d.click();
        }),8);
        d.rule(content);
        d.add(content,d.button("Customize navigation",d.TEXT,this::customize),12);
    }
    private void save(){
        d.prefs.edit().putString("navPins",pins.encode()).putBoolean("navLabels",pins.labels).apply();
        draw();
    }
    private void choose(int slot,boolean editing){
        boolean add=slot==pins.size();
        open(add?"Add shortcut":"Replace "+NAMES[pins.get(slot)]);
        d.add(content,d.text(add?"Choose a tool to pin.":"Choose a tool. Pinned tools swap positions.",14,d.MUTED,false),5);
        int count=0;LinearLayout line=null;
        for(int k=0;k<Pins.COUNT;k++){
            int id=k;
            if(add&&pins.has(id))continue;
            if(count++%2==0){line=d.row();d.add(content,line,7);}
            Button b=tool(id,()->{pins.put(slot,id);save();close();if(editing)customize();});
            if(pins.has(id))b.setTextColor(d.BRASS);
            d.expand(line,b);
        }
        if(count%2!=0)d.expand(line,new Space(d));
        if(!add&&pins.size()>1)d.add(content,d.button("Move to More",d.PANEL,()->{
            pins.remove(slot);save();close();if(editing)customize();
        }),8);
    }
    private Button control(String label,String description,boolean enabled,Runnable action){
        Button b=d.button(label,d.PANEL,action);b.setContentDescription(description);
        b.setTextSize(21);b.setEnabled(enabled);if(!enabled)b.setAlpha(.25f);return b;
    }
    private void move(int slot,int direction){
        pins.put(slot,pins.get(slot+direction));
        save();customize();
    }
    void customize(){
        open("Navigation");
        d.add(content,d.text("Tap a tool to replace it. The first opens on launch.",14,d.MUTED,false),5);
        for(int i=0;i<pins.size();i++){
            int slot=i,id=pins.get(slot);
            String name=NAMES[id];
            LinearLayout row=d.row();
            d.expand(row,tool(id,()->choose(slot,true)));
            row.addView(control("↑","Move "+name+" earlier",slot>0,()->move(slot,-1)));
            row.addView(control("↓","Move "+name+" later",slot+1<pins.size(),()->move(slot,1)));
            row.addView(control("−","Move "+name+" to More",pins.size()>1,()->{
                pins.remove(slot);save();customize();
            }));
            d.add(content,row,7);
        }
        if(pins.size()<Pins.LIMIT)d.add(content,d.button("+ Add shortcut",d.TILE,()->choose(pins.size(),true)),8);
        CheckBox labels=new CheckBox(d);labels.setChecked(pins.labels);
        labels.setText(R.string.nav_labels);labels.setMinimumHeight(d.dp(48));
        labels.setOnCheckedChangeListener((v,on)->{pins.labels=on;save();});
        d.add(content,labels,8);d.rule(content);
        d.add(content,d.button("Restore defaults",d.PANEL,()->{pins.reset();save();customize();}),4);
    }
}
