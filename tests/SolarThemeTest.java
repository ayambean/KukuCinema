package cn.family.cinema;
import org.json.*;
import java.util.*;
import java.nio.file.*;
import java.io.*;
public class SolarThemeTest {
 static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
 static long time(String zone,int year,int month,int day,int hour){Calendar c=Calendar.getInstance(TimeZone.getTimeZone(zone));c.clear();c.set(year,month-1,day,hour,0);return c.getTimeInMillis();}
 public static void main(String[] args)throws Exception{
  JSONObject config=SolarTheme.validate(new JSONObject().put("mode","auto").put("city","北京").put("latitude",39.90).put("longitude",116.40).put("timezone","Asia/Shanghai"));
  long noon=time("Asia/Shanghai",2026,11,21,12);JSONObject r=SolarTheme.snapshot(config,noon,true);long rise=r.getLong("sunriseAt"),set=r.getLong("sunsetAt");
  check(Math.abs(rise-time("Asia/Shanghai",2026,11,21,7))<12*60000,"Beijing winter sunrise around 07:05");check(Math.abs(set-time("Asia/Shanghai",2026,11,21,17))<12*60000,"Beijing winter sunset around 16:55");
  check(SolarTheme.snapshot(config,rise-1,true).getBoolean("dark"),"night before sunrise");check(!SolarTheme.snapshot(config,rise,true).getBoolean("dark"),"day at sunrise");check(!SolarTheme.snapshot(config,set-1,true).getBoolean("dark"),"day before sunset");check(SolarTheme.snapshot(config,set,true).getBoolean("dark"),"night at sunset");
  check(SolarTheme.snapshot(config,noon,false).getBoolean("dark"),"untrusted clock uses dark fallback");config.put("mode","light");check(!SolarTheme.snapshot(config,set,true).getBoolean("dark"),"manual day overrides sunset");config.put("mode","dark");check(SolarTheme.snapshot(config,noon,true).getBoolean("dark"),"manual dark overrides sun");
  config.put("mode","auto");JSONObject summer=SolarTheme.snapshot(config,time("Asia/Shanghai",2026,6,21,12),true);check(summer.getLong("sunsetAt")-summer.getLong("sunriseAt")>14*3600000,"summer longer than winter");
  JSONObject polar=new JSONObject(config.toString()).put("latitude",89).put("longitude",0).put("timezone","UTC");check(!SolarTheme.snapshot(polar,time("UTC",2026,6,21,12),true).getBoolean("dark"),"polar day");check(SolarTheme.snapshot(polar,time("UTC",2026,12,21,12),true).getBoolean("dark"),"polar night");
  check(!SolarTheme.snapshot(new JSONObject(),noon,true).getBoolean("locationSet"),"no invented city");
  JSONObject manual=SolarTheme.snapshot(new JSONObject().put("mode","dark"),noon,true);check(manual.getString("status").contains("不自动切换"),"manual status is explicit");
  State missing=StateTest.open(Files.createTempDirectory("cinema-theme-missing-").toFile());missing.displaySettings(new JSONObject().put("mode","dark"));StateTest.deny(()->missing.displaySettings(new JSONObject().put("mode","auto")));check(missing.snapshot().getJSONObject("display").getString("mode").equals("dark"),"invalid auto request preserves manual setting");
  StateTest.deny(()->SolarTheme.validate(new JSONObject(config.toString()).put("latitude",91)));StateTest.deny(()->SolarTheme.validate(new JSONObject(config.toString()).put("timezone","bad")));StateTest.deny(()->SolarTheme.validate(new JSONObject().put("mode","other")));
  File dir=Files.createTempDirectory("cinema-theme-").toFile();State state=StateTest.open(dir);JSONObject before=StateTest.read(dir).put("usedMs",54321).put("sessionMs",12345);StateTest.write(dir,before);state=StateTest.open(dir);state.displaySettings(config);state.displaySettings(new JSONObject().put("mode","dark"));State reopened=StateTest.open(dir);JSONObject d=reopened.snapshot().getJSONObject("display");check(d.getString("city").equals("北京")&&d.getString("mode").equals("dark"),"partial changes persist city across restart");check(StateTest.read(dir).getLong("usedMs")==54321,"display leaves quotas alone");
  System.out.println("Solar theme: sunrise/sunset boundaries, seasonal dates, polar cases, clock fallback, modes, validation and persistence passed; winter "+r.getString("sunrise")+" / "+r.getString("sunset"));
 }
}
