package cn.family.cinema;

import android.content.Context;
import android.graphics.*;
import android.media.MediaPlayer;
import android.os.*;
import android.view.*;
import android.widget.FrameLayout;
import java.io.File;
import java.util.concurrent.*;

/** Silent local previews: no quota reservation, watch session, resume point or remote focus. */
final class EpisodePreview {
    private final Context context;private final State state;private final PreviewCache cache;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final HandlerThread decoderThread=new HandlerThread("cinema-preview-decoder");private final Handler decoder;
    private final ThreadPoolExecutor downloads=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1),new ThreadPoolExecutor.DiscardOldestPolicy());
    private int generation;private boolean closed;private Session current;
    EpisodePreview(Context context,State state){this.context=context;this.state=state;cache=new PreviewCache(context);decoderThread.start();decoder=new Handler(decoderThread.getLooper());}
    void select(String id,FrameLayout target){
        stop();if(closed)return;final int sequence=generation;
        target.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        main.postDelayed(()->{if(!selected(sequence,target))return;downloads.execute(()->{
            try{if(!state.mayPreview(id))return;File file=cache.get(state,id);if(file==null)return;
                main.post(()->{try{if(selected(sequence,target)&&state.mayPreview(id)){current=new Session(sequence,id,target,file);current.attach();}}catch(Exception ignored){}});
            }catch(Exception ignored){/* Keep the poster and navigation available on cache miss/offline. */}
        });},650);
    }
    private boolean selected(int sequence,FrameLayout target){return !closed&&generation==sequence&&target.isAttachedToWindow();}
    void stop(){generation++;main.removeCallbacksAndMessages(null);downloads.getQueue().clear();Session old=current;current=null;if(old!=null)old.detach();}
    void close(){stop();closed=true;downloads.shutdownNow();decoder.post(()->decoderThread.quitSafely());}
    private final class Session implements TextureView.SurfaceTextureListener {
        final int sequence;final String id;final FrameLayout target;final File file;final TextureView texture;
        volatile boolean cancelled;MediaPlayer player;Surface surface;int videoWidth=480,videoHeight=270;long started;
        Session(int sequence,String id,FrameLayout target,File file){this.sequence=sequence;this.id=id;this.target=target;this.file=file;texture=new TextureView(context);texture.setFocusable(false);texture.setFocusableInTouchMode(false);texture.setClickable(false);texture.setAlpha(0);texture.setSurfaceTextureListener(this);}
        void attach(){target.addView(texture,new FrameLayout.LayoutParams(-1,-1));main.postDelayed(()->{if(current==this&&started==0)stop();},6000);}
        void detach(){cancelled=true;target.removeView(texture);decoder.post(this::releasePlayer);}
        void finish(){main.post(()->{if(current==this)stop();});}
        void releasePlayer(){if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}if(surface!=null){surface.release();surface=null;}}
        @Override public void onSurfaceTextureAvailable(SurfaceTexture value,int width,int height){
            decoder.post(()->{if(cancelled)return;try{
                surface=new Surface(value);player=new MediaPlayer();MediaPlayer p=player;
                p.setSurface(surface);p.setVolume(0,0);p.setLooping(false);p.setDataSource(file.getAbsolutePath());
                p.setOnPreparedListener(mp->{if(cancelled){releasePlayer();return;}try{videoWidth=mp.getVideoWidth();videoHeight=mp.getVideoHeight();main.post(()->crop());mp.start();main.post(()->{if(current==this){started=SystemClock.elapsedRealtime();check();}});}catch(Exception e){finish();}});
                p.setOnInfoListener((mp,what,extra)->{if(what==MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)main.post(()->{if(current==this)texture.setAlpha(1);});return false;});
                p.setOnCompletionListener(mp->finish());p.setOnErrorListener((mp,a,b)->{finish();return true;});p.prepareAsync();
            }catch(Exception e){releasePlayer();finish();}});
        }
        void check(){if(current!=this)return;try{if(SystemClock.elapsedRealtime()-started>=8000||!state.mayPreview(id)){stop();return;}main.postDelayed(this::check,250);}catch(Exception e){stop();}}
        void crop(){if(cancelled||texture.getWidth()==0||texture.getHeight()==0||videoWidth<=0||videoHeight<=0)return;float viewRatio=(float)texture.getWidth()/texture.getHeight(),videoRatio=(float)videoWidth/videoHeight;Matrix matrix=new Matrix();matrix.setScale(videoRatio>viewRatio?videoRatio/viewRatio:1,videoRatio<viewRatio?viewRatio/videoRatio:1,texture.getWidth()/2f,texture.getHeight()/2f);texture.setTransform(matrix);}
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture value,int w,int h){crop();}
        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture value){cancelled=true;decoder.post(()->{releasePlayer();value.release();});return false;}
        @Override public void onSurfaceTextureUpdated(SurfaceTexture value){}
    }
}
