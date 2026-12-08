package cn.family.cinema;
import android.app.*;import android.os.*;import android.speech.tts.*;import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.shadows.*;import java.time.Duration;import java.util.*;import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28) @LooperMode(LooperMode.Mode.PAUSED)
public class ShareAnnouncementTest {
 Activity activity;Announcement voice;List<Boolean> result;
 @Before public void setup(){activity=Robolectric.buildActivity(Activity.class).setup().get();voice=new Announcement(activity);result=new ArrayList<>();}
 @After public void cleanup(){voice.stop();activity.finish();}
 void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
 void init(){Shadows.shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).getOnInitListener().onInit(TextToSpeech.SUCCESS);idle();}
 @Test public void missingOfflineVoiceOffersAcknowledgementInsteadOfHanging(){voice.play("last-episode.wav",result::add);init();AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();assertNotNull(dialog);assertTrue(result.isEmpty());assertTrue(ShadowTextToSpeech.getLastTextToSpeechInstance()!=null);dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();idle();assertEquals(Arrays.asList(true),result);}
 @Test public void onlineOnlyVoiceIsNotUsed(){ShadowTextToSpeech.addVoice(new Voice("cloud",Locale.CHINESE,400,200,true,Collections.emptySet()));voice.play("sweet/last-episode.wav",result::add);init();assertNotNull(ShadowAlertDialog.getLatestAlertDialog());assertNull(Shadows.shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).getLastSpokenText());}
 @Test public void timeoutAndCancellationCannotCompleteOldReminder(){voice.play("daily-end.wav",result::add);TextToSpeech old=ShadowTextToSpeech.getLastTextToSpeechInstance();Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(16));AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();assertNotNull(dialog);voice.stop();Shadows.shadowOf(old).getOnInitListener().onInit(TextToSpeech.SUCCESS);idle();assertTrue(result.isEmpty());assertFalse(dialog.isShowing());}
 @Test public void offlineChineseVoiceSpeaksWholeMessage(){ShadowTextToSpeech.addVoice(new Voice("local",Locale.CHINESE,400,200,false,Collections.emptySet()));voice.play("last-episode.wav",result::add);init();TextToSpeech t=ShadowTextToSpeech.getLastTextToSpeechInstance();assertEquals(Announcement.message("last-episode.wav"),Shadows.shadowOf(t).getLastSpokenText());}
 @Test public void restReminderExplicitlySaysPlaybackMustStop(){assertEquals("小朋友，现在该休息了，暂时不能继续观看哦。我们休息一下，活动活动身体吧。",Announcement.message("male/rest-now.wav"));}
}
