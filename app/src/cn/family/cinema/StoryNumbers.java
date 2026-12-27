package cn.family.cinema;

import java.util.*;
import org.json.*;

/** Allocate from the visible order once, then keep identities across insertions and removals. */
final class StoryNumbers {
    private static int free(Set<Integer> taken,int next){
        while(next<=99999&&taken.contains(next))next++;
        if(next>99999){next=1;while(taken.contains(next))next++;}
        if(next>99999)throw new IllegalArgumentException("编号已用完，请修改旧编号");
        return next;
    }
    static void assign(JSONObject root,JSONArray items,JSONObject metadata)throws Exception{
        JSONArray groups=SeriesCatalog.build(items,metadata);
        Map<String,JSONObject> originals=new HashMap<>();
        for(int i=0;i<items.length();i++)originals.put(items.getJSONObject(i).getString("id"),items.getJSONObject(i));
        Set<Integer> reserved=new HashSet<>();
        for(Iterator<String> keys=metadata.keys();keys.hasNext();){
            JSONObject m=metadata.optJSONObject(keys.next());
            if(m!=null&&m.optInt("storyNumber")>0)reserved.add(m.getInt("storyNumber"));
        }
        int next=root.optInt("nextStory",1);
        for(int i=0;i<groups.length();i++){
            JSONObject g=groups.getJSONObject(i);String key=g.getString("key");
            JSONObject m=metadata.optJSONObject(key);
            if(m==null){m=new JSONObject();metadata.put(key,m);}
            if(m.optInt("storyNumber")<=0){
                next=free(reserved,next);m.put("storyNumber",next);reserved.add(next++);
            }
            JSONObject counters=m.optJSONObject("numberCounters");
            if(counters==null){counters=new JSONObject();m.put("numberCounters",counters);}
            JSONArray seasons=g.getJSONArray("seasons");
            for(int j=0;j<seasons.length();j++){
                JSONObject season=seasons.getJSONObject(j);String number=String.valueOf(season.getInt("number"));
                JSONArray entries=season.getJSONArray("episodes");Set<Integer> used=new HashSet<>();
                int cursor=counters.optInt(number,1);
                for(int k=0;k<entries.length();k++){
                    JSONObject item=originals.get(entries.getJSONObject(k).getString("id"));
                    int saved=item.optInt("storyNumber");
                    if(saved>0&&!used.add(saved))item.remove("storyNumber");
                }
                for(int k=0;k<entries.length();k++){
                    JSONObject item=originals.get(entries.getJSONObject(k).getString("id"));
                    if(item.optInt("storyNumber")>0)continue;
                    cursor=free(used,cursor);item.put("storyNumber",cursor);used.add(cursor++);
                }
                counters.put(number,cursor);
            }
        }
        root.put("nextStory",next);
    }
    static void validate(JSONObject metadata,String key,int requested)throws Exception{
        if(requested<1||requested>99999)throw new IllegalArgumentException("小熊编号应为 1–99999");
        for(Iterator<String> keys=metadata.keys();keys.hasNext();){
            String other=keys.next();JSONObject meta=metadata.optJSONObject(other);
            if(!other.equals(key)&&meta!=null&&meta.optInt("storyNumber")==requested)
                throw new IllegalArgumentException("这个编号已有节目使用，请换一个");
        }
    }
    static int index(JSONArray list,int number,boolean fixed){
        if(number<1)return -1;
        for(int i=0;i<list.length();i++){
            JSONObject card=list.optJSONObject(i);
            if(card!=null&&(fixed?card.optInt("storyNumber",i+1):i+1)==number)return i;
        }
        return -1;
    }
}
