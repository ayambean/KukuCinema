package cn.family.cinema;

import java.util.*;
import java.util.regex.Pattern;
import org.json.*;

/** Reversible display links. Both approved rows and both original bookmark records remain stored. */
final class DuplicateLinks {
    static final String FIELD="foldedInto";
    private static final Pattern NOTES=Pattern.compile("【[^】]*】|\\[[^\\]]*\\]");
    private static final Pattern SPACES=Pattern.compile("[\\s._—-]+");
    private static String matchKey(JSONObject e)throws Exception{
        if(!"mac".equals(e.optString("source"))||VirtualEpisodes.split(e)||e.optLong("durationMs")<=0)return "";
        String title=e.optString("title");
        int number=SeriesCatalog.episode(title);
        if(number<=0)return "";
        String name=SPACES.matcher(NOTES.matcher(title).replaceAll("")).replaceAll("").toLowerCase(Locale.ROOT);
        if(name.isEmpty())return "";
        return SeriesCatalog.key(e)+"|"+SeriesCatalog.season(SeriesCatalog.location(e))+"|"+number+"|"+e.getLong("durationMs")+"|"+name;
    }
    static boolean eligible(JSONObject old,JSONObject live)throws Exception{
        if(old==null||live==null||live.has(FIELD)||old.optString("id").equals(live.optString("id"))||
           old.optString("macPath").isEmpty()||live.optString("macPath").isEmpty()||
           old.optString("macPath").equals(live.optString("macPath")))return false;
        long bytes=old.optLong("fileSize");
        if(bytes>0&&live.optLong("fileSize")>0&&bytes!=live.optLong("fileSize"))return false;
        String key=matchKey(old);
        return !key.isEmpty()&&key.equals(matchKey(live));
    }
    static Set<String> saved(JSONObject config){
        Set<String> keep=new HashSet<>();
        for(String key:FamilyLists.KEYS){
            JSONArray list=config.optJSONArray(key);
            if(list!=null)for(int j=0;j<list.length();j++)keep.add(list.optString(j));
        }
        keep.add(config.optString("finalId"));
        return keep;
    }
    static LinkedHashMap<String,String> suggest(JSONArray all,Set<String> missing,Set<String> healthy,Set<String> keep)throws Exception{
        LinkedHashMap<String,String> pairs=new LinkedHashMap<>();
        if(missing.isEmpty()||healthy.isEmpty())return pairs;
        // Only consider a key if exactly two original rows share it, one confirmed 404/410 and one healthy.
        Map<String,List<JSONObject>> buckets=new LinkedHashMap<>();
        for(int i=0;i<all.length();i++){
            JSONObject e=all.getJSONObject(i);String key=matchKey(e);
            if(!key.isEmpty())buckets.computeIfAbsent(key,k->new ArrayList<>()).add(e);
        }
        for(List<JSONObject> candidates:buckets.values()){
            if(candidates.size()!=2)continue;
            JSONObject a=candidates.get(0),b=candidates.get(1);
            if(!missing.contains(a.optString("id"))){JSONObject t=a;a=b;b=t;}
            String old=a.optString("id"),live=b.optString("id");
            if(!a.has(FIELD)&&missing.contains(old)&&healthy.contains(live)&&!keep.contains(old)&&eligible(a,b))pairs.put(old,live);
        }
        return pairs;
    }
    static LinkedHashMap<String,String> stored(JSONArray items){
        LinkedHashMap<String,String> links=new LinkedHashMap<>();
        if(items!=null)for(int i=0;i<items.length();i++){
            JSONObject row=items.optJSONObject(i);
            if(row!=null&&row.has(FIELD))links.put(row.optString("id"),row.optString(FIELD));
        }
        return links;
    }
    static void validate(JSONArray items,JSONObject config)throws Exception{
        Map<String,String> links=stored(items);
        if(links.isEmpty())return;
        Set<String> keep=saved(config),seen=new HashSet<>();
        Map<String,JSONObject> idx=new HashMap<>();
        for(int i=0;i<items.length();i++){
            JSONObject e=items.getJSONObject(i);idx.put(e.getString("id"),e);
        }
        for(Map.Entry<String,String> e:links.entrySet()){
            if(!seen.add(e.getValue())||keep.contains(e.getKey())||!eligible(idx.get(e.getKey()),idx.get(e.getValue())))
                throw new IllegalArgumentException("折叠关系已变化，请刷新片库");
        }
    }
    /** Merge only for display, selecting the newest progress even if an older row is unfinished. */
    static Map<String,JSONObject> project(Map<String,JSONObject> points,Map<String,String> links)throws Exception{
        if(links.isEmpty())return points;
        LinkedHashMap<String,JSONObject> result=new LinkedHashMap<>();
        for(Map.Entry<String,JSONObject> pair:points.entrySet()){
            String id=pair.getKey(),key=links.getOrDefault(id,id);
            JSONObject p=pair.getValue(),existing=result.get(key);
            if(existing!=null&&(existing.optLong("lastSeenAt")>p.optLong("lastSeenAt")||
                    (!key.equals(id)&&existing.optLong("lastSeenAt")==p.optLong("lastSeenAt"))))continue;
            if(!key.equals(id))p=new JSONObject(p.toString()).put("itemId",key);
            result.remove(key);result.put(key,p);
        }
        return result;
    }
}
