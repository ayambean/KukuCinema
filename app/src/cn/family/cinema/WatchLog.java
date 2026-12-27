package cn.family.cinema;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Playback-only audit log; quota reservations are deliberately not counted as watched time. */
final class WatchLog {
    private final AtomicFile disk;
    private PlaybackBookmarks bookmarks;
    private JSONArray records=new JSONArray();
    private JSONObject active;
    private long lastSave;
    private boolean removedWhilePlaying;
    private volatile long cleared;
    long clearRevision(){return cleared;}
    WatchLog(File directory)throws Exception{this(directory,"progress-v1");}
    WatchLog(File directory,String slot)throws Exception{
        disk=new AtomicFile(new File(directory,"watch-history.json"));
        try{records=new JSONArray(new String(disk.readFully(),StandardCharsets.UTF_8));}catch(FileNotFoundException e){}
        boolean recovered=false;
        for(int i=0;i<records.length();i++){JSONObject r=records.getJSONObject(i);if(r.optLong("endedAt")==0){r.put("endedAt",r.optLong("lastSeenAt",r.optLong("startedAt"))).put("endEstimated",true).put("endReason","interrupted").put("status","ended");event(r,"interrupted",r.optLong("endedAt"),"异常退出；结束时间为最后一次记录时间");recovered=true;}}
        bookmarks=new PlaybackBookmarks(directory,records,slot);
        if(recovered)save();
    }
    private void save()throws Exception{
        if(active!=null&&!removedWhilePlaying)bookmarks.update(active,true);
        long cutoff=System.currentTimeMillis()-90L*86400000;JSONArray trimmed=new JSONArray();int start=Math.max(0,records.length()-1000);
        for(int i=start;i<records.length();i++){JSONObject r=records.getJSONObject(i);if(r==active||r.optLong("startedAt")>=cutoff)trimmed.put(r);}records=trimmed;
        FileOutputStream out=null;try{out=disk.startWrite();out.write(records.toString().getBytes(StandardCharsets.UTF_8));disk.finishWrite(out);lastSave=android.os.SystemClock.elapsedRealtime();}catch(Exception e){if(out!=null)disk.failWrite(out);throw e;}
    }
    private static void event(JSONObject r,String type,long time,String detail)throws Exception{
        JSONArray events=r.optJSONArray("events");if(events==null){events=new JSONArray();r.put("events",events);}
        if(events.length()<200)events.put(new JSONObject().put("type",type).put("at",time).put("positionMs",r.optLong("positionMs")).put("detail",detail));else r.put("eventsTruncated",true);
    }
    synchronized void begin(JSONObject item,String seriesTitle,int position,int duration)throws Exception{begin(item,seriesTitle,position,duration,false);}
    private void begin(JSONObject item,String seriesTitle,int position,int duration,boolean preview)throws Exception{
        if(active!=null)finish("switch",active.optInt("positionMs"));
        removedWhilePlaying=false;
        long now=System.currentTimeMillis();active=new JSONObject().put("id",UUID.randomUUID().toString()).put("itemId",item.getString("id")).put("title",item.optString("title")).put("series",seriesTitle).put("episode",SeriesCatalog.episode(item.optString("title"))).put("startedAt",now).put("endedAt",0).put("lastSeenAt",now).put("watchedMs",0).put("positionMs",position).put("durationMs",duration).put("timezone",TimeZone.getDefault().getID()).put("status","playing");
        if(preview)active.put("preview",true);
        records.put(active);event(active,"play",now,"");save();
    }
    synchronized void beginPreview(JSONObject item,String series,int position,int duration)throws Exception{begin(item,series,position,duration,true);}
    synchronized boolean isActive(){return active!=null;}
    synchronized JSONObject currentPlayback()throws Exception{
        if(active==null)return null;
        JSONObject out=new JSONObject();
        for(String key:new String[]{"series","title","status","positionMs","durationMs"})out.put(key,active.opt(key));
        return out;
    }
    synchronized void progress(long watchedMs,int position,int duration)throws Exception{
        if(active==null)return;active.put("watchedMs",active.optLong("watchedMs")+Math.max(0,watchedMs)).put("positionMs",Math.max(0,position)).put("durationMs",Math.max(0,duration)).put("lastSeenAt",System.currentTimeMillis());
        if(android.os.SystemClock.elapsedRealtime()-lastSave>=5000)save();
    }
    synchronized void mark(String type,int position,String detail)throws Exception{
        if(active==null)return;long now=System.currentTimeMillis();active.put("positionMs",Math.max(0,position)).put("lastSeenAt",now);
        if(type.equals("pause"))active.put("status","paused");if(type.equals("buffering"))active.put("status","buffering");if(type.equals("resume")||type.equals("buffered"))active.put("status","playing");
        event(active,type,now,detail);save();
    }
    synchronized void finish(String reason,int position)throws Exception{
        if(active==null)return;long now=System.currentTimeMillis();active.put("positionMs",Math.max(0,position)).put("lastSeenAt",now).put("endedAt",now).put("endReason",reason).put("endEstimated",false).put("status","ended");event(active,reason,now,"");save();active=null;
    }
    static boolean completed(JSONObject r){String reason=r.optString("endReason");return reason.equals("completed")||reason.equals("completed_limit");}
    static int resumePosition(JSONObject r,long actualDuration){
        if(r==null||completed(r)||actualDuration<=0)return 0;
        long position=r.optLong("positionMs");
        // A replaced/shortened file must not seek beyond its new duration.
        return position>0&&position<actualDuration?(int)Math.min(Integer.MAX_VALUE,position):0;
    }
    synchronized String homeId(Set<String> approved){return bookmarks.homeId(approved);}
    synchronized JSONArray recent(JSONArray approved,int limit)throws Exception{return bookmarks.recent(approved,limit);}
    synchronized Map<String,JSONObject> points(){return bookmarks.snapshot();}
    synchronized JSONObject point(String id)throws Exception{return bookmarks.point(id);}
    /**
     * Re-project bookmarks in source time. A range is complete only when every
     * second is covered by already completed parts. Unknown gaps stay unwatched.
     * Retain the newest unfinished position inside each newly created range.
     */
    synchronized void repartition(List<JSONObject> previous,JSONArray replacement,long total)throws Exception{
        Set<String> obsolete=new HashSet<>();
        Map<String,JSONObject> saved=new HashMap<>();
        for(JSONObject old:previous){
            String id=old.getString("id");obsolete.add(id);
            JSONObject point=bookmarks.point(id);
            if(point!=null)saved.put(id,point);
        }
        List<JSONObject> mapped=new ArrayList<>();
        for(int i=0;i<replacement.length();i++){
            JSONObject item=replacement.getJSONObject(i);String id=item.getString("id");
            if(obsolete.remove(id))continue; // Same interval, including title-only edits.
            long from=VirtualEpisodes.start(item),to=VirtualEpisodes.split(item)?VirtualEpisodes.end(item):total;
            long prefix=from,prefixTime=0,at=-1,seen=-1;
            for(JSONObject old:previous){
                JSONObject p=saved.get(old.getString("id"));if(p==null)continue;
                long begin=VirtualEpisodes.start(old),end=VirtualEpisodes.split(old)?VirtualEpisodes.end(old):total;
                if(begin>=to||end<=from)continue;
                long time=p.optLong("lastSeenAt");
                if(p.optBoolean("completed")){
                    if(begin<=prefix&&end>prefix){prefix=Math.min(to,end);prefixTime=Math.max(prefixTime,time);}
                }else{
                    long position=begin+p.optLong("positionMs");
                    if(position>=from&&position<to&&position<end&&time>=seen){at=position;seen=time;}
                }
            }
            boolean complete=prefix==to;
            if(at<0&&prefix==from)continue;
            if(complete||at<0){at=prefix;seen=prefixTime;}
            mapped.add(new JSONObject().put("itemId",id).put("durationMs",to-from).put("positionMs",at-from)
                .put("lastSeenAt",seen).put("endReason",complete?"completed":"mapped"));
        }
        bookmarks.replaceRanges(obsolete,mapped);
    }
    synchronized void forget(Collection<String> ids)throws Exception{
        if(active!=null&&ids.contains(active.optString("itemId")))removedWhilePlaying=true;
        bookmarks.forget(ids);
    }
    synchronized PlaybackBookmarks use(PlaybackBookmarks replacement){
        PlaybackBookmarks old=bookmarks;bookmarks=replacement;cleared++;return old;
    }
    synchronized void clear()throws Exception{clear("all");}
    synchronized void clear(String scope)throws Exception{
        if(active!=null)throw new IllegalStateException("请先停止电视播放，再清除记录");
        if(!Arrays.asList("history","progress","all").contains(scope))throw new IllegalArgumentException("请选择清理范围");
        cleared++;
        if(!scope.equals("history"))bookmarks.clear();
        if(scope.equals("progress"))return;
        JSONArray previous=records;records=new JSONArray();try{save();}catch(Exception e){records=previous;throw e;}
    }
    synchronized JSONObject report(long from,long until,int offset,int limit)throws Exception{
        JSONArray out=new JSONArray();long watched=0;int total=0;
        for(int i=records.length()-1;i>=0;i--){JSONObject r=records.getJSONObject(i);long time=r.optLong("startedAt");if(time<System.currentTimeMillis()-90L*86400000||time<from||time>=until)continue;watched+=r.optLong("watchedMs");if(total>=offset&&out.length()<limit)out.put(new JSONObject(r.toString()));total++;}
        JSONObject result=new JSONObject().put("records",out).put("total",total).put("watchedMs",watched).put("retentionDays",90).put("maxRecords",1000);
        if(active!=null)result.put("current",new JSONObject(active.toString()));else result.put("current",JSONObject.NULL);return result;
    }
}
