package cn.family.cinema;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static cn.family.cinema.StateTest.*;

/** Real private-state persistence with only the LAN response substituted. */
public class SeriesDiscoveryTest {
    private static JSONObject result(String title,int image)throws Exception{
        return new JSONObject().put("metadataVersion",2).put("matchStatus","matched")
                .put("matched",true).put("title",title).put("summary","日常生活里的小游戏。")
                .put("artSource","节目官网横图").put("artUrl","https://www.bluey.tv/").put("wide",true)
                .put("posterBase64",Base64.getEncoder().encodeToString(SeriesCoverTest.jpg(image)));
    }
    private static JSONObject add(File dir,String folder,String source)throws Exception{
        JSONObject data=read(dir),item=new JSONObject().put("source",source).put("title","第一集").put("id",UUID.randomUUID().toString())
                .put("durationMs",180000).put("uri","").put("macPath",folder+"/Season 1/episode.mp4");
        if("phone".equals(source))item.put("album",folder).put("uri","/private/test-only.mp4").remove("macPath");
        if("local".equals(source)){item.remove("macPath");item.put("uri","/storage/123/private/"+folder+"/episode.mp4");}
        data.put("macLibrary",new JSONObject().put("address","http://192.168.50.12:8766").put("token","abc").put("label","fixture"));
        data.getJSONArray("items").put(item);write(dir,data);return item;
    }
    private static State setup(File dir)throws Exception{
        FamilyRestTest.fixture(dir);
        add(dir,"旧系列","mac");
        State s=open(dir);
        check(!s.expandedMetadataEnabled(),"default off");
        s.onlineMetadataSettings(true);check(!s.expandedMetadataEnabled(),"legacy setting never expands");
        deny(()->s.previewProgramme(new JSONObject().put("title","Bluey")));
        s.onlineMetadataSettings(true,true);
        check(!s.needsMetadata(s.series().getJSONObject(1)),"existing uncurated family entries excluded");
        return s;
    }
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("kuku-discovery").toFile();
        State base=setup(dir);String protectedSeries=base.series().getJSONObject(1).toString();
        JSONObject newItem=add(dir,"Bluey","mac");
        String key=SeriesCatalog.key(newItem),id=newItem.getString("id");
        State s=open(dir);String before=s.rawItems().toString();
        s.toggleSaved("favorites",id);
        SeriesDiscovery worker=new SeriesDiscovery(s);AtomicInteger calls=new AtomicInteger();
        s.programmeClient=(mac,request)->{
            check(request.optBoolean("online")&&request.optBoolean("expanded"),"both permissions");
            check(request.getString("path").equals(newItem.getString("macPath"))&&!request.has("query"),"LAN identifies current folder");
            calls.incrementAndGet();return result("布鲁伊",3);
        };
        worker.step(1);check(calls.get()==0,"no attempts offline");
        s.macOnline=true;s.watch.begin(newItem,"动画",0,180000);worker.step(2);
        check(calls.get()==0,"no attempts during playback");s.watch.finish("back",0);
        worker.step(3);worker.step(4);worker.step(5);
        check(calls.get()==1,"only one lookup for the new series");
        check(s.series().getJSONObject(1).toString().equals(protectedSeries),"old series byte-identical");
        check(s.seriesByKey(key).optBoolean("wide")&&!s.seriesByKey(key).optBoolean("curated"),"automatic wide cover");
        check(s.poster(key).equals(s.featuredPoster(key))&&Arrays.equals(SeriesCoverTest.jpg(3),Files.readAllBytes(s.poster(key).toPath())),"automatic bytes");
        State fresh=open(dir);
        check(fresh.poster(key).isFile()&&!fresh.needsMetadata(fresh.seriesByKey(key)),"persistent match");
        check(fresh.shelf("favorites").getJSONObject(0).optString("summary").contains("小游戏"),"kids card synopsis");
        s.programmeClient=(mac,q)->result(q.optString("query"),5).put("sourceUrl","https://www.bluey.tv@other.example/");
        long rev=s.catalogRevision();File first=s.poster(key);
        JSONObject preview=s.previewProgramme(new JSONObject().put("title","小蓝").put("key",key));
        check(preview.optString("sourceUrl").isEmpty()&&preview.has("posterBase64"),"credit host validation");
        check(first.equals(s.poster(key))&&s.catalogRevision()==rev,"preview has no writes");
        JSONObject input=new JSONObject().put("key",key).put("ticket",preview.getString("ticket"));
        s.acceptProgramme(input);deny(()->s.acceptProgramme(input));
        check(!first.isFile()&&s.seriesByKey(key).getString("title").equals("小蓝"),"ticket can only be applied once");
        JSONObject stale=s.previewProgramme(new JSONObject().put("title","Bluey").put("key",key));
        File second=s.poster(key);
        SeriesCoverTest.apply(s,SeriesCoverTest.request(s,key,SeriesCoverTest.jpg(8)));
        check(!s.poster(key).equals(second)&&second.exists(),"manual cover wins");
        deny(()->s.acceptProgramme(stale.put("key",key)));
        deny(()->s.previewProgramme(new JSONObject().put("title","title").put("key",key)));
        SeriesCoverTest.apply(s,SeriesCoverTest.request(s,key,null));
        check(s.poster(key).equals(second),"manual restoration exposes matched poster");
        deny(()->s.restoreProgramme(new JSONObject().put("key",key).put("revision",rev)));
        s.restoreProgramme(new JSONObject().put("key",key).put("revision",s.catalogRevision()));
        check(!second.exists()&&s.poster(key)==null&&!s.needsMetadata(s.seriesByKey(key)),"restore and suppress automatic retry");
        check(before.equals(s.rawItems().toString())&&id.equals(s.list("favorites").optString(0)),"episodes and saved lists unchanged");
        deny(()->s.previewProgramme(new JSONObject().put("title","/private/Bluey")));
        s.onlineMetadataSettings(false,true);check(!s.expandedMetadataEnabled(),"base off also disables expanded");
        worker.close();
        transientAndLocal();cancellation();badPoster();queueOne();
        System.out.println("Programme discovery: opt-in, existing series, idle queue, restart, preview, rollback, race, images and credits passed");
    }
    private static void queueOne()throws Exception{
        File dir=Files.createTempDirectory("kuku-programme-queue").toFile();State state=setup(dir);
        String key=state.series().getJSONObject(1).getString("key");state.macOnline=true;
        state.programmeClient=(m,q)->result("自动识别",7);
        SeriesDiscovery worker=new SeriesDiscovery(state);worker.step(1);check(state.poster(key)==null,"no retrospective query");
        JSONObject request=new JSONObject().put("key",key).put("revision",state.catalogRevision());
        deny(()->state.queueProgramme(new JSONObject().put("key",key).put("revision",0)));
        state.queueProgramme(request);worker.step(2);
        check(state.seriesByKey(key).optBoolean("wide")&&state.poster(key).exists(),"explicit opt-in for one existing folder");
        deny(()->state.queueProgramme(request.put("revision",state.catalogRevision())));worker.close();
    }
    private static void transientAndLocal()throws Exception{
        File dir=Files.createTempDirectory("kuku-programme-retry").toFile();setup(dir);
        String phone=SeriesCatalog.key(add(dir,"小蓝","phone")),usb=SeriesCatalog.key(add(dir,"蓝星","local"));
        State s=open(dir);s.macOnline=true;
        AtomicInteger called=new AtomicInteger();
        s.programmeClient=(mac,q)->{
            String name=q.getString("query");
            check(!q.has("path")&&!q.toString().contains("private")&&!q.has("uri"),"album / USB series name only");
            if(name.equals("小蓝")&&called.incrementAndGet()==1)return new JSONObject().put("metadataVersion",2).put("matchStatus","temporary").put("lookupUnavailable",true);
            return result(name,2);
        };
        SeriesDiscovery work=new SeriesDiscovery(s);
        work.step(10);work.step(20);work.step(30);work.step(59000);
        check(called.get()==1&&s.poster(phone)==null&&s.poster(usb)!=null,"backoff does not block unrelated titles");
        work.step(61000);check(s.poster(phone)!=null&&called.get()==2,"recovery");
        s.editSeries(new JSONObject().put("key",phone).put("title","自己的片名").put("summary","自己的简介"));
        JSONObject r=s.previewProgramme(new JSONObject().put("title","Bluey").put("key",phone));
        s.acceptProgramme(r.put("key",phone));
        check(s.seriesByKey(phone).getString("summary").equals("自己的简介")&&!s.seriesByKey(phone).has("coverTitle"),"manual words win");
        work.close();
    }
    private static void cancellation()throws Exception{
        for(boolean edit:new boolean[]{true,false}){
            File dir=Files.createTempDirectory("kuku-programme-race").toFile();setup(dir);
            String key=SeriesCatalog.key(add(dir,"Test","mac"));State s=open(dir);s.macOnline=true;
            CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1);
            s.programmeClient=(mac,q)->{started.countDown();check(release.await(5,TimeUnit.SECONDS),"network never holds the state lock");return result("stale",3);};
            SeriesDiscovery worker=new SeriesDiscovery(s);ExecutorService executor=Executors.newSingleThreadExecutor();
            try{
                Future<?> task=executor.submit(()->{worker.step(1);return null;});
                check(started.await(3,TimeUnit.SECONDS),"lookup started");
                if(edit)s.editSeries(new JSONObject().put("key",key).put("title","家长姓名牌").put("summary","家长填写"));
                else{s.onlineMetadataSettings(false,false);s.onlineMetadataSettings(true,true);}
                release.countDown();task.get(5,TimeUnit.SECONDS);
                check(s.poster(key)==null&&!s.seriesByKey(key).has("matchStatus"),"result ignored after opt-out or manual edit");
            }finally{release.countDown();worker.close();executor.shutdownNow();}
        }
    }
    private static void badPoster()throws Exception{
        File dir=Files.createTempDirectory("kuku-programme-failed").toFile();setup(dir);
        String key=SeriesCatalog.key(add(dir,"Test","mac"));State s=open(dir);
        s.programmeClient=(m,q)->new JSONObject().put("title","legacy");
        deny(()->s.discoverProgramme(key));
        s.programmeClient=(m,q)->result("sample",1).put("posterBase64","aGVsbG8=");
        deny(()->s.discoverProgramme(key));
        s.programmeClient=(m,q)->result("sample",1);File failed=new File(dir,"family.json.new");
        check(failed.mkdir(),"simulate broken store");
        try{deny(()->s.discoverProgramme(key));}finally{check(failed.delete(),"clean store");}
        check(s.poster(key)==null&&new File(dir,"posters/automatic").listFiles().length==0,"failed write rolls back image");
    }
}
