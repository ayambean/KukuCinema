package cn.family.cinema;

import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** One background lookup at a time for newly approved series, including those off screen. */
final class SeriesDiscovery {
    private final State state;
    private ScheduledExecutorService worker;
    private final Map<String,Long> retryAt=new HashMap<>();
    private final Map<String,Integer> failures=new HashMap<>();
    private long epoch=-1,revision=-1,earliest=Long.MAX_VALUE;
    private volatile boolean closed;
    SeriesDiscovery(State state){this.state=state;}
    void start(){
        worker=Executors.newSingleThreadScheduledExecutor(r->new Thread(r,"programme-metadata"));
        worker.scheduleWithFixedDelay(()->{
            try{step(System.nanoTime()/1000000L);}catch(Exception ignored){
                if(!closed)state.metadataNotice="暂时无法匹配，将稍后重试";
            }
        },3,4,TimeUnit.SECONDS);
    }
    void close(){closed=true;if(worker!=null)worker.shutdownNow();}
    private void retry(String key,long now){
        int n=Math.min(5,failures.getOrDefault(key,0)+1);
        failures.put(key,n);
        long wait=new long[]{0,60000L,300000L,1800000L,7200000L,43200000L}[n];
        retryAt.put(key,now+wait);
        state.metadataNotice="还有节目等待重试，可在片单中手动匹配";
    }
    void step(long now)throws Exception{
        if(closed||!state.expandedMetadataEnabled())return;
        if(epoch!=state.metadataEpoch()){
            epoch=state.metadataEpoch();revision=-1;failures.clear();retryAt.clear();
        }
        if(!state.macOnline||state.mediaInUse())return;
        if(revision==state.catalogRevision()&&now<earliest)return;
        long current=state.catalogRevision();
        JSONArray groups=state.series();
        String next=null;
        long due=Long.MAX_VALUE;
        for(int i=0;i<groups.length();i++){
            JSONObject group=groups.getJSONObject(i);
            if(!state.needsMetadata(group))continue;
            String key=group.getString("key");
            long when=retryAt.getOrDefault(key,Long.MIN_VALUE);
            if(when>now){due=Math.min(due,when);continue;}
            next=key;break;
        }
        if(next==null){
            revision=current;earliest=due;
            if(due==Long.MAX_VALUE)state.metadataNotice="";
            return;
        }
        revision=-1;
        state.metadataNotice="正在匹配新动画的封面和中文简介";
        try{
            JSONObject result=state.discoverProgramme(next);
            if(closed||epoch!=state.metadataEpoch())return;
            if(result!=null&&result.optBoolean("lookupUnavailable"))retry(next,now);
            else{failures.remove(next);retryAt.remove(next);state.metadataNotice="";}
        }catch(Exception e){
            if(!closed&&epoch==state.metadataEpoch()){
                retry(next,now);
                if(e.getMessage()!=null&&e.getMessage().contains("1.6.2"))
                    state.metadataNotice="请先将电脑片库更新到 1.6.2，再匹配中文资料";
            }
        }
    }
}
