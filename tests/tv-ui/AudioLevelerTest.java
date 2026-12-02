package cn.family.cinema;
import android.media.audiofx.DynamicsProcessing;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import java.util.*;import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28)
public class AudioLevelerTest {
 static class Fake implements AudioLeveler.Processor {boolean closed,ok=true;java.util.function.Consumer<Boolean> listener;public boolean enable(){return ok;}public void control(java.util.function.Consumer<Boolean> l){listener=l;}public void release(){closed=true;}}
 @Test public void sessionsReleaseAndStaleCallbacksCannotClaimActive(){
  List<String> statuses=new ArrayList<>();List<Fake> effects=new ArrayList<>();AudioLeveler a=new AudioLeveler(statuses::add,id->{Fake f=new Fake();effects.add(f);return f;});
  a.start(12,true);assertTrue(statuses.get(0).contains("已启用"));a.start(13,true);assertTrue(effects.get(0).closed);int count=statuses.size();effects.get(0).listener.accept(false);assertEquals(count,statuses.size());
  effects.get(1).listener.accept(false);assertTrue(statuses.get(statuses.size()-1).contains("未生效"));a.close();assertTrue(effects.get(1).closed);a.start(14,false);assertEquals(2,effects.size());
 }
 @Test public void unsupportedDevicesAndFailedEnableReportFailure(){
  List<String> status=new ArrayList<>();new AudioLeveler(status::add,id->{throw new UnsupportedOperationException();}).start(12,true);assertTrue(status.get(0).contains("未生效"));
  Fake f=new Fake();f.ok=false;new AudioLeveler(status::add,id->f).start(13,true);assertTrue(f.closed);assertTrue(status.get(1).contains("未生效"));
 }
 @Test public void compressionNeverAddsMakeupGain(){
  DynamicsProcessing.Config c=AudioLeveler.configuration();
  for(int i=0;i<2;i++){DynamicsProcessing.Channel channel=c.getChannelByChannelIndex(i);DynamicsProcessing.MbcBand band=channel.getMbc().getBand(0);assertEquals(0,channel.getInputGain(),0);assertEquals(0,band.getPostGain(),0);assertEquals(0,band.getPreGain(),0);assertEquals(1,band.getExpanderRatio(),0);assertEquals(6,band.getRatio(),0);assertEquals(-28,band.getThreshold(),0);assertEquals(0,channel.getLimiter().getPostGain(),0);assertTrue(channel.getLimiter().getThreshold()<0);}
 }
}
