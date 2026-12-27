package cn.family.cinema;
import android.app.*;
import android.content.Context;
import android.media.*;
import android.os.*;
import android.speech.tts.*;
import android.widget.Toast;
import java.util.*;
/** Share edition: device-owned offline TTS; no redistributed system voice recordings. */
final class Announcement {
 interface Result {void finished(boolean completed);}
 private final Context context;private final Handler handler=new Handler(Looper.getMainLooper());
 private final AudioManager audio;private AudioFocusRequest focus;private TextToSpeech speech;private TvPrompt dialog;private Toast banner;
 private int generation;private Runnable deadline;
 Announcement(Context c){context=c;audio=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);}
 void stop(){generation++;if(banner!=null){banner.cancel();banner=null;}if(deadline!=null)handler.removeCallbacks(deadline);deadline=null;if(dialog!=null){dialog.dismiss();dialog=null;}if(speech!=null){speech.stop();speech.shutdown();speech=null;}if(focus!=null&&audio!=null)audio.abandonAudioFocusRequest(focus);focus=null;}
 void play(String asset,Runnable done){play(asset,ok->{if(ok)done.run();});}
 static String message(String asset){
  if(asset.contains("rest-now"))return "小朋友，现在该休息了，暂时不能继续观看哦。我们休息一下，活动活动身体吧。";
  if(asset.contains("last-episode"))return "小朋友，看完这一集我们就要休息了。";
  if(asset.contains("daily-end"))return "今天的观看时间已经用完啦，小朋友，我们休息一下吧。";
  if(asset.contains("window-end"))return "现在到了休息时间，小朋友，我们下次再看吧。";
  return "小朋友，我们先休息一下，活动活动身体吧。";
 }
 void play(String asset,Result done){
  stop();final int session=generation;String text=message(asset);
  AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
  focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(change->{if(change<0)finish(session,false,done);},handler).build();
  if(audio==null||audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){finish(session,false,done);return;}
  deadline=()->textFallback(session,text,done);handler.postDelayed(deadline,15000);
  try { speech=new TextToSpeech(context,status->handler.post(()->{
   if(session!=generation)return;
   if(status!=TextToSpeech.SUCCESS||speech==null){textFallback(session,text,done);return;}
   try{
    Set<Voice> available=speech.getVoices();ArrayList<Voice> local=new ArrayList<>();
    if(available!=null)for(Voice v:available)if(v.getLocale().getLanguage().equals("zh")&&!v.isNetworkConnectionRequired())local.add(v);
    if(local.isEmpty()){textFallback(session,text,done);return;}
    local.sort((a,b)->a.getName().compareTo(b.getName()));
    if(speech.setVoice(local.get(0))!=TextToSpeech.SUCCESS){textFallback(session,text,done);return;}
    speech.setAudioAttributes(attributes);speech.setSpeechRate(asset.startsWith("sweet/")?.85f:.95f);speech.setPitch(asset.startsWith("male/")?.85f:asset.startsWith("sweet/")?1.1f:1f);
    speech.setOnUtteranceProgressListener(new UtteranceProgressListener(){
     public void onStart(String id){}
     public void onDone(String id){handler.post(()->finish(session,true,done));}
     public void onError(String id){handler.post(()->textFallback(session,text,done));}
    });
    if(speech.speak(text,TextToSpeech.QUEUE_FLUSH,null,"cinema-"+session)!=TextToSpeech.SUCCESS)textFallback(session,text,done);
   }catch(Exception e){textFallback(session,text,done);}
  })); }catch(Exception e){textFallback(session,text,done);}
 }
 private void textFallback(int session,String text,Result done){
  if(session!=generation||dialog!=null)return;
  if(deadline!=null)handler.removeCallbacks(deadline);deadline=null;
  if(speech!=null){TextToSpeech old=speech;speech=null;old.stop();old.shutdown();}
  MainActivity cinema=context instanceof MainActivity?(MainActivity)context:null;
  boolean night=cinema!=null&&cinema.usesNightTheme();
  if(cinema!=null&&cinema.describeMissingVoice()){finish(session,true,done);return;}
  if(context instanceof Activity&&!((Activity)context).isFinishing()){
   dialog=new TvPrompt((Activity)context,night,TvNotice.Icon.REST,"休息提醒",text)
       .action(AlertDialog.BUTTON_POSITIVE,"我知道啦",()->finish(session,true,done));
   dialog.setOnCancelListener(d->finish(session,false,done));dialog.show();dialog.card.missingVoice();
  }else{
   banner=new Toast(context);banner.setView(new TvHint.Banner(context,night,TvNotice.Icon.REST,text));
   banner.setDuration(Toast.LENGTH_LONG);banner.show();
   deadline=()->finish(session,true,done);handler.postDelayed(deadline,4500);
  }
 }
 private void finish(int session,boolean ok,Result done){if(session!=generation)return;stop();done.finished(ok);}
}
