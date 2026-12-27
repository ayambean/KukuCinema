package cn.family.cinema;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
import static cn.family.cinema.StateTest.*;

public class FamilyRecoveryTest {
    static final String PHRASE="treehouse-backup-123";
    static JSONObject action(String name,String ticket)throws Exception{return new JSONObject().put("action",name).put("ticket",ticket);}
    static void restore()throws Exception{
        File dir=Files.createTempDirectory("family-backup-old").toFile();
        State old=FamilyRestTest.fixture(dir);
        old.add(new JSONObject().put("title","第二集").put("uri","https://example.test/2.mp4"));
        old.childSettings(new JSONObject().put("fixedNumbers",true));
        JSONObject data=read(dir);
        JSONArray entries=data.getJSONArray("items");
        JSONObject e=entries.getJSONObject(0);
        e.put("durationMs",600000);String title=e.getString("title");
        String movie=entries.getJSONObject(1).getString("id");
        entries.getJSONObject(1).put("source","mac").put("macPath","folder/story.mp4").put("uri","http://192.168.0.8:8000/stream/private").put("streamPath","/stream/private");
        data.put("macLibrary",new JSONObject().put("address","http://192.168.0.8:8000").put("token","test-secret-token"));
        write(dir,data);State s=open(dir);
        String id=e.getString("id");JSONArray cuts=new JSONArray().put(new JSONObject().put("startMs",0)).put(new JSONObject().put("startMs",300000));
        s.changeParts(s.partInfo(id).put("id",id).put("cuts",cuts));
        JSONObject first=s.rawItems().getJSONObject(0),second=s.rawItems().getJSONObject(1);
        String part=second.getString("id");
        s.watch.begin(first,"故事",0,300000);s.watch.finish("completed",300000);
        s.watch.begin(second,"故事",75000,300000);s.watch.finish("back",75000);
        s.toggleSaved("favorites",part);
        s.scheduleSettings(FamilyPlanningTest.policy("fit"));
        s.grantToday("five");
        s.saveLists(s.lists().put("tonight",new JSONArray().put(part)).put("finalId",part));
        byte[] file=s.exportFamily(PHRASE);
        deny(()->s.exportFamily("short"));
        deny(()->FamilyArchive.unpack(file,PHRASE+"typo",dir));
        byte[] damaged=file.clone();damaged[damaged.length-2]^=1;
        deny(()->FamilyArchive.unpack(damaged,PHRASE,dir));
        FamilyArchive.Plan p=FamilyArchive.unpack(file,PHRASE,dir);
        check(p.points.size()==2&&p.items.length()==3&&p.computers==1,"portable count");
        check(!p.config.has("password")&&!p.config.has("macLibrary")&&!p.config.has("tonight")&&!p.config.has("bonus")
            &&!p.items.toString().contains("/stream/private"),"no credentials or transient grants");
        File dest=Files.createTempDirectory("family-backup-new").toFile();
        State fresh=FamilyRestTest.fixture(dest);
        String current=fresh.rawItems().getJSONObject(0).getString("id");
        fresh.reserve(current,5000);
        fresh.watch.begin(fresh.item(current),"旧故事",10000,100000);fresh.watch.finish("back",10000);
        String password=read(dest).getString("password");
        fresh.lock(true);long revision=fresh.revision;
        deny(()->fresh.restoreFamily(p,revision-1,fresh.watch.clearRevision()));
        check(fresh.approved(current)&&fresh.watch.point(current)!=null,"refuse stale preview without writes");
        fresh.restoreFamily(p,revision,fresh.watch.clearRevision());
        State migrated=open(dest);JSONObject info=migrated.snapshot();
        check(info.getBoolean("locked")&&info.getLong("usedMs")==5000&&password.equals(read(dest).getString("password")),"local safeguards preserved");
        check(info.optString("fitMode").equals("fit")&&info.getInt("bonusMinutes")==0&&migrated.list("tonight").length()==0,"settings restored without bonus");
        check(migrated.item(movie).optString("uri").isEmpty()&&!migrated.item(movie).optBoolean("available",true),"no signed URL copied");
        check(migrated.watch.point(current)==null&&migrated.watch.point(part).getLong("positionMs")==75000&&migrated.watch.point(first.getString("id")).getBoolean("completed"),"generation switch");
        check(migrated.list("favorites").getString(0).equals(part)&&migrated.item(part).getString("originalTitle").equals(title)
            &&migrated.item(part).getInt("storyNumber")==second.getInt("storyNumber"),"favorite, stable numbering and chapters");
        check(migrated.watch.report(0,Long.MAX_VALUE,0,10).getInt("total")==1,"preserve local logs");
        JSONObject invalid=read(dir);invalid.getJSONArray("items").getJSONObject(0).put("uri","file:///private/restricted.mp4");
        byte[] bad=FamilyArchive.pack(invalid,Collections.emptyMap(),PHRASE);
        deny(()->FamilyArchive.unpack(bad,PHRASE,dest));
        BackupExchange api=new BackupExchange(migrated);
        String session="fixture-session";
        JSONObject begin=action("import","").put("size",file.length).put("password","test-only-password");
        String ticket=api.handle(session,begin).getString("ticket");
        JSONObject write=action("write",ticket).put("data",Base64.getEncoder().encodeToString(file)).put("offset",0);
        deny(()->api.handle("wrong",write));deny(()->api.handle(session,action("preview",ticket).put("phrase",PHRASE)));
        api.handle(session,write);deny(()->api.handle(session,write));
        api.handle(session,action("preview",ticket).put("phrase",PHRASE));
        JSONObject apply=action("apply",ticket).put("password","test-only-password");
        deny(()->api.handle(session,apply));api.handle(session,apply.put("confirmed",true));deny(()->api.handle(session,apply));
        check(open(dest).watch.point(part).optLong("positionMs")==75000,"session-bound import");
    }
    static void health()throws Exception{
        File dir=Files.createTempDirectory("family-health").toFile();
        State s=FamilyRestTest.fixture(dir);
        File volume=new File(dir,"USB");File folder=new File(volume,"series");folder.mkdirs();
        LocalFiles storage=new LocalFiles(Arrays.asList(new LocalFiles.Root("usb","测试设备",volume)));
        JSONArray candidates=new JSONArray();
        for(String name:new String[]{"第1集","第3集"}){
            File f=new File(folder,name+".mp4");Files.write(f.toPath(),new byte[50000]);
            candidates.put(storage.describe(f).put("title",name).put("durationMs",250000));
        }
        s.addLocal(candidates,storage);JSONObject old=s.rawItems().getJSONObject(1);String id=old.getString("id");
        String key=SeriesCatalog.key(old);
        s.watch.begin(old,"动画",13000,250000);s.watch.finish("back",13000);s.toggleSaved("favorites",id);
        File target=new File(volume,"moved.mp4");Files.move(new File(folder,"第1集.mp4").toPath(),target.toPath());
        File other=new File(volume,"wrong.mp4");Files.write(other.toPath(),new byte[2]);
        JSONObject input=new JSONObject().put("id",id).put("revision",s.catalogRevision()).put("path",target.getPath());
        check(s.repair(input,storage).getLong("size")==50000&&s.rawItems().getJSONObject(1)==old,"preview does not write");
        deny(()->s.repair(input.put("path",other.getPath()).put("confirm",true),storage));
        s.repair(input.put("path",target.getPath()),storage);
        deny(()->s.repair(input,storage));
        State reload=open(dir);
        JSONObject updated=reload.rawItems().getJSONObject(1);
        check(SeriesCatalog.key(updated).equals(key)&&updated.getString("localPath").equals("moved.mp4")&&
            reload.list("favorites").getString(0).equals(id)&&reload.watch.point(id).getLong("positionMs")==13000,"relink retains identity");
        check(LibraryAudit.fingerprint(target,null,50000).equals(LibraryAudit.fingerprint(new File(folder,"第3集.mp4"),null,50000)),"same-size sampled match");
        LibraryAudit audit=new LibraryAudit(reload,item->"");
        try{
            audit.start(false,false);long deadline=System.nanoTime()+5000000000L;
            while(audit.status(0).getBoolean("busy")&&System.nanoTime()<deadline)Thread.sleep(10);
            JSONObject status=audit.status(0);String issues=status.getJSONArray("issues").toString();
            check(!status.getBoolean("busy")&&issues.contains("gap")&&issues.contains("missing"),"gap and detached volume reported");
            check(reload.rawItems().length()==3&&target.isFile(),"no destructive repair");
        }finally{audit.close();}
    }
    public static void main(String[] args)throws Exception{
        restore();health();System.out.println("Portable family restore and audit: tamper, preview, session, rollback, quota, original identity, offline device, and episode gaps passed");
    }
}
