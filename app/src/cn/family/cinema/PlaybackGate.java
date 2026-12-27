package cn.family.cinema;

import android.app.Activity;
import android.app.Dialog;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.*;
import org.json.JSONObject;

/** One visible request per activity. Only the latest active selection can open a player. */
final class PlaybackGate {
    private final Activity activity;
    private final Handler ui=new Handler(Looper.getMainLooper());
    // Keep this independent of artwork downloads. The second slot lets a retry pass a cancelled socket.
    private final ExecutorService checks=Executors.newFixedThreadPool(2);
    private final PlaybackAccess.Probe probe;
    private Future<?> pending;
    private Dialog panel;
    private long generation;
    PlaybackGate(Activity activity,PlaybackAccess.Probe probe){this.activity=activity;this.probe=probe;}
    boolean busy(){return pending!=null||panel!=null;}
    private boolean current(long id){
        return id==generation&&!checks.isShutdown()&&!activity.isFinishing()&&!activity.isDestroyed()
                &&(panel==null||panel.isShowing());
    }
    void cancel(){
        generation++;ui.removeCallbacksAndMessages(null);
        if(pending!=null){pending.cancel(true);pending=null;}
        if(panel!=null){Dialog old=panel;panel=null;old.dismiss();}
    }
    void close(){cancel();checks.shutdownNow();}
    void check(JSONObject item,boolean night,boolean online,Runnable ready,Runnable retry){
        cancel();
        long id=generation;
        if(!current(id))return;
        if(!item.optBoolean("available",true)||item.optString("streamPath").isEmpty()){
            failure(PlaybackAccess.Failure.UNPAIRED,night,retry);return;
        }
        pending=checks.submit(()->{
            PlaybackAccess.Failure result;
            try{result=probe.check(item);}
            catch(IllegalArgumentException invalid){result=PlaybackAccess.Failure.UNPAIRED;}
            catch(Exception unavailable){result=PlaybackAccess.Failure.OFFLINE;}
            final PlaybackAccess.Failure issue=result;
            ui.post(()->{
                if(!current(id))return;
                if(issue==null){
                    cancel();
                    if(!online)LibraryService.refreshLibraryStatus();
                    ready.run();
                }else{
                    if(online&&issue==PlaybackAccess.Failure.OFFLINE)LibraryService.refreshLibraryStatus();
                    failure(issue,night,retry);
                }
            });
        });
        // Avoid a popup flash for a healthy LAN. During a known outage show feedback immediately.
        Runnable progress=()->{if(current(id))show(night,null,null);};
        if(online)ui.postDelayed(progress,220);else progress.run();
        ui.postDelayed(()->{
            if(!current(id))return;
            LibraryService.refreshLibraryStatus();
            failure(PlaybackAccess.Failure.TIMEOUT,night,retry);
        },PlaybackAccess.CHECK_MS);
    }
    void failure(PlaybackAccess.Failure reason,boolean night,Runnable retry){
        cancel();
        if(current(generation))show(night,reason,retry);
    }
    private void show(boolean night,PlaybackAccess.Failure reason,Runnable retry){
        Dialog window=new Dialog(activity,night?android.R.style.Theme_Material_Dialog_NoActionBar:
                android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        panel=window;
        window.setOnCancelListener(d->{if(panel==window)cancel();});
        Runnable back=()->{if(panel==window)cancel();};
        TvPlaybackNotice view=new TvPlaybackNotice(activity,night,reason,()->{
            if(panel!=window||retry==null)return;
            cancel();retry.run();
        },back);
        window.setContentView(view.scrollable());
        view.style(window);
        window.show();view.focusAction();
    }
}
