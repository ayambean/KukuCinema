package cn.family.cinema;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.text.SimpleDateFormat;
import static cn.family.cinema.StateTest.*;

public class FamilyPlanningTest {
    static JSONObject row(String a,String b,int minutes)throws Exception{
        return new JSONObject().put("start",a).put("end",b).put("minutes",minutes);
    }
    static JSONObject week(JSONArray rows)throws Exception{
        return new JSONObject().put("enabled",true).put("weekday",rows).put("weekend",rows)
            .put("holiday",rows).put("holidays",new JSONArray());
    }
    static JSONObject policy(String mode)throws Exception{return new JSONObject().put("fitMode",mode).put("flexMinutes",2);}
    static long at(String clock)throws Exception{return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse(clock).getTime();}
    static void schedule()throws Exception{
        JSONObject work=week(new JSONArray().put(row("08:00","09:00",10)).put(row("16:00","17:00",5)))
            .put("weekend",new JSONArray().put(row("10:00","11:30",20)))
            .put("holidays",new JSONArray().put("2027-01-01")).put("holiday",new JSONArray());
        JSONObject n=new JSONObject().put("schedule",FamilySchedule.validate(work));
        check(FamilySchedule.current(n,at("2027-01-01 08:10:00"))==null,"closed holiday");
        check(FamilySchedule.current(n,at("2027-01-02 11:20:00")).limit==1200000,"weekend");
        long now=at("2026-12-31 08:15:00");
        FamilySchedule.Slot s=FamilySchedule.current(n,now);
        check(FamilySchedule.allowance(n,now)==600000,"limit by slot");
        s.charge(n,600000);
        check(FamilySchedule.allowance(n,now)==0,"slot spent");
        check(FamilySchedule.next(n,now,now)==at("2026-12-31 16:00:00"),"later opening");
        check(FamilySchedule.next(n,at("2026-12-31 17:00:00"),now)==at("2027-01-02 10:00:00"),"skip holiday");
        check(FamilySchedule.allowance(n,at("2026-12-31 16:59:57"))==3000,"wall time");
        deny(()->FamilySchedule.validate(week(new JSONArray().put(row("12:00","13:00",10)).put(row("12:59","13:40",3)))));
        deny(()->FamilySchedule.validate(work.put("holidays",new JSONArray().put("2027-02-29"))));
        deny(()->FamilySchedule.validate(week(new JSONArray().put(row("22:00","03:00",2)))));
    }
    static void quota()throws Exception{
        File dir=Files.createTempDirectory("cinema-family-window").toFile();
        State s=FamilyRestTest.fixture(dir);s.rules(GentleEpisodeTest.rules(8,8));
        String id=s.snapshot().getJSONArray("items").getJSONObject(0).getString("id");
        s.scheduleSettings(policy("fit"));
        deny(()->s.beginEpisode(id,0));deny(()->s.beginEpisode(id,480001));
        JSONObject p=s.beginEpisodeFromPosition(id,1320000,960000);
        check(p.optString("ending").isEmpty(),"6 min remaining fits 8 min");s.endEpisode(p.getString("token"),false);
        s.scheduleSettings(policy("flex"));deny(()->s.beginEpisode(id,600001));
        p=s.beginEpisode(id,590000);check(!p.optString("ending").isEmpty(),"flex overrun is final");s.endEpisode(p.getString("token"),false);
        JSONObject all=week(new JSONArray().put(row("00:00","24:00",1)));
        s.scheduleSettings(policy("fit").put("schedule",all));
        for(int i=0;i<6;i++)check(s.reserve(id,10000)==10000,"slot charges");
        check(open(dir).statusSnapshot().optString("restKind").equals("window"),"slot bound survives restart");
        s.grantToday("five");check(open(dir).statusSnapshot().getLong("availableMs")>0,"extension opens slot");
        check(s.statusSnapshot().getInt("bonusMinutes")==5,"five minutes granted");
        s.grantToday("reset");check(s.statusSnapshot().getLong("usedMs")==60000,"revocation retains usage");
        s.grantToday("episode");check(s.statusSnapshot().optBoolean("extraEpisode"),"one pending");
        s.lock(true);deny(()->s.beginEpisode(id,20000));s.lock(false);
        deny(()->s.beginEpisode(id,0));
        p=s.beginEpisode(id,90000);
        final String request=p.getString("requestId");
        deny(()->s.requestFinish(request,false));
        check(!s.statusSnapshot().getBoolean("extraEpisode")&&s.mustFinish(p.getString("token")),"grant consumed exactly once");
        check(s.reserveEpisode(p.getString("token"),id,1000)==1000,"extra still counted");
        check(!open(dir).statusSnapshot().optString("reason").isEmpty(),"crash leaves break");
        s.endEpisode(p.getString("token"),false);deny(()->s.beginEpisode(id,100));
        s.grantToday("ten");s.grantToday("episode");
        JSONObject tomorrow=s.snapshotAt(System.currentTimeMillis()+86400000L);
        check(!tomorrow.optBoolean("extraEpisode")&&tomorrow.optInt("bonusMinutes")==0&&tomorrow.getLong("usedMs")==0,"automatic expiry");
    }
    static void shelves()throws Exception{
        File dir=Files.createTempDirectory("cinema-choices").toFile();
        State fixture=FamilyRestTest.fixture(dir);
        for(int i=1;i<7;i++)fixture.add(new JSONObject().put("title","故事"+i).put("uri","https://example.test/"+i+"-new.mp4"));
        JSONObject disk=read(dir);JSONArray entries=disk.getJSONArray("items");
        String[] ids=new String[entries.length()];
        for(int i=0;i<entries.length();i++){
            JSONObject e=entries.getJSONObject(i);ids[i]=e.getString("id");
            e.put("durationMs",i==0?1320000:i==4?1800000:300000);
        }
        write(dir,disk);State s=open(dir);s.rules(GentleEpisodeTest.rules(8,8));
        check(s.shelf("picks").length()==0,"no online picks when disconnected");s.networkOnline=true;
        s.watch.begin(entries.getJSONObject(0),"故事",960000,1320000);s.watch.finish("back",960000);
        s.watch.begin(entries.getJSONObject(1),"故事",300000,300000);s.watch.finish("completed",300000);
        check(s.shelf("resume").length()==1,"resume only");
        JSONArray picks=s.shelf("picks");
        check(picks.length()==3&&picks.getJSONObject(0).getLong("remainingMs")==360000,"resume ranks before new");
        for(int i=0;i<3;i++)check(!picks.getJSONObject(i).optBoolean("completed")&&picks.getJSONObject(i).getLong("remainingMs")<=480000,"eligible");
        check(s.toggleSaved("favorites",ids[0])&&s.toggleSaved("later",ids[3]),"favorites and later");
        check(open(dir).list("favorites").length()==1,"saved across restart");
        check(s.shelf("picks").getJSONObject(0).getString("id").equals(ids[3]),"later first");
        JSONObject plan=s.lists().put("tonight",new JSONArray().put(ids[3]).put(ids[2])).put("finalId",ids[2]);
        s.saveLists(plan);deny(()->s.saveLists(plan));
        check(s.nextItem(ids[3]).equals(ids[2])&&s.nextItem(ids[2]).isEmpty(),"cross-series list without wrap");
        s.playbackSettings(false);check(s.nextItem(ids[3]).isEmpty(),"respect autoplay disabled");
        s.playbackSettings(true);
        JSONObject p=s.beginEpisode(ids[2],30000);check(s.mustFinish(p.getString("token")),"last episode is a promise");
        check(open(dir).statusSnapshot().optString("restKind").equals("daily"),"restart keeps tonight promise");
        check(s.endEpisode(p.getString("token"),true).equals("daily"),"stop for tonight after planned finale");
        s.rules(GentleEpisodeTest.rules(8,8));
        s.saveLists(s.lists().put("finalId",""));
        p=s.beginEpisode(ids[2],30000);
        s.saveLists(s.lists().put("finalId",ids[2]));
        check(s.mustFinish(p.getString("token")),"designate current program immediately");
        s.saveLists(s.lists().put("finalId",""));
        check(!s.mustFinish(p.getString("token")),"retract designated final before completion");
        s.saveLists(s.lists().put("finalId",ids[2]));
        check(s.endEpisode(p.getString("token"),false).equals("daily"),"early exit still ends the day");
        s.rules(GentleEpisodeTest.rules(8,8));
        deny(()->s.saveLists(s.lists().put("bedtime",new JSONArray().put("not-approved"))));
        s.saveLists(s.lists().put("bedtime",new JSONArray().put(ids[0])));
        JSONObject r=GentleEpisodeTest.rules(8,8);
        s.scheduleSettings(new JSONObject().put("bedtimeEnabled",true).put("quietFrom",r.getString("start")).put("quietTo",r.getString("end")));
        deny(()->s.beginEpisode(ids[1],10000));
        check(s.shelf("new").length()==1&&s.shelf("picks").length()==1,"bedtime across all shelves");
        s.remove(ids[0]);check(s.list("favorites").length()==0&&!s.statusSnapshot().optBoolean("quietActive"),"removal prunes references");
        s.remove(ids[2]);check(s.lists().optString("finalId").isEmpty(),"last id pruned");
    }
    public static void main(String[] args)throws Exception{
        schedule();quota();shelves();
        System.out.println("Family planning: calendar, expiry, slot accounting, resume, flexibility, controls, playlists, stale edits and approved recommendations passed");
    }
}
