package cn.family.cinema;

import android.media.MediaMetadataRetriever;
import java.io.*;
import java.util.concurrent.*;

/** Inspect the local descriptor with a bounded worker; never resolve an uploaded URL or playlist. */
final class PhoneVideoProbe implements PhoneTransfers.Probe {
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,new SynchronousQueue<>());
    private static void checkContainer(File file)throws IOException{
        byte[] header=new byte[400];
        int count;
        try(FileInputStream input=new FileInputStream(file)){count=input.read(header);}
        if(count<16)throw new IOException("视频文件不完整");
        String start=new String(header,0,12,java.nio.charset.StandardCharsets.ISO_8859_1);
        if(start.startsWith("RIFF")&&start.endsWith("AVI "))return;
        if(start.startsWith("\u001aE\u00df\u00a3"))return;
        if(count>376&&header[0]==0x47&&header[188]==0x47&&header[376]==0x47)return;
        if(start.substring(4,8).matches("ftyp|free|wide|moov|mdat|skip"))return;
        throw new IOException("无法识别视频容器，请选择原始视频文件");
    }
    @Override public long duration(File file)throws Exception{
        checkContainer(file);
        Future<Long> result;
        try{
            result=worker.submit(()->{
                MediaMetadataRetriever r=new MediaMetadataRetriever();
                try(FileInputStream input=new FileInputStream(file)){
                    r.setDataSource(input.getFD());
                    if(!"yes".equals(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)))return 0L;
                    return Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                }finally{r.release();}
            });
        }catch(RejectedExecutionException busy){throw new IOException("电视正在校验另一个视频，请稍后继续");}
        try{return result.get(7,TimeUnit.SECONDS);}
        catch(TimeoutException e){result.cancel(true);throw new IOException("读取视频超时，副本已保留，可重新校验");}
        catch(ExecutionException e){throw new IOException("电视无法读取这个视频，请检查格式或重新传输");}
    }
    void close(){worker.shutdownNow();}
}
