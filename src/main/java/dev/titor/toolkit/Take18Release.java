package dev.titor.toolkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Only suggest stable Take18 versions that have a finished APK upload. */
final class Take18Release {
    private static final String API="https://api.github.com/repos/barrelltitor/take18/releases/latest";
    private static final String DOWNLOAD="https://github.com/barrelltitor/take18/releases/download/v";
    private static final Pattern VERSION=Pattern.compile("(?:0|[1-9][0-9]{0,8})(?:[.](?:0|[1-9][0-9]{0,8})){2}");
    static final long DAY=24*60*60*1000L;
    private Take18Release(){}

    static boolean due(long now,long last){
        return last<=0||last>now||now-last>=DAY;
    }
    static boolean newer(String version,String installed){
        if(!VERSION.matcher(version).matches()||!VERSION.matcher(installed).matches())return false;
        String[] a=version.split("[.]"),b=installed.split("[.]");
        for(int i=0;i<3;i++){
            int diff=Integer.parseInt(a[i])-Integer.parseInt(b[i]);
            if(diff!=0)return diff>0;
        }
        return false;
    }
    static String apk(String version){
        if(!VERSION.matcher(version).matches())throw new IllegalArgumentException("Invalid Take18 version");
        return DOWNLOAD+version+"/Take18.apk";
    }
    static String available(String json,String installed)throws JSONException,IOException{
        JSONObject data=new JSONObject(json);
        if(data.getBoolean("draft")||data.getBoolean("prerelease"))return "";
        String tag=data.getString("tag_name");
        if(!tag.startsWith("v")||!VERSION.matcher(tag.substring(1)).matches())
            throw new IOException("Unexpected release tag");
        String version=tag.substring(1);
        if(!newer(version,installed))return "";
        JSONArray files=data.getJSONArray("assets");
        for(int i=0;i<files.length();i++){
            JSONObject item=files.getJSONObject(i);
            if("Take18.apk".equals(item.optString("name"))&&"uploaded".equals(item.optString("state"))
                    &&item.optLong("size")>0&&apk(version).equals(item.optString("browser_download_url")))
                return version;
        }
        throw new IOException("APK unavailable");
    }
    static String check(String installed)throws IOException,JSONException{
        HttpURLConnection conn=(HttpURLConnection)new URL(API).openConnection();
        try{
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(5000);conn.setReadTimeout(7000);
            conn.setRequestProperty("Accept","application/vnd.github+json");
            conn.setRequestProperty("User-Agent","Take18");
            if(conn.getResponseCode()!=HttpURLConnection.HTTP_OK)throw new IOException("GitHub unavailable");
            try(InputStream in=conn.getInputStream()){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] block=new byte[8192];
                for(int n;(n=in.read(block))!=-1;){
                    if(bytes.size()+n>512*1024)throw new IOException("Release metadata too large");
                    bytes.write(block,0,n);
                }
                return available(bytes.toString(StandardCharsets.UTF_8.name()),installed);
            }
        }finally{conn.disconnect();}
    }
}
