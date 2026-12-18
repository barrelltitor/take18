package dev.titor.toolkit;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.net.URL;
import java.text.Normalizer;
import javax.net.ssl.HttpsURLConnection;
import static dev.titor.toolkit.Desk.*;

final class Library {
    private static final String SITE="https://tabs.titor.dev";
    private final Desk d;
    private final Map<String,Song> catalog=new LinkedHashMap<>();
    private final List<Song> live=new ArrayList<>(),filtered=new ArrayList<>();
    private WebView web;
    private TextView status;
    private BaseAdapter adapter;
    private LinearLayout shell;
    private Button mode,tempo;
    private Dialog window;
    private String mobileScript="";
    private EditText search;
    private String query="";
    private int request;
    boolean browser=true;
    private boolean destroyed;
    private static final java.util.regex.Pattern MARKS=java.util.regex.Pattern.compile("\\p{M}+");
    static String fold(String value){
        return MARKS.matcher(Normalizer.normalize(value,Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
    }
    static String key(String artist,String title){return fold(artist+"\n"+title);}
    static final class Song {
        final String artist,title,label,id,source,index;
        final int bpm;
        Song(String artist,String title,String label,String id,int bpm,String source){
            this.artist=artist;this.title=title;this.label=label;this.id=id;this.bpm=bpm;this.source=source;
            index=fold(artist+" "+title+" "+label);
        }
    }
    Library(Desk owner){d=owner;}
    private String read(InputStream source)throws IOException{
        try(BufferedReader r=new BufferedReader(new InputStreamReader(source,java.nio.charset.StandardCharsets.UTF_8))){
            StringBuilder sb=new StringBuilder();char[] block=new char[4096];int n;
            while((n=r.read(block))!=-1){sb.append(block,0,n);if(sb.length()>8000000)throw new IOException();}
            return sb.toString();
        }
    }
    private void offline(){
        try{
            JSONArray data=new JSONArray(read(d.getAssets().open("beats.json")));
            for(int i=0;i<data.length();i++){
                JSONArray row=data.getJSONArray(i);
                Song s=new Song(row.getString(0),row.getString(1),"","",row.getInt(2),row.getString(3));
                catalog.put(key(s.artist,s.title),s);
            }
        }catch(Exception e){d.toast("Offline tempos unavailable");}
    }
    // Only the native chrome depends on the theme. Keep the live chart and draft intact.
    void styleChanged(){
        if(shell==null)return;
        query=search.getText().toString();
        if(web!=null)shell.removeView(web);
        shell=null;
        // Rebuild now so callbacks always have a current search field and adapter.
        create();
        if(web!=null)shell.addView(web,new LinearLayout.LayoutParams(MATCH,0,1));
    }
    void open(){
        if(shell==null)create();
        window.show();
        if(web!=null)web.onResume();
        switchTo(browser);
        syncTempo();
    }
    void syncTempo(){
        if(tempo==null)return;
        boolean playing=d.engine.mode==Engine.Mode.CLICK;
        tempo.setText(d.getString(R.string.transport,playing?"■":"▶",d.engine.bpm));
        tempo.setContentDescription(playing?"Stop metronome":"Play metronome");
    }
    private void create(){
        if(catalog.isEmpty())offline();shell=d.column();shell.setBackgroundColor(d.BG);
        window=new Dialog(d,android.R.style.Theme_Material_NoActionBar);
        LinearLayout bar=d.row();
        d.expand(bar,d.button("‹ Songs",d.BG,window::dismiss));
        mode=d.button("",d.BG,()->switchTo(!browser));
        d.expand(bar,mode,1.3f);
        tempo=d.button("",d.BG,d::click);
        d.expand(bar,tempo);
        Button reload=d.button("↻",d.BG,()->{if(browser){if(web!=null)web.reload();}else refresh();});
        reload.setContentDescription("Refresh");bar.addView(reload);shell.addView(bar);
        shell.setOnApplyWindowInsetsListener((v,i)->{
            if(android.os.Build.VERSION.SDK_INT>=30){
                int types=WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime();
                android.graphics.Insets a=i.getInsets(types);
                v.setPadding(a.left,a.top,a.right,a.bottom);
                bar.setVisibility(i.isVisible(WindowInsets.Type.ime())?View.GONE:View.VISIBLE);
            }
            return i;
        });
        window.setContentView(shell);
        Window w=window.getWindow();
        if(android.os.Build.VERSION.SDK_INT>=30)w.setDecorFitsSystemWindows(false);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        window.setOnDismissListener(x->{
            if(!destroyed&&web!=null){pauseWeb();web.onPause();}
        });
        try{mobileScript=read(d.getAssets().open("compact-grid.js"));}
        catch(IOException ignored){d.toast("Compact grid unavailable");}
        LinearLayout nativePanel=d.column();d.pad(nativePanel,14,0);
        search=d.field("Find artist, song or version",false);
        search.setText(query);nativePanel.addView(search);
        status=d.text("",13,d.MUTED,false);d.pad(status,1,7);nativePanel.addView(status);
        ListView results=new ListView(d);results.setDivider(new android.graphics.drawable.ColorDrawable(d.LINE));results.setDividerHeight(1);
        adapter=new BaseAdapter(){
            public int getCount(){return filtered.size();}
            public Object getItem(int i){return filtered.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View recycled,ViewGroup parent){
                Song song=filtered.get(i);
                LinearLayout row;
                if(recycled==null){
                    row=d.row();d.pad(row,3,13);
                    LinearLayout desc=d.column();desc.addView(d.text("",17,d.TEXT,true));desc.addView(d.text("",13,d.MUTED,false));
                    d.expand(row,desc);row.addView(d.button("",d.BG,()->{}));
                }else row=(LinearLayout)recycled;
                LinearLayout desc=(LinearLayout)row.getChildAt(0);
                ((TextView)desc.getChildAt(0)).setText(song.title);
                ((TextView)desc.getChildAt(1)).setText(d.getString(R.string.song_details,song.artist,song.label.isEmpty()?"":" · "+song.label,song.bpm>0?"\n"+song.source:""));
                Button bpm=(Button)row.getChildAt(1);
                bpm.setTextColor(d.modern?d.BRASS:d.TEXT);bpm.setTypeface(android.graphics.Typeface.MONOSPACE);bpm.setTextSize(14);bpm.setText(song.bpm==0?"View":song.bpm+" BPM");
                bpm.setOnClickListener(v->{if(song.bpm>0)apply(song);else chart(song);});
                row.setOnClickListener(v->{if(song.id.isEmpty())apply(song);else chart(song);});
                return row;
            }
        };
        results.setAdapter(adapter);nativePanel.addView(results,new LinearLayout.LayoutParams(MATCH,0,1));
        shell.addView(nativePanel,new LinearLayout.LayoutParams(MATCH,0,1));
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){filter();}
            public void afterTextChanged(Editable e){}
        });
    }
    private void apply(Song song){
        d.tempo(song.bpm);
        d.toast(song.title+" · "+song.bpm+" BPM");
    }
    @SuppressLint("SetJavaScriptEnabled")
    private void ensureWeb(){
        if(web!=null)return;
        web=new WebView(d);web.setBackgroundColor(d.BG);
        WebSettings settings=web.getSettings();
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setDomStorageEnabled(true);settings.setJavaScriptEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient(){
            public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                Uri u=r.getUrl();
                return !"https".equals(u.getScheme())||!"tabs.titor.dev".equals(u.getHost())||(u.getPort()!=-1&&u.getPort()!=443);
            }
            public void onPageStarted(WebView w,String url,Bitmap icon){
                request++;live.clear();filter();
            }
            public void onPageFinished(WebView w,String url){
                if(url.startsWith(SITE+"/")&&!destroyed)w.evaluateJavascript(mobileScript,null);
                CookieManager.getInstance().flush();if(!browser)refresh();
            }
            public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError error){
                if(r.isForMainFrame())d.toast("Cannot load charts. Offline tempos are under Tempos.");
            }
        });
        shell.addView(web,new LinearLayout.LayoutParams(MATCH,0,1));web.loadUrl(SITE+"/");
    }
    void switchTo(boolean browse){
        browser=browse;
        if(browser)ensureWeb();
        if(web!=null)web.setVisibility(browser?View.VISIBLE:View.GONE);
        shell.getChildAt(1).setVisibility(browser?View.GONE:View.VISIBLE);
        mode.setText(browser?R.string.show_bpms:R.string.show_charts);
        if(!browser)pauseWeb();
        if(!browser)refresh();
    }
    private void chart(Song song){
        if(!song.id.matches("[a-zA-Z0-9_-]{1,100}"))return;
        if(song.bpm>0)d.tempo(song.bpm);
        switchTo(true);
        web.loadUrl(SITE+"/?chart="+song.id+"#"+song.id);
    }
    private void filter(){
        String[] parts=fold(search.getText().toString().trim()).split("\\s+");filtered.clear();
        outer:for(Song s:live.isEmpty()?catalog.values():live){
            for(String part:parts)if(!s.index.contains(part))continue outer;
            filtered.add(s);
        }
        adapter.notifyDataSetChanged();
        status.setText(d.getString(live.isEmpty()?R.string.offline:R.string.versions,filtered.size()));
    }
    private void refresh(){
        final int tag=++request;
        String cookie=CookieManager.getInstance().getCookie(SITE+"/");
        if(cookie==null||cookie.isEmpty()){live.clear();filter();return;}
        filter();
        CompletableFuture.runAsync(()->{
            ArrayList<Song> rows=new ArrayList<>();
            HttpsURLConnection conn=null;
            try{
                conn=(HttpsURLConnection)new URL(SITE+"/api/songs").openConnection();
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(8000);conn.setReadTimeout(10000);
                conn.setUseCaches(false);conn.setRequestProperty("Cookie",cookie);
                if(conn.getResponseCode()!=200)throw new IOException();
                JSONArray data=new JSONArray(read(conn.getInputStream()));
                for(int i=0;i<data.length();i++){
                    JSONObject r=data.getJSONObject(i);
                    String a=r.getString("artist"),t=r.getString("title");
                    Song match=catalog.get(key(a,t));
                    rows.add(new Song(a,t,r.getString("label"),r.getString("id"),match==null?0:match.bpm,match==null?"":match.source));
                }
            }catch(Exception e){rows.clear();}
            finally{if(conn!=null)conn.disconnect();}
            d.ui.post(()->{if(!destroyed&&request==tag){live.clear();live.addAll(rows);filter();}});
        });
    }
    private void pauseWeb(){
        if(web!=null)web.evaluateJavascript("(()=>{if(typeof stopPreview==='function')stopPreview();if(typeof player!=='undefined')player.stop()})()",null);
    }
    void destroy(){
        if(window!=null&&window.isShowing())window.dismiss();
        destroyed=true;
        if(web!=null){shell.removeView(web);web.destroy();}
    }
}
