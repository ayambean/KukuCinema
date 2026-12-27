package cn.family.cinema;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.lang.reflect.Constructor;
import java.net.*;
import java.nio.file.*;

/** Runs against an isolated Python source containing only temporary test fixtures. */
public class MacIntegrationTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static State open(File folder)throws Exception{Constructor<State> c=State.class.getDeclaredConstructor(Context.class);c.setAccessible(true);return c.newInstance(new Context(folder));}
    private static void movedAddress(File dir,String previous)throws Exception{
        JSONObject moved=new JSONObject(Files.readString(Path.of(previous)));
        File test=Files.createTempDirectory("cinema-moved-address").toFile();
        JSONObject config=StateTest.read(dir).put("items",new JSONArray());
        StateTest.write(test,config);
        State draft=open(test);draft.addMac(new JSONArray().put("搬家测试/第 1 集.mp4"));
        JSONObject d=StateTest.read(test),live=d.getJSONArray("items").getJSONObject(0);
        String id=live.getString("id"),old=java.util.UUID.randomUUID().toString();
        live.put("durationMs",60000);
        d.getJSONArray("items").put(new JSONObject(live.toString()).put("id",old).put("title","第 1 集【旧】")
            .put("macPath",moved.getString("path")).put("streamPath",moved.getString("streamPath")));
        StateTest.write(test,d);
        State linked=open(test);LibraryAudit scan=new LibraryAudit(linked,e->"");
        check(PlaybackAccess.check(linked.item(old))==PlaybackAccess.Failure.MISSING,"a moved file is different from an offline computer");
        check(PlaybackAccess.check(linked.item(id))==null,"working file is reachable even if the poll still says offline");
        try{
            scan.start(false,false);
            for(int i=0;i<200&&scan.status(0).getBoolean("busy");i++)Thread.sleep(50);
            JSONObject status=scan.status(0);
            check(status.getInt("foldable")==1&&status.getInt("scanned")==2&&status.getInt("count")==2,"404/200 and same number -> single candidate");
            JSONObject req=DuplicateLinksTest.request(false,linked.catalogRevision()).put("batch",status.getString("batch"));
            StateTest.deny(()->scan.review("a",new JSONObject(req.toString()).put("batch","stale")));
            JSONObject preview=scan.review("a",req),confirm=DuplicateLinksTest.apply(req,preview);
            check(preview.getJSONArray("rows").getJSONObject(0).getString("live").equals(id)&&linked.approved(old),"preview is read-only");
            StateTest.deny(()->scan.review("b",confirm));
            linked.toggleSaved("favorites",old);
            StateTest.deny(()->scan.review("a",confirm));linked.toggleSaved("favorites",old);
            check(scan.review("a",confirm).getInt("changed")==1&&linked.series().getJSONObject(0).getInt("count")==1,"apply authenticated selection");
            check(scan.status(0).getBoolean("stale"),"old result invalidated");
            StateTest.deny(()->scan.review("a",confirm));
            scan.start(false,false);
            for(int i=0;i<200&&scan.status(0).getBoolean("busy");i++)Thread.sleep(50);
            check(scan.status(0).getInt("scanned")==1&&scan.status(0).getInt("count")==0,"rescan omits folded originals");
            JSONObject undo=DuplicateLinksTest.request(true,linked.catalogRevision());
            scan.review("a",DuplicateLinksTest.apply(undo,scan.review("a",undo)));
            check(linked.approved(old)&&linked.approved(id),"undo preserves both approvals");
            System.out.println("Renamed file: signed 404 + live 200, parent review, list protection, fold, clean rescan, undo passed");
        }finally{scan.close();}
    }
    private static void interruptedServer(String base)throws Exception{
        InetAddress address=InetAddress.getByName(new URL(base).getHost());
        check(NetworkInterface.getByInetAddress(address)!=null,"test server must be local");
        JSONObject e=new JSONObject().put("source","mac").put("streamPath","/stream/test/demo.mp4");
        long started=System.nanoTime();
        try(ServerSocket noReply=new ServerSocket(0,1,address)){
            e.put("uri","http://"+address.getHostAddress()+":"+noReply.getLocalPort()+e.getString("streamPath"));
            check(PlaybackAccess.check(e)==PlaybackAccess.Failure.OFFLINE,"server accepts connections but never answers");
            noReply.setSoTimeout(2000);
            try(Socket request=noReply.accept()){
                request.setSoTimeout(1000);
                BufferedReader in=new BufferedReader(new InputStreamReader(request.getInputStream()));
                check("HEAD /stream/test/demo.mp4 HTTP/1.1".equals(in.readLine()),"read headers only");
            }
        }
        long wait=(System.nanoTime()-started)/1_000_000;
        check(wait<PlaybackAccess.CHECK_MS+500,"silent server cannot block indefinitely");
        check(PlaybackAccess.check(e)==PlaybackAccess.Failure.OFFLINE,"server has stopped");
        System.out.println("Stream HEAD: unresponsive in "+wait+" ms, stopped server rejected");
    }
    public static void main(String[] args)throws Exception{
        interruptedServer(args[0]);
        File dir=Files.createTempDirectory("cinema-mac-integration-").toFile();State s=open(dir);
        s.authenticate(new JSONObject().put("code",s.pairing()).put("password","test-only-password").put("privacyAccepted",true),true);
        s.lock(true);
        s.connectMac(new JSONObject().put("address",args[0]).put("code",args[1]));
        JSONObject snapshot=s.snapshot();check(snapshot.getJSONObject("macLibrary").getBoolean("connected"),"connected");
        check(!snapshot.getJSONObject("macLibrary").has("token"),"secret not exposed");check(snapshot.getBoolean("locked"),"existing rules preserved");
        JSONObject listing=s.macFiles("动画片");check(listing.getJSONArray("entries").length()==2,"nested Chinese names listed");
        JSONArray paths=new JSONArray().put("动画片/第 1 集.mp4").put("动画片/第 2 集.mp4");
        check(s.addMac(paths).getInt("added")==2,"batch import");check(s.addMac(paths).getInt("added")==0,"duplicate import ignored");
        JSONObject catalog=s.macCatalog(true);for(int wait=0;catalog.optBoolean("scanning")&&wait<30;wait++){Thread.sleep(50);catalog=s.macCatalog(false);}
        check(!catalog.optBoolean("scanning"),"catalog scan completes");check(s.snapshot().getJSONArray("items").length()==2,"catalog does not approve extra files");
        JSONObject series=s.series().getJSONObject(0);check(series.getLong("durationMs")==180000,"existing approved duration backfill");check(series.getInt("unknownDurationCount")==0,"known duration totals");check(series.getInt("count")==2,"Mac imports are grouped without reimport");
        String first=series.getJSONArray("episodes").getJSONObject(0).getString("id"),second=series.getJSONArray("episodes").getJSONObject(1).getString("id");
        check(s.nextItem(first).equals(second),"autoplay next approved episode");check(s.nextItem(second).isEmpty(),"no series wraparound");
        LibraryAudit audit=new LibraryAudit(s,e->"video/x-test");
        try{
            audit.start(true,false);
            for(int i=0;i<200&&audit.status(0).getBoolean("busy");i++)Thread.sleep(50);
            JSONObject result=audit.status(0);
            check(result.optInt("checkedFormats")==2&&result.getJSONArray("issues").toString().contains("duplicate"),"remote sample and decoder check");
        }finally{audit.close();}
        movedAddress(dir,args[args.length-1]);
        s.playbackSettings(false);check(s.nextItem(first).isEmpty(),"parent can disable autoplay");s.playbackSettings(true);
        s.editSeries(new JSONObject().put("key",series.getString("key")).put("title","测试系列").put("summary","由家长编辑"));
        check(s.series().getJSONObject(0).getString("title").equals("测试系列"),"metadata edit persists independently from items");
        s=open(dir);snapshot=s.snapshot();check(snapshot.getJSONArray("items").length()==2,"source and playlist survive restart");
        String id=snapshot.getJSONArray("items").getJSONObject(0).getString("id");
        JSONObject item=s.item(id);check(item.getString("source").equals("mac"),"source label");
        check(PlaybackAccess.check(item)==null,"preflight reaches the exact signed stream");
        JSONObject wrong=new JSONObject(item.toString());
        String original=wrong.getString("streamPath");
        String altered="/stream/"+(original.charAt(8)=='a'?"b":"a")+original.substring(9);
        wrong.put("streamPath",altered).put("uri",item.getString("uri").replace(original,altered));
        check(PlaybackAccess.check(wrong)==PlaybackAccess.Failure.DENIED,"expired access should ask to check pairing");
        HttpURLConnection c=(HttpURLConnection)new URL(item.getString("uri")).openConnection(Proxy.NO_PROXY);c.setRequestProperty("Range","bytes=2-5");
        check(c.getResponseCode()==206,"video seek returns partial response");
        try(InputStream in=c.getInputStream()){check(new String(in.readAllBytes(),"UTF-8").equals("2345"),"exact media bytes");}c.disconnect();
        s.updateMacAddress(args[0]);check(s.item(id).getString("uri").startsWith(args[0]),"address update preserves signed paths");
        // Exercise the commit after an authenticated discovery with a different address.
        java.lang.reflect.Field stateData=State.class.getDeclaredField("data");stateData.setAccessible(true);
        JSONObject mac=((JSONObject)stateData.get(s)).getJSONObject("macLibrary");
        String real=mac.getString("address");mac.put("address","http://192.168.254.254:8766");
        JSONObject before=new JSONObject(mac.toString());
        check(s.acceptDiscoveredMac(before,real),"automatic discovered address accepted");
        check(s.macAddress().equals(real)&&s.item(id).getString("uri").startsWith(real),"signed source rebased after DHCP change");
        check(s.snapshot().getJSONArray("items").length()==2&&s.snapshot().getBoolean("locked"),"automatic recovery preserves approvals and parent pause");
        check(!s.acceptDiscoveredMac(before,real),"stale discovery cannot overwrite newer settings");
        s=open(dir);check(s.macAddress().equals(real),"automatic address recovery persists across process restart");
        String shared=s.snapshot().getJSONObject("macLibrary").getString("rootPath");
        s.updateMacFolder(shared+"/动画片");
        JSONArray scoped=s.macCatalog(false).getJSONArray("entries");check(scoped.length()==2,"catalog contains only configured folder");
        for(int i=0;i<scoped.length();i++)check(scoped.getJSONObject(i).getString("path").startsWith("动画片/"),"outside sibling excluded");
        check(s.macFiles("").getString("path").equals("动画片"),"configured folder becomes picker root");
        check(s.macFiles("").getString("parent").equals("动画片"),"picker cannot navigate above configured root");
        check(s.snapshot().getJSONArray("items").length()==2,"folder setting does not change approved playlist");
        s=open(dir);check(s.snapshot().getJSONObject("macLibrary").getString("folder").equals("动画片"),"folder persists");
        for(String invalid:new String[]{"../outside", "/etc", shared+"-other"}){
            boolean rejected=false;try{s.updateMacFolder(invalid);}catch(Exception expected){rejected=true;}check(rejected,"unshared folder rejected: "+invalid);
        }
        check(s.snapshot().getJSONObject("macLibrary").getString("folder").equals("动画片"),"invalid updates preserve old folder");
        s.updateMacFolder("");check(s.macFiles("").getString("path").isEmpty(),"blank restores shared root");
        s.remove(id);check(s.item(id)==null,"parent removes selected content");
        if(args.length>2&&args[2].equals("--chapters")){
            String path="其他节目/chapters.mp4";
            check(s.addMac(new JSONArray().put(path)).getInt("added")==1,"approve only synthetic clip");
            s.macCatalog(false);
            JSONArray all=s.snapshot().getJSONArray("items");
            String movie=all.getJSONObject(all.length()-1).getString("id");
            JSONObject info=s.partInfo(movie);check(info.getLong("durationMs")==9000,"source duration");
            JSONArray chapters=s.readChapters(movie).getJSONArray("cuts");
            check(chapters.length()==3&&chapters.getJSONObject(1).getString("title").equals("小雨"),"embedded chapters through authenticated service");
            s.changeParts(info.put("id",movie).put("cuts",chapters));
            all=s.snapshot().getJSONArray("items");
            String one=all.getJSONObject(all.length()-3).getString("id"),two=s.nextItem(one);
            check(!two.isEmpty()&&!java.util.Arrays.equals(s.macThumbnail(one),s.macThumbnail(two)),"distinct midpoints for two virtual clips");
            s.macCatalog(false);
            check(s.item(one).getLong("durationMs")==3000&&s.item(two).getLong("clipStartMs")==3000,"catalog refresh preserves ranges");
            check(s.addMac(new JSONArray().put(path)).getInt("added")==0,"cannot reimport a split source");
            OfflineCopies copies=new OfflineCopies(s);
            try{
                copies.start(new JSONArray().put(one).put(two));
                for(int i=0;i<400&&copies.status().optBoolean("busy");i++)Thread.sleep(50);
                JSONObject ready=copies.status();
                check(!ready.optBoolean("busy")&&ready.getInt("completed")==1&&ready.getJSONArray("copies").length()==1,
                    "one approved source per download: "+ready.optString("note"));
                JSONObject firstCached=s.item(one),secondCached=s.item(two);
                check(firstCached.optBoolean("offline")&&secondCached.optBoolean("offline")&&firstCached.getString("uri").equals(secondCached.getString("uri")),"whole file shared");
                File f=new File(firstCached.getString("uri"));
                check(ChapterReader.read(f).length()==3&&f.length()==ready.getLong("used"),"valid offline chapter table");
                s.watch.begin(secondCached,"故事",1500,3000);s.watch.finish("back",1500);
                JSONObject detached=StateTest.read(dir);
                JSONObject savedServer=detached.getJSONObject("macLibrary");detached.remove("macLibrary");StateTest.write(dir,detached);
                State isolated=open(dir);
                check(isolated.item(two).optBoolean("offline")&&isolated.watch.point(two).getLong("positionMs")==1500,"offline selection survives restart without computer");
                JSONObject restored=detached.put("macLibrary",savedServer);StateTest.write(dir,restored);
                String key=ready.getJSONArray("copies").getJSONObject(0).getString("key");
                StateTest.deny(()->copies.remove("../"));
                copies.remove(key);check(!f.exists()&&s.item(two).optString("uri").startsWith("http")&&s.watch.point(two).getLong("positionMs")==1500,"unpin preserves stream and progress");
            }finally{copies.close();}
            s.changeParts(s.partInfo(two).put("id",two).put("restore",true));
            check(s.item(movie).getLong("durationMs")==9000&&s.item(one)==null,"restore exact original");
            String phrase="fixture-restore-key";
            FamilyArchive.Plan plan=FamilyArchive.unpack(s.exportFamily(phrase),phrase,dir);
            s.restoreFamily(plan,s.revision,s.watch.clearRevision());
            check(!s.item(movie).optBoolean("available",true),"restored computer item requires confirmation");
            // A missing first batch must not hide available files in later batches.
            File movedDir=Files.createTempDirectory("cinema-relink-batches-").toFile();
            JSONObject moved=StateTest.read(dir);JSONArray pending=new JSONArray();
            for(int j=0;j<100;j++)pending.put(new JSONObject().put("id","gone-"+j).put("title","Gone "+j)
                .put("source","mac").put("macPath","removed/"+j+".mp4").put("uri",""));
            for(int j=0;j<s.rawItems().length();j++)pending.put(s.rawItems().getJSONObject(j));
            moved.put("items",pending);StateTest.write(movedDir,moved);
            State staged=open(movedDir);
            JSONObject failed=staged.reconnectRestored(staged.catalogRevision(),0);
            check(failed.getInt("connected")==0&&failed.getInt("nextOffset")==100,"first batch missing but can continue");
            JSONObject recovered=staged.reconnectRestored(failed.getLong("revision"),failed.getInt("nextOffset"));
            check(recovered.getInt("remaining")==100&&recovered.getInt("nextOffset")==-1&&staged.item(movie).optString("uri").startsWith("http"),
                "available second batch recovered without changing missing paths");
            check(s.reconnectRestored(s.catalogRevision()).getInt("remaining")==0&&s.item(movie).optString("uri").startsWith("http"),"restore stream credentials through paired server");
            System.out.println("Computer to TV: offline whole-file cache, progress, duplicate scan, unpin, approved reconnect passed");
            System.out.println("Computer to TV: authenticated chapters, distinct thumbnails, refresh, deduplication and restoration passed");
        }
        s.authenticate(new JSONObject().put("password","test-only-password"),false);
        File migration=Files.createTempDirectory("cinema-migration-").toFile();JSONObject oldItem=new JSONObject().put("id","legacy").put("title","01").put("source","mac").put("macPath","Story/Season 1/01.mp4").put("uri","http://192.168.1.2/video");String oldKey=SeriesCatalog.legacyKey(oldItem),newKey=SeriesCatalog.key(oldItem);
        JSONObject oldState=new JSONObject().put("items",new JSONArray().put(oldItem)).put("locked",true).put("usedMs",6000).put("seriesMetadata",new JSONObject().put(oldKey,new JSONObject().put("title","家长自定义名字").put("manual",true).put("poster",true)));
        Files.writeString(new File(migration,"family.json").toPath(),oldState.toString());File posters=new File(migration,"posters");posters.mkdir();Files.write(new File(posters,oldKey+".img").toPath(),new byte[]{1,2,3});State migrated=open(migration);
        check(migrated.series().getJSONObject(0).getString("title").equals("家长自定义名字"),"legacy custom series name preserved");check(migrated.poster(newKey)!=null,"legacy poster copied to regrouped series");check(migrated.snapshot().getBoolean("locked"),"migration preserves parental pause");check(new JSONObject(Files.readString(new File(migration,"family.json").toPath())).getLong("usedMs")==6000,"migration preserves stored usage");
        File capacityDir=Files.createTempDirectory("cinema-mac-capacity-").toFile();JSONObject capacityData=StateTest.read(dir);JSONArray large=new JSONArray();for(int i=0;i<9999;i++)large.put(new JSONObject().put("id","cap-"+i).put("title","Fixture "+i).put("uri","https://example.test/"+i+".mp4"));capacityData.put("items",large);StateTest.write(capacityDir,capacityData);State capacity=open(capacityDir);
        StateTest.deny(()->capacity.addMac(paths));check(capacity.snapshot().getJSONArray("items").length()==9999,"oversized Mac batch rolls back atomically");
        check(capacity.addMac(new JSONArray().put(paths.getString(0))).getInt("added")==1,"Mac import reaches 10000");check(capacity.addMac(new JSONArray().put(paths.getString(0))).getInt("skipped")==1,"duplicate retry at capacity remains safe");StateTest.deny(()->capacity.addMac(new JSONArray().put(paths.getString(1))));
        System.out.println("Mac integration: pairing, nested listing, batch import, duplicate suppression, state preservation, signed Range stream and removal passed");
    }
}
