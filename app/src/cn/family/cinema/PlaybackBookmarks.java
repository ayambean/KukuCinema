package cn.family.cinema;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Per-approved-item checkpoints. No titles, URIs, or playback events are copied here. */
final class PlaybackBookmarks {
    private static final int BUCKETS=64;
    private final File directory;
    private final AtomicFile index;
    private final LinkedHashMap<String,JSONObject> latest=new LinkedHashMap<>();
    private final Map<Integer,JSONObject> buckets=new HashMap<>();
    private String epoch;

    PlaybackBookmarks(File files,JSONArray history)throws Exception{
        this(files,history,"progress-v1");
    }
    PlaybackBookmarks(File files,JSONArray history,String slot)throws Exception{
        if(!slot.matches("progress-v1|progress-[0-9a-f]{48}"))throw new IOException("进度目录无效");
        directory=new File(files,slot);
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("无法创建续看目录");
        index=new AtomicFile(new File(directory,"index.json"));
        try{epoch=read(index).getString("epoch");}catch(FileNotFoundException missing){epoch=null;}
        if(epoch==null){
            epoch=UUID.randomUUID().toString();
            long cutoff=System.currentTimeMillis()-90L*86400000;
            for(int i=Math.max(0,history.length()-1000);i<history.length();i++){
                JSONObject record=history.getJSONObject(i);
                if(record.optLong("startedAt")>=cutoff)update(record,false);
            }
            for(int key:buckets.keySet())flush(key);
            write(index,new JSONObject().put("epoch",epoch));
        }else{
            List<JSONObject> points=new ArrayList<>();
            for(int i=0;i<BUCKETS;i++){
                JSONObject stored;
                try{stored=read(file(i));}catch(FileNotFoundException absent){continue;}
                if(!epoch.equals(stored.optString("epoch")))continue;
                JSONObject batch=stored.getJSONObject("points");buckets.put(i,batch);
                for(Iterator<String> keys=batch.keys();keys.hasNext();)points.add(batch.getJSONObject(keys.next()));
            }
            points.sort(Comparator.comparingLong(p->p.optLong("lastSeenAt")));
            for(JSONObject p:points)latest.put(p.getString("itemId"),p);
        }
    }
    private AtomicFile file(int i){return new AtomicFile(new File(directory,"part-"+i+".json"));}
    private static JSONObject read(AtomicFile f)throws Exception{
        return new JSONObject(new String(f.readFully(),StandardCharsets.UTF_8));
    }
    private static void write(AtomicFile f,JSONObject obj)throws Exception{
        FileOutputStream out=f.startWrite();
        try{out.write(obj.toString().getBytes(StandardCharsets.UTF_8));f.finishWrite(out);}
        catch(Exception e){f.failWrite(out);throw e;}
    }
    private void flush(int i)throws Exception{
        write(file(i),new JSONObject().put("epoch",epoch).put("points",buckets.get(i)));
    }
    private static int bucket(String id){return id.hashCode()&(BUCKETS-1);}
    void update(JSONObject record,boolean persist)throws Exception{
        String id=record.optString("itemId");
        boolean done=WatchLog.completed(record);
        if(id.isEmpty()||record.optBoolean("preview")||(!done&&!"mapped".equals(record.optString("endReason"))&&record.optLong("positionMs")<=0&&record.optLong("watchedMs")<=0))return;
        JSONObject p=new JSONObject().put("itemId",id).put("completed",done)
            .put("positionMs",Math.max(0,record.optLong("positionMs")))
            .put("durationMs",Math.max(0,record.optLong("durationMs")))
            .put("lastSeenAt",record.optLong("lastSeenAt",record.optLong("startedAt")))
            .put("endReason",record.optString("endReason"));
        int i=bucket(id);
        JSONObject batch=buckets.computeIfAbsent(i,k->new JSONObject());
        JSONObject old=batch.optJSONObject(id);
        batch.put(id,p);
        try{if(persist)flush(i);}catch(Exception e){batch.put(id,old);throw e;}
        latest.remove(id);latest.put(id,p);
    }
    // Saved points are replaced, never mutated in place.
    Map<String,JSONObject> snapshot(){return new LinkedHashMap<>(latest);}
    JSONObject point(String id)throws Exception{
        JSONObject p=latest.get(id);if(p==null)return null;
        JSONObject out=new JSONObject();
        for(Iterator<String> keys=p.keys();keys.hasNext();){String key=keys.next();out.put(key,p.get(key));}
        return out;
    }
    // The TV shows one card. Avoid copying every stored point or touching media paths.
    String homeId(Set<String> approved){
        String last="",unfinished="";
        for(Map.Entry<String,JSONObject> e:latest.entrySet()){
            String id=e.getKey();
            if(!approved.contains(id))continue;
            last=id;
            if(!e.getValue().optBoolean("completed"))unfinished=id;
        }
        return unfinished.isEmpty()?last:unfinished;
    }
    JSONArray recent(JSONArray approved,int limit)throws Exception{
        Set<String> allowed=new HashSet<>();
        for(int i=0;i<approved.length();i++)allowed.add(approved.getJSONObject(i).getString("id"));
        List<String> ids=new ArrayList<>(latest.keySet());
        JSONArray out=new JSONArray();
        for(int i=ids.size()-1;i>=0&&out.length()<limit;i--)if(allowed.contains(ids.get(i)))out.put(point(ids.get(i)));
        return out;
    }
    void replaceRanges(Set<String> obsolete,List<JSONObject> mapped)throws Exception{
        // Group disk writes when one completed movie becomes many finished parts.
        Set<Integer> changed=new HashSet<>();
        for(JSONObject p:mapped){update(p,false);changed.add(bucket(p.getString("itemId")));}
        if(!mapped.isEmpty()){
            List<JSONObject> ordered=new ArrayList<>(latest.values());
            ordered.sort(Comparator.comparingLong(p->p.optLong("lastSeenAt")));
            latest.clear();
            for(JSONObject p:ordered)latest.put(p.getString("itemId"),p);
        }
        for(int key:changed)flush(key);
        forget(obsolete);
    }
    void forget(Collection<String> ids)throws Exception{
        Set<Integer> changed=new HashSet<>();
        for(String id:ids){
            if(latest.remove(id)==null)continue;
            int i=bucket(id);buckets.get(i).remove(id);changed.add(i);
        }
        for(int key:changed)flush(key);
    }
    void discardGeneration(){
        // Only this app's generated bucket files, never a file chosen by the client.
        File[] files=directory.listFiles();
        if(files!=null)for(File f:files)if(f.getName().matches("(index|part-[0-9]{1,2})[.]json([.](bak|new))?"))f.delete();
        directory.delete();
    }
    void clear()throws Exception{
        String replacement=UUID.randomUUID().toString();
        // Switch generations first. A power loss must never revive a deleted checkpoint.
        write(index,new JSONObject().put("epoch",replacement));
        epoch=replacement;latest.clear();buckets.clear();
        for(int i=0;i<BUCKETS;i++){
            File f=new File(directory,"part-"+i+".json");
            for(String suffix:new String[]{"",".bak",".new"}){
                File part=new File(f.getPath()+suffix);
                if(part.exists()&&!part.delete())throw new IOException("无法清理旧的续看文件，请重试");
            }
        }
    }
}
