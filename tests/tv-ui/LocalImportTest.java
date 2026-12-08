package cn.family.cinema;
import android.content.Context;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.io.*;
import java.nio.file.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28)
public class LocalImportTest {
 LocalImports importer;State state;LocalFiles storage;File directory;
 @Before public void setup()throws Exception{
  Context context=RuntimeEnvironment.getApplication();Constructor<State> ctor=State.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);state=ctor.newInstance(context);
  directory=Files.createTempDirectory("import-job-").toFile();storage=new LocalFiles(Arrays.asList(new LocalFiles.Root("test","Test",directory)));
  Files.write(new File(directory,"01.mp4").toPath(),new byte[]{1});Files.write(new File(directory,"02.mp4").toPath(),new byte[]{1});
 }
 @After public void close(){if(importer!=null)importer.close();}
 JSONObject awaitJob()throws Exception{long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);while(importer.status().getBoolean("active")&&System.nanoTime()<until)Thread.sleep(10);assertFalse(importer.status().getBoolean("active"));return importer.status();}
 @Test public void importsOnceWithoutChangingQuotaAndHasDurations()throws Exception{
  importer=new LocalImports(state,()->storage,f->1000);long used=state.snapshot().optLong("usedMs");JSONArray paths=new JSONArray().put(directory.getPath());importer.start(paths);JSONObject report=awaitJob();assertEquals(2,report.getInt("added"));assertEquals(2000,state.series().getJSONObject(0).getLong("durationMs"));assertEquals(used,state.snapshot().optLong("usedMs"));
  importer.start(paths);assertEquals(0,awaitJob().getInt("added"));
 }
 @Test public void cancellationAndConcurrentStartAreAtomic()throws Exception{
  CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);importer=new LocalImports(state,()->storage,f->{entered.countDown();release.await(3,TimeUnit.SECONDS);return 1000;});
  importer.start(new JSONArray().put(directory.getPath()));assertTrue(entered.await(2,TimeUnit.SECONDS));try{importer.start(new JSONArray().put(directory.getPath()));fail("concurrent import accepted");}catch(IllegalArgumentException expected){}
  importer.cancel();release.countDown();assertEquals("已取消",awaitJob().getString("phase"));assertEquals(0,state.series().length());
 }
 @Test public void unavailableVolumeLeavesPlaylistUntouched()throws Exception{
  importer=new LocalImports(state,()->new LocalFiles(Collections.emptyList()),f->1000);importer.start(new JSONArray().put(directory.getPath()));assertEquals("失败",awaitJob().getString("phase"));assertEquals(0,state.series().length());
 }
 @Test public void unreadableMetadataStillImportsPlayablePath()throws Exception{
  importer=new LocalImports(state,()->storage,f->{throw new IOException("codec metadata unsupported");});importer.start(new JSONArray().put(directory.getPath()));assertEquals(2,awaitJob().getInt("added"));assertEquals(2,state.series().getJSONObject(0).getInt("unknownDurationCount"));
 }
}
