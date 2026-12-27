package cn.family.cinema;

import java.io.File;
import java.util.*;
import org.json.*;

/** Child shelves contain only references to approved episodes. No playback permits live here. */
final class FamilyLists {
    static final String[] KEYS={"favorites","later","tonight","bedtime"};
    static final int LIMIT=120;
    static boolean has(JSONArray values,String id){
        if(values!=null)for(int i=0;i<values.length();i++)if(id.equals(values.optString(i)))return true;
        return false;
    }
    static String last(JSONObject n,String today){
        return today.equals(n.optString("tonightDay"))?n.optString("finalId"):"";
    }
    static JSONArray get(JSONObject n,String key,String date){
        if(!Arrays.asList(KEYS).contains(key))throw new IllegalArgumentException("没有这份片单");
        if("tonight".equals(key)&&!date.equals(n.optString("tonightDay")))return new JSONArray();
        JSONArray ids=n.optJSONArray(key);return ids==null?new JSONArray():ids;
    }
    static JSONArray checked(JSONArray ids,Set<String> approved)throws Exception{
        if(ids.length()>LIMIT)throw new IllegalArgumentException("每份片单最多 "+LIMIT+" 集");
        Set<String> seen=new HashSet<>();JSONArray result=new JSONArray();
        for(int i=0;i<ids.length();i++){
            String id=ids.getString(i);
            if(!approved.contains(id)||!seen.add(id))throw new IllegalArgumentException("节目重复或已移除，请刷新片单");
            result.put(id);
        }
        return result;
    }
    static void prune(JSONObject n,Set<String> approved)throws Exception{
        for(String key:KEYS){
            JSONArray old=n.optJSONArray(key);if(old==null)continue;
            JSONArray fresh=new JSONArray();
            for(int i=0;i<old.length();i++)if(approved.contains(old.optString(i)))fresh.put(old.optString(i));
            if(old.length()!=fresh.length())n.put(key,fresh);
        }
        if(!approved.contains(n.optString("finalId")))n.remove("finalId");
        if(n.optBoolean("bedtimeEnabled")&&(n.optJSONArray("bedtime")==null||n.optJSONArray("bedtime").length()==0))
            n.put("bedtimeEnabled",false);
    }
    static String adjacent(JSONArray ids,String id,int step){
        for(int i=0;i<ids.length();i++)if(id.equals(ids.optString(i)))return ids.optString(i+step,"");
        return null;
    }
    static final class Choice {
        final JSONObject item,point,series;
        final long remaining;
        final String id;
        int priority;
        Choice(JSONObject e,JSONObject p,JSONObject g){
            item=e;point=p;series=g;id=e.optString("id");
            long d=p!=null&&p.optLong("durationMs")>0?p.optLong("durationMs"):e.optLong("durationMs");
            remaining=d-WatchLog.resumePosition(p,d);
        }
        boolean done(){return point!=null&&point.optBoolean("completed");}
        boolean resume(){return point!=null&&!done()&&point.optLong("positionMs")>0;}
        JSONObject card()throws Exception{
            return new JSONObject().put("id",id).put("title",item.optString("title"))
                .put("series",series.optString("title")).put("seriesKey",series.optString("key"))
                .put("coverTitle",series.optString("coverTitle")).put("summary",series.optString("summary"))
                .put("curated",series.optBoolean("curated")||series.optBoolean("wide")).put("season",SeriesCatalog.season(SeriesCatalog.location(item)))
                .put("number",item.optInt("part",SeriesCatalog.episode(item.optString("title")))).put("seasons",series.optInt("seasonCount",1))
                .put("remainingMs",Math.max(0,remaining)).put("resume",resume()).put("completed",done())
                .put("storyNumber",item.optInt("storyNumber")).put("positionMs",resume()?point.optLong("positionMs"):0);
        }
    }
    // Per-screen snapshot, never recomputed by the 250 ms playback timer.
    static final class Shelf {
        final JSONArray cards=new JSONArray();
        String emptyReason="";
    }
    static Shelf cards(State state,String shelf,JSONObject n,JSONArray series,Map<String,JSONObject> items,
            Map<String,JSONObject> progress,long now)throws Exception{
        boolean quiet=FamilySchedule.quiet(n,now);
        String date=FamilySchedule.date(now);
        boolean picks="picks".equals(shelf),recent="new".equals(shelf),resume="resume".equals(shelf);
        JSONArray chosen=picks||recent||resume?null:get(n,shelf,date),tonight=get(n,"tonight",date);
        Map<String,Integer> plan=new HashMap<>();
        for(int i=0;i<tonight.length();i++)plan.put(tonight.getString(i),i);
        Set<String> later=new HashSet<>(),bedtime=new HashSet<>();
        for(String key:new String[]{"later","bedtime"}){
            JSONArray ids=get(n,key,date);
            for(int i=0;i<ids.length();i++)("later".equals(key)?later:bedtime).add(ids.getString(i));
        }
        List<Choice> ranked=new ArrayList<>();Map<String,Choice> index=new HashMap<>();
        for(int g=0;g<series.length();g++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            JSONObject group=series.getJSONObject(g);JSONArray episodes=group.getJSONArray("episodes");
            for(int i=0;i<episodes.length();i++){
                String id=episodes.getJSONObject(i).getString("id");
                JSONObject e=items.get(id);
                if(e==null||quiet&&!bedtime.contains(id))continue;
                Choice c=new Choice(e,progress.get(id),group);
                if(chosen!=null||recent){index.put(id,c);continue;}
                if(resume&&!c.resume())continue;
                if(picks){
                    if(!FamilySchedule.fits(n,now,c.remaining,true))continue;
                    if(c.done()&&!plan.containsKey(id)&&!later.contains(id))continue;
                    c.priority=plan.containsKey(id)?plan.get(id):later.contains(id)?LIMIT:c.resume()?LIMIT+1:LIMIT+2;
                }
                ranked.add(c);
            }
        }
        if(chosen!=null){
            for(int i=0;i<chosen.length();i++){
                Choice c=index.get(chosen.optString(i));if(c!=null)ranked.add(c);
            }
        }else if(recent){
            JSONArray all=n.optJSONArray("items");
            if(all!=null)for(int i=all.length()-1;i>=0&&ranked.size()<30;i--){
                Choice c=index.get(all.getJSONObject(i).getString("id"));if(c!=null)ranked.add(c);
            }
        }else ranked.sort((a,b)->{
            int result=Integer.compare(a.priority,b.priority);
            if(result!=0)return result;
            return Long.compare(b.point==null?0:b.point.optLong("lastSeenAt"),a.point==null?0:a.point.optLong("lastSeenAt"));
        });
        Shelf result=new Shelf();
        JSONArray out=result.cards;Set<String> used=new HashSet<>(),usedSeries=new HashSet<>();
        boolean unavailable=false;
        LocalFiles files=null;
        for(int pass=0;pass<(picks?2:1);pass++){
            for(Choice c:ranked){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                String key=c.series.optString("key");
                if(used.contains(c.id)||picks&&pass==0&&usedSeries.contains(key)&&!plan.containsKey(c.id))continue;
                if(picks){
                    String type=c.item.optString("source");
                    if("mac".equals(type)){
                        if((!state.macOnline||c.item.optString("streamPath").isEmpty())&&!state.hasOffline(c.item)){
                            unavailable=true;continue;
                        }
                    }else if("local".equals(type)||"phone".equals(type)||c.item.optString("uri").startsWith("/")){
                        try{
                            if(files==null)files=LocalFiles.device();
                            File file="phone".equals(type)?state.phoneFile(c.item):"local".equals(type)?
                                files.resolve(c.item):files.allowed(c.item.getString("uri"));
                            if(!file.isFile()||!file.canRead())continue;
                        }catch(Exception ignored){continue;}
                    }else if(!state.networkOnline)continue;
                }
                JSONObject card=c.card();
                if(card.optBoolean("curated")&&usedSeries.contains(key))card.put("episodeStill",true);
                out.put(card);used.add(c.id);usedSeries.add(key);
                if(out.length()>=(picks?3:LIMIT))return result;
            }
        }
        if(out.length()==0&&unavailable)result.emptyReason="当前无可用片源，请检查服务器连接";
        return result;
    }
}
