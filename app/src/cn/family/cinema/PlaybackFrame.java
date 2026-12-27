package cn.family.cinema;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import java.io.File;
import java.util.Collections;
import org.json.JSONObject;

/** A request bound to the foreground movie. No URL, path or time is taken from the phone. */
final class PlaybackFrame {
    private final State state;
    private final String id,request,playingUri;
    final long positionMs,sourceMs;
    PlaybackFrame(State state,JSONObject movie,String request,int relative,int actual)throws Exception{
        this.state=state;this.request=request;
        id=movie.getString("id");playingUri=movie.getString("uri");
        int duration=VirtualEpisodes.length(movie,actual);
        positionMs=Math.max(0,duration>0?Math.min(relative,duration-1):relative);
        sourceMs=VirtualEpisodes.start(movie)+positionMs;
    }
    private boolean valid()throws Exception{return state.controls(id,request)&&state.approved(id);}
    Bitmap decode()throws Exception{
        if(!valid())throw new IllegalArgumentException("节目已切换");
        JSONObject e=state.item(id);
        if(e==null||!e.optBoolean("available",true)||!playingUri.equals(e.optString("uri")))
            throw new IllegalArgumentException("节目已切换");
        MediaMetadataRetriever reader=new MediaMetadataRetriever();
        try{
            String type=e.optString("source");
            if(playingUri.startsWith("/")){
                File f=e.optBoolean("offline")?OfflineCopies.ready(state.filesDir(),e):
                    "phone".equals(type)?state.phoneFile(e):"local".equals(type)?LocalFiles.device().resolve(e):State.allowedFile(playingUri);
                if(f==null||!f.isFile()||!f.canRead()||!playingUri.equals(f.getPath()))throw new IllegalArgumentException("本机视频不可用");
                reader.setDataSource(f.getPath());
            }else if("mac".equals(type)&&e.optString("streamPath").startsWith("/stream/")&&
                playingUri.equals(MacLibrary.address(state.macAddress())+e.getString("streamPath"))){
                // Read the currently authorized Range stream, without creating a computer-side preview cache.
                reader.setDataSource(playingUri,Collections.emptyMap());
            }else{
                // Do not initiate another request to an arbitrary external URL.
                throw new IllegalArgumentException("此片源不支持提取缩略图");
            }
            if(!valid())throw new IllegalArgumentException("节目已切换");
            Bitmap b=reader.getScaledFrameAtTime(sourceMs*1000L,MediaMetadataRetriever.OPTION_CLOSEST,320,180);
            if(b==null)throw new IllegalArgumentException("视频暂时无法提取缩略图");
            return b;
        }finally{reader.release();}
    }
}
