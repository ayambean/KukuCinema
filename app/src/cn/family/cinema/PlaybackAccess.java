package cn.family.cinema;

import java.io.IOException;
import java.net.HttpURLConnection;
import org.json.JSONObject;

/** Opening a title must not depend on a cached /health result or allocate viewing time while checking it. */
final class PlaybackAccess {
    static final int CHECK_MS=3500, OPEN_MS=12000, STALL_MS=15000;
    enum Failure {
        OFFLINE("当前无可用片源","服务器未连接。请检查服务器是否开机、片库服务是否启动，并确认电视和电脑在同一网络。"),
        UNPAIRED("当前无可用片源","请在家长管理中连接片库服务器，再试一次。"),
        MISSING("这一集暂时不可用","服务器上找不到这集视频。请检查文件是否已移动或改名，也可以先选别的节目。"),
        DENIED("无法读取这一集","请在家长管理中检查服务器配对和视频访问权限。"),
        EMPTY("视频文件不可用","服务器上的文件没有可播放的内容，请检查原文件是否完整。"),
        BUSY("服务器暂时不可用","请检查服务器上的片库服务，稍后重试。"),
        CHANGED("片源已更新","服务器地址或节目资料刚刚发生变化，请重试。"),
        TIMEOUT("播放连接超时","当前无法播放这一集。请检查服务器和网络连接，恢复后可重试。"),
        STREAM("这一集暂时无法播放","请检查服务器连接和视频格式，或返回选择其他节目。");

        final String title,detail;
        Failure(String title,String detail){this.title=title;this.detail=detail;}
    }
    interface Probe { Failure check(JSONObject item) throws Exception; }

    static boolean needsServer(JSONObject item){
        return item!=null&&"mac".equals(item.optString("source"))
                &&!(item.optBoolean("offline")&&item.optString("uri").startsWith("/"));
    }
    static boolean streamed(JSONObject item){
        String uri=item==null?"":item.optString("uri");
        return uri.startsWith("http://")||uri.startsWith("https://");
    }

    /** HEAD uses exactly the signed path that will play. Never probe an arbitrary URL added by a parent. */
    static Failure check(JSONObject item)throws Exception{
        if(!needsServer(item))return null;
        String uri=item.optString("uri"),path=item.optString("streamPath");
        if(!item.optBoolean("available",true)||path.isEmpty()||!uri.endsWith(path))return Failure.UNPAIRED;
        JSONObject source=new JSONObject().put("base",uri.substring(0,uri.length()-path.length())).put("streamPath",path);
        return inspect(OfflineCopies.open(source,true));
    }

    static Failure inspect(HttpURLConnection connection){
        try{
            connection.setUseCaches(false);
            connection.setConnectTimeout(1500);
            connection.setReadTimeout(1700);
            int code=connection.getResponseCode();
            if(code==401||code==403)return Failure.DENIED;
            if(code==404||code==410)return Failure.MISSING;
            if(code==408||code==504)return Failure.TIMEOUT;
            // Old compatible servers can reject HEAD while still serving GET.
            if(code==405||code==501)return null;
            if(code!=200&&code!=206)return Failure.BUSY;
            return connection.getContentLengthLong()==0?Failure.EMPTY:null;
        }catch(IOException offline){return Failure.OFFLINE;}
        finally{connection.disconnect();}
    }

    /** Called only for network playback. Pause, voice prompts and seeks have their own time semantics. */
    static final class Watchdog {
        private long lastAdvance;
        private int position;
        Watchdog(long now){lastAdvance=now;}
        void reset(long now,int at){lastAdvance=now;position=at;}
        boolean expired(long now,boolean prepared,boolean suspended,int at){
            if(suspended||at!=position){reset(now,at);return false;}
            return now-lastAdvance>=(prepared?STALL_MS:OPEN_MS);
        }
    }
    private PlaybackAccess(){}
}
