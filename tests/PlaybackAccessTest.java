package cn.family.cinema;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import static cn.family.cinema.StateTest.*;
import static cn.family.cinema.PlaybackAccess.Failure;

public class PlaybackAccessTest {
    static final class Reply extends HttpURLConnection {
        private final int status;
        private final long bytes;
        boolean closed;
        Reply(int code,long size)throws Exception{super(new URL("http://127.0.0.1/fixture"));status=code;bytes=size;}
        public void connect(){}
        public boolean usingProxy(){return false;}
        public void disconnect(){closed=true;}
        public int getResponseCode()throws IOException{
            if(status<0)throw new ConnectException("fixture");
            return status;
        }
        public long getContentLengthLong(){return bytes;}
        public InputStream getInputStream(){throw new AssertionError("preflight cannot download a body");}
    }
    static void confirm(int code,long size,Failure want)throws Exception{
        Reply reply=new Reply(code,size);
        check(PlaybackAccess.inspect(reply)==want,"unexpected HTTP result "+code);
        check(reply.closed&&!reply.getUseCaches(),"always release uncached check");
        check(reply.getConnectTimeout()+reply.getReadTimeout()<=PlaybackAccess.CHECK_MS,"bounded network checks");
    }
    static void shelf()throws Exception{
        File dir=Files.createTempDirectory("availability-test").toFile();
        JSONObject mac=new JSONObject().put("source","mac").put("id","one").put("title","第一集")
                .put("uri","").put("durationMs",30000).put("macPath","动画/第一集.mp4").put("streamPath","/stream/example/one");
        JSONObject config=new JSONObject().put("password","test-only").put("rulesSet",true)
                .put("daily",120).put("single",60).put("start","00:00").put("end","23:59")
                .put("items",new JSONArray().put(mac)).put("favorites",new JSONArray().put("one"));
        config.put("schedule",FamilySchedule.validate(FamilyPlanningTest.week(new JSONArray().put(FamilyPlanningTest.row("00:00","24:00",90)))));
        write(dir,config);State state=open(dir);
        check(PlaybackAccess.check(state.item("one"))==Failure.UNPAIRED,"missing server is not a USB error");
        check(state.shelfResult("picks").emptyReason.contains("检查服务器"),"informative empty picks");
        check(state.shelfResult("favorites").cards.length()==1,"favorites stay visible offline");
        state.lock(true);
        check(!state.shelfResult("picks").emptyReason.contains("服务器"),"parent's block takes priority");
        state.lock(false);
        String key=OfflineCopies.key(mac);
        File root=new File(dir,"offline-v1");root.mkdirs();
        File video=new File(root,key+".video");Files.write(video.toPath(),new byte[]{1,2,3});
        JSONObject manifest=new JSONObject().put("key",key).put("size",video.length()).put("modified",video.lastModified());
        Files.writeString(new File(root,key+".json").toPath(),manifest.toString());
        JSONObject local=state.item("one");
        check(!PlaybackAccess.needsServer(local)&&local.optBoolean("available")&&PlaybackAccess.check(local)==null,"offline copy usable with no pairing");
        check(state.shelfResult("picks").cards.length()==1&&state.shelfResult("picks").emptyReason.isEmpty(),"available offline picks");
        Files.write(video.toPath(),new byte[]{1});
        check(PlaybackAccess.needsServer(state.item("one")),"stale offline copy is not trusted");
    }
    public static void main(String[] args)throws Exception{
        confirm(200,3,null);confirm(200,-1,null);confirm(206,103,null);confirm(200,0,Failure.EMPTY);
        confirm(-1,0,Failure.OFFLINE);confirm(401,0,Failure.DENIED);confirm(403,0,Failure.DENIED);
        confirm(404,0,Failure.MISSING);confirm(410,0,Failure.MISSING);confirm(503,0,Failure.BUSY);
        confirm(504,0,Failure.TIMEOUT);confirm(302,0,Failure.BUSY);
        confirm(405,0,null);confirm(501,0,null);
        for(String t:new String[]{"phone","local","link",""}){
            JSONObject other=new JSONObject().put("source",t).put("uri","https://example.invalid/movie");
            check(!PlaybackAccess.needsServer(other)&&PlaybackAccess.check(other)==null,"no preflight on "+t);
        }
        PlaybackAccess.Watchdog watch=new PlaybackAccess.Watchdog(0);
        check(!watch.expired(11999,false,false,0)&&watch.expired(12000,false,false,0),"preparation timeout");
        watch.reset(12000,0);
        check(!watch.expired(16000,true,false,4000),"normal play");
        check(!watch.expired(75000,true,true,4000),"pause and announcement excluded");
        check(!watch.expired(89999,true,false,4000)&&watch.expired(90000,true,false,4000),"stalled after resume");
        check(!watch.expired(91000,true,false,1200),"seek resets progress check");
        shelf();
        System.out.println("Playback access: HTTP outcomes, deadline, suspended playback, unavailable shelves and valid offline copies passed");
    }
}
