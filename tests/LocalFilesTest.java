package cn.family.cinema;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public class LocalFilesTest {
 static void check(boolean v,String text){StateTest.check(v,text);}
 static File file(File root,String path)throws Exception{File f=new File(root,path);f.getParentFile().mkdirs();Files.write(f.toPath(),new byte[]{1});return f;}
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("local-library-").toFile(),root=new File(dir,"storage");root.mkdirs();
  LocalFiles storage=new LocalFiles(Arrays.asList(new LocalFiles.Root("UUID-A","USB",root)));
  File ep1=file(root,"故事/Season 1/01 hello.mp4"),ep2=file(root,"故事/Season 2/02 goodbye.mkv");
  file(root,"故事/notes.txt");file(root,"Android/private.mp4");file(root,".private/hidden.mp4");File outside=file(dir,"outside.mp4");
  Files.createSymbolicLink(new File(root,"escape.mp4").toPath(),outside.toPath());
  StateTest.deny(()->storage.allowed(outside.getPath()));StateTest.deny(()->storage.allowed(new File(root,"../outside.mp4").getPath()));StateTest.deny(()->storage.allowed(new File(root,"escape.mp4").getPath()));StateTest.deny(()->storage.allowed(new File(root,"Android/private.mp4").getPath()));
  List<File> collected=storage.collect(new JSONArray().put(root.getPath()).put(ep1.getPath()),()->false);check(collected.size()==2,"recursive selection excludes hidden/app data/symlink, deduplicates overlap");
  StateTest.deny(()->storage.collect(new JSONArray().put(root.getPath()),()->true));
  JSONObject first=storage.describe(ep1).put("title","01 hello").put("durationMs",20000),second=storage.describe(ep2).put("title","02 goodbye").put("durationMs",30000);
  State state=StateTest.open(new File(dir,"state"));JSONObject before=state.snapshot();
  JSONObject added=state.addLocal(new JSONArray().put(second).put(first),storage);check(added.getInt("added")==2,"batch added");check(state.addLocal(new JSONArray().put(first),storage).getInt("added")==0,"repeat import skipped");
  JSONObject group=state.series().getJSONObject(0);check(state.series().length()==1&&group.getInt("seasonCount")==2&&group.getLong("durationMs")==50000,"local folders group seasons and duration");check(group.getJSONArray("episodes").getJSONObject(0).getInt("season")==1,"sort by season path");check(state.localOnly(),"local-only library detected");
  State reloaded=StateTest.open(new File(dir,"state"));check(reloaded.series().length()==1&&reloaded.localOnly(),"persisted through restart");check(reloaded.snapshot().optLong("usedMs")==before.optLong("usedMs"),"import does not charge quota");
  int count=reloaded.snapshot().getJSONArray("items").length();JSONObject bad=new JSONObject(second.toString()).put("localPath","missing.mp4");StateTest.deny(()->reloaded.addLocal(new JSONArray().put(bad),storage));check(reloaded.snapshot().getJSONArray("items").length()==count,"failed import leaves playlist intact");
  LocalFiles disconnected=new LocalFiles(Collections.emptyList());StateTest.deny(()->disconnected.resolve(first));check(reloaded.series().length()==1,"unplug leaves catalog intact");
  File remount=new File(dir,"remount");Files.move(root.toPath(),remount.toPath());LocalFiles restored=new LocalFiles(Arrays.asList(new LocalFiles.Root("UUID-A","USB",remount)));check(restored.resolve(first).isFile(),"same volume identity resolves after mount path changes");JSONObject remapped=restored.describe(restored.resolve(first));check(SeriesCatalog.key(first).equals(SeriesCatalog.key(remapped)),"series identity stable after remount");check(reloaded.addLocal(new JSONArray().put(remapped.put("title","hello")),restored).getInt("added")==0,"remount import deduplicated by volume and relative path");
  for(int i=0;i<205;i++)file(remount,"many/"+i+".mp4");JSONObject page=restored.list(new File(remount,"many").getPath(),100);check(page.getJSONArray("entries").length()==100&&page.getInt("nextOffset")==200&&page.getInt("total")==205,"paginated directory does not silently truncate");check(restored.list(new File(remount,"many").getPath(),200).isNull("nextOffset"),"last page terminates");
  File capacity=new File(remount,"capacity");for(int i=0;i<10001;i++)file(remount,"capacity/"+i+".mp4");StateTest.deny(()->restored.collect(new JSONArray().put(capacity.getPath()),()->false));Files.delete(new File(capacity,"10000.mp4").toPath());check(restored.collect(new JSONArray().put(capacity.getPath()),()->false).size()==10000,"10000 videos accepted; overflow explicit");
  System.out.println("Local library: bounds, permissions, recursive selection, cancellation, deduplication, season grouping, duration, atomicity, persistence, remount identity and 10000 capacity passed");
 }
}
