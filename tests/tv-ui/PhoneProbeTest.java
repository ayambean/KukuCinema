package cn.family.cinema;

import android.media.MediaMetadataRetriever;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Exercise the actual worker, descriptor and cleanup. Only the platform decoder is replaced. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28,shadows=PhoneProbeTest.Decoder.class)
public class PhoneProbeTest {
    @Implements(MediaMetadataRetriever.class)
    public static class Decoder {
        static volatile boolean opened,released;
        static volatile String video,duration;
        static volatile FileDescriptor input;
        static volatile CountDownLatch entered,proceed;
        @Implementation protected void setDataSource(FileDescriptor source){
            opened=true;input=source;assertTrue(source.valid());
            if(entered!=null){
                entered.countDown();
                try{proceed.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            }
        }
        @Implementation protected String extractMetadata(int key){
            if(key==MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)return video;
            if(key==MediaMetadataRetriever.METADATA_KEY_DURATION)return duration;
            return null;
        }
        @Implementation protected void release(){released=true;}
    }
    private PhoneVideoProbe probe;
    private File file;
    @Before public void start()throws Exception{
        probe=new PhoneVideoProbe();file=File.createTempFile("inbox-",".part");
        Decoder.opened=false;Decoder.released=false;Decoder.video="yes";Decoder.duration="9350";
        Decoder.entered=null;Decoder.proceed=null;
        Files.write(file.toPath(),new byte[]{0,0,0,20,'f','t','y','p','i','s','o','m',0,0,0,0,'i','s','o','m'});
    }
    @After public void end()throws Exception{probe.close();Files.deleteIfExists(file.toPath());}
    @Test public void localDescriptorIsClosedAfterSuccess()throws Exception{
        assertEquals(9350,probe.duration(file));assertTrue(Decoder.released);assertFalse(Decoder.input.valid());
    }
    @Test public void invalidContainersNeverReachDecoder()throws Exception{
        Files.writeString(file.toPath(),"fixture data without a recognized video container");
        try{probe.duration(file);fail("container accepted");}catch(IOException expected){assertFalse(Decoder.opened);}
    }
    @Test public void noVideoCannotProduceDuration()throws Exception{
        Decoder.video=null;assertEquals(0,probe.duration(file));assertTrue(Decoder.released);
    }
    @Test public void malformedDurationFailsAndReleases()throws Exception{
        Decoder.duration="unknown";
        try{probe.duration(file);fail("invalid length accepted");}catch(IOException expected){assertTrue(Decoder.released);}
    }
    @Test public void onlyOneDecoderCanRunAtOnce()throws Exception{
        Decoder.entered=new CountDownLatch(1);Decoder.proceed=new CountDownLatch(1);
        ExecutorService tester=Executors.newSingleThreadExecutor();
        Future<Long> first=tester.submit(()->probe.duration(file));
        try{
            assertTrue(Decoder.entered.await(2,TimeUnit.SECONDS));
            try{probe.duration(file);fail("parallel native probes");}catch(IOException expected){assertTrue(expected.getMessage().contains("另一个视频"));}
        }finally{Decoder.proceed.countDown();tester.shutdown();}
        assertEquals(9350,first.get().longValue());
    }
}
