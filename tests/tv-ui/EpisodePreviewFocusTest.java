package cn.family.cinema;
import android.app.Activity;import android.content.*;import android.widget.*;import android.view.*;import android.os.*;import android.graphics.SurfaceTexture;import android.media.MediaPlayer;
import org.json.*;import java.io.*;import java.nio.file.*;import java.lang.reflect.*;import java.time.Duration;import java.util.*;import java.util.concurrent.*;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.shadows.*;import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28,qualifiers="w1280dp-h720dp-land-mdpi") @LooperMode(LooperMode.Mode.PAUSED)
public class EpisodePreviewFocusTest {
 Activity a;State state;EpisodePreview preview;FrameLayout art;Button choice,next;List<MediaPlayer> players=new ArrayList<>();
 Object get(Object a,String key)throws Exception{Field f=a.getClass().getDeclaredField(key);f.setAccessible(true);return f.get(a);}
 void set(Object a,String key,Object v)throws Exception{Field f=a.getClass().getDeclaredField(key);f.setAccessible(true);f.set(a,v);}
 void main(long ms){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));}
 void decoder()throws Exception{Shadows.shadowOf(((Handler)get(preview,"decoder")).getLooper()).idle();main(0);}
 @Before public void setup()throws Exception{
  a=Robolectric.buildActivity(Activity.class).setup().visible().get();File dir=Files.createTempDirectory("preview-focus").toFile();
  JSONObject item=new JSONObject().put("id","approved").put("title","Approved story").put("uri","https://example.test/test.mp4");
  Files.writeString(new File(dir,"family.json").toPath(),new JSONObject().put("items",new JSONArray().put(item)).put("password","fixture").put("catalogVersion",5).put("installationDefaultsV1",true).put("rulesSet",true).put("start","00:00").put("end","23:59").toString());
  Constructor<State> ctor=State.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);state=ctor.newInstance(new ContextWrapper(a){public File getFilesDir(){return dir;}});
  LinearLayout page=new LinearLayout(a);page.setOrientation(0);choice=new Button(a);choice.setText("Episode");choice.setFocusableInTouchMode(true);page.addView(choice);next=new Button(a);next.setText("Next");next.setFocusableInTouchMode(true);page.addView(next);art=new FrameLayout(a);page.addView(art,new LinearLayout.LayoutParams(400,220));a.setContentView(page);choice.requestFocus();
  preview=new EpisodePreview(a,state);choice.setOnFocusChangeListener((v,has)->{if(!has)preview.stop();});ShadowMediaPlayer.setMediaInfoProvider(source->new ShadowMediaPlayer.MediaInfo(8000,0));ShadowMediaPlayer.setCreateListener((p,s)->players.add(p));
 }
 @After public void finish()throws Exception{
  // Drain media release before close queues quit; idling an already quit looper races Robolectric teardown.
  preview.stop();decoder();preview.close();a.finish();
 }
 Object startCached()throws Exception{
  preview.select("approved",art); // Block media descendants, keep actual button focused.
  Class<?> c=Class.forName("cn.family.cinema.EpisodePreview$Session");Constructor<?> ctor=c.getDeclaredConstructors()[0];ctor.setAccessible(true);Object session=ctor.newInstance(preview,(int)get(preview,"generation"),"approved",art,new File("/tmp/fixture-preview.mp4"));set(preview,"current",session);
  Method attach=c.getDeclaredMethod("attach");attach.setAccessible(true);attach.invoke(session);((TextureView.SurfaceTextureListener)session).onSurfaceTextureAvailable(new SurfaceTexture(0),400,220);decoder();decoder();return session;
 }
 @Test public void cachedPlaybackAndNavigationNeverConsumeQuotaOrWriteHistory()throws Exception{
  long before=state.statusSnapshot().optLong("usedMs");String history=state.playbackHistory().toString();Object session=startCached();assertEquals(1,players.size());assertTrue(players.get(0).isPlaying());
  assertTrue(choice.hasFocus());assertFalse(((TextureView)get(session,"texture")).isFocusable());assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS,art.getDescendantFocusability());main(2000);decoder();assertEquals(before,state.statusSnapshot().optLong("usedMs"));assertEquals(history,state.playbackHistory().toString());
  assertTrue(next.requestFocus());assertTrue(next.hasFocus());assertEquals(0,art.getChildCount());decoder();assertFalse(NetworkRecovery.playing);assertEquals(before,state.statusSnapshot().optLong("usedMs"));
 }
 @Test public void slowDecoderReleaseCannotBlockFocusAndLateCompletionCannotStopNewSelection()throws Exception{
  Object old=startCached();MediaPlayer.OnCompletionListener stale=Shadows.shadowOf(players.get(0)).getOnCompletionListener();
  // Paused decoder queue deliberately retains release; UI still changes synchronously.
  long start=System.nanoTime();preview.stop();next.requestFocus();assertTrue((System.nanoTime()-start)/1000000<200);assertTrue(next.hasFocus());assertEquals(0,art.getChildCount());
  preview.select("approved",art);int sequence=(int)get(preview,"generation");stale.onCompletion(players.get(0));main(0);assertEquals(sequence,get(preview,"generation"));decoder();
 }
 @Test public void parentPauseCancelsPreviewWithoutChargingTime()throws Exception{
  startCached();long before=state.statusSnapshot().optLong("usedMs");JSONObject data=(JSONObject)get(state,"data");data.put("locked",true);main(300);assertEquals(0,art.getChildCount());decoder();assertEquals(before,state.statusSnapshot().optLong("usedMs"));
 }
}
