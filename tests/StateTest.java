package cn.family.cinema;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;

public class StateTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static State open(File dir)throws Exception{Constructor<State> c=State.class.getDeclaredConstructor(Context.class);c.setAccessible(true);return c.newInstance(new Context(dir));}
    static JSONObject read(File dir)throws Exception{JSONObject data=new JSONObject(Files.readString(new File(dir,"family.json").toPath()));File u=new File(dir,"usage.json");if(u.exists()){JSONObject saved=new JSONObject(Files.readString(u.toPath()));if(saved.optString("epoch").equals(data.optString("usageEpoch","legacy"))){JSONObject values=saved.getJSONObject("values");for(String key:new String[]{"day","usedMs","sessionMs","lastPlay","lastSeen","gentleRest"}){data.remove(key);if(values.has(key))data.put(key,values.get(key));}}}return data;}
    static void write(File dir,JSONObject value)throws Exception{Files.deleteIfExists(new File(dir,"usage.json").toPath());Files.writeString(new File(dir,"family.json").toPath(),value.toString());}
    static void deny(Checked action)throws Exception{boolean denied=false;try{action.run();}catch(Exception e){denied=true;}check(denied,"expected rejection");}
    interface Checked {void run()throws Exception;}
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("cinema-policy-").toFile();State s=open(dir);
        check(!s.configured(),"fresh setup");check(s.reserve("none",1000)==0,"unconfigured cannot play");
        final State initial=s;
        deny(()->initial.authenticate(new JSONObject().put("code","bad").put("password","test-only-password").put("privacyAccepted",true),true));
        s.authenticate(new JSONObject().put("code",s.pairing()).put("password","test-only-password").put("privacyAccepted",true),true);
        check(s.configured()&&s.pairing().isEmpty(),"pairing secret removed after setup");
        check(!s.snapshot().has("password")&&!s.snapshot().has("salt"),"API never exposes password hash");
        check(!s.snapshot().getJSONObject("macLibrary").has("token"),"Mac source token stays private");
        check(MacLibrary.address("http://192.168.50.10:8766/").equals("http://192.168.50.10:8766"),"LAN source normalized");
        for(String address:new String[]{"http://127.0.0.1:8766","https://192.168.50.10:8766","http://8.8.8.8:8766","http://192.168.50.10:8766/private","http://name.example:8766"})deny(()->MacLibrary.address(address));
        deny(()->initial.authenticate(new JSONObject().put("password","wrong"),false));
        s.authenticate(new JSONObject().put("password","test-only-password"),false);
        deny(()->initial.add(new JSONObject().put("title","bad").put("uri","javascript:alert(1)")));
        deny(()->initial.add(new JSONObject().put("title","bad").put("uri","file:///etc/passwd")));
        s.add(new JSONObject().put("title","test").put("uri","https://example.com/test.mp4"));
        String id=s.snapshot().getJSONArray("items").getJSONObject(0).getString("id");
        check(s.reserve(id,1000)==0,"no rules cannot play");
        Calendar cal=Calendar.getInstance();int now=cal.get(Calendar.HOUR_OF_DAY)*60+cal.get(Calendar.MINUTE);
        int end=(now+60)%1440;String start=String.format(Locale.US,"%02d:%02d",now/60,now%60),finish=String.format(Locale.US,"%02d:%02d",end/60,end%60);
        JSONObject rules=new JSONObject().put("daily",2).put("single",1).put("rest",10).put("start",start).put("end",finish);
        s.rules(rules);check(s.reserve(id,1000)==1000,"first reservation");
        s=open(dir);check(s.snapshot().getLong("usedMs")==1000,"usage persisted after process restart");
        for(int i=0;i<59;i++)check(s.reserve(id,1000)==1000,"session allowance");
        check(s.reserve(id,1000)==0,"single session limit");check(s.snapshot().getLong("usedMs")==60000,"no overcharge on rejected playback");
        JSONObject disk=read(dir);disk.put("lastPlay",System.currentTimeMillis()-601000);write(dir,disk);s=open(dir);
        check(s.reserve(id,1000)==1000,"rest expires");
        s.lock(true);check(s.reserve(id,1000)==0&&!s.mayContinue(id),"parent stop interrupts reserved playback");
        s.lock(false);s.remove(id);check(s.reserve(id,1000)==0&&!s.mayContinue(id),"removed item cannot play");
        s.add(new JSONObject().put("title","test 2").put("uri","https://example.com/test2.mp4"));id=s.snapshot().getJSONArray("items").getJSONObject(0).getString("id");
        disk=read(dir);disk.put("usedMs",120000);write(dir,disk);s=open(dir);check(s.reserve(id,1000)==0,"daily limit persists");
        disk=read(dir);disk.put("lastSeen",System.currentTimeMillis()+3600000);write(dir,disk);s=open(dir);check(s.snapshot().getString("reason").contains("时间异常"),"clock rollback rejected");
        disk=read(dir);disk.put("lastSeen",0).put("day",new SimpleDateFormat("yyyy-MM-dd").format(new Date(System.currentTimeMillis()-86400000L))).put("lastPlay",0);write(dir,disk);s=open(dir);
        check(s.reserve(id,1000)==1000&&s.snapshot().getLong("usedMs")==1000,"new day resets daily usage");
        final State finalState=s;
        deny(()->finalState.rules(new JSONObject().put("daily",10).put("single",20).put("rest",10).put("start","10:00").put("end","11:00")));
        check(finalState.snapshot().getInt("daily")==2,"invalid rules leave state intact");
        File bad=Files.createTempDirectory("cinema-corruption-").toFile();write(bad,new JSONObject());Files.writeString(new File(bad,"family.json").toPath(),"broken");
        deny(()->open(bad));
        System.out.println("State: setup/login, whitelist, restart persistence, session rest, daily limit, parent stop, removal, rollback, new day and corrupt-file fail-closed passed");
    }
}
