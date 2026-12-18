package dev.titor.toolkit;

import android.net.Uri;
import androidx.core.content.FileProvider;

public final class SharedFiles extends FileProvider {
    static final String MIX="application/vnd.titor.mtmix";
    @Override public String getType(Uri uri){
        String name=uri.getLastPathSegment();
        if(name!=null&&name.endsWith(".mtmix"))return MIX;
        if(name!=null&&name.endsWith(".m4a"))return "audio/mp4";
        return super.getType(uri);
    }
}
