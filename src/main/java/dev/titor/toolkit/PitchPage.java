package dev.titor.toolkit;

import android.net.Uri;
import android.webkit.*;
import android.view.ViewGroup;
import static dev.titor.toolkit.Desk.*;

final class PitchPage {
    private static final String HOME="https://ptrace.titor.dev/";
    private final Desk desk;
    private final WebView web;
    private PermissionRequest pending;
    private boolean closed;

    PitchPage(Desk owner){
        desk=owner;
        web=new WebView(owner);
    }
    static boolean trusted(Uri u){
        return u!=null&&"https".equals(u.getScheme())&&"ptrace.titor.dev".equals(u.getHost())
            &&(u.getPort()==-1||u.getPort()==443)&&u.getUserInfo()==null;
    }
    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    void open(){
        desk.stage.addView(web,MATCH,MATCH);
        web.setBackgroundColor(desk.BG);
        WebSettings settings=web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setDomStorageEnabled(true);
        settings.setJavaScriptEnabled(true);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                return !trusted(r.getUrl());
            }
            @Override public void onPageStarted(WebView w,String url,android.graphics.Bitmap icon){
                deny();
                if(!trusted(Uri.parse(url)))w.stopLoading();
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onPermissionRequest(PermissionRequest request){
                if(closed||!trusted(request.getOrigin())||web.getUrl()==null||!trusted(Uri.parse(web.getUrl()))
                    ||!java.util.Arrays.asList(request.getResources()).contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)){
                    request.deny();return;
                }
                deny();pending=request;
                desk.microphone(()->{
                    if(!closed&&pending==request){
                        pending=null;request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                    }
                });
            }
            @Override public void onPermissionRequestCanceled(PermissionRequest request){
                if(pending==request)pending=null;
            }
        });
        web.loadUrl(HOME);
    }
    void reload(){deny();web.loadUrl(HOME);}
    void deny(){if(pending!=null){pending.deny();pending=null;}}
    void close(){
        if(closed)return;
        closed=true;deny();
        if(web.getParent() instanceof ViewGroup parent)parent.removeView(web);
        web.stopLoading();web.destroy();
        if(desk.pitchPage==this)desk.pitchPage=null;
    }
}
