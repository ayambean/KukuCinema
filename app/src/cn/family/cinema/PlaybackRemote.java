package cn.family.cinema;

import android.graphics.Bitmap;
import android.os.*;
import android.view.PixelCopy;
import android.widget.VideoView;
import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.util.Base64;
import java.util.concurrent.*;
import org.json.JSONObject;

/** The HTTP service never owns an activity. All player commands run on the visible TV's UI thread. */
final class PlaybackRemote {
    interface Host {
        JSONObject command(JSONObject input)throws Exception;
        VideoView surface(String requestId)throws Exception;
        PlaybackFrame frameSource(String requestId)throws Exception;
    }
    private static volatile WeakReference<Host> host=new WeakReference<>(null);
    static void attach(Host player){host=new WeakReference<>(player);}
    static void detach(Host player){if(host.get()==player)host.clear();}
    static boolean present(){return host.get()!=null;}
    private static long lastFrame=-2000;
    private static synchronized boolean frameAllowed(){
        long now=SystemClock.elapsedRealtime();if(now-lastFrame<1500)return false;
        lastFrame=now;return true;
    }
    // Slow or unsupported media must not queue several decoders or block TV input.
    private static final ExecutorService decoder=new ThreadPoolExecutor(0,1,10,TimeUnit.SECONDS,new SynchronousQueue<>(),
        job->{Thread t=new Thread(job,"cinema-frame");t.setDaemon(true);return t;});
    private static final class Capture{
        final Bitmap image;final boolean source;final long position;
        Capture(Bitmap image,boolean source,long position){this.image=image;this.source=source;this.position=position;}
    }
    private static void confirm(Host target,VideoView player,String request,CompletableFuture<Capture> result,Capture value){
        try{
            if(host.get()==target&&!result.isDone()&&player==target.surface(request)&&result.complete(value))return;
        }catch(Exception ignored){}
        value.image.recycle();
        result.completeExceptionally(new IllegalArgumentException("画面已变化，请刷新后重试"));
    }
    private static void fallback(Host target,VideoView player,String request,PlaybackFrame frame,Handler main,CompletableFuture<Capture> result){
        if(result.isDone())return;
        try{
            if(host.get()!=target||player!=target.surface(request))throw new IllegalStateException();
            decoder.execute(()->{
                if(result.isDone())return;
                try{
                    Bitmap b=frame.decode();
                    if(result.isDone()||!main.post(()->confirm(target,player,request,result,new Capture(b,true,frame.positionMs))))b.recycle();
                }catch(Exception unavailable){
                    result.completeExceptionally(new IllegalArgumentException("当前视频无法获取缩略图"));
                }
            });
        }catch(RejectedExecutionException busy){
            result.completeExceptionally(new IllegalArgumentException("上一张画面仍在处理，请稍后再试"));
        }catch(Exception changed){result.completeExceptionally(new IllegalArgumentException("节目已切换，请刷新"));}
    }
    static JSONObject run(JSONObject input)throws Exception{
        Host target=host.get();if(target==null)throw new IllegalArgumentException("请先在电视前台打开酷酷影院");
        Handler main=new Handler(Looper.getMainLooper());
        long expires=SystemClock.elapsedRealtime()+2200;
        boolean capture="frame".equals(input.optString("action"));
        if(capture&&!frameAllowed())throw new IllegalArgumentException("刚更新过画面，请稍后再试");
        CompletableFuture<JSONObject> result=new CompletableFuture<>();
        CompletableFuture<Capture> pixels=new CompletableFuture<>();
        Runnable task=()->{
            try{
                if(host.get()!=target||SystemClock.elapsedRealtime()>expires||result.isCancelled())throw new IllegalStateException();
                if(!capture){result.complete(target.command(input));return;}
                String request=input.getString("controlId");VideoView player=target.surface(request);
                PlaybackFrame frame=target.frameSource(request);
                int w=player.getWidth(),h=player.getHeight();
                if(w<1||h<1)throw new IllegalArgumentException("等待画面就绪");
                float ratio=Math.min(320f/w,180f/h);
                Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(w*ratio)),Math.max(1,Math.round(h*ratio)),Bitmap.Config.ARGB_8888);
                try{
                    PixelCopy.request(player,b,code->{
                        if(code==PixelCopy.SUCCESS){confirm(target,player,request,pixels,new Capture(b,false,frame.positionMs));return;}
                        b.recycle();fallback(target,player,request,frame,main,pixels);
                    },main);
                }catch(IllegalArgumentException unavailable){
                    b.recycle();fallback(target,player,request,frame,main,pixels);
                }
            }catch(Exception e){result.completeExceptionally(e);pixels.completeExceptionally(e);}
        };
        main.post(task);
        try{
            if(!capture)return result.get(2500,TimeUnit.MILLISECONDS);
            Capture value=pixels.get(6,TimeUnit.SECONDS);
            try{
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                if(!value.image.compress(Bitmap.CompressFormat.JPEG,73,out))throw new IllegalArgumentException("画面暂不可用");
                return new JSONObject().put("image",Base64.getEncoder().encodeToString(out.toByteArray()))
                    .put("positionMs",value.position).put("estimated",value.source);
            }finally{value.image.recycle();}
        }catch(ExecutionException e){
            Throwable cause=e.getCause();throw new IllegalArgumentException(cause instanceof IllegalArgumentException?cause.getMessage():"电视当前不支持此操作");
        }catch(TimeoutException slow){
            throw new IllegalArgumentException("电视响应较慢，请刷新状态后重试");
        }finally{main.removeCallbacks(task);result.cancel(false);pixels.cancel(false);}
    }
}
