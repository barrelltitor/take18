package dev.titor.toolkit;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import java.io.IOException;

/** Downloads are user initiated. Android owns the transfer and any later install. */
final class ApkDownload {
    enum Result { STARTED, EXISTING, BROWSER }
    private ApkDownload(){}

    static Result request(Context context,SharedPreferences prefs,String version){
        if(Build.VERSION.SDK_INT<29)return Result.BROWSER;
        DownloadManager manager=context.getSystemService(DownloadManager.class);
        if(manager==null)return Result.BROWSER;
        try{
            if(version.equals(prefs.getString("downloadVersion",""))){
                long id=prefs.getLong("downloadId",-1);
                try(Cursor row=manager.query(new DownloadManager.Query().setFilterById(id))){
                    if(row!=null&&row.moveToFirst()){
                        int status=row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                        if(status==DownloadManager.STATUS_FAILED)return Result.BROWSER;
                        if(status!=DownloadManager.STATUS_SUCCESSFUL)return Result.EXISTING;
                        try(var file=manager.openDownloadedFile(id)){
                            if(file!=null)return Result.EXISTING;
                        }catch(IOException removed){/* The user deleted their copy. */}
                    }
                }
            }
            String name="Take18-"+version+".apk";
            DownloadManager.Request request=new DownloadManager.Request(Uri.parse(Take18Release.apk(version)))
                .setTitle(name)
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,name);
            long id=manager.enqueue(request);
            if(id<0)return Result.BROWSER;
            prefs.edit().putString("downloadVersion",version).putLong("downloadId",id).apply();
            return Result.STARTED;
        }catch(IllegalArgumentException|IllegalStateException|SecurityException|UnsupportedOperationException unavailable){
            return Result.BROWSER;
        }
    }
}
