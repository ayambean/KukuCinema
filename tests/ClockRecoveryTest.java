package cn.family.cinema;

import org.json.*;
import java.io.File;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;

public class ClockRecoveryTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        long correct=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse("2026-11-21 12:00:00").getTime();
        long boot=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse("2009-01-01 08:00:00").getTime();
        File dir=Files.createTempDirectory("cinema-clock-").toFile();State s=StateTest.open(dir);
        JSONObject disk=StateTest.read(dir).put("password","test-only").put("rulesSet",true)
            .put("day","2026-11-21").put("daily",30).put("single",15).put("rest",10)
            .put("start","00:00").put("end","23:59").put("usedMs",900000).put("sessionMs",900000)
            .put("lastSeen",correct).put("lastPlay",correct);
        for(boolean gentle:new boolean[]{false,true}){
            if(gentle)disk.put("gentleRest",new JSONObject().put("type","session").put("day","2026-11-21").put("until",correct+600000));
            StateTest.write(dir,disk);s=StateTest.open(dir);String before=StateTest.read(dir).toString();
            JSONObject invalid=s.snapshotAt(boot);
            check(!invalid.getBoolean("clockReady"),"boot clock is not ready");
            check(invalid.getString("reason").contains("时间异常"),"invalid clock blocks playback");
            check(invalid.getLong("restRemainingSeconds")==0,"never expose a multi-year countdown");
            check(invalid.getLong("usedMs")==900000&&invalid.getLong("sessionMs")==900000,"rollback preserves quotas");
            JSONObject restored=s.snapshotAt(correct+120000);
            check(restored.getBoolean("clockReady")&&restored.getLong("restRemainingSeconds")==480,"clock correction resumes original rest deadline");
            check(s.snapshotAt(correct+599001).getLong("restRemainingSeconds")==1,"last fractional second rounds up");
            JSONObject expired=s.snapshotAt(correct+600000);
            check(expired.getLong("restRemainingSeconds")==0&&expired.getString("reason").isEmpty(),"rest expires at original deadline");
            check(expired.getLong("usedMs")==900000,"rest expiration does not reset daily usage");
            check(s.snapshotAt(correct-60000).getLong("restRemainingSeconds")==600,"small tolerated rollback cannot inflate configured rest");
            check(StateTest.read(dir).toString().equals(before),"status checks never rewrite stored history or limits");
        }
        disk.put("usedMs",1800000);StateTest.write(dir,disk);s=StateTest.open(dir);
        check(s.snapshotAt(correct+600000).getString("reason").contains("今天已达到"),"daily cap survives clock recovery and rest expiry");
        JSONObject tomorrow=s.snapshotAt(correct+86400000L);
        check(tomorrow.getLong("usedMs")==0&&tomorrow.getLong("restRemainingSeconds")==0,"genuine next day resets allowance normally");
        // Detect same-day rollback even when only the final-episode deadline was saved.
        disk.put("lastSeen",0).put("lastPlay",0);StateTest.write(dir,disk);s=StateTest.open(dir);
        check(!s.snapshotAt(correct-3600000).getBoolean("clockReady"),"gentle rest start also detects rollback");
        System.out.println("Clock recovery: 2009 boot, legacy/gentle rest, preserved quotas, correction, expiry, small rollback and next day passed");
    }
}
