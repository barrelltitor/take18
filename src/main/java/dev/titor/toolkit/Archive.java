package dev.titor.toolkit;

import java.io.*;
import java.util.*;
import java.security.*;
import java.nio.charset.StandardCharsets;

/** Streaming format: length-prefixed preferences and PCM, followed by SHA-256. */
final class Archive {
    static final int LIMIT=32*1024*1024;
    private static void check(boolean ok)throws IOException{
        if(!ok)throw new IOException("Incomplete or invalid Take18 backup.");
    }
    private static void copy(InputStream in,OutputStream out,long size,byte[] buf)throws IOException{
        while(size>0){
            int n=in.read(buf,0,(int)Math.min(size,buf.length));
            if(n<=0)throw new EOFException("Incomplete recording.");
            out.write(buf,0,n);size-=n;
        }
    }
    static void write(OutputStream stream,File folder,String json)throws Exception{
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        DigestOutputStream sink=new DigestOutputStream(stream,hash);
        DataOutputStream out=new DataOutputStream(sink);
        byte[] meta=json.getBytes(StandardCharsets.UTF_8),buf=new byte[65536];
        File[] files=folder.listFiles(f->f.getName().endsWith(".pcm")&&f.length()>0);
        check(files!=null&&files.length<=100000&&meta.length<=LIMIT);
        out.writeUTF("Take18/1");out.writeInt(meta.length);out.write(meta);
        out.writeInt(files.length);
        for(File f:files){
            long n=f.length();out.writeUTF(f.getName());out.writeLong(n);
            try(InputStream in=new FileInputStream(f)){copy(in,out,n,buf);}
        }
        sink.on(false);out.write(hash.digest());out.flush();
    }
    // Do not evict other apps’ caches for an optional second library.
    @android.annotation.SuppressLint("UsableSpace")
    static String read(InputStream stream,File stage)throws Exception{
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        DigestInputStream source=new DigestInputStream(stream,hash);
        DataInputStream in=new DataInputStream(source);
        check(in.readUTF().equals("Take18/1"));
        int n=in.readInt();check(n>0&&n<=LIMIT);
        byte[] meta=new byte[n],buf=new byte[65536];in.readFully(meta);
        int count=in.readInt();check(count>=0&&count<=100000);
        for(int i=0;i<count;i++){
            String name=in.readUTF();long bytes=in.readLong();
            check(name.matches("Take [0-9a-fA-F-]{1,64}[.]pcm")&&bytes>0);
            if(bytes>stage.getUsableSpace()-16*1024*1024)throw new IOException("Not enough space to restore.");
            File f=new File(stage,name);check(f.createNewFile());
            try(FileOutputStream out=new FileOutputStream(f)){copy(in,out,bytes,buf);out.getFD().sync();}
        }
        source.on(false);byte[] expected=new byte[32];in.readFully(expected);
        check(MessageDigest.isEqual(expected,hash.digest())&&in.read()==-1);
        return new String(meta,StandardCharsets.UTF_8);
    }
}
