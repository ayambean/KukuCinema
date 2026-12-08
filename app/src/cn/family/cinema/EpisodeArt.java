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
    EpisodeArt(Context context,State state){this.context=context;this.state=state;cache=new File(context.getCacheDir(),"episode-art-v2");cache.mkdirs();}
    void bind(ImageView image,String id){image.setTag(id);image.post(()->{if(!image.isAttachedToWindow())return;work.execute(()->{try{
        if(!id.equals(image.getTag()))return;JSONObject item=state.item(id);if(item==null)return;
        byte[] hash=MessageDigest.getInstance("SHA-256").digest((item.optString("macPath",item.optString("uri"))+":"+item.optLong("durationMs")).getBytes("UTF-8"));StringBuilder key=new StringBuilder();for(byte b:hash)key.append(String.format(Locale.ROOT,"%02x",b&255));File file=new File(cache,key+".jpg");
        if(!file.isFile()||System.currentTimeMillis()-file.lastModified()>86400000L){
            byte[] bytes=null;if("mac".equals(item.optString("source")))bytes=state.macThumbnail(id);
            else if(item.optString("uri").startsWith("/")||item.optString("uri").startsWith("content:")||item.optString("uri").startsWith("file:")){
                MediaMetadataRetriever r=new MediaMetadataRetriever();try{if(item.getString("uri").startsWith("/"))r.setDataSource(State.allowedFile(item.getString("uri")).getPath());else r.setDataSource(context,Uri.parse(item.getString("uri")));long duration=Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));Bitmap bitmap=r.getScaledFrameAtTime(duration*500,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,320,180);if(bitmap!=null){ByteArrayOutputStream out=new ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.JPEG,70,out);bytes=out.toByteArray();bitmap.recycle();}}finally{r.release();}
            }
            if(bytes==null)return;try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);}
            File[] files=cache.listFiles();if(files!=null&&files.length>128){Arrays.sort(files,Comparator.comparingLong(File::lastModified));for(int i=0;i<files.length-128;i++)files[i].delete();}
        }
        Bitmap bitmap=BitmapFactory.decodeFile(file.getPath());main.post(()->{if(image.isAttachedToWindow()&&id.equals(image.getTag())&&bitmap!=null)image.setImageBitmap(bitmap);});
    }catch(Exception ignored){/* The illustrated placeholder remains usable offline. */}});});}
    void close(){work.shutdownNow();main.removeCallbacksAndMessages(null);}
}
