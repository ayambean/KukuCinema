package cn.family.cinema;
import android.content.*;import android.media.*;import android.os.*;import android.widget.*;
import org.json.*;import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.shadows.*;
import java.io.*;import java.nio.file.*;import java.lang.reflect.*;import java.time.Duration;import java.util.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28) @LooperMode(LooperMode.Mode.PAUSED)
public class AnnouncementTest {
 Context context;List<MediaPlayer> players=new ArrayList<>();Announcement voice;
 Object get(Object a,String key)throws Exception{Field f=a.getClass().getDeclaredField(key);f.setAccessible(true);return f.get(a);}
 void set(Object a,String key,Object v)throws Exception{Field f=a.getClass().getDeclaredField(key);f.setAccessible(true);f.set(a,v);}
 Object call(Object a,String name,Class<?>[] types,Object...args)throws Exception{Method m=a.getClass().getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(a,args);}
 void advance(long ms){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));}
 @Before public void setup()throws Exception{context=RuntimeEnvironment.getApplication();android.content.res.AssetManager.class.getMethod("addAssetPath",String.class).invoke(context.getAssets(),new File("dist/family-cinema.apk").getAbsolutePath());ShadowMediaPlayer.setMediaInfoProvider(source->new ShadowMediaPlayer.MediaInfo(4511,0));ShadowMediaPlayer.setCreateListener((p,s)->players.add(p));voice=new Announcement(context);}
 @After public void stop(){voice.stop();}
 @Test public void completeSpeechAndReplaceCorruptCache()throws Exception{
  File cache=new File(context.getCacheDir(),"voice-last-episode.wav");Files.writeString(cache.toPath(),"truncated old cache");List<Boolean> done=new ArrayList<>();voice.play("last-episode.wav",done::add);advance(2000);assertTrue(done.isEmpty());assertTrue(players.get(0).isPlaying());assertTrue(cache.length()>200000);advance(2600);assertEquals(Arrays.asList(true),done);assertNotNull(Shadows.shadowOf((AudioManager)context.getSystemService(Context.AUDIO_SERVICE)).getLastAbandonedAudioFocusRequest());
 }
 @Test public void decoderErrorRetriesWholePromptOnceAndNeverPretendsSuccess(){List<Boolean> done=new ArrayList<>();voice.play("last-episode.wav",done::add);advance(1000);Shadows.shadowOf(players.get(0)).invokeErrorListener(1,0);assertTrue(done.isEmpty());advance(300);assertEquals(2,players.size());Shadows.shadowOf(players.get(1)).invokeErrorListener(1,0);assertEquals(Arrays.asList(false),done);advance(20000);assertEquals(2,players.size());assertEquals(1,done.size());}
 @Test public void losingFocusDoesNotReportCompletion(){List<Boolean> done=new ArrayList<>();voice.play("last-episode.wav",done::add);advance(1000);Shadows.shadowOf((AudioManager)context.getSystemService(Context.AUDIO_SERVICE)).getLastAudioFocusRequest().listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);assertEquals(Arrays.asList(false),done);advance(10000);assertEquals(1,done.size());}
 @Test public void cancelRejectsStaleCompletion(){List<Boolean> done=new ArrayList<>();voice.play("last-episode.wav",done::add);advance(1000);MediaPlayer old=players.get(0);MediaPlayer.OnCompletionListener callback=Shadows.shadowOf(old).getOnCompletionListener();voice.stop();callback.onCompletion(old);advance(20000);assertTrue(done.isEmpty());}
 @Test public void focusDenialAndPreparationTimeoutDoNotResumeVideo(){List<Boolean> done=new ArrayList<>();Shadows.shadowOf((AudioManager)context.getSystemService(Context.AUDIO_SERVICE)).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED);voice.play("last-episode.wav",done::add);assertEquals(Arrays.asList(false),done);assertEquals(0,players.size());Shadows.shadowOf((AudioManager)context.getSystemService(Context.AUDIO_SERVICE)).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);ShadowMediaPlayer.setMediaInfoProvider(source->new ShadowMediaPlayer.MediaInfo(4511,20000));done.clear();voice.play("last-episode.wav",done::add);advance(15001);assertEquals(Arrays.asList(false),done);advance(10000);assertEquals(1,done.size());}
 MainActivity activity()throws Exception{
  MainActivity a=Robolectric.buildActivity(MainActivity.class).get();File dir=Files.createTempDirectory("speech-state-").toFile();JSONObject item=new JSONObject().put("id","episode").put("title","Story").put("uri","https://example.test/movie.mp4");JSONObject data=new JSONObject().put("password","fixture").put("items",new JSONArray().put(item)).put("rulesSet",true).put("daily",1).put("single",1).put("rest",10).put("start","00:00").put("end","23:59").put("catalogVersion",5).put("installationDefaultsV1",true);Files.writeString(new File(dir,"family.json").toPath(),data.toString());Constructor<State> ctor=State.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);State state=ctor.newInstance(new ContextWrapper(context){public File getFilesDir(){return dir;}});
  VideoView video=new VideoView(a);Shadows.shadowOf(video).setDuration(120000);set(a,"state",state);set(a,"voice",voice);set(a,"video",video);set(a,"playingItem",item);set(a,"currentId","episode");set(a,"prepared",true);set(a,"active",true);set(a,"controls",new LinearLayout(a));set(a,"pauseButton",new Button(a));set(a,"playerClock",new TextView(a));return a;
 }
 @Test public void pauseKeyFinishesSpeechBeforePausingAndAllowsResume()throws Exception{
  MainActivity a=activity();call(a,"startVideo",new Class[]{});advance(1800);assertEquals(false,get(a,"warned"));a.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_MEDIA_PLAY));assertFalse(((VideoView)get(a,"video")).isPlaying());call(a,"togglePause",new Class[]{});assertEquals(true,get(a,"announcing"));assertTrue(players.get(0).isPlaying());advance(3000);assertEquals(true,get(a,"warned"));assertEquals(true,get(a,"paused"));assertFalse(((VideoView)get(a,"video")).isPlaying());call(a,"startVideo",new Class[]{});assertTrue(((VideoView)get(a,"video")).isPlaying());assertEquals(1,players.size());
 }
 @Test public void lifecycleInterruptionReplaysFullSentenceAndDuplicateLaunchDoesNotInterrupt()throws Exception{
  MainActivity a=activity();call(a,"startVideo",new Class[]{});advance(1500);a.onNewIntent(new Intent().putExtra("automaticStart",true));assertEquals(true,get(a,"announcing"));assertTrue(players.get(0).isPlaying());a.onPause();assertEquals(false,get(a,"warned"));assertEquals(false,get(a,"announcing"));set(a,"active",true);call(a,"startVideo",new Class[]{});advance(2000);assertEquals(false,get(a,"warned"));assertFalse(((VideoView)get(a,"video")).isPlaying());advance(2600);assertEquals(true,get(a,"warned"));assertTrue(((VideoView)get(a,"video")).isPlaying());assertEquals(2,players.size());
 }

 @Test public void restSelectionsNeverStartVideoOrInterruptSpeech()throws Exception{
  MainActivity a=activity();set(a,"video",null);State state=(State)get(a,"state");JSONObject data=(JSONObject)get(state,"data");data.put("sessionMs",60000L).put("lastPlay",System.currentTimeMillis());long used=state.snapshot().optLong("usedMs");
  assertEquals("session",state.restKind());call(a,"choosePlayback",new Class[]{String.class},"episode");advance(1000);assertEquals(1,players.size());assertTrue(players.get(0).isPlaying());
  android.app.AlertDialog first=ShadowAlertDialog.getLatestAlertDialog();first.getButton(-1).performClick();call(a,"choosePlayback",new Class[]{String.class},"episode");advance(1000);assertEquals(1,players.size());assertTrue(players.get(0).isPlaying());assertNull(get(a,"video"));assertEquals(used,state.snapshot().optLong("usedMs"));assertFalse(state.watch.isActive());
  advance(4000);call(a,"choosePlayback",new Class[]{String.class},"episode");advance(100);assertEquals(2,players.size());assertTrue(players.get(1).isPlaying());
 }
 @Test public void completedLastEpisodeSpeaksAndCannotAutoplay()throws Exception{
  MainActivity a=activity();a.setTheme(android.R.style.Theme_Material_Light_NoActionBar);State state=(State)get(a,"state");set(a,"episodeArt",new EpisodeArt(a,state));
  JSONObject permit=state.beginEpisode("episode",120000);set(a,"episodeToken",permit.getString("token"));set(a,"endingKind",permit.getString("ending"));
  call(a,"completeEpisode",new Class[]{});advance(1000);assertEquals("daily",state.restKind());assertNull(get(a,"video"));assertEquals(1,players.size());assertTrue(players.get(0).isPlaying());assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing());assertFalse(state.watch.isActive());((EpisodeArt)get(a,"episodeArt")).close();
 }
 @Test public void restPolicyDistinguishesLimitsFromSetupPauseAndClockErrors()throws Exception{
  MainActivity a=activity();set(a,"video",null);State state=(State)get(a,"state");JSONObject data=(JSONObject)get(state,"data");data.put("usedMs",60000L);assertEquals("daily",state.restKind());
  data.put("usedMs",0).put("sessionMs",0);java.util.Calendar c=java.util.Calendar.getInstance();int now=c.get(11)*60+c.get(12),start=(now+60)%1440,end=(now+61)%1440;data.put("start",String.format(java.util.Locale.ROOT,"%02d:%02d",start/60,start%60)).put("end",String.format(java.util.Locale.ROOT,"%02d:%02d",end/60,end%60));assertEquals("window",state.restKind());
  data.put("locked",true);assertEquals("",state.restKind());data.put("locked",false).put("lastSeen",System.currentTimeMillis()+3600000);assertEquals("",state.restKind());
 }
 @Test public void restPromptAllVoicesCompleteOfflineAndFailureKeepsPlaybackBlocked()throws Exception{
  for(String preset:new String[]{"gentle","sweet","male"}){List<Boolean> done=new ArrayList<>();voice.play(preset.equals("gentle")?"rest-now.wav":preset+"/rest-now.wav",done::add);advance(4600);assertEquals(Arrays.asList(true),done);}
  players.clear();Shadows.shadowOf((AudioManager)context.getSystemService(Context.AUDIO_SERVICE)).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED);MainActivity a=activity();set(a,"video",null);State state=(State)get(a,"state");((JSONObject)get(state,"data")).put("usedMs",60000L);call(a,"choosePlayback",new Class[]{String.class},"episode");assertNull(get(a,"video"));assertEquals("daily",state.restKind());assertFalse((Boolean)get(a,"restReminderSpeaking"));assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing());assertEquals(0,players.size());
 }
}
