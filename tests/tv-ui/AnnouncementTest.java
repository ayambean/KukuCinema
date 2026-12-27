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
 @Test public void restCardFollowsTheScheduleAndClosesWhenReleased()throws Exception{
  MainActivity a=activity();set(a,"video",null);a.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
  State state=(State)get(a,"state");JSONObject data=(JSONObject)get(state,"data");
  data.put("sessionMs",60000L).put("lastPlay",System.currentTimeMillis());
  call(a,"choosePlayback",new Class[]{String.class},"episode");advance(50);
  TvPrompt dialog=(TvPrompt)get(a,"restReminderDialog");assertTrue(dialog.isShowing());
  assertTrue(dialog.card.detail.getText().toString().contains("小朋友"));
  TextView next=dialog.card.findViewWithTag("next-watch");
  assertTrue(next.getText().toString().endsWith(state.statusSnapshot().getString("nextWatchLabel")));
  data.put("sessionMs",0).put("usedMs",60000L);
  call(a,"update",new Class[]{});advance(20);
  assertSame(dialog,get(a,"restReminderDialog"));assertTrue(dialog.card.detail.getText().toString().contains("用完"));
  data.put("usedMs",0);call(a,"update",new Class[]{});advance(20);
  assertFalse(dialog.isShowing());assertNull(get(a,"restReminderDialog"));assertNull(get(a,"video"));
  assertFalse(state.watch.isActive());assertEquals(1,players.size());
 }
 @Test public void pauseIsSeparateFromRestAndCannotStartPlayback()throws Exception{
  MainActivity a=activity();set(a,"video",null);State state=(State)get(a,"state");
  JSONObject data=(JSONObject)get(state,"data");data.put("locked",true);
  call(a,"choosePlayback",new Class[]{String.class},"episode");advance(50);
  TvPrompt dialog=(TvPrompt)get(a,"messageDialog");assertTrue(dialog.isShowing());
  assertEquals("家长已暂停观看",dialog.card.title.getText().toString());
  assertTrue(players.isEmpty());assertNull(get(a,"video"));assertNull(dialog.card.findViewWithTag("next-watch"));
  data.put("locked",false);call(a,"update",new Class[]{});advance(20);
  assertFalse(dialog.isShowing());assertFalse(state.watch.isActive());
 }
 @Test public void previewOffersBothVoicesWithoutChangingState()throws Exception{
  MainActivity a=activity();set(a,"video",null);a.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
  State state=(State)get(a,"state");
  long used=state.statusSnapshot().optLong("usedMs");
  TvParentHub hub=new TvParentHub(a,false,"test",new TvParentHub.Actions(){
   public void manage(){}public void display(){}public void sound(){}public void retry(){}public void wifi(){}public void close(){}
  });
  call(a,"previewRest",new Class[]{TvParentHub.class},hub);advance(100);
  TvPrompt preview=(TvPrompt)get(a,"messageDialog");assertTrue(preview.isShowing());assertTrue(players.isEmpty());
  assertEquals(android.view.View.GONE,preview.card.findViewWithTag("next-watch").getVisibility());
  preview.getButton(-1).performClick();preview.getButton(-3).performClick();advance(500);
  assertEquals(1,players.size());assertTrue(players.get(0).isPlaying());
  advance(4300);TextView note=preview.card.findViewWithTag("preview-note");assertTrue(note.getText().toString().contains("完整播放"));
  preview.getButton(-3).performClick();advance(500);
  assertTrue(preview.card.detail.getText().toString().contains("看完这一集"));assertEquals(2,players.size());
  preview.cancel();advance(200);
  assertFalse(preview.isShowing());assertTrue(hub.findViewWithTag("parent-voice").isClickable());
  assertEquals(used,state.statusSnapshot().optLong("usedMs"));assertNull(get(a,"video"));assertFalse(state.watch.isActive());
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
  assertNotNull(((TvPrompt)ShadowAlertDialog.getLatestAlertDialog()).card.findViewWithTag("notice-audio-warning"));
 }
 private MainActivity longSession()throws Exception{
  MainActivity a=activity();a.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
  State state=(State)get(a,"state");JSONObject settings=(JSONObject)get(state,"data");
  Calendar time=Calendar.getInstance();int minute=time.get(Calendar.HOUR_OF_DAY)*60+time.get(Calendar.MINUTE);
  int begin=(minute+1430)%1440,end=(minute+45)%1440;
  settings.put("daily",60).put("single",30).put("restScreen",true)
   .put("start",String.format(Locale.US,"%02d:%02d",begin/60,begin%60))
   .put("end",String.format(Locale.US,"%02d:%02d",end/60,end%60));
  set(a,"progress",new ProgressBar(a));set(a,"episodeArt",new EpisodeArt(a,state));
  return a;
 }
 @Test public void withdrawWhileSpeakingAndFinishOnFreshRequest()throws Exception{
  MainActivity a=longSession(); State s=(State)get(a,"state");VideoView v=(VideoView)get(a,"video");
  try{
   call(a,"startVideo",new Class[]{});assertTrue(v.isPlaying());v.seekTo(14000);
   String request=s.statusSnapshot().getString("finishRequestId");s.requestFinish(request,true);
   call(a,"update",new Class[]{});advance(500);assertFalse(v.isPlaying());assertEquals(true,get(a,"announcing"));
   s.requestFinish(request,false);call(a,"update",new Class[]{});assertTrue(v.isPlaying());assertEquals(false,get(a,"announcing"));
   advance(4800);assertFalse(s.statusSnapshot().getBoolean("parentFinish"));
   s.requestFinish(request,true);call(a,"update",new Class[]{});advance(4700);assertTrue(v.isPlaying());assertEquals(true,get(a,"warned"));
   v.seekTo(120000);call(a,"completeEpisode",new Class[]{});advance(80);
   assertEquals("session",s.restKind());assertNull(get(a,"video"));assertNotNull(get(a,"restView"));
   assertNull(get(a,"restReminderDialog"));assertTrue(s.playbackPoint("episode").getBoolean("completed"));
   a.onBackPressed();assertNull(get(a,"restView"));assertEquals("session",s.restKind());
   call(a,"choosePlayback",new Class[]{String.class},"episode");assertNull(get(a,"video"));
  }finally{((EpisodeArt)get(a,"episodeArt")).close();}
 }
 @Test public void partBoundaryIsBasedOnActualMediaPosition()throws Exception{
  MainActivity a=longSession();State s=(State)get(a,"state");VideoView v=(VideoView)get(a,"video");
  try{
   JSONObject clip=(JSONObject)get(a,"playingItem");
   clip.put("collectionId","source").put("clipStartMs",30000).put("clipEndMs",40000).put("sourceDurationMs",120000);
   v.seekTo(30000);call(a,"startVideo",new Class[]{});advance(40);
   assertTrue(v.isPlaying());assertEquals(10000,call(a,"duration",new Class[]{}));assertEquals(0,call(a,"position",new Class[]{}));
   v.seekTo(39000);call(a,"update",new Class[]{});advance(1200);assertTrue(v.isPlaying());assertEquals(9000,call(a,"position",new Class[]{}));
   call(a,"togglePause",new Class[]{});assertFalse(v.isPlaying());advance(2500);assertSame(v,get(a,"video"));
   v.seekTo(39990);call(a,"togglePause",new Class[]{});advance(1);assertTrue(v.isPlaying());
   v.seekTo(40000);advance(50);assertNull(get(a,"video"));
   JSONObject point=s.playbackPoint("episode");assertEquals(10000,point.getInt("durationMs"));assertEquals(10000,point.getInt("positionMs"));assertTrue(point.getBoolean("completed"));
   assertEquals("",s.restKind());
  }finally{((EpisodeArt)get(a,"episodeArt")).close();}
 }
 @Test public void guardedKeysBlockSkippingAndRequireTwoBackPresses()throws Exception{
  MainActivity a=longSession();State s=(State)get(a,"state");VideoView v=(VideoView)get(a,"video");
  try{
   s.childSettings(new JSONObject().put("gentleKeys",true));call(a,"startVideo",new Class[]{});v.seekTo(22000);
   ((LinearLayout)get(a,"controls")).setVisibility(android.view.View.GONE);
   for(int code:new int[]{21,22,87,88,89,90})assertTrue(a.dispatchKeyEvent(new android.view.KeyEvent(0,code)));
   assertEquals(22000,v.getCurrentPosition());assertTrue(v.isPlaying());
   assertTrue(a.dispatchKeyEvent(new android.view.KeyEvent(0,85)));assertFalse(v.isPlaying());
   assertTrue(a.dispatchKeyEvent(new android.view.KeyEvent(0,85)));assertFalse(v.isPlaying());
   advance(350);a.dispatchKeyEvent(new android.view.KeyEvent(0,85));assertTrue(v.isPlaying());
   a.onBackPressed();assertSame(v,get(a,"video"));
   advance(2400);a.onBackPressed();assertSame(v,get(a,"video"));
   assertTrue(a.dispatchKeyEvent(new android.view.KeyEvent(20,30,0,4,2)));assertSame(v,get(a,"video"));
   advance(400);a.onBackPressed();assertNull(get(a,"video"));
  }finally{((EpisodeArt)get(a,"episodeArt")).close();}
 }
 @Test public void numberRecordingJoinsOnlyAudioSamples()throws Exception{
  for(String number:new String[]{"8","106","10000"}){
   byte[] wav;
   try(InputStream in=(InputStream)call(voice,"recording",new Class[]{String.class},"guide/id"+number+".wav")){wav=in.readAllBytes();}
   java.nio.ByteBuffer header=java.nio.ByteBuffer.wrap(wav).order(java.nio.ByteOrder.LITTLE_ENDIAN);
   assertEquals("RIFF",new String(wav,0,4));assertEquals("WAVE",new String(wav,8,4));
   assertEquals(wav.length-8,header.getInt(4));assertEquals(wav.length-44,header.getInt(40));
   assertTrue(wav.length>20000&&wav.length<=1024*1024);
  }
 }
 @Test public void focusReadingDebouncesAndCancelsBeforeMovie()throws Exception{
  MainActivity a=longSession();State s=(State)get(a,"state");
  org.robolectric.android.controller.ActivityController<android.app.Activity> host=Robolectric.buildActivity(android.app.Activity.class).setup();
  host.windowFocusChanged(true);
  BearVoice reader=new BearVoice(host.get(),s);
  try{
   NetworkRecovery.playing=false;s.childSettings(new JSONObject().put("speakCovers",true).put("bearGreeting",true));
   set(reader,"unavailable",true);assertEquals(true,get(reader,"bundled"));
   reader.cover("小雨",7);advance(700);reader.cover("天空",8);advance(700);assertTrue(players.isEmpty());
   advance(400);assertEquals(1,players.size());assertTrue(players.get(0).isPlaying());assertTrue(s.bearStatus.contains("编号"));
   reader.leaveCover();reader.cover("太阳",9);advance(400);NetworkRecovery.playing=true;advance(1200);assertEquals(1,players.size());
   NetworkRecovery.playing=false;reader.greet();reader.leaveCover();reader.cover("默认封面",1);advance(1000);
   assertEquals(2,players.size());assertTrue(players.get(1).isPlaying());assertTrue(s.bearStatus.contains("问候"));
   reader.navigate();reader.cover("新选择",12);advance(300);reader.leaveCover();advance(1500);
   assertEquals(2,players.size());
   reader.stop();reader.cover("故事",3);s.childSettings(new JSONObject().put("speakCovers",false));advance(1300);assertEquals(2,players.size());
  }finally{reader.close();NetworkRecovery.playing=false;host.pause().stop().destroy();((EpisodeArt)get(a,"episodeArt")).close();}
 }
 @Test public void numericRemoteDirectlySelectsTheFixedSeriesAndAllowsCancellation()throws Exception{
  MainActivity stub=longSession();State state=(State)get(stub,"state");
  state.childSettings(new JSONObject().put("fixedNumbers",true));
  String key=state.series().getJSONObject(0).getString("key");
  state.editSeries(new JSONObject().put("key",key).put("title","森林故事").put("storyNumber",36));
  org.robolectric.android.controller.ActivityController<MainActivity> host=Robolectric.buildActivity(MainActivity.class).setup();
  MainActivity a=host.get();
  try{
   host.windowFocusChanged(true);set(a,"state",state);call(a,"library",new Class[]{});advance(200);
   assertTrue(a.hasWindowFocus());
   a.dispatchKeyEvent(new android.view.KeyEvent(0,10));assertEquals(3,get(a,"dialing"));
   a.dispatchKeyEvent(new android.view.KeyEvent(0,4));advance(1400);
   assertEquals(0,get(a,"dialing"));assertEquals("",get(a,"seriesKey"));
   a.dispatchKeyEvent(new android.view.KeyEvent(0,10));a.dispatchKeyEvent(new android.view.KeyEvent(0,13));
   assertEquals(36,get(a,"dialing"));advance(1400);assertEquals(key,get(a,"seriesKey"));assertEquals(0,get(a,"dialing"));
   assertNull(get(a,"video"));assertFalse(state.watch.isActive());
  }finally{host.pause().stop().destroy();((EpisodeArt)get(stub,"episodeArt")).close();}
 }
 @Test public void seekInsidePartUsesAbsoluteMediaTimeButLogsOnlyPartTime()throws Exception{
  MainActivity a=longSession();State state=(State)get(a,"state");VideoView video=(VideoView)get(a,"video");
  ShadowMediaPlayer.setMediaInfoProvider(source->new ShadowMediaPlayer.MediaInfo(120000,0));
  MediaPlayer decoder=new MediaPlayer();
  try{
   decoder.setDataSource("fixture.mp4");decoder.prepare();set(a,"preparedPlayer",decoder);
   ShadowMediaPlayer shadow=Shadows.shadowOf(decoder);shadow.setSeekDelay(250);
   JSONObject clip=(JSONObject)get(a,"playingItem");
   clip.put("collectionId","source").put("clipStartMs",30000).put("clipEndMs",50000).put("sourceDurationMs",120000);
   call(a,"positionPlayer",new Class[]{int.class,boolean.class},4123,true);
   assertEquals(34123,shadow.getPendingSeek());assertEquals(true,get(a,"seeking"));
   assertFalse(video.isPlaying());assertFalse(state.watch.isActive());assertEquals(0,state.statusSnapshot().optLong("usedMs"));
   video.seekTo(34123);advance(300);assertTrue(video.isPlaying());assertEquals(false,get(a,"seeking"));
   call(a,"update",new Class[]{});assertEquals(4123,state.watch.currentPlayback().getInt("positionMs"));
   assertEquals(20000,state.watch.currentPlayback().getInt("durationMs"));
   call(a,"togglePause",new Class[]{});call(a,"seek",new Class[]{int.class},-10000);
   assertEquals(30000,shadow.getPendingSeek());video.seekTo(30000);advance(350);assertFalse(video.isPlaying());
   assertEquals(0,call(a,"position",new Class[]{}));
  }finally{decoder.release();((EpisodeArt)get(a,"episodeArt")).close();}
 }
 @Test public void inaccuratePartSeekFailsClosedBeforeChargingTime()throws Exception{
  MainActivity a=longSession();State state=(State)get(a,"state");VideoView video=(VideoView)get(a,"video");
  ShadowMediaPlayer.setMediaInfoProvider(source->new ShadowMediaPlayer.MediaInfo(120000,0));
  MediaPlayer decoder=new MediaPlayer();
  try{
   decoder.setDataSource("fixture.mp4");decoder.prepare();set(a,"preparedPlayer",decoder);
   ((JSONObject)get(a,"playingItem")).put("collectionId","source").put("clipStartMs",30000).put("clipEndMs",50000).put("sourceDurationMs",120000);
   call(a,"positionPlayer",new Class[]{int.class,boolean.class},0,true);
   video.seekTo(6000);advance(350);assertNull(get(a,"video"));assertFalse(state.watch.isActive());
   assertEquals(0,state.statusSnapshot().optLong("usedMs"));assertNull(state.watch.point("episode"));
  }finally{decoder.release();((EpisodeArt)get(a,"episodeArt")).close();}
 }
}
