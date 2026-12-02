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
    public static void main(String[] args)throws Exception{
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
        s.playbackSettings(false);check(s.nextItem(first).isEmpty(),"parent can disable autoplay");s.playbackSettings(true);
        s.editSeries(new JSONObject().put("key",series.getString("key")).put("title","测试系列").put("summary","由家长编辑"));
        check(s.series().getJSONObject(0).getString("title").equals("测试系列"),"metadata edit persists independently from items");
        s=open(dir);snapshot=s.snapshot();check(snapshot.getJSONArray("items").length()==2,"source and playlist survive restart");
        String id=snapshot.getJSONArray("items").getJSONObject(0).getString("id");
        JSONObject item=s.item(id);check(item.getString("source").equals("mac"),"source label");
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
