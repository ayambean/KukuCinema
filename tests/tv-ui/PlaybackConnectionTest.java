package cn.family.cinema;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Calendar;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static cn.family.cinema.PlaybackAccess.Failure;
import static org.junit.Assert.*;

/** Real Activity actions, private fixture storage, paused UI clock and a controlled LAN probe. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28,qualifiers="w1280dp-h720dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class PlaybackConnectionTest {
    MainActivity app;
    State state;
    PlaybackGate gate;
    AtomicInteger probes=new AtomicInteger();
    AtomicReference<Failure> failure=new AtomicReference<>(Failure.OFFLINE);
    File dir;
    private Field field(Class<?> type,String name)throws Exception{
        Field f=type.getDeclaredField(name);f.setAccessible(true);return f;
    }
    private void put(String name,Object v)throws Exception{field(MainActivity.class,name).set(app,v);}
    private Object get(String name)throws Exception{return field(MainActivity.class,name).get(app);}
    private Object task(String name)throws Exception{return field(PlaybackGate.class,name).get(gate);}
    private void run(String name)throws Exception{
        Method m=MainActivity.class.getDeclaredMethod(name);m.setAccessible(true);m.invoke(app);
    }
    private void play(int at)throws Exception{
        Method m=MainActivity.class.getDeclaredMethod("play",String.class,int.class);m.setAccessible(true);m.invoke(app,"story",at);
    }
    private void advance(long ms){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));}
    private void bind(PlaybackAccess.Probe probe)throws Exception{
        ((PlaybackGate)get("sourceGate")).close();
        gate=new PlaybackGate(app,probe);put("sourceGate",gate);
    }
    private void finishProbe()throws Exception{
        Future<?> f=(Future<?>)task("pending");
        if(f!=null)f.get(4,TimeUnit.SECONDS);
        advance(0);
    }
    private Dialog panel()throws Exception{
        Dialog window=(Dialog)task("panel");
        assertNotNull(window);assertTrue(window.isShowing());return window;
    }
    private View action(String tag)throws Exception{
        View v=panel().getWindow().getDecorView().findViewWithTag("source-"+tag);assertNotNull(tag,v);return v;
    }
    private String label(String tag)throws Exception{return ((TextView)action(tag)).getText().toString();}
    @Before public void setup()throws Exception{
        app=Robolectric.buildActivity(MainActivity.class).get();app.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        dir=Files.createTempDirectory("playback-connection").toFile();
        JSONObject item=new JSONObject().put("id","story").put("title","第 1 集").put("source","mac").put("uri","")
                .put("streamPath","/stream/fake/path.mp4").put("macPath","测试动画/第一季/001.mp4").put("durationMs",120000);
        JSONObject data=new JSONObject().put("items",new JSONArray().put(item)).put("password","test-only")
                .put("macLibrary",new JSONObject().put("address","http://192.168.50.10:8766").put("token","test-only"))
                .put("installationDefaultsV1",true).put("catalogVersion",5).put("daily",60).put("single",30)
                .put("episodePreviews",false).put("onlineMetadata",false).put("rulesSet",true);
        Calendar c=Calendar.getInstance();int now=c.get(11)*60+c.get(12);
        int start=(now+1420)%1440,end=(now+60)%1440;
        data.put("start",String.format(Locale.US,"%02d:%02d",start/60,start%60))
            .put("end",String.format(Locale.US,"%02d:%02d",end/60,end%60));
        Files.writeString(new File(dir,"family.json").toPath(),data.toString());
        Constructor<State> constructor=State.class.getDeclaredConstructor(Context.class);constructor.setAccessible(true);
        state=constructor.newInstance(new ContextWrapper(app){@Override public File getFilesDir(){return dir;}});
        put("active",true);put("state",state);put("voice",new Announcement(app));
        put("seriesKey",state.seriesForItem("story").getString("key"));
        run("library");
        bind(e->{
            assertNotSame(Thread.currentThread(),Looper.getMainLooper().getThread());
            probes.incrementAndGet();return failure.get();
        });
        assertEquals("",state.statusSnapshot().optString("reason"));
    }
    @After public void release()throws Exception{
        if(gate!=null)gate.close();
        if(app!=null){
            if(get("video")!=null){Method m=MainActivity.class.getDeclaredMethod("stopPlayer",String.class);m.setAccessible(true);m.invoke(app,"closed");}
            for(String key:new String[]{"worker","shelves"})((ExecutorService)get(key)).shutdownNow();
        }
    }
    @Test public void refusedConnectionIsActionableWithoutChangingFocusOrProgress()throws Exception{
        state.watch.begin(state.item("story"),"测试动画",44200,120000);state.watch.finish("back",44200);
        String before=state.point("story").toString();
        long used=state.statusSnapshot().optLong("usedMs");
        Object old=get("root");
        play(44200);assertNull(get("video"));assertTrue(label("title").contains("连接服务器"));
        finishProbe();
        assertEquals("当前无可用片源",label("title"));assertTrue(label("detail").contains("请检查服务器"));
        assertSame(old,get("root"));assertNull(get("video"));assertFalse(state.mediaInUse());
        assertEquals(1,probes.get());assertEquals(before,state.point("story").toString());
        assertEquals(used,state.statusSnapshot().optLong("usedMs"));
        action("back").performClick();advance(0);assertFalse(gate.busy());assertSame(old,get("root"));
    }
    @Test public void retryUsesOriginalResumePointDespiteStaleOfflinePoll()throws Exception{
        state.macOnline=false;
        play(14500);finishProbe();failure.set(null);
        action("retry").performClick();finishProbe();
        assertEquals(2,probes.get());assertNotNull(get("video"));assertEquals(14500,get("requestedResumeMs"));
        assertFalse(gate.busy());assertFalse(state.mediaInUse());
        run("update");
        assertTrue(((TextView)get("playerClock")).getText().toString().contains("正在打开视频"));
        advance(PlaybackAccess.OPEN_MS+1);run("update");
        assertNull(get("video"));assertEquals(Failure.TIMEOUT.title,label("title"));
        assertNull(state.point("story"));assertFalse(state.watch.isActive());
        action("retry").performClick();finishProbe();assertEquals(14500,get("requestedResumeMs"));
    }
    @Test public void staleOnlinePollStillChecksFileAndHonoursUnavailability()throws Exception{
        state.macOnline=true;failure.set(Failure.MISSING);
        play(0);assertNull(get("video"));finishProbe();
        assertEquals(Failure.MISSING.title,label("title"));assertTrue(label("detail").contains("移动"));
        assertNull(get("video"));assertFalse(state.mediaInUse());assertNull(state.point("story"));
        failure.set(Failure.DENIED);action("retry").performClick();finishProbe();
        assertEquals(Failure.DENIED.title,label("title"));assertTrue(label("detail").contains("配对"));
        panel().cancel();advance(0);assertFalse(gate.busy());
    }
    @Test public void timeoutAndBackDiscardALateSuccess()throws Exception{
        state.macOnline=true;
        CountDownLatch unblock=new CountDownLatch(1),started=new CountDownLatch(1),ended=new CountDownLatch(1);
        bind(e->{
            started.countDown();
            for(;;)try{unblock.await();break;}catch(InterruptedException ignored){}
            ended.countDown();return null;
        });
        try{
            play(0);assertTrue(started.await(3,TimeUnit.SECONDS));advance(230);
            assertTrue(label("title").contains("连接服务器"));assertNull(get("video"));
            advance(PlaybackAccess.CHECK_MS);assertEquals(Failure.TIMEOUT.title,label("title"));
            action("back").performClick();unblock.countDown();assertTrue(ended.await(3,TimeUnit.SECONDS));
            ((ExecutorService)task("checks")).shutdown();
            assertTrue(((ExecutorService)task("checks")).awaitTermination(3,TimeUnit.SECONDS));
            advance(50);assertNull(get("video"));assertFalse(gate.busy());assertNull(state.point("story"));
        }finally{unblock.countDown();}
    }
    @Test public void backBeforeProgressAndLeavingAppNeverStartPlayback()throws Exception{
        state.macOnline=true;failure.set(null);
        play(0);app.onBackPressed();advance(5000);
        assertNull(get("video"));assertFalse(gate.busy());
        state.macOnline=false;play(0);assertNotNull(panel());app.onPause();advance(5000);
        assertNull(get("video"));assertFalse(gate.busy());assertFalse(state.mediaInUse());
    }
    @Test public void lockAndRemovalWinDuringProbe()throws Exception{
        failure.set(null);play(0);state.lock(true);finishProbe();
        assertNull(get("video"));assertFalse(state.mediaInUse());assertFalse(gate.busy());
        state.lock(false);play(0);state.remove("story");finishProbe();
        assertNull(get("video"));assertFalse(state.mediaInUse());assertFalse(gate.busy());
    }
    @Test public void pausedOrAnnouncingPlayerNeverTimesOutButAStallOffersResume()throws Exception{
        failure.set(null);play(0);finishProbe();assertNotNull(get("video"));
        VideoView stuck=new VideoView(app){
            @Override public int getDuration(){return 120000;}
            @Override public int getCurrentPosition(){return 28300;}
            @Override public boolean isPlaying(){return false;}
        };
        put("video",stuck);put("prepared",true);put("rendering",true);put("paused",true);
        state.watch.begin(state.item("story"),"测试动画",28300,120000);
        advance(PlaybackAccess.STALL_MS*2);run("update");assertSame(stuck,get("video"));
        put("paused",false);put("announcing",true);
        advance(PlaybackAccess.STALL_MS*2);run("update");assertSame(stuck,get("video"));
        put("announcing",false);put("buffering",true);
        advance(PlaybackAccess.STALL_MS-5);run("update");assertSame(stuck,get("video"));
        advance(10);run("update");assertNull(get("video"));assertEquals(Failure.TIMEOUT.title,label("title"));
        assertEquals(28300,state.point("story").getInt("positionMs"));
        action("retry").performClick();finishProbe();assertEquals(28300,get("requestedResumeMs"));
    }
    @Test public void failingDecoderReportsZeroButTheLastPositionSurvives()throws Exception{
        failure.set(null);play(0);finishProbe();
        put("prepared",true);put("lastPosition",31000);
        state.watch.begin(state.item("story"),"测试动画",31000,120000);
        Method m=MainActivity.class.getDeclaredMethod("streamFailure",Failure.class);m.setAccessible(true);
        m.invoke(app,Failure.STREAM);
        assertEquals(31000,state.point("story").getInt("positionMs"));
        assertFalse(state.watch.isActive());assertNull(get("video"));
        action("retry").performClick();finishProbe();assertEquals(31000,get("requestedResumeMs"));
    }
    @Test public void backgroundDuringRemotePrepareClosesThePlayer()throws Exception{
        failure.set(null);play(12000);finishProbe();assertNotNull(get("video"));
        app.onPause();advance(PlaybackAccess.OPEN_MS*2);
        assertNull(get("video"));assertFalse(gate.busy());assertFalse(NetworkRecovery.playing);
        assertNull(state.point("story"));
    }
    @Test public void lateResponseForAnOldAddressIsNotPlayable()throws Exception{
        failure.set(null);play(0);
        JSONObject data=(JSONObject)field(State.class,"data").get(state);
        data.getJSONObject("macLibrary").put("address","http://192.168.50.21:8766");
        finishProbe();assertNull(get("video"));assertEquals(Failure.CHANGED.title,label("title"));
        action("retry").performClick();finishProbe();
        assertTrue(((JSONObject)get("playingItem")).getString("uri").startsWith("http://192.168.50.21:8766/"));
    }
    @Test public void validWholeFileBypassesProbeWhenComputerIsOffline()throws Exception{
        String key=OfflineCopies.key(state.item("story"));
        File root=new File(dir,"offline-v1");root.mkdirs();
        File video=new File(root,key+".video");Files.write(video.toPath(),new byte[]{1,2,3});
        JSONObject manifest=new JSONObject().put("key",key).put("size",video.length()).put("modified",video.lastModified());
        Files.writeString(new File(root,key+".json").toPath(),manifest.toString());
        state.macOnline=false;play(0);advance(100);
        assertEquals(0,probes.get());assertNotNull(get("video"));
        assertNull(get("watchdog"));assertFalse(gate.busy());
        assertTrue(((JSONObject)get("playingItem")).optBoolean("offline"));
    }
}
