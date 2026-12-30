package dev.titor.toolkit;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Versioned, streaming project file. No device file names or paths are serialized. */
final class MixFile {
    private static final long HEADER=0x4d544d4958000001L; // MTMIX, version 1
    private static final long LAYER_SETTINGS=0x4d544d4958000002L;
    private static final long MAX_BYTES=2L*1024*1024*1024;
    private static final int MAX_LAYERS=128,MAX_NOTES=1024,MAX_TEXT=2*1024*1024;
    final List<Timeline.Take> layers=new ArrayList<>();
    final List<File> files=new ArrayList<>();
    final List<Note> notes=new ArrayList<>();
    static final class Note {
        final String title,body;
        final NoteKind kind;
        final int source; // -1 for a mix note, otherwise an index into files
        Note(String title,String body,NoteKind kind,int source){
            this.title=title;this.body=body;this.kind=kind;this.source=source;
        }
    }
    String title="";
    int bpm,beats,division,voice,mask,volume,anchor;
    boolean click;
    void add(Timeline.Take t){
        layers.add(t);
        if(!files.contains(t.file))files.add(t.file);
    }
    private static int checked(int value,int low,int high)throws IOException{
        if(value<low||value>high)throw new IOException("Invalid mix settings.");
        return value;
    }
    private static long remaining(long budget,long size)throws IOException{
        if(size<=0||size%2!=0||size>budget)throw new IOException("Invalid or oversized recording.");
        return budget-size;
    }
    private static void copy(InputStream src,OutputStream dest,long size,byte[] buffer)throws IOException{
        while(size>0){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int n=src.read(buffer,0,(int)Math.min(buffer.length,size));
            if(n<=0)throw new EOFException("Incomplete recording.");
            dest.write(buffer,0,n);size-=n;
        }
    }
    boolean needsLayerSettings(){
        return division>4||layers.stream().anyMatch(t->t.noise!=0||!t.name.isEmpty()||!t.instrument.isEmpty());
    }
    void write(OutputStream dest)throws IOException{
        if(layers.isEmpty()||layers.size()>MAX_LAYERS||notes.size()>MAX_NOTES)
            throw new IOException("Use 1–128 layers and up to 1024 notes.");
        if(title.length()>1024)throw new IOException("Shorten the song title first.");
        checked(division,1,Signal.DIVISIONS.length);
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(dest,65536),65536))){
            // Keep simple mixes readable by older Take18 installations.
            boolean extended=needsLayerSettings();
            // A v2 reader ignores every mute when any solo bit is set. Only use
            // that bit for a true solo. Otherwise send the actual mute settings.
            boolean single=layers.stream().filter(Timeline.Take::included).count()==1;
            out.writeLong(extended?LAYER_SETTINGS:HEADER);out.writeUTF(title);
            for(int x:new int[]{bpm,beats,division,voice,mask,volume,anchor})out.writeInt(x);
            out.writeBoolean(click);out.writeInt(files.size());out.writeInt(layers.size());
            for(Timeline.Take t:layers){
                out.writeInt(files.indexOf(t.file));out.writeInt(t.offset);out.writeInt(t.gain);
                out.writeInt(t.pan);out.writeBoolean(t.muted);
                if(extended){
                    out.writeUTF(LayerTags.clean(t.name,LayerTags.NAME_LIMIT));
                    out.writeUTF(LayerTags.clean(t.instrument,LayerTags.INSTRUMENT_LIMIT));
                    out.writeBoolean(single&&t.solo&&t.included());out.writeByte(checked(t.noise,0,RoomNoise.LEVELS.length-1));
                }
            }
            out.writeInt(notes.size());
            int budget=MAX_TEXT;
            for(Note note:notes){
                out.writeInt(note.kind.id);out.writeInt(note.source);
                for(String part:new String[]{note.title,note.body}){
                    byte[] data=part.getBytes("UTF-8");
                    budget-=data.length;
                    if(budget<0)throw new IOException("Attached notes exceed 2 MB.");
                    out.writeInt(data.length);out.write(data);
                }
            }
            byte[] buffer=new byte[65536];
            long left=MAX_BYTES;
            for(File f:files){
                long n=f.length();left=remaining(left,n);
                out.writeLong(n);
                try(InputStream input=new FileInputStream(f)){copy(input,out,n,buffer);}
            }
        }
    }
    // Stage under unique, private names. A failed import never publishes partial takes.
    static MixFile read(InputStream src,File folder,long available)throws IOException{
        MixFile m=new MixFile();
        List<File> staging=new ArrayList<>();
        boolean success=false;
        try{
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(src,65536),65536))){
                long version=in.readLong();
                boolean extended=version==LAYER_SETTINGS;
                if(!extended&&version!=HEADER)throw new IOException("Unsupported Take18 mix version.");
                m.title=in.readUTF().trim();checked(m.title.length(),0,1024);
                m.bpm=checked(in.readInt(),30,260);m.beats=checked(in.readInt(),1,12);
                m.division=checked(in.readInt(),1,extended?Signal.DIVISIONS.length:4);m.voice=checked(in.readInt(),0,Signal.VOICES.length-1);
                m.mask=checked(in.readInt(),0,4095);m.volume=checked(in.readInt(),0,100);
                m.anchor=checked(in.readInt(),-3600000,3600000);m.click=in.readBoolean();
                int count=checked(in.readInt(),1,MAX_LAYERS),layers=checked(in.readInt(),count,MAX_LAYERS);
                for(int i=0;i<count;i++)m.files.add(new File(folder,"Take "+UUID.randomUUID()+".pcm"));
                Set<File> used=new HashSet<>();
                BitSet legacySolos=new BitSet();
                for(int i=0;i<layers;i++){
                    File f=m.files.get(checked(in.readInt(),0,count-1));used.add(f);
                    Timeline.Take t=new Timeline.Take(f);
                    t.offset=checked(in.readInt(),-60000,60000);t.gain=checked(in.readInt(),0,125);
                    t.pan=checked(in.readInt(),-100,100);t.muted=in.readBoolean();
                    if(extended){
                        t.name=LayerTags.clean(in.readUTF(),LayerTags.NAME_LIMIT);
                        t.instrument=LayerTags.clean(in.readUTF(),LayerTags.INSTRUMENT_LIMIT);
                        if(in.readBoolean())legacySolos.set(i);
                        t.noise=checked(in.readUnsignedByte(),0,RoomNoise.LEVELS.length-1);
                    }
                    m.layers.add(t);
                }
                Timeline.restoreLegacySolos(m.layers,legacySolos);
                if(used.size()!=count)throw new IOException("Unexpected recordings in mix.");
                int total=checked(in.readInt(),0,MAX_NOTES),budget=MAX_TEXT;
                for(int i=0;i<total;i++){
                    NoteKind kind=NoteKind.fromId(in.readInt());
                    if(kind==null)throw new IOException("Unknown note type.");
                    int source=checked(in.readInt(),-1,count-1);
                    String[] text=new String[2];
                    for(int j=0;j<2;j++){
                        int n=checked(in.readInt(),0,budget);budget-=n;
                        byte[] bytes=new byte[n];in.readFully(bytes);text[j]=new String(bytes,"UTF-8");
                    }
                    m.notes.add(new Note(text[0],text[1],kind,source));
                }
                long left=Math.min(MAX_BYTES,available-16*1024*1024);
                byte[] buffer=new byte[65536];
                for(int i=0;i<count;i++){
                    long n=in.readLong();
                    if(n>left&&n<=MAX_BYTES)throw new IOException("Not enough space for this project.");
                    left=remaining(left,n);
                    File temp=File.createTempFile("import-",".part",folder);staging.add(temp);
                    try(OutputStream out=new FileOutputStream(temp)){copy(in,out,n,buffer);}
                }
                if(in.read()!=-1)throw new IOException("Unexpected data after recordings.");
            }
            for(int i=0;i<staging.size();i++){
                File target=m.files.get(i);
                if(target.exists()||!staging.get(i).renameTo(target))throw new IOException("Could not save this take.");
                staging.set(i,target);
            }
            success=true;return m;
        }finally{
            if(!success)for(File f:staging)f.delete();
        }
    }
}
