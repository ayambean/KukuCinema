package cn.family.cinema;
import android.content.*;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.widget.ImageView;
import android.os.*;
import java.io.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Load only visible thumbnails; bounded worker queue and disposable on-disk cache. */
final class EpisodeArt {
    private final Context context;private final State state;private final File cache;private final Handler main=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor work=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(48),new ThreadPoolExecutor.DiscardPolicy());
    // Series images use a separate queue so a slow network preview cannot block local covers.
    private final ThreadPoolExecutor photos=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32),new ThreadPoolExecutor.DiscardOldestPolicy());
    private final android.util.LruCache<String,Bitmap> covers=new android.util.LruCache<String,Bitmap>(12*1024*1024){
        @Override protected int sizeOf(String key,Bitmap bitmap){return bitmap.getAllocationByteCount();}
    };
    EpisodeArt(Context context,State state){this.context=context;this.state=state;cache=new File(context.getCacheDir(),"episode-art-v2");cache.mkdirs();}
    void bind(ImageView image,String id){bind(image,id,false);}
    void bindStill(ImageView image,String id){bind(image,id,true);}
    // Sparse samples avoid overlaying a near-empty first or last frame over good series artwork.
    static boolean useful(Bitmap image){
        if(image==null||image.getWidth()<32||image.getHeight()<18)return false;
        int[] buckets=new int[64];int largest=0,midtones=0;
        for(int y=1;y<=9;y++)for(int x=1;x<=16;x++){
            int rgb=image.getPixel(image.getWidth()*x/17,image.getHeight()*y/10);
            int r=Color.red(rgb),g=Color.green(rgb),b=Color.blue(rgb);
            int index=(r>>6)*16+(g>>6)*4+(b>>6);
            largest=Math.max(largest,++buckets[index]);
            if(r+g+b>64&&r+g+b<698)midtones++;
        }
        return largest<120&&midtones>24;
    }
    private void bind(ImageView image,String id,boolean filter){image.setTag(id);image.post(()->{if(!image.isAttachedToWindow())return;work.execute(()->{try{
        if(!image.isAttachedToWindow()||!id.equals(image.getTag()))return;JSONObject item=state.item(id);if(item==null)return;
        byte[] hash=MessageDigest.getInstance("SHA-256").digest((item.optString("macPath",item.optString("uri"))+":"+item.optLong("durationMs")+":"+VirtualEpisodes.start(item)).getBytes("UTF-8"));StringBuilder key=new StringBuilder();for(byte b:hash)key.append(String.format(Locale.ROOT,"%02x",b&255));File file=new File(cache,key+".jpg");
        if(!file.isFile()||System.currentTimeMillis()-file.lastModified()>86400000L){
            byte[] bytes=null;if("mac".equals(item.optString("source"))&&!item.optBoolean("offline"))bytes=state.macThumbnail(id);
            else if(item.optString("uri").startsWith("/")||item.optString("uri").startsWith("content:")||item.optString("uri").startsWith("file:")){
                MediaMetadataRetriever r=new MediaMetadataRetriever();try{if(item.getString("uri").startsWith("/"))r.setDataSource((item.optBoolean("offline")?OfflineCopies.ready(state.filesDir(),item):"phone".equals(item.optString("source"))?state.phoneFile(item):State.allowedFile(item.getString("uri"))).getPath());else r.setDataSource(context,Uri.parse(item.getString("uri")));long duration=Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));long middle=VirtualEpisodes.split(item)?(VirtualEpisodes.start(item)+item.getLong("durationMs")/2)*1000:duration*500;
                Bitmap bitmap=r.getScaledFrameAtTime(middle,VirtualEpisodes.split(item)?MediaMetadataRetriever.OPTION_CLOSEST:MediaMetadataRetriever.OPTION_CLOSEST_SYNC,320,180);if(bitmap!=null){ByteArrayOutputStream out=new ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.JPEG,70,out);bytes=out.toByteArray();bitmap.recycle();}}finally{r.release();}
            }
            if(bytes==null)return;try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);}
            File[] files=cache.listFiles();if(files!=null&&files.length>128){Arrays.sort(files,Comparator.comparingLong(File::lastModified));for(int i=0;i<files.length-128;i++)files[i].delete();}
        }
        Bitmap bitmap=BitmapFactory.decodeFile(file.getPath());
        if(bitmap==null)return;
        if(filter&&!useful(bitmap)){bitmap.recycle();return;}
        main.post(()->{if(image.isAttachedToWindow()&&id.equals(image.getTag()))image.setImageBitmap(bitmap);});
    }catch(Exception ignored){/* The illustrated placeholder remains usable offline. */}});});}
    void bindCover(ImageView image,String series,String id){load(image,series,id,false);}
    void bindPoster(ImageView image,String series,String fallback){load(image,series,fallback,true);}
    private void load(ImageView image,String series,String id,boolean wall){
        Object ticket=new Object();
        image.setTag(ticket);
        image.post(()->{
            if(!image.isAttachedToWindow()||image.getTag()!=ticket||photos.isShutdown())return;
            photos.execute(()->{
                Bitmap result=null;
                try{
                    String key=series;
                    if(key.isEmpty()&&!id.isEmpty()){
                        JSONObject item=state.item(id);
                        if(item!=null)key=SeriesCatalog.key(item);
                    }
                    File file=wall?state.poster(key):state.featuredPoster(key);
                    if(file!=null)result=decode(file);
                }catch(Exception ignored){/* A removed or unreadable file falls back to the illustration. */}
                Bitmap ready=result;
                main.post(()->{
                    if(photos.isShutdown()||!image.isAttachedToWindow()||image.getTag()!=ticket)return;
                    if(ready!=null)image.setImageBitmap(ready);
                    else if(!id.isEmpty())bind(image,id);
                });
            });
        });
    }
    private Bitmap decode(File file){
        String key=file.getPath()+":"+file.lastModified()+":"+file.length();
        Bitmap cached=covers.get(key);
        if(cached!=null)return cached;
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),opts);
        int sample=PosterLimits.sample(opts.outWidth,opts.outHeight);
        if(sample==0)return null;
        while(Math.max(opts.outWidth,opts.outHeight)/sample>900)sample*=2;
        opts.inSampleSize=sample;opts.inJustDecodeBounds=false;
        Bitmap bitmap=BitmapFactory.decodeFile(file.getPath(),opts);
        if(bitmap!=null&&!photos.isShutdown())covers.put(key,bitmap);
        return bitmap;
    }
    void close(){work.shutdownNow();photos.shutdownNow();covers.evictAll();main.removeCallbacksAndMessages(null);}
}
