package cn.family.cinema;

import java.util.*;
import org.json.*;

/** A playlist projection of immutable source time ranges. The media file is never edited. */
final class VirtualEpisodes {
    static final int LIMIT=200;
    static final long MIN_PART=1000;
    static final String[] PUBLIC={"collectionId","originalTitle","sourceDurationMs","clipStartMs","clipEndMs","part","layoutId"};
    static String source(JSONObject e){return e.optString("collectionId",e.optString("id"));}
    static boolean split(JSONObject e){return e!=null&&e.has("collectionId");}
    static long start(JSONObject e){return split(e)?e.optLong("clipStartMs"):0;}
    static long end(JSONObject e){return split(e)?e.optLong("clipEndMs"):0;}
    static int length(JSONObject e,int actual){
        if(!split(e))return Math.max(0,actual);
        long begin=start(e),finish=end(e);
        if(actual<=0||Math.abs(e.optLong("sourceDurationMs")-actual)>1500L||begin>=actual||finish<=begin)return 0;
        return (int)Math.max(0,Math.min(finish,actual)-begin);
    }
    static int relative(JSONObject e,int absolute,int actual){
        return split(e)?(int)Math.max(0,Math.min((long)length(e,actual),absolute-start(e))):Math.max(0,absolute);
    }
    static long absolute(JSONObject e,long relative,int actual){
        return start(e)+Math.max(0,Math.min(relative,length(e,actual)));
    }
    static JSONObject original(JSONObject current)throws Exception{
        JSONObject original=new JSONObject(current.toString());
        if(split(current)){
            original.put("id",source(current)).put("title",current.getString("originalTitle"))
                .put("durationMs",current.getLong("sourceDurationMs"));
            original.remove("storyNumber");
            if(current.has("originalNumber"))original.put("storyNumber",current.getInt("originalNumber"));
            original.remove("originalNumber");
            for(String key:PUBLIC)original.remove(key);
        }
        return original;
    }
    private static String range(long begin,long end){return begin+"-"+end;}
    static JSONArray build(JSONObject current,List<JSONObject> previous,JSONArray cuts,long total)throws Exception{
        if(total<=0||total>Integer.MAX_VALUE)throw new IllegalArgumentException("还没有可信的原片时长，请先播放一次或刷新片库时长");
        if(cuts.length()<2||cuts.length()>LIMIT)throw new IllegalArgumentException("每个合集可拆为 2–200 集");
        Map<String,JSONObject> reusable=new HashMap<>();
        for(JSONObject old:previous)if(split(old))reusable.put(range(start(old),end(old)),old);
        JSONObject original=original(current);String layout=UUID.randomUUID().toString();
        JSONArray result=new JSONArray();long begin=0;
        for(int i=0;i<cuts.length();i++){
            JSONObject cut=cuts.getJSONObject(i);
            if(cut.getDouble("startMs")!=begin)throw new IllegalArgumentException("第一集必须从 00:00 开始，分集点请使用整数毫秒");
            long finish=i+1==cuts.length()?total:cuts.getJSONObject(i+1).getLong("startMs");
            if(finish>total||finish-begin<MIN_PART)throw new IllegalArgumentException("分集点应依次递增，每集至少 1 秒，并且不能超过原片时长");
            String title=cut.optString("title").trim();
            if(title.isEmpty())title="第 "+(i+1)+" 集";
            if(title.length()>100||title.matches(".*[\\p{Cntrl}].*"))throw new IllegalArgumentException("每个分集标题最多 100 字，请使用单行文字");
            JSONObject old=reusable.get(range(begin,finish)),entry=new JSONObject(original.toString());
            if(original.has("storyNumber"))entry.put("originalNumber",original.getInt("storyNumber"));
            entry.remove("storyNumber");
            if(old!=null&&old.has("storyNumber"))entry.put("storyNumber",old.getInt("storyNumber"));
            else if(!split(current)&&i==0&&original.has("storyNumber"))entry.put("storyNumber",original.getInt("storyNumber"));
            entry.put("collectionId",source(current)).put("originalTitle",original.getString("title"))
                .put("id",old==null?UUID.randomUUID().toString():old.getString("id"))
                .put("part",i+1).put("title",title).put("clipStartMs",begin).put("clipEndMs",finish)
                .put("durationMs",finish-begin).put("sourceDurationMs",total).put("layoutId",layout);
            result.put(entry);begin=finish;
        }
        return result;
    }
}
