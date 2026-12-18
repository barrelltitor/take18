package dev.titor.toolkit;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.File;
import org.json.*;
import static dev.titor.toolkit.Desk.*;

final class Notebook {
    static final int SONGS=0,NOTES=1,LYRICS=2,FRETBOOK=3;
    private static final String[] PAGES={"My songs","Notes","Lyrics","Fretbook"};
    private static final String[] KINDS={"Note","Lyrics","Chords","Riff"};
    private final Desk d;
    private final SharedPreferences data;
    private final Map<String,String> songs=new LinkedHashMap<>();
    private final Map<String,Entry> entries=new HashMap<>();
    private String current="";
    private String filter="";
    private Runnable pending;
    private Button preview;
    private boolean listening;
    private LinearLayout writing;
    private Runnable updatePreview;
    private int selectedMix;
    private final Map<Button,String> noteButtons=new HashMap<>();
    void detach(){writing=null;selectedMix=0;noteButtons.clear();}
    private String selectedAudio(){return selectedMix==0?"":"mix:"+selectedMix;}
    private boolean running(){return d.engine.mode==Engine.Mode.PLAY||d.engine.mode==Engine.Mode.RECORD;}
    private boolean canLeave(){
        if(!running())return true;
        d.toast("Stop the mix before switching songs.");return false;
    }
    private void showWriting(){
        writing.removeAllViews();
        for(Entry entry:sorted())if(current.equals(entry.song))noteItem(writing,entry);
    }
    void finished(){
        listening=false;
        if(updatePreview!=null)updatePreview.run();
    }
    private void listen(Entry e){
        if(running()){d.engine.stop();return;}
        String ref=e.audio.isEmpty()?selectedAudio():e.audio;
        if(ref.isEmpty())return;
        if(!d.studio.idle())return;
        List<Timeline.Take> parts=ref.startsWith("mix:")?
            d.studio.readMix(Integer.parseInt(ref.substring(4))):
            Collections.singletonList(new Timeline.Take(new File(d.studio.folder,ref)));
        if(parts.stream().noneMatch(t->!t.muted&&t.gain>0&&t.frames()>0)){
            d.toast("No audible recording available.");return;
        }
        if(d.app.play(parts,0,e.name())){
            listening=true;preview.setText(R.string.stop_link);d.sync();
        }
    }
    int page;
    private static final class Entry {
        String id=UUID.randomUUID().toString(),title="",body="",song="",audio="";
        int kind;
        long updated;
        Entry(){}
        Entry(String key,String json)throws JSONException{
            id=key;
            JSONArray a=new JSONArray(json);
            title=a.getString(0);body=a.getString(1);song=a.getString(2);audio=a.getString(3);
            kind=a.getInt(4);updated=a.getLong(5);
            if(kind<0||kind>=KINDS.length)throw new JSONException("Unknown note format");
        }
        String encode(){
            return new JSONArray().put(title).put(body).put(song).put(audio).put(kind).put(updated).toString();
        }
        String name(){
            if(!title.trim().isEmpty())return title.trim();
            String line=body.trim().split("\n",2)[0];
            return line.isEmpty()?KINDS[kind]:line.substring(0,Math.min(64,line.length()));
        }
    }

