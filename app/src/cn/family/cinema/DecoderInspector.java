package cn.family.cinema;

import android.media.*;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

/** Capability screening only. A matching Android decoder does not guarantee smooth playback. */
final class DecoderInspector {
    static String check(JSONObject item)throws Exception{
        MediaExtractor extractor=new MediaExtractor();
        try{
            String path=item.getString("uri");
            if(path.startsWith("/")){try(FileInputStream stream=new FileInputStream(path)){extractor.setDataSource(stream.getFD());}}
            else if("mac".equals(item.optString("source")))extractor.setDataSource(path,Collections.emptyMap());
            else return "未检查直链格式";
            MediaCodecList codecs=new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            boolean video=false,videoOk=false,audio=false,audioOk=false;String videoMime="",audioMime="";
            for(int i=0;i<extractor.getTrackCount();i++){
                MediaFormat f=extractor.getTrackFormat(i);String mime=f.getString(MediaFormat.KEY_MIME);
                if(mime==null)continue;
                if(mime.startsWith("video/")){video=true;videoMime=mime;videoOk|=codecs.findDecoderForFormat(f)!=null;}
                if(mime.startsWith("audio/")){audio=true;audioMime=mime;audioOk|=codecs.findDecoderForFormat(f)!=null;}
            }
            if(!video)return "未读到视频轨道，请手动试播";
            if(!videoOk)return "电视未找到匹配的视频解码器 · "+videoMime;
            if(audio&&!audioOk)return "声音可能无法播放 · "+audioMime;
            return "";
        }finally{extractor.release();}
    }
}
