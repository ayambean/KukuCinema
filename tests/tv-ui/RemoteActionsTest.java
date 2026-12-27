package cn.family.cinema;

import android.app.*;
import android.content.Context;
import android.os.Looper;
import android.widget.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public class RemoteActionsTest {
    public static class VisibleCinema extends MainActivity {
        boolean visible=true;
        @Override public boolean hasWindowFocus(){return visible;}
    }
    static class Player extends VideoView {
        boolean playing=true;
        int position=14000;
        int starts,pauses;
        Player(Context context){super(context);}
        @Override public void start(){starts++;playing=true;}
        @Override public void pause(){pauses++;playing=false;}
        @Override public boolean isPlaying(){return playing;}
        @Override public int getCurrentPosition(){return position;}
        @Override public int getDuration(){return 120000;}
        @Override public void seekTo(int ms){position=ms;}
    }
    VisibleCinema a;State s;Player player;String episode,control,other;
    Field field(String name)throws Exception{Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f;}
    void set(String name,Object value)throws Exception{field(name).set(a,value);}
    JSONObject body(String action)throws Exception{return new JSONObject().put("action",action).put("controlId",control);}
    void reject(JSONObject message)throws Exception{
        try{a.command(message);fail("expected command rejection");}catch(IllegalArgumentException correct){}
    }
    @Before public void setUp()throws Exception{
        a=Robolectric.buildActivity(VisibleCinema.class).get();a.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        Constructor<State> constructor=State.class.getDeclaredConstructor(Context.class);constructor.setAccessible(true);s=constructor.newInstance(a);
        s.authenticate(new JSONObject().put("code",s.pairing()).put("password","fixture-control-only").put("privacyAccepted",true),true);
        Calendar c=Calendar.getInstance();int now=c.get(11)*60+c.get(12),start=(now+1420)%1440,end=(now+60)%1440;
        s.rules(new JSONObject().put("start",String.format(Locale.US,"%02d:%02d",start/60,start%60))
            .put("end",String.format(Locale.US,"%02d:%02d",end/60,end%60)).put("daily",30).put("single",15).put("rest",10));
        s.add(new JSONObject().put("title","小熊").put("uri","https://example.test/1.mp4"));
        s.add(new JSONObject().put("title","小鹿").put("uri","https://example.test/2.mp4"));
        episode=s.rawItems().getJSONObject(0).getString("id");other=s.rawItems().getJSONObject(1).getString("id");
        JSONObject active=s.beginEpisode(episode,120000);control=active.getString("requestId");
        s.watch.begin(s.item(episode),"故事",14000,120000);
        player=new Player(a);
        set("state",s);set("active",true);set("prepared",true);set("video",player);set("currentId",episode);
        set("playingItem",s.item(episode));set("episodeToken",active.getString("token"));
        set("pauseButton",new Button(a));set("controls",new LinearLayout(a));set("rendering",true);
        PlaybackRemote.attach(a);
    }
    @After public void close()throws Exception{
        PlaybackRemote.detach(a);
        AlertDialog p=(AlertDialog)field("incoming").get(a);if(p!=null)p.dismiss();
        for(String name:new String[]{"worker","shelves"})((ExecutorService)field(name).get(a)).shutdownNow();
    }
    @Test public void staleCommandsCannotAffectAnotherProgram()throws Exception{
        reject(body("pause").put("controlId","stale"));
        reject(body("send").put("id","unknown"));assertTrue(player.playing);
        a.visible=false;reject(body("forward"));a.visible=true;
        assertSame(player,a.surface(control));
        s.remove(episode);reject(body("resume"));
        try{a.surface(control);fail("unapproved capture");}catch(IllegalArgumentException expected){}
        assertEquals(14000,player.position);
    }
    @Test public void thumbnailUsesRelativeChapterAndStopsOnLockOrChange()throws Exception{
        JSONObject second=s.item(episode).put("collectionId","file").put("sourceDurationMs",120000)
            .put("clipStartMs",12000).put("clipEndMs",51000);
        set("playingItem",second);
        PlaybackFrame at=a.frameSource(control);
        assertEquals(2000,at.positionMs);assertEquals(14000,at.sourceMs);
        player.position=70000;
        assertEquals(50999,a.frameSource(control).sourceMs);
        try{at.decode();fail("No separate external media request");}
        catch(IllegalArgumentException unavailable){assertTrue(unavailable.getMessage().contains("片源"));}
        s.lock(true);
        try{a.frameSource(control);fail("locked");}catch(IllegalArgumentException expected){}
        s.lock(false);s.remove(episode);
        try{at.decode();fail("cannot deliver stale frame");}catch(IllegalArgumentException expected){}
    }
    @Test public void pauseResumeSeekAndLastEpisodeGuards()throws Exception{
        assertTrue(s.statusSnapshot().getJSONObject("currentPlayback").getLong("expectedEnd")>System.currentTimeMillis());
        a.command(body("pause"));a.command(body("pause"));assertFalse(player.playing);assertEquals(1,player.pauses);
        assertFalse(s.statusSnapshot().getJSONObject("currentPlayback").has("expectedEnd"));
        s.childSettings(new JSONObject().put("gentleKeys",true));
        a.command(body("forward"));assertEquals(24000,player.position);
        a.command(body("resume"));a.command(body("resume"));assertEquals(1,player.starts);
        s.requestFinish(control,true);reject(body("next"));reject(body("send").put("id",other));
        assertEquals(episode,s.statusSnapshot().optString("currentItemId"));
    }
    @Test public void confirmationAndCancellation()throws Exception{
        assertTrue(a.command(body("send").put("id",other)).getString("message").contains("确认"));
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();assertTrue(dialog.isShowing());
        assertFalse(player.playing);assertEquals(episode,s.statusSnapshot().getString("currentItemId"));
        reject(body("send").put("id",other));
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(player.playing);assertEquals(1,player.starts);assertEquals(episode,s.statusSnapshot().getString("currentItemId"));
    }
    @Test public void serviceRoutesOnMainThreadAndNeverWakesTV()throws Exception{
        ExecutorService request=Executors.newSingleThreadExecutor();
        try{
            Future<JSONObject> run=request.submit(()->PlaybackRemote.run(body("pause")));
            for(int i=0;i<150&&!run.isDone();i++){Thread.sleep(10);Shadows.shadowOf(Looper.getMainLooper()).idle();}
            assertTrue(run.get().has("message"));assertFalse(player.playing);
            PlaybackRemote.detach(a);assertFalse(PlaybackRemote.present());
            try{PlaybackRemote.run(body("resume"));fail("background execution");}catch(IllegalArgumentException expected){}
        }finally{request.shutdownNow();}
    }
}
