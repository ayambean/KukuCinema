package cn.family.cinema;
import org.json.*;
import java.io.*;
import java.nio.file.*;
public class SeasonGroupingTest {
 static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
 static JSONObject item(String id,String path)throws Exception{return new JSONObject().put("id",id).put("source","mac").put("macPath",path).put("title","E02 Story").put("uri","http://example.com/video");}
 public static void main(String[] args)throws Exception{
  JSONObject s6=item("six","Yakka.Dee.Season.6【20集全】/E02.mp4"),s7=item("seven","07. Yakka Dee 第七季（26集全）/E02.mp4");
  check(SeriesCatalog.key(s6).equals(SeriesCatalog.key(s7)),"numbered Chinese season joins same show");
  check(SeriesCatalog.season(s7.getString("macPath"))==7,"Chinese seventh season");check(SeriesCatalog.season("动画/第十二季/01.mp4")==12,"Chinese twelve");
  JSONArray grouped=SeriesCatalog.build(new JSONArray().put(s7).put(s6),new JSONObject());
  check(grouped.length()==1&&grouped.getJSONObject(0).getInt("seasonCount")==2,"one cover, two seasons");
  check(grouped.getJSONObject(0).getJSONArray("seasons").getJSONObject(0).getInt("number")==6,"seasons sorted naturally");
  check(!SeriesCatalog.key(item("a","甲/Story/Season 1/01.mp4")).equals(SeriesCatalog.key(item("b","乙/Story/Season 2/01.mp4"))),"different parent libraries stay separate");
  File dir=Files.createTempDirectory("cinema-season-migration-").toFile();String old=SeriesCatalog.previousKey(s7),current=SeriesCatalog.key(s7);
  JSONObject data=new JSONObject().put("catalogVersion",4).put("items",new JSONArray().put(s7)).put("seriesMetadata",new JSONObject().put(old,new JSONObject().put("title","家长命名").put("manual",true).put("poster",true))).put("usedMs",42000).put("locked",true);
  Files.writeString(new File(dir,"family.json").toPath(),data.toString());File posters=new File(dir,"posters");posters.mkdir();Files.write(new File(posters,old+".img").toPath(),new byte[]{1,2,3});
  State state=GentleEpisodeTest.open(dir);JSONObject saved=new JSONObject(Files.readString(new File(dir,"family.json").toPath()));
  check(Files.readString(new File(dir,"catalog-before-v5.json").toPath()).equals(data.toString()),"pre-migration private backup matches original");
  check(saved.getLong("usedMs")==42000&&saved.getBoolean("locked"),"migration preserves quota and parent pause");
  check(saved.getJSONArray("items").getJSONObject(0).getString("id").equals("seven"),"item IDs and resume links preserved");
  check(state.series().getJSONObject(0).getString("title").equals("家长命名"),"manual metadata preserved");
  check(new File(posters,current+".img").isFile()&&new File(posters,old+".img").isFile(),"poster copied, old backup retained");
  GentleEpisodeTest.open(dir);check(Files.readString(new File(dir,"family.json").toPath()).equals(saved.toString()),"migration idempotent");
  System.out.println("Season grouping: Chinese numerals, canonical folders, parent isolation, metadata/poster and quota-preserving migration passed");
 }
}
