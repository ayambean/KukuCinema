package cn.family.cinema;
import android.media.MediaMetadataRetriever;
import android.os.SystemClock;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** One cancellable import, separate from HTTP workers and the UI thread. */
final class LocalImports {
    interface StorageFactory {LocalFiles open()throws Exception;}
    interface DurationReader {long read(File file)throws Exception;}
    private final State state;private final StorageFactory storageFactory;private final DurationReader durationReader;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService metadata=Executors.newSingleThreadExecutor();
    private volatile boolean cancelled;
    private boolean active,metadataBlocked;
    private JSONObject report=new JSONObject();
    LocalImports(State state){this(state,LocalFiles::device,file->{MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(file.getPath());return Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));}finally{r.release();}});}
    LocalImports(State state,StorageFactory storageFactory,DurationReader durationReader){this.state=state;this.storageFactory=storageFactory;this.durationReader=durationReader;}
    synchronized JSONObject status()throws Exception{return new JSONObject(report.toString()).put("active",active);}
    synchronized JSONObject start(JSONArray paths)throws Exception{
        if(active)throw new IllegalArgumentException("已有导入任务，请等待完成或取消");
        JSONArray selection=new JSONArray(paths.toString());if(selection.length()==0||selection.length()>10000)throw new IllegalArgumentException("请选择文件或文件夹");
        active=true;cancelled=false;report=new JSONObject().put("phase","扫描文件夹").put("processed",0).put("total",0);
        worker.execute(()->run(selection));return status();
    }
    synchronized JSONObject cancel()throws Exception{cancelled=true;return status();}
    private synchronized void progress(String phase,int processed,int total)throws Exception{report.put("phase",phase).put("processed",processed).put("total",total);}
    private void run(JSONArray paths){try{
        LocalFiles storage=storageFactory.open();List<File> files=storage.collect(paths,()->cancelled);JSONArray items=new JSONArray();Set<String> known=state.localIdentities();long metadataDeadline=SystemClock.elapsedRealtime()+90000;
        if(files.isEmpty())throw new IOException("所选目录没有支持的视频文件");
        for(int i=0;i<files.size();i++){
            if(cancelled)throw new InterruptedIOException("已取消，片单未更改");File file=files.get(i);progress("读取视频时长",i,files.size());
            JSONObject item=storage.describe(file);String title=file.getName().replaceFirst("\\.[^.]+$","");item.put("title",title.length()>100?title.substring(0,100):title);
            boolean duplicate=known.contains(file.getPath())||known.contains(item.getString("localVolume")+"/"+item.getString("localPath"));
            long duration=duplicate||SystemClock.elapsedRealtime()>metadataDeadline?0:duration(file);if(duration>0)item.put("durationMs",duration);items.put(item);
        }
        synchronized(this){if(cancelled)throw new InterruptedIOException("已取消，片单未更改");JSONObject result=state.addLocal(items,storage);report=result.put("phase","完成").put("processed",files.size()).put("total",files.size());}
    }catch(Exception e){synchronized(this){try{report.put("phase",cancelled?"已取消":"失败").put("error",e.getMessage()==null?"读取失败，请检查设备与存储权限":e.getMessage());}catch(Exception ignored){}}}
    finally{synchronized(this){active=false;}}}
    private long duration(File file){if(metadataBlocked)return 0;Future<Long> job=metadata.submit(()->durationReader.read(file));
        try{return Math.max(0,job.get(2,TimeUnit.SECONDS));}catch(TimeoutException e){metadataBlocked=true;job.cancel(true);return 0;}catch(Exception e){return 0;}}
    void close(){cancelled=true;worker.shutdownNow();metadata.shutdownNow();}
}
