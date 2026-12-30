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
    void refreshWriting(){if(writing!=null)showWriting();}
    private boolean canLeave(){
        if(!running())return true;
        d.toast("Stop the mix before switching songs.");return false;
    }
    private void showWriting(){
        writing.removeAllViews();
        boolean any=entries.values().stream().anyMatch(e->current.equals(e.song));
        if(!any){
            if(selectedMix==0)d.add(writing,d.text(d.getString(R.string.empty_song),15,d.MUTED,false),18);
            return;
        }
        d.add(writing,d.modern?d.eyebrow("Writing"):d.text("Writing",21,d.TEXT,true),16);
        for(Entry entry:sorted())if(current.equals(entry.song))noteItem(writing,entry);
    }
    void finished(){
        listening=false;
        if(updatePreview!=null)updatePreview.run();
    }
    private void listen(Entry e){
        if(running()){d.engine.stop();return;}
        String ref=e.audio.isEmpty()?selectedAudio():e.audio;
        if(!available(ref))return;
        if(!d.studio.idle())return;
        List<Timeline.Take> parts=ref.startsWith("mix:")?
            d.studio.readMix(Integer.parseInt(ref.substring(4))):
            Collections.singletonList(new Timeline.Take(new File(d.studio.folder,ref)));
        if(Timeline.duration(parts,true)==0){
            d.toast("No audible recording available.");return;
        }
        if(d.app.play(parts,0,e.name())){
            listening=true;preview.setText(R.string.stop_link);d.sync();
        }
    }
    int page;
    private static final class Entry {
        String id=UUID.randomUUID().toString(),title="",body="",song="",audio="";
        NoteKind kind=NoteKind.NOTE;
        long updated;
        Entry(){}
        Entry(String key,JSONArray a)throws JSONException{
            id=key;
            title=a.getString(0);body=a.getString(1);song=a.getString(2);audio=a.getString(3);
            kind=NoteKind.fromId(a.getInt(4));updated=a.getLong(5);
            if(kind==null)throw new JSONException("Unknown note format");
        }
        String encode(){
            return new JSONArray().put(title).put(body).put(song).put(audio).put(kind.id).put(updated).toString();
        }
        String name(){
            if(!title.trim().isEmpty())return title.trim();
            String line=body.trim().split("\n",2)[0];
            return line.isEmpty()?kind.label:line.substring(0,Math.min(64,line.length()));
        }
    }

    Notebook(Desk desk){
        d=desk;
        data=d.app.store("songbook");
        SharedPreferences.Editor migration=null;
        for(Map.Entry<String,?> row:data.getAll().entrySet()){
            String key=row.getKey(),value=row.getValue().toString();
            if(key.startsWith("song:"))songs.put(key,value);
            if(key.startsWith("note:")){
                try{
                    JSONArray fields=new JSONArray(value);
                    Entry e=new Entry(key.substring(5),fields);entries.put(e.id,e);
                    // Change only the old type, retaining the attachment, timestamp and any extra fields.
                    if(fields.getInt(4)!=e.kind.id){
                        if(migration==null)migration=data.edit();
                        migration.putString(key,fields.put(4,e.kind.id).toString());
                    }
                }catch(JSONException bad){d.toast("A saved note could not be opened.");}
            }
        }
        if(migration!=null)migration.apply();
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
    private void item(LinearLayout list,String title,String sub,String body,boolean tab,Runnable run){
        LinearLayout row=d.column();d.pad(row,3,12);
        if(!sub.isEmpty())row.addView(d.text(sub,13,d.BRASS,false));
        if(!title.isEmpty()){
            TextView name=d.text(title,18,d.TEXT,true);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
            d.add(row,name,3);
        }
        if(!body.isEmpty()){
            TextView preview=d.text(body,15,title.isEmpty()?d.TEXT:d.MUTED,false);preview.setMaxLines(2);
            if(tab)preview.setTypeface(Typeface.MONOSPACE);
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
        String tag=e.kind.label;
        if(!e.song.isEmpty()&&!e.song.equals(current))tag+="   ·   "+songs.get(e.song);
        if(available(e.audio))tag+="   ·   "+audioName(e.audio);
        boolean tab=e.kind==NoteKind.CHORDS_TAB,untitled=e.title.trim().isEmpty();
        String title=tab&&untitled&&!e.body.trim().isEmpty()?"":e.name();
        String preview=tab?e.body:untitled?"":e.body.trim();
        item(list,title,tag,preview,tab,()->edit(e));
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
        boolean inSong=page==SONGS&&!current.isEmpty();
        if(!d.modern||!inSong){host.addView(bar);d.rule(host);}
        if(inSong)host.addView(songHeader());
        ScrollView scroll=new ScrollView(d);LinearLayout box=d.column();
        d.pad(box,inSong?12:17,inSong?2:10);
        host.addView(scroll,new LinearLayout.LayoutParams(MATCH,0,1));scroll.addView(box);
        if(inSong){songPage(box);return;}
        if(page==SONGS)head(box,"My songs","+ Song",()->nameSong("",this::detail));
        else head(box,page==LYRICS?"Lyrics":"All notes",page==LYRICS?"+ Lyrics":"+ Note",()->create("",page==LYRICS?NoteKind.LYRICS:NoteKind.NOTE,""));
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
                item(list,songs.get(id),"",n+(n==1?" note":" notes")+"   ·   "+m+(m==1?" mix":" mixes"),false,()->detail(id));
            }
        }else for(Entry e:sorted()){
            if(page==LYRICS&&e.kind!=NoteKind.LYRICS)continue;
            if(q.isEmpty()||Library.fold(e.title+" "+e.body+" "+songs.getOrDefault(e.song,"")+" "+e.kind.searchTerms()).contains(q))noteItem(list,e);
        }
        if(list.getChildCount()==0)d.add(list,d.text(!q.isEmpty()?"No matches.":page==SONGS?
            "Start a song to keep lyrics, chords and recordings together. For a loose idea, open Notes.":page==LYRICS?
            "Start a lyric here or choose Lyrics when editing a note.":"Write down chords, tab or a few lines. You can choose a song later.",16,d.MUTED,false),18);
    }
    private int mixCount(){return d.prefs.getInt("mixCount",1);}
    private LinearLayout songHeader(){
        LinearLayout bar=d.row();d.pad(bar,4,4);
        bar.addView(d.iconAction(R.drawable.back,"My songs",()->{if(canLeave())detail("");}));
        String name=songs.get(current);
        if(d.modern&&d.getResources().getConfiguration().screenWidthDp>=380&&!d.narrowLabels()){
            bar.addView(new Sleeve(d,name),d.dp(34),d.dp(34));
            d.gap(bar,8);
        }
        TextView title=d.text(name,d.narrowLabels()?17:19,d.TEXT,true);d.heading(title);
        title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        d.expand(bar,title);
        Button add=d.button(d.getString(R.string.song_add),d.BG,this::addToSong);
        add.setTextColor(d.BRASS);d.pad(add,9,0);
        bar.addView(add);
        bar.addView(d.iconAction(R.drawable.more,d.getString(R.string.song_actions),this::songOptions));
        return bar;
    }
    private void menu(String title,LinkedHashMap<String,Runnable> items){
        String[] labels=items.keySet().toArray(new String[0]);
        d.choose(title,labels,i->items.get(labels[i]).run());
    }
    private void songOptions(){
        LinkedHashMap<String,Runnable> options=new LinkedHashMap<>();
        if(selectedMix!=0)d.studio.mixOptions(options);
        options.put("Rename",()->{if(canLeave())nameSong(current,this::detail);});
        options.put("Remove",()->{if(canLeave())removeSong();});
        menu(d.getString(R.string.song_actions),options);
    }
    private void addToSong(){
        LinkedHashMap<String,Runnable> options=new LinkedHashMap<>();
        for(NoteKind kind:new NoteKind[]{NoteKind.LYRICS,NoteKind.CHORDS_TAB,NoteKind.NOTE}){
            options.put(kind.label,()->create(current,kind,selectedAudio()));
        }
        if(!running()){
            options.put("Saved take",()->d.studio.pick(take->{
                if(selectedMix==0)attachMix(mixCount()+1);
                if(selectedMix!=0&&selectedMix==d.studio.project)d.studio.accept(take);
            }));
            options.put("New mix",()->attachMix(mixCount()+1));
            for(int i=1;i<=mixCount();i++)if(songOf(i).isEmpty()&&d.studio.hasAudio(i)){
                options.put("Link existing mix",this::pickMix);break;
            }
        }
        menu("Add to song",options);
    }
    private void songPage(LinearLayout box){
        List<Integer> linked=new ArrayList<>();
        for(int i=1;i<=mixCount();i++)if(current.equals(songOf(i)))linked.add(i);
        LinearLayout mix=d.column();
        d.add(box,mix,0);
        if(!linked.isEmpty()){
            int saved=data.getInt("selected:"+current,0);
            if(d.app.playingInSong)saved=d.app.project;
            selectedMix=linked.contains(saved)?saved:linked.get(0);
            d.studio.attach(mix,selectedMix,linked.size()>1);
        }
        writing=d.column();box.addView(writing);showWriting();
    }
    void chooseMix(LinearLayout panel){
        if(!d.studio.idle())return;
        List<Integer> ids=new ArrayList<>();
        List<String> names=new ArrayList<>();
        for(int i=1;i<=mixCount();i++)if(current.equals(songOf(i))){
            ids.add(i);names.add("Mix "+i+(i==selectedMix?"  ✓":""));
        }
        d.choose("Song mixes",names.toArray(new String[0]),i->{
            selectMix(ids.get(i));d.studio.attach(panel,selectedMix,true);
        });
    }
    private void selectMix(int id){
        selectedMix=id;data.edit().putInt("selected:"+current,id).apply();
    }
    private void attachMix(int id){
        if(!d.studio.idle())return;
        if(id==mixCount()+1)d.prefs.edit().putInt("mixCount",id).apply();
        link(id,current);selectMix(id);refresh();
    }
    private void pickMix(){
        if(!d.studio.idle())return;
        List<Integer> ids=new ArrayList<>();List<String> names=new ArrayList<>();
        for(int i=1;i<=mixCount();i++)if(songOf(i).isEmpty()&&d.studio.hasAudio(i)){ids.add(i);names.add("Mix "+i);}
        d.choose("Link a mix",names.toArray(new String[0]),i->attachMix(ids.get(i)));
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
    // Keep the stored link for Undo or a later restore. Empty slots aren't recordings.
    private boolean available(String audio){
        if(audio.isEmpty())return false;
        if(audio.startsWith("mix:")){
            try{return d.studio.hasAudio(Integer.parseInt(audio.substring(4)));}
            catch(NumberFormatException missing){return false;}
        }
        if(!audio.endsWith(".pcm")||!audio.equals(new File(audio).getName()))return false;
        File take=new File(d.studio.folder,audio);
        return take.isFile()&&take.length()>=2;
    }
    private String audioName(String audio){
        if(audio.isEmpty())return "Attach audio";
        if(audio.startsWith("mix:"))return "Mix "+audio.substring(4);
        File f=new File(d.studio.folder,audio);
        String label=LayerTags.description(d.studio.savedTake(f));
        if(!label.isEmpty())return label;
        return "Take · "+android.text.format.DateFormat.format("MMM d, HH:mm:ss",f.lastModified());
    }
    private void pickAudio(java.util.function.Consumer<String> done){
        List<String> files=new ArrayList<>();files.add("");
        for(int i=1;i<=mixCount();i++)if(d.studio.hasAudio(i))files.add("mix:"+i);
        File[] takes=d.studio.folder.listFiles(f->f.getName().endsWith(".pcm")&&f.isFile()&&f.length()>=2);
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
            if(linked.isEmpty()){create(songOf(mix),NoteKind.NOTE,audio);return;}
            String[] options=new String[linked.size()+1];options[0]="+ New note";
            for(int i=0;i<linked.size();i++)options[i+1]=linked.get(i).name();
            d.choose(label,options,i->{if(i==0)create(songOf(mix),NoteKind.NOTE,audio);else edit(linked.get(i-1));});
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
    private void create(String song,NoteKind kind,String audio){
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
        Button kind=d.button("",d.TILE,()->{});
        d.pad(kind,4,2);d.expand(bar,kind,1.7f);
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
            preview.setVisibility(running()||available(e.audio.isEmpty()?selectedAudio():e.audio)?View.VISIBLE:View.GONE);
            preview.setText(running()?R.string.stop_link:e.audio.isEmpty()?R.string.play_mix:R.string.play_link);
        };
        Runnable labels=()->{
            kind.setText(String.format(Locale.ROOT,"%s  ▾",e.kind.label));
            song.setText(songs.getOrDefault(e.song,"Choose song"));
            audio.setText(available(e.audio)?audioName(e.audio):"Attach audio");
            updatePreview.run();
            body.setHint(e.kind.hint);
            boolean tab=e.kind==NoteKind.CHORDS_TAB;
            body.setTypeface(tab?Typeface.MONOSPACE:Typeface.DEFAULT);
            body.setTextSize(tab?16:18);
            body.setHorizontallyScrolling(tab);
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
        kind.setOnClickListener(v->{
            NoteKind[] kinds=NoteKind.values();
            String[] names=new String[kinds.length];
            for(int i=0;i<kinds.length;i++)names[i]=kinds[i].label;
            d.choose("Writing type",names,i->{e.kind=kinds[i];labels.run();changed.run();});
        });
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
