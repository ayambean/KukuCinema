package cn.family.cinema;

import android.app.Activity;
import android.media.*;
import android.os.*;
import android.speech.tts.*;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

/** Optional, foreground-only narration. It never starts a playback permit or a watch session. */
final class BearVoice {
    private final Activity host;
    private final State state;
    private final Handler initHandler=new Handler(Looper.getMainLooper());
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AudioManager audio;
    private final Announcement fallback;
    private final boolean bundled;
    private final AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private TextToSpeech engine;
    private AudioFocusRequest focus;
    private boolean ready,unavailable,closed,greeting;
    private int generation;
    private final TvHint caption=new TvHint();
    private Runnable waiting;
    private long lastRead;
    private String lastText="";

    BearVoice(Activity a,State s){
        host=a;state=s;audio=(AudioManager)a.getSystemService(Activity.AUDIO_SERVICE);
        fallback=new Announcement(a);
        boolean local=false;
        try(InputStream in=a.getAssets().open("voice/guide/day.wav")){local=in.read()>=0;}catch(IOException ignored){}
        bundled=local;
    }
    static String greetingKey(int hour){return hour<11?"morning":hour<18?"day":"evening";}
    static String greetingText(String key){
        return ("morning".equals(key)?"早上好呀！":"evening".equals(key)?"晚上好呀！":"小朋友，你好呀！")+"我是小熊放映员，一起来选个故事吧。";
    }
    void greet(){
        if(!state.preference("bearGreeting"))return;
        stop();greeting=true;
        final String key=greetingKey(Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        schedule(greetingText(key),"guide/"+key+".wav",900);
    }
    // The grid selects its first card automatically on layout. Leave the welcome
    // intact until a real key or touch indicates that the child is browsing.
    void navigate(){if(greeting)stop();}
    void cover(String text,int number){
        if(greeting||!state.preference("speakCovers")||number<=0)return;
        stop();
        String clean=text.replaceAll("[_\\p{Cntrl}]+"," ").trim();
        if(clean.isEmpty())clean="小熊编号 "+number;
        if(clean.length()>64)clean=clean.substring(0,64);
        schedule(clean,"guide/id"+number+".wav",950);
    }
    void savedForLater(){
        if(!state.preference("speakCovers"))return;
        stop();schedule("我们下次一起看这个故事吧。","",400);
    }
    void leaveCover(){if(!greeting)stop();}
    private boolean valid(int id){
        if(closed||generation!=id||host.isFinishing()||!host.hasWindowFocus()||NetworkRecovery.playing)return false;
        try{
            JSONObject s=state.statusSnapshot();
            return s.optString("reason").isEmpty()&&s.optBoolean(greeting?"bearGreeting":"speakCovers");
        }catch(Exception e){return false;}
    }
    private void schedule(String text,String asset,int delay){
        final int id=generation;
        main.postDelayed(()->{
            if(!valid(id)){if(generation==id)stop();return;}
            if(lastText.equals(text)&&SystemClock.elapsedRealtime()-lastRead<1600){greeting=false;return;}
            lastText=text;lastRead=SystemClock.elapsedRealtime();
            if(bundled&&greeting){backup(id,text,asset);return;}
            Runnable speak=()->{
                if(!valid(id))return;
                if(!ready||engine==null){backup(id,text,asset);return;}
                try{
                    focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attributes).setOnAudioFocusChangeListener(change->{if(change<0&&generation==id)stop();},main).build();
                    if(audio==null||audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){stop();return;}
                    engine.setOnUtteranceProgressListener(new UtteranceProgressListener(){
                        @Override public void onStart(String key){}
                        @Override public void onDone(String key){main.post(()->{if(generation==id&&key.equals("bear-"+id))stop();});}
                        @Override public void onError(String key){main.post(()->{if(generation==id&&key.equals("bear-"+id))backup(id,text,asset);});}
                    });
                    engine.setPitch(state.voicePreset().equals("sweet")?1.12f:state.voicePreset().equals("male")?.86f:1f);
                    engine.setSpeechRate(.93f);
                    if(engine.speak(text,TextToSpeech.QUEUE_FLUSH,null,"bear-"+id)!=TextToSpeech.SUCCESS){backup(id,text,asset);return;}
                    state.bearStatus="电视离线语音已启用";
                    main.postDelayed(()->{if(generation==id)stop();},12000);
                }catch(Exception e){backup(id,text,asset);}
            };
            if(ready||unavailable){speak.run();return;}
            waiting=speak;
            main.postDelayed(()->{if(generation==id&&waiting==speak){waiting=null;backup(id,text,asset);}},2300);
            if(engine!=null)return;
            try{engine=new TextToSpeech(host.getApplicationContext(),status->initHandler.post(()->initialize(status)));}
            catch(Exception e){initialize(TextToSpeech.ERROR);}
        },delay);
    }
    private void initialize(int status){
        if(closed)return;
        try{
            if(status==TextToSpeech.SUCCESS&&engine!=null&&engine.getVoices()!=null){
                List<Voice> candidates=new ArrayList<>();
                for(Voice v:engine.getVoices())if(!v.isNetworkConnectionRequired()&&v.getLocale().getLanguage().equals("zh")
                    &&!v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))candidates.add(v);
                candidates.sort(Comparator.comparing(Voice::getName));
                for(Voice v:candidates)if(engine.setVoice(v)==TextToSpeech.SUCCESS){
                    engine.setAudioAttributes(attributes);ready=true;break;
                }
            }
        }catch(Exception ignored){}
        unavailable=!ready;
        Runnable next=waiting;waiting=null;if(next!=null)next.run();
    }
    private void release(){
        if(engine!=null)try{engine.stop();}catch(Exception ignored){}
        if(focus!=null&&audio!=null)audio.abandonAudioFocusRequest(focus);focus=null;
    }
    private void backup(int id,String text,String asset){
        if(!valid(id))return;
        release();waiting=null;
        if(bundled&&!asset.isEmpty()){
            state.bearStatus=greeting?"正在使用内置小熊问候":"电视暂无中文离线语音，已改读小熊编号";
            fallback.play(asset,ok->{if(generation==id){greeting=false;if(!ok)caption(text);}});
        }else caption(text);
    }
    private void caption(String text){
        greeting=false;
        state.bearStatus="电视暂无中文离线语音，已用文字提示";
        boolean dark=false;
        try{dark=state.statusSnapshot().getJSONObject("display").optBoolean("dark");}catch(Exception ignored){}
        caption.show(host.getWindow(),dark,TvNotice.Icon.INFO,text,3000);
    }
    void stop(){
        generation++;greeting=false;waiting=null;main.removeCallbacksAndMessages(null);
        caption.hide();fallback.stop();release();
    }
    void close(){closed=true;stop();if(engine!=null){engine.shutdown();engine=null;}}
}
