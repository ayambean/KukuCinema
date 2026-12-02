package cn.family.cinema;
import org.json.*;import java.nio.file.*;import java.io.*;
public class PlaylistCapacityTest {
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("cinema-capacity-").toFile();State state=StateTest.open(dir);JSONObject data=StateTest.read(dir);JSONArray items=new JSONArray();
  for(int i=0;i<9999;i++)items.put(new JSONObject().put("id","fixture-"+i).put("title","Episode "+i).put("uri","https://example.test/series/"+i+".mp4"));
  data.put("items",items).put("catalogVersion",4);StateTest.write(dir,data);state=StateTest.open(dir);
  state.add(new JSONObject().put("title","Episode 10000").put("uri","https://example.test/series/10000.mp4"));
  final State full=state;StateTest.deny(()->full.add(new JSONObject().put("title","Overflow").put("uri","https://example.test/overflow.mp4")));
  JSONObject snap=state.snapshot();StateTest.check(snap.getInt("playlistLimit")==10000&&snap.getJSONArray("items").length()==10000,"limit advertised and enforced without losing items");
  state=StateTest.open(dir);StateTest.check(state.snapshot().getJSONArray("items").length()==10000,"large playlist survives reopen");
  state.authenticate(new JSONObject().put("code",state.pairing()).put("password","test-only-password").put("privacyAccepted",true),true);
  // Setup intentionally starts an empty playlist; reseed the isolated capacity fixture afterwards.
  data=StateTest.read(dir);data.put("items",snap.getJSONArray("items"));StateTest.write(dir,data);state=StateTest.open(dir);state.rules(GentleEpisodeTest.rules(240,240));
  byte[] before=Files.readAllBytes(new File(dir,"family.json").toPath());long rev=state.snapshot().getLong("catalogRevision");
  long start=System.nanoTime();for(int i=0;i<100;i++){state.statusSnapshot();StateTest.check(state.reserve("fixture-9998",1000)==1000,"indexed last item can reserve quota");}
  double elapsed=(System.nanoTime()-start)/1000000.0;StateTest.check(java.util.Arrays.equals(before,Files.readAllBytes(new File(dir,"family.json").toPath())),"playback never rewrites 10k catalog");
  StateTest.check(new File(dir,"usage.json").length()<2048,"quota checkpoint remains bounded");
  JSONObject delta=state.clientSnapshot(rev,false);StateTest.check(!delta.has("items")&&!delta.has("series"),"unchanged parent poll excludes catalog");
  state=StateTest.open(dir);StateTest.check(state.snapshot().getLong("usedMs")==100000,"quota sidecar survives process restart");
  Path blocked=new File(dir,"usage.json.new").toPath();Files.createDirectory(blocked);boolean denied=false;try{state.reserve("fixture-9998",1000);}catch(Exception expected){denied=true;}StateTest.check(denied,"failed durable quota write cannot grant playback");Files.delete(blocked);state=StateTest.open(dir);StateTest.check(state.snapshot().getLong("usedMs")==100000,"failed write preserves charged quota");
  byte[] stale=Files.readAllBytes(new File(dir,"usage.json").toPath());state.lock(true);Files.write(new File(dir,"usage.json").toPath(),stale);state=StateTest.open(dir);StateTest.check(state.snapshot().getBoolean("locked")&&state.snapshot().getLong("usedMs")==100000,"stale checkpoint cannot override committed settings");
  state.lock(false);state.reserve("fixture-9998",1000);state=StateTest.open(dir);StateTest.check(state.snapshot().getLong("usedMs")==101000,"quota continues with new config epoch");
  Files.writeString(new File(dir,"usage.json").toPath(),"broken");boolean failed=false;try{StateTest.open(dir);}catch(Exception expected){failed=true;}StateTest.check(failed,"corrupt usage fails closed");
  System.out.println("10000-item capacity, overflow, persistence, delta polls, independent atomic quota, stale epochs and corruption passed; 100 status/reserve cycles on host: "+elapsed+" ms");
 }
}
