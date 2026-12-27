package cn.family.cinema;

import java.util.*;
import java.text.SimpleDateFormat;
import org.json.*;

/** Uses the TV's local calendar. The legacy single window can wrap over midnight. */
final class FamilySchedule {
    static final String[] DAYS={"weekday","weekend","holiday"};
    static final int MAX_DATES=120;
    private static final long UNLIMITED=Long.MAX_VALUE/2;
    static String date(long now){return new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date(now));}
    static long at(long now,int minutes,int delta){
        Calendar c=Calendar.getInstance();c.setTimeInMillis(now);
        c.add(Calendar.DATE,delta);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);
        c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);
        if(minutes==1440)c.add(Calendar.DATE,1);
        else{c.set(Calendar.HOUR_OF_DAY,minutes/60);c.set(Calendar.MINUTE,minutes%60);}
        return c.getTimeInMillis();
    }
    static int minute(long now){
        Calendar c=Calendar.getInstance();c.setTimeInMillis(now);
        return c.get(Calendar.HOUR_OF_DAY)*60+c.get(Calendar.MINUTE);
    }
    static int end(String s){return "24:00".equals(s)?1440:Quota.minute(s);}
    static boolean enabled(JSONObject n){JSONObject s=n.optJSONObject("schedule");return s!=null&&s.optBoolean("enabled");}
    static String kind(JSONObject config,long now){
        String key=date(now);
        JSONArray dates=config.optJSONArray("holidays");
        if(dates!=null)for(int i=0;i<dates.length();i++)if(key.equals(dates.optString(i)))return "holiday";
        Calendar c=Calendar.getInstance();c.setTimeInMillis(now);
        int d=c.get(Calendar.DAY_OF_WEEK);
        return d==Calendar.SATURDAY||d==Calendar.SUNDAY?"weekend":"weekday";
    }
    static int integer(JSONObject input,String field,int low,int high)throws Exception{
        int value=input.getInt(field);
        if(!(input.get(field) instanceof Number)||input.getDouble(field)!=value||value<low||value>high)
            throw new IllegalArgumentException("请输入 "+low+"–"+high+" 的整数");
        return value;
    }
    static boolean flag(JSONObject obj,String name)throws Exception{
        if(!(obj.opt(name) instanceof Boolean))throw new IllegalArgumentException("开关选项无效");
        return obj.getBoolean(name);
    }
    static JSONObject validate(JSONObject input)throws Exception{
        JSONObject result=new JSONObject().put("enabled",flag(input,"enabled"));
        boolean any=false;
        for(String k:DAYS){
            JSONArray slots=input.getJSONArray(k),out=new JSONArray();
            if(slots.length()>8)throw new IllegalArgumentException("每天最多 8 个观看时段");
            int previous=-1;
            for(int i=0;i<slots.length();i++){
                JSONObject s=slots.getJSONObject(i);
                String start=s.getString("start"),end=s.getString("end");
                int a=Quota.minute(start),b=end(end);
                if(a>=b||a<previous)throw new IllegalArgumentException("请按时间先后添加不重叠的时段，跨夜请在 24:00 拆开");
                previous=b;
                out.put(new JSONObject().put("start",start).put("end",end).put("minutes",integer(s,"minutes",1,240)));
            }
            if(!"holiday".equals(k)&&out.length()>0)any=true;
            result.put(k,out);
        }
        if(!any&&result.optBoolean("enabled"))throw new IllegalArgumentException("工作日和周末至少开放一个时段");
        JSONArray dates=input.getJSONArray("holidays"),out=new JSONArray();
        if(dates.length()>MAX_DATES)throw new IllegalArgumentException("自定义假日最多 120 天");
        SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd",Locale.US);fmt.setLenient(false);
        Set<String> seen=new HashSet<>();
        for(int i=0;i<dates.length();i++){
            String d=dates.getString(i);
            try{if(d.length()!=10||!d.equals(fmt.format(fmt.parse(d))))throw new Exception();}
            catch(Exception ex){throw new IllegalArgumentException("假日请填写有效的日期，如 2027-01-01");}
            if(seen.add(d))out.put(d);
        }
        return result.put("holidays",out);
    }
    static final class Slot{
        final String key;
        final long start,until,limit;
        Slot(String key,long start,long until,long limit){this.key=key;this.start=start;this.until=until;this.limit=limit;}
        long used(JSONObject n){
            JSONObject ledger=n.optJSONObject("slotUsage");
            return ledger==null||key.isEmpty()?0:ledger.optLong(key);
        }
        long left(JSONObject n){
            JSONObject b=n.optJSONObject("bonus");
            long cap=b!=null&&key.equals(b.optString("slot"))?Math.max(limit,b.optLong("slotCap")):limit;
            return Math.max(0,cap-used(n));
        }
        void charge(JSONObject n,int ms)throws Exception{
            if(key.isEmpty())return;
            JSONObject ledger=n.optJSONObject("slotUsage");if(ledger==null)ledger=new JSONObject();
            ledger.put(key,used(n)+ms);n.put("slotUsage",ledger);
        }
    }
    private static Slot scheduled(JSONObject row,long now){
        String key=row.optString("start");
        return new Slot(key,at(now,Quota.minute(key),0),at(now,end(row.optString("end")),0),row.optInt("minutes")*60000L);
    }
    static Slot current(JSONObject n,long now){
        int t=minute(now);
        if(!enabled(n)){
            int a=Quota.minute(n.optString("start","17:00")),b=Quota.minute(n.optString("end","20:00"));
            if(!Quota.inWindow(t,a,b))return null;
            return new Slot("",at(now,a,a>t?-1:0),at(now,b,b<=t?1:0),UNLIMITED);
        }
        JSONObject config=n.optJSONObject("schedule");
        JSONArray rows=config.optJSONArray(kind(config,now));
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(t>=Quota.minute(row.optString("start"))&&t<end(row.optString("end")))return scheduled(row,now);
        }
        return null;
    }
    static long next(JSONObject n,long time,long now){
        if(!enabled(n)){
            if(current(n,time)!=null)return time;
            int start=Quota.minute(n.optString("start","17:00"));
            return at(time,start,minute(time)>=start?1:0);
        }
        JSONObject config=n.optJSONObject("schedule");
        long tomorrow=at(now,0,1);
        for(int offset=0;offset<7*(MAX_DATES+1)+1;offset++){
            long day=at(time,0,offset);JSONArray rows=config.optJSONArray(kind(config,day));
            for(int i=0;i<rows.length();i++){
                Slot s=scheduled(rows.optJSONObject(i),day);
                if(s.until<=time||day<tomorrow&&s.left(n)<=0)continue;
                return Math.max(time,s.start);
            }
        }
        return 0;
    }
    static long dailyCap(JSONObject n){
        JSONObject b=n.optJSONObject("bonus");
        return Math.max(n.optInt("daily",30)*60000L,b==null?0:b.optLong("dailyCap"));
    }
    static long sessionCap(JSONObject n){
        JSONObject b=n.optJSONObject("bonus");
        return Math.max(n.optInt("single",15)*60000L,b==null?0:b.optLong("sessionCap"));
    }
    static boolean oneMore(JSONObject n){return n.optBoolean("extraEpisode");}
    static boolean quiet(JSONObject n,long now){
        return n.optBoolean("bedtimeEnabled")&&Quota.inWindow(minute(now),Quota.minute(n.optString("quietFrom","19:30")),Quota.minute(n.optString("quietTo","21:00")));
    }
    static long allowance(JSONObject n,long now){
        Slot s=current(n,now);if(s==null)return 0;
        return Math.max(0,Math.min(Math.min(s.until-now,s.left(n)),
            Math.min(dailyCap(n)-n.optLong("usedMs"),sessionCap(n)-n.optLong("sessionMs"))));
    }
    static boolean fits(JSONObject n,long now,long duration,boolean suggest){
        if(oneMore(n))return duration>0;
        String mode=n.optString("fitMode","gentle");
        if(!suggest&&"gentle".equals(mode))return true;
        long available=allowance(n,now);
        long extra="flex".equals(mode)?60000L*n.optInt("flexMinutes",2):0;
        return duration>0&&available>0&&duration<=available+extra;
    }
    static void validateFit(JSONObject n,JSONObject in)throws Exception{
        String mode=in.getString("fitMode");
        if(!Arrays.asList("gentle","fit","flex").contains(mode))throw new IllegalArgumentException("请选择有效的开播策略");
        n.put("fitMode",mode).put("flexMinutes",integer(in,"flexMinutes",1,15));
    }
}