    Notebook(Desk desk){
        d=desk;
        data=d.app.store("songbook");
        for(Map.Entry<String,?> row:data.getAll().entrySet()){
            String key=row.getKey(),value=row.getValue().toString();
            if(key.startsWith("song:"))songs.put(key,value);
            if(key.startsWith("note:")){
                try{
                    Entry e=new Entry(key.substring(5),value);entries.put(e.id,e);
                }catch(JSONException bad){d.toast("A saved note could not be opened.");}
            }
        }
    }
    void flush(){if(pending!=null){d.ui.removeCallbacks(pending);pending.run();}}
    private void save(Entry e){
        e.updated=System.currentTimeMillis();
        entries.put(e.id,e);
        data.edit().putString("note:"+e.id,e.encode()).apply();
    }
    private List<Entry> sorted(){
        List<Entry> all=new ArrayList<>(entries.values());
        all.sort((a,b)->Long.compare(b.updated,a.updated));return all;
    }
    private String songOf(int id){return data.getString("owner:"+id,"");}
    String mixTitle(int id){return songs.getOrDefault(songOf(id),"Link song");}
    void collect(MixFile mix,int id){
        flush();
        mix.title=songs.getOrDefault(songOf(id),"");
        Map<String,Integer> links=new HashMap<>();
        links.put("mix:"+id,-1);
        for(int i=0;i<mix.files.size();i++)links.put(mix.files.get(i).getName(),i);
        for(Entry e:sorted()){
            Integer index=links.get(e.audio);
            if(index!=null)mix.notes.add(new MixFile.Note(e.title,e.body,e.kind,index));
        }
    }
    void importNotes(MixFile mix,int id){
        String song="";
        SharedPreferences.Editor change=data.edit();
        if(!mix.title.isEmpty()){
            song="song:"+UUID.randomUUID();
            Set<String> used=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);used.addAll(songs.values());
            String title=mix.title;
            for(int i=2;used.contains(title);i++)title=mix.title+" ("+i+")";
            songs.put(song,title);change.putString(song,title).putString("owner:"+id,song);
        }
        long now=System.currentTimeMillis();
        for(MixFile.Note n:mix.notes){
            Entry e=new Entry();
            e.title=n.title;e.body=n.body;e.kind=n.kind;e.song=song;e.updated=now--;
            e.audio=n.source<0?"mix:"+id:mix.files.get(n.source).getName();
            entries.put(e.id,e);change.putString("note:"+e.id,e.encode());
        }
        change.apply();
    }
    private void link(int id,String song){data.edit().putString("owner:"+id,song).apply();}
    void assignMix(int id){
        chooseSong(s->{link(id,s);d.show(2);});
    }
    private void nameSong(String key,java.util.function.Consumer<String> done){
        EditText name=d.field("Song title",false);name.setText(songs.getOrDefault(key,""));
        LinearLayout wrap=d.column();d.pad(wrap,22,6);wrap.addView(name);
        AlertDialog dialog=new AlertDialog.Builder(d).setTitle(key.isEmpty()?"New song":"Rename song")
            .setView(wrap).setNegativeButton("Cancel",null).setPositiveButton("Save",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String title=name.getText().toString().trim();
            if(title.isEmpty()){name.setError("Enter a title");return;}
            for(String id:songs.keySet())if(!key.equals(id)&&title.equalsIgnoreCase(songs.get(id))){
                name.setError("A song already has this title");return;
            }
            String id=key.isEmpty()?"song:"+UUID.randomUUID():key;
            songs.put(id,title);data.edit().putString(id,title).apply();
            dialog.dismiss();done.accept(id);
        });
    }
    private void chooseSong(java.util.function.Consumer<String> done){
        List<String> ids=new ArrayList<>(songs.keySet());
        ids.sort(Comparator.comparing(songs::get,String.CASE_INSENSITIVE_ORDER));
        List<String> names=new ArrayList<>(Arrays.asList("Unassigned","+ New song"));
        for(String id:ids)names.add(songs.get(id));
        d.choose("Song",names.toArray(new String[0]),i->{
            if(i==1)nameSong("",done);else done.accept(i==0?"":ids.get(i-2));
        });
    }
    private void refresh(){
        if(d.isDestroyed()||d.isFinishing())return;
        if(d.tab==3)d.show(3);
        else if(d.tab==2&&d.engine.mode==Engine.Mode.IDLE)d.show(2);
    }
    private void detail(String id){page=SONGS;current=id;filter="";refresh();}
    private void head(LinearLayout box,String title,String action,Runnable run){
        LinearLayout row=d.row();
        TextView heading=d.text(title,26,d.TEXT,false);d.heading(heading);
        d.expand(row,heading);Button add=d.button(action,d.TEXT,run);
        if(d.modern)d.pad(add,16,2);row.addView(add);d.add(box,row,8);
    }
    private void item(LinearLayout list,String title,String sub,String body,Runnable run){
        LinearLayout row=d.column();d.pad(row,3,12);
        if(!sub.isEmpty())row.addView(d.text(sub,13,d.BRASS,false));
        TextView name=d.text(title,18,d.TEXT,true);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
        d.add(row,name,3);
        if(!body.isEmpty()){
            TextView preview=d.text(body,15,d.MUTED,false);preview.setMaxLines(2);
            preview.setEllipsize(TextUtils.TruncateAt.END);d.add(row,preview,4);
        }
        row.setOnClickListener(v->run.run());row.setFocusable(true);
        if(d.modern){
            LinearLayout tile=d.row();
            tile.setBackground(d.shape(d.PANEL,15));d.pad(tile,12,2);
            if(page==SONGS&&current.isEmpty()){
                tile.addView(new Sleeve(d,title),d.dp(50),d.dp(50));d.gap(tile,10);
            }
            row.setClickable(false);row.setFocusable(false);
            d.expand(tile,row);tile.addView(d.text("›",24,d.MUTED,false));
            tile.setOnClickListener(v->run.run());tile.setFocusable(true);d.add(list,tile,8);
        }else{list.addView(row);d.rule(list);}
    }
    private void noteItem(LinearLayout list,Entry e){
        String tag=KINDS[e.kind];
        if(!e.song.isEmpty()&&!e.song.equals(current))tag+="   ·   "+songs.get(e.song);
        if(!e.audio.isEmpty())tag+="   ·   "+audioName(e.audio);
        item(list,e.name(),tag,e.title.trim().isEmpty()?"":e.body.trim(),()->edit(e));
    }
    private static TextWatcher watch(Runnable action){
        return new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){action.run();}
        };
    }
    boolean restorePlayingSong(int mix){
        String owner=songOf(mix);
        if(!songs.containsKey(owner))return false;
        page=SONGS;current=owner;
        return true;
    }
    void selectPage(int target){
        if(page!=target){current="";filter="";}
        page=target;
    }
    void open(){
        if(page==FRETBOOK){
            page=SONGS;
            open();
            d.library.open();
            return;
        }
        LinearLayout host=d.column(),bar=d.row();d.stage.addView(host);
        d.pad(bar,6,2);
        for(int i=0;i<PAGES.length;i++){
            int index=i;
            Button b=d.button(PAGES[i],page==i?d.PANEL:d.BG,()->{if(!canLeave())return;if(index==FRETBOOK){d.library.browser=true;d.library.open();return;}page=index;current="";filter="";refresh();});
            b.setTextColor(page==i?d.BRASS:d.MUTED);d.pad(b,1,0);b.setTextSize(14);
            d.expand(bar,b,i==LYRICS||i==NOTES?1:1.26f);
        }
        if(!d.modern||page!=SONGS||current.isEmpty()){host.addView(bar);d.rule(host);}

        ScrollView scroll=new ScrollView(d);LinearLayout box=d.column();d.pad(box,17,10);
        host.addView(scroll,new LinearLayout.LayoutParams(MATCH,0,1));scroll.addView(box);
        if(page==SONGS&&!current.isEmpty()){songPage(box);return;}
        if(page==SONGS)head(box,"My songs","+ Song",()->nameSong("",this::detail));
        else head(box,page==LYRICS?"Lyrics":"All notes",page==LYRICS?"+ Lyrics":"+ Note",()->create("",page==LYRICS?1:0,""));
        EditText find=d.field(page==SONGS?"Find a song":"Search titles, text or song",false);
        find.setText(filter);d.add(box,find,8);
        LinearLayout list=d.column();box.addView(list);
        find.addTextChangedListener(watch(()->{filter=find.getText().toString();populate(list);}));
        populate(list);
    }
    private void populate(LinearLayout list){
        list.removeAllViews();
        String q=Library.fold(filter.trim());
        if(page==SONGS){
            List<String> ids=new ArrayList<>(songs.keySet());
            ids.sort(Comparator.comparing(songs::get,String.CASE_INSENSITIVE_ORDER));
            Map<String,Integer> notes=new HashMap<>(),mixes=new HashMap<>();
            for(Entry e:entries.values())notes.merge(e.song,1,Integer::sum);
            int total=mixCount();
            for(int i=1;i<=total;i++)mixes.merge(songOf(i),1,Integer::sum);
            for(String id:ids){
                if(!q.isEmpty()&&!Library.fold(songs.get(id)).contains(q))continue;
                int n=notes.getOrDefault(id,0),m=mixes.getOrDefault(id,0);
                item(list,songs.get(id),"",n+(n==1?" note":" notes")+"   ·   "+m+(m==1?" mix":" mixes"),()->detail(id));
            }
        }else for(Entry e:sorted()){
            if(page==LYRICS&&e.kind!=1)continue;
            if(q.isEmpty()||Library.fold(e.title+" "+e.body+" "+songs.getOrDefault(e.song,"")+" "+KINDS[e.kind]).contains(q))noteItem(list,e);
        }
        if(list.getChildCount()==0)d.add(list,d.text(!q.isEmpty()?"No matches.":page==SONGS?
            "Start a song to keep lyrics, chords and recordings together. For a loose idea, open Notes.":page==LYRICS?
            "Start a lyric here or choose Lyrics when editing a note.":"Capture a riff, a chord change or a few lines. You can choose a song later.",16,d.MUTED,false),18);
    }
    private int mixCount(){return d.prefs.getInt("mixCount",1);}
    private void songPage(LinearLayout box){
        LinearLayout nav=d.row();
        d.expand(nav,d.button("‹  My songs",d.BG,()->{if(canLeave())detail("");}));
        d.expand(nav,d.button("Rename",d.BG,()->{if(canLeave())nameSong(current,this::detail);}));
        d.expand(nav,d.button("Remove",d.BG,()->{if(canLeave())removeSong();}));
        if(d.modern){
            nav.removeViews(1,2);((Button)nav.getChildAt(0)).setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            nav.addView(d.button("Edit song  ▾",d.BG,()->{
                if(canLeave())d.choose("Edit song",new String[]{"Rename","Remove"},i->{
                    if(i==0)nameSong(current,this::detail);else removeSong();
                });
            }));
        }
        box.addView(nav);
        TextView title=d.text(songs.get(current),29,d.TEXT,false);d.heading(title);
        if(d.modern){
            LinearLayout identity=d.row();identity.addView(new Sleeve(d,songs.get(current)),d.dp(54),d.dp(54));
            d.gap(identity,10);d.expand(identity,title);d.add(box,identity,4);
        }else d.add(box,title,4);
        LinearLayout actions=d.row();
        for(int i:new int[]{1,2,3,0}){
            int kind=i;d.expand(actions,d.button("+ "+KINDS[i],d.TILE,()->create(current,kind,selectedAudio())));
        }
        d.add(box,actions,14);
        List<Integer> linked=new ArrayList<>();
        for(int i=1;i<=mixCount();i++)if(current.equals(songOf(i)))linked.add(i);
        LinearLayout mix=d.column();
        d.add(box,mix,0);
        if(linked.isEmpty()){
            d.add(mix,d.button("+ Add or link a mix",d.TILE,this::pickMix),12);
        }else{
            int saved=data.getInt("selected:"+current,0);
            if(d.app.playingInSong)saved=d.app.project;
            selectedMix=linked.contains(saved)?saved:linked.get(0);
            d.studio.attach(mix,selectedMix);
        }
        d.add(box,d.modern?d.eyebrow("Writing"):d.text("Writing",21,d.TEXT,true),16);
        writing=d.column();box.addView(writing);showWriting();
    }
    void chooseMix(LinearLayout panel){
        if(!d.studio.idle())return;
        List<Integer> ids=new ArrayList<>();
        List<String> names=new ArrayList<>();
        for(int i=1;i<=mixCount();i++)if(current.equals(songOf(i))){
            ids.add(i);names.add("Mix "+i+(i==selectedMix?"  ✓":""));
        }
        names.add("+ Add or link a mix");
        d.choose("Song mixes",names.toArray(new String[0]),i->{
            if(i==ids.size()){pickMix();return;}
            selectMix(ids.get(i));d.studio.attach(panel,selectedMix);
        });
    }
    private void selectMix(int id){
        selectedMix=id;data.edit().putInt("selected:"+current,id).apply();
    }
    private void pickMix(){
        if(!canLeave())return;
        List<Integer> ids=new ArrayList<>();List<String> names=new ArrayList<>();names.add("+ New mix");
        for(int i=1;i<=mixCount();i++)if(songOf(i).isEmpty()){ids.add(i);names.add("Mix "+i);}
        d.choose("Link a mix",names.toArray(new String[0]),i->{
            int id=i==0?mixCount()+1:ids.get(i-1);
            if(i==0)d.prefs.edit().putInt("mixCount",id).apply();
            link(id,current);selectMix(id);refresh();
        });
    }
    private void removeSong(){
        new AlertDialog.Builder(d).setTitle("Remove "+songs.get(current)+"?")
            .setMessage("Notes and recordings will be kept without the song grouping.")
            .setNegativeButton("Cancel",null).setPositiveButton("Remove",(a,b)->{
                SharedPreferences.Editor change=data.edit().remove(current);
                for(Entry e:entries.values())if(current.equals(e.song)){e.song="";change.putString("note:"+e.id,e.encode());}
                for(int i=1;i<=mixCount();i++)if(current.equals(songOf(i)))change.remove("owner:"+i);
                change.apply();songs.remove(current);detail("");
            }).show();
    }
    private String audioName(String audio){
        if(audio.isEmpty())return "Attach audio";
        if(audio.startsWith("mix:"))return "Mix "+audio.substring(4);
        File f=new File(d.studio.folder,audio);
        return "Take · "+android.text.format.DateFormat.format("MMM d, HH:mm:ss",f.lastModified());
    }
    private void pickAudio(java.util.function.Consumer<String> done){
        List<String> files=new ArrayList<>();files.add("");
        for(int i=1;i<=mixCount();i++)files.add("mix:"+i);
        File[] takes=d.studio.folder.listFiles(f->f.getName().endsWith(".pcm")&&f.length()>0);
        if(takes!=null){
            Arrays.sort(takes,Comparator.comparingLong(File::lastModified).reversed());
            for(File f:takes)files.add(f.getName());
        }
        String[] names=new String[files.size()];names[0]="No attachment";
        for(int i=1;i<files.size();i++)names[i]=audioName(files.get(i));
        d.choose("Attach to a mix or take",names,i->done.accept(files.get(i)));
    }
    Button notesButton(String audio,int mix){
        String label=audio.startsWith("mix:")?"Mix notes":"Track notes";
        Button button=d.button("",d.TILE,()->{
            List<Entry> linked=new ArrayList<>();
            for(Entry e:sorted())if(audio.equals(e.audio))linked.add(e);
            if(linked.isEmpty()){create(songOf(mix),0,audio);return;}
            String[] options=new String[linked.size()+1];options[0]="+ New note";
            for(int i=0;i<linked.size();i++)options[i+1]=linked.get(i).name();
            d.choose(label,options,i->{if(i==0)create(songOf(mix),0,audio);else edit(linked.get(i-1));});
        });
        noteButtons.put(button,audio);
        return button;
    }
    void resetButtons(){noteButtons.clear();}
    void refreshButtons(){
        if(noteButtons.isEmpty())return;
        Map<String,Integer> counts=new HashMap<>();
        for(Entry e:entries.values())counts.merge(e.audio,1,Integer::sum);
        noteButtons.forEach((button,audio)->{
            int count=counts.getOrDefault(audio,0);
            String label=audio.startsWith("mix:")?"Mix notes":"Notes";
            button.setText(count==0?"+ "+label:label+" ("+count+")");
            button.setTextColor(count==0?d.TEXT:d.BRASS);
        });
    }
    private void create(String song,int kind,String audio){
        Entry e=new Entry();e.kind=kind;e.song=song;e.audio=audio;edit(e);
    }
    private void edit(Entry e){
        Dialog dialog=new Dialog(d,android.R.style.Theme_Material_NoActionBar);
        LinearLayout shell=d.column();shell.setBackgroundColor(d.BG);
        shell.setOnApplyWindowInsetsListener((v,i)->{
            if(android.os.Build.VERSION.SDK_INT>=30){
                android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(a.left,a.top,a.right,a.bottom);
            }
            return i;
        });
        LinearLayout box=d.column();d.pad(box,15,8);
        shell.addView(box,MATCH,MATCH);
        LinearLayout bar=d.row();
        Button kind=d.button(KINDS[e.kind]+"  ▾",d.TILE,()->{});
        d.expand(bar,kind,1.3f);
        d.expand(bar,d.button("Delete",d.BG,()->new AlertDialog.Builder(d).setTitle("Delete this note?")
            .setMessage("Any linked recording stays in Tracks.").setNegativeButton("Cancel",null)
            .setPositiveButton("Delete",(a,b)->{
                if(pending!=null)d.ui.removeCallbacks(pending);
                pending=null;entries.remove(e.id);data.edit().remove("note:"+e.id).apply();dialog.dismiss();
            }).show()));
        d.expand(bar,d.button("Done",d.TEXT,dialog::dismiss));box.addView(bar);
        EditText title=d.field("Title",false);title.setTextSize(23);d.heading(title);
        title.setText(e.title);d.add(box,title,8);
        LinearLayout links=d.row();
        Button song=d.button("",d.TILE,()->{}),audio=d.button("",d.TILE,()->{});
        for(Button b:new Button[]{song,audio}){
            b.setSingleLine();b.setEllipsize(TextUtils.TruncateAt.END);b.setTextSize(14);d.expand(links,b);
        }
        d.add(box,links,5);
        EditText body=new EditText(d);body.setGravity(Gravity.TOP|Gravity.START);
        body.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        body.setBackgroundColor(d.BG);body.setTextColor(d.TEXT);body.setHintTextColor(d.MUTED);
        if(d.modern)body.setTextSize(18);body.setLineSpacing(d.dp(d.modern?8:5),1);body.setText(e.body);d.pad(body,5,16);
        box.addView(body,new LinearLayout.LayoutParams(MATCH,0,1));
        TextView status=d.text(entries.containsKey(e.id)?"Saved on this device":"Saves automatically on this device",13,d.MUTED,false);
        LinearLayout footer=d.row();
        d.expand(footer,status);
        preview=d.button(d.getString(R.string.play_link),d.TILE,()->listen(e));
        footer.addView(preview);box.addView(footer);
        updatePreview=()->{
            preview.setVisibility(!running()&&e.audio.isEmpty()&&selectedMix==0?View.GONE:View.VISIBLE);
            preview.setText(running()?R.string.stop_link:e.audio.isEmpty()?R.string.play_mix:R.string.play_link);
        };
        Runnable labels=()->{
            kind.setText(String.format(Locale.ROOT,"%s  ▾",KINDS[e.kind]));
            song.setText(songs.getOrDefault(e.song,"Choose song"));
            audio.setText(audioName(e.audio));
            updatePreview.run();
            body.setHint(new String[]{"Write an idea…","Write your lyrics…","Enter a chord progression…","Write a riff or paste tab…"}[e.kind]);
            body.setTypeface(e.kind>=2?Typeface.MONOSPACE:Typeface.DEFAULT);
            body.setTextSize(e.kind>=2?16:18);
            body.setHorizontallyScrolling(e.kind>=2);
        };
        labels.run();
        Runnable persist=()->{
            pending=null;e.title=title.getText().toString();e.body=body.getText().toString();
            if(!entries.containsKey(e.id)&&e.title.trim().isEmpty()&&e.body.trim().isEmpty())return;
            save(e);status.setText(d.getString(R.string.note_saved));
        };
        Runnable changed=()->{
            d.ui.removeCallbacks(persist);pending=persist;d.ui.postDelayed(persist,350);
        };
        title.addTextChangedListener(watch(changed));body.addTextChangedListener(watch(changed));
        kind.setOnClickListener(v->d.choose("Writing type",KINDS,i->{e.kind=i;labels.run();changed.run();}));
        song.setOnClickListener(v->chooseSong(id->{e.song=id;labels.run();changed.run();}));
        audio.setOnClickListener(v->{
            if(listening){d.toast("Stop playback to change the attachment.");return;}
            pickAudio(id->{e.audio=id;labels.run();changed.run();});
        });
        dialog.setContentView(shell);
        dialog.setOnDismissListener(x->{
            flush();preview=null;updatePreview=null;
            if(listening)d.engine.stop();
            refreshButtons();
            if(writing!=null)showWriting();
            else if(d.tab==3&&!running())refresh();
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.show();
    }
}
