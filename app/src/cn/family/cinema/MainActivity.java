package cn.family.cinema;

import android.Manifest;
import android.media.MediaPlayer;
import android.app.*;
import static android.content.DialogInterface.*;
import cn.family.cinema.TvNotice.Icon;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.File;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity implements PlaybackRemote.Host {
    private State state;
    private final PlaybackGate sourceGate=new PlaybackGate(this,PlaybackAccess::check);
    private PlaybackAccess.Watchdog watchdog;
    private boolean computerEpisodes;
    private TvRestView restView;
    private String dismissedRest="";
    private boolean waking;
    private long backDeadline,lastActionKeyAt=-1000;
    private int lastActionKey=-1;
    private int dialing;
    private TextView dialBadge;
    private final Runnable openNumber=this::activateNumber;
    private void activateNumber(){
        int number=dialing;clearNumber();
        if(!active||video!=null||restView!=null||historyOpen||!hasWindowFocus()||number<=0||!state.showNumbers())return;
        try{
            boolean home=seriesKey.isEmpty();
            JSONArray entries=home?state.series():seasonEpisodes(state.seriesByKey(seriesKey),selectedSeason);
            int index=StoryNumbers.index(entries,number,state.preference("fixedNumbers"));
            if(index<0){hint(Icon.INFO,"没有这个编号，请再试一次",2400);return;}
            if(home){homeIndex=index;seriesKey=entries.getJSONObject(index).getString("key");selectedSeason=null;episodeIndex=0;library();}
            else{episodeIndex=index;choosePlayback(entries.getJSONObject(index).getString("id"));}
        }catch(Exception e){error("这个节目暂时不可用");}
    }
    private static JSONArray seasonEpisodes(JSONObject group,Integer season)throws Exception{
        JSONArray all=group.getJSONArray("episodes"),result=new JSONArray();
        for(int i=0;i<all.length();i++)if(season==null||all.getJSONObject(i).optInt("season",1)==season)result.put(all.getJSONObject(i));
        return result;
    }
    private void clearNumber(){
        handler.removeCallbacks(openNumber);dialing=0;
        if(dialBadge!=null&&dialBadge.getParent() instanceof ViewGroup)((ViewGroup)dialBadge.getParent()).removeView(dialBadge);
        dialBadge=null;
    }
    private boolean numberKey(KeyEvent e){
        if(video!=null||historyOpen||restView!=null||root==null||state==null||!state.showNumbers())return false;
        int code=e.getKeyCode();
        if(code>=KeyEvent.KEYCODE_0&&code<=KeyEvent.KEYCODE_9){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){
                stopReading();
                if(dialing>9999)clearNumber();
                dialing=dialing*10+code-KeyEvent.KEYCODE_0;
                if(dialBadge==null){
                    dialBadge=text("",26,0xff16213a);dialBadge.setBackground(shape(0xffffd483,0));
                    dialBadge.setPadding(dp(22),dp(12),dp(22),dp(12));dialBadge.setFocusable(false);
                    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER);root.addView(dialBadge,lp);
                }
                dialBadge.setText("小熊编号   "+dialing);handler.removeCallbacks(openNumber);handler.postDelayed(openNumber,1200);
            }
            return true;
        }
        if(dialBadge!=null&&e.getAction()==KeyEvent.ACTION_DOWN){
            if(code==KeyEvent.KEYCODE_DPAD_CENTER||code==KeyEvent.KEYCODE_ENTER){openNumber.run();return true;}
            clearNumber();return code==KeyEvent.KEYCODE_BACK;
        }
        return false;
    }
    private TvPrompt incoming;
    private void controlReady(String request)throws Exception{
        if(!active||video==null||!prepared||!state.controls(currentId,request)||closing||!state.approved(currentId))
            throw new IllegalArgumentException("节目已切换，请刷新播放状态");
        if(seeking||announcing||incoming!=null||!hasWindowFocus())throw new IllegalArgumentException("电视正在处理其他操作，请稍后再试");
    }
    @Override public VideoView surface(String request)throws Exception{
        controlReady(request);
        if(!rendering&&!video.isPlaying())throw new IllegalArgumentException("正在等待首帧");
        return video;
    }
    @Override public PlaybackFrame frameSource(String request)throws Exception{
        surface(request);
        return new PlaybackFrame(state,playingItem,request,position(),sourceDuration());
    }
    @Override public JSONObject command(JSONObject input)throws Exception{
        String action=input.getString("action"),request=input.optString("controlId");
        if(!active||isFinishing()||!hasWindowFocus()||incoming!=null||sourceGate.busy())throw new IllegalArgumentException("请回到影院关闭弹窗，再试一次");
        if(action.equals("send")){
            String id=input.getString("id");JSONObject e=state.item(id);
            if(e==null||!e.optBoolean("available",true))throw new IllegalArgumentException(PlaybackAccess.needsServer(e)?"当前无可用片源，请检查服务器连接":"节目已移除或片源不可用");
            if(video!=null){
                controlReady(request);
                if(state.mustFinish(episodeToken))throw new IllegalArgumentException("正在播放最后一集，无法切换");
            }else if(!request.isEmpty())throw new IllegalArgumentException("播放已结束，请刷新后重试");
            JSONObject s=state.statusSnapshot();String reason=s.optString("reason");
            if(!reason.isEmpty())throw new IllegalArgumentException(reason);
            JSONObject point=state.point(id);
            long duration=point==null?e.optLong("durationMs"):point.optLong("durationMs",e.optLong("durationMs"));
            int resume=WatchLog.resumePosition(point,duration);
            if(duration>0){
                String issue=state.openingIssue(id,duration-resume);if(!issue.isEmpty())throw new IllegalArgumentException(issue);
            }
            boolean pauseForDialog=video!=null&&!paused;
            if(pauseForDialog)togglePause();
            if(episodePreview!=null)episodePreview.stop();stopReading();
            VideoView before=video;boolean[] accepted={false};
            incoming=prompt(Icon.PLAY,"家长选了一个故事",e.optString("title")+(resume>0?"\n从上次的位置接着看":""))
                .action(BUTTON_NEGATIVE,"先不看",null)
                .action(BUTTON_POSITIVE,"现在看",()->{
                    if(!active||before!=video||video!=null&&(!state.controls(currentId,request)||state.mustFinish(episodeToken)))return;
                    accepted[0]=true;play(id,resume);
                });
            TvPrompt prompt=incoming;
            Runnable dismiss=()->{if(incoming==prompt)prompt.dismiss();};
            prompt.setOnDismissListener(d->{
                handler.removeCallbacks(dismiss);incoming=null;
                if(!accepted[0]&&pauseForDialog&&active&&video==before&&paused)startVideo();
            });
            prompt.show();
            handler.postDelayed(dismiss,30000);
            return new JSONObject().put("message","已发到电视，等待遥控器确认");
        }
        controlReady(request);
        switch(action){
            case "pause":if(!paused)togglePause();break;
            case "resume":if(paused)togglePause();break;
            case "forward":
                if(duration()<=0)throw new IllegalArgumentException("此视频无法定位");
                seek(10000,true);break;
            case "next":
                if(state.mustFinish(episodeToken))throw new IllegalArgumentException("已是最后一集，不能切换");
                String id=state.adjacentItem(currentId,1);
                if(id.isEmpty())throw new IllegalArgumentException("已经是最后一集");
                JSONObject next=state.item(id);
                if(next==null||!next.optBoolean("available",true))throw new IllegalArgumentException("下一集不可用");
                if(next.optLong("durationMs")>0){
                    String issue=state.openingIssue(id,next.optLong("durationMs"));
                    if(!issue.isEmpty())throw new IllegalArgumentException(issue);
                }
                playNext(id,false);break;
            default:throw new IllegalArgumentException("请选择可用的遥控操作");
        }
        return new JSONObject().put("message","操作已发送");
    }
    private void guardedBack(){
        long now=SystemClock.elapsedRealtime();
        if(video!=null&&prepared&&state.preference("gentleKeys")&&now>backDeadline){
            backDeadline=now+2200;hint(Icon.INFO,"再按一次返回，回到选集",2200);return;
        }
        backDeadline=0;leave("back",null);
    }
    private boolean wantsRest(JSONObject s){
        String kind=s.optString("restKind");
        if(kind.isEmpty()||!s.optBoolean("restScreen")){dismissedRest="";return false;}
        return !kind.equals(dismissedRest);
    }
    private void restPage(JSONObject s){
        String kind=s.optString("restKind");
        networkStatus=null;macStatus=null;status=null;historyOpen=false;seriesKey="";selectedSeason=null;
        root=new FrameLayout(this);setContentView(root);
        restView=new TvRestView(this,nightTheme,()->{dismissedRest=kind;library();},this::admin);
        root.addView(restView,new FrameLayout.LayoutParams(-1,-1));restView.refresh(s);restView.focusInitial();
    }
    private Announcement voice;
    private BearVoice bear;
    private boolean greeted;
    private void stopReading(){if(bear!=null)bear.stop();}
    private void readCover(JSONObject entry,int index,boolean episode){
        if(bear==null||!active||!state.preference("speakCovers")||entry==null||restReminderSpeaking)return;
        int ordinal=state.preference("fixedNumbers")?entry.optInt("storyNumber",index+1):index+1;
        String label=TvHomeView.cleanTitle(entry.optString("title"));
        if(episode){
            int n=entry.optInt("number",0);if(n<=0)n=ordinal;
            label=label.replaceFirst("^(?:第\\s*)?0*"+n+"(?:\\s*[集话])?[.、_ -]*","");
            label="第 "+n+" 集。"+label;
        }
        bear.cover(label,ordinal);
    }
    private EpisodeArt episodeArt;private EpisodePreview episodePreview;
    private String episodeToken="",endingKind="";
    private boolean warned,announcing,seeking,historyOpen;
    private boolean restReminderSpeaking;
    private long restReminderStarted=-100000;
    private TvPrompt restReminderDialog;
    private TvPrompt messageDialog;
    private final TvHint hints=new TvHint();
    private boolean nightTheme;
    private int requestedResumeMs;
    private Integer selectedSeason;
    private final Handler handler=new Handler();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Set<String> attempted=new HashSet<>();

    private AudioLeveler audioLeveler;private TvPrompt exitPasswordDialog;
    private VideoView video; private FrameLayout root; private TextView status,playerTitle,playerClock,networkStatus,macStatus;
    private LinearLayout controls; private ProgressBar progress; private Button pauseButton; private JSONObject playingItem;
    private String currentId="",seriesKey="",lastLibrary="",seriesTitle="";
    private boolean prepared,paused,active,buffering,rendering,wasPlaying,closing;
    private long creditMs,lastTick,controlsUntil; private int lastPosition;
    private int bg=0xff12201e,mint=0xff98d0b3,dim=0xffa7bbb2,ink=0xffe1e9df,surface=0xff203d34,focusedSurface=0xff325848;
    private void palette(boolean dark){bg=dark?0xff111a2e:0xfff5f2e9;mint=dark?0xffffc454:0xff2e654e;dim=dark?0xffaebbd0:0xff62776b;ink=dark?0xfff5f0e6:0xff173f35;surface=dark?0xff293652:0xffe5ead9;focusedSurface=dark?0xff3b4a68:0xffdce5cb;}
    private TvPrompt prompt(Icon icon,String title,String message){
        hints.hide();
        return new TvPrompt(this,nightTheme,icon,title,message);
    }
    private void showMessage(TvPrompt dialog){showMessage(dialog,null);}
    private void showMessage(TvPrompt dialog,Runnable afterDismiss){
        if(isFinishing()||isDestroyed())return;
        if(messageDialog!=null)messageDialog.dismiss();
        messageDialog=dialog;
        dialog.setOnDismissListener(d->{
            if(messageDialog==dialog)messageDialog=null;
            if(afterDismiss!=null)afterDismiss.run();
        });
        dialog.show();
    }
    private void hint(Icon icon,String text,int millis){
        Window target=parentHub!=null&&parentHub.isShowing()?parentHub.getWindow():getWindow();
        hints.show(target,nightTheme,icon,text,millis);
    }
    private final Runnable tick=new Runnable(){public void run(){update();if(active)handler.postDelayed(this,250);}};
    @Override public void onCreate(Bundle bundle){
        super.onCreate(bundle);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        voice=new Announcement(this);state=State.get(this);bear=new BearVoice(this,state);audioLeveler=new AudioLeveler(value->state.volumeLevelingStatus=value);episodeArt=new EpisodeArt(this,state);episodePreview=new EpisodePreview(this,state);DisplayControl.get(this);
        if(checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE},1);library();
    }
    private boolean homeEntry(){Intent i=getIntent();return i!=null&&Intent.ACTION_MAIN.equals(i.getAction())&&i.hasCategory(Intent.CATEGORY_HOME);}
    @Override public void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);if(intent.getBooleanExtra("automaticStart",false)&&active&&video!=null)return;if(intent.getBooleanExtra("automaticStart",false)||homeEntry()){sourceGate.cancel();stopPlayer("background");seriesKey="";selectedSeason=null;historyOpen=false;wallOverride=kidsOverride=false;kidsIndex=0;kidsShelf=quietBefore?"bedtime":"picks";library();}}
    @Override public void onResume(){super.onResume();Startup.handled(this);LibraryService.cancelAutoOpen();if(homeEntry()&&!state.autoStart()&&!state.exitPasswordRequired()){performExitCinema();return;}active=true;PlaybackRemote.attach(this);lastTick=SystemClock.elapsedRealtime();handler.removeCallbacks(tick);handler.post(tick);
        if(!greeted&&bear!=null&&restView==null&&video==null){greeted=true;bear.greet();}
        handler.post(()->{if(!active||isFinishing())return;try{
            // The activity is visible: ordinary startService is allowed, and avoids
            // a pending FGS deadline if the vendor rejects foreground promotion.
            startService(new Intent(this,LibraryService.class));
            android.util.Log.w("FamilyStartup","Cinema resumed; management requested at uptime "+SystemClock.elapsedRealtime());
        }catch(Exception e){state.serverError="管理服务未启动，请重新打开影院";android.util.Log.e("FamilyStartup","Management start failed",e);}});
    }
    @Override public void onPause(){
        sourceGate.cancel();hints.hide();
        if(messageDialog!=null){messageDialog.dismiss();messageDialog=null;}
        // A pending remote open has no playback to resume. Discard it before the player can auto-start.
        if(video!=null&&watchdog!=null&&!prepared){stopPlayer("background");lastLibrary="";}
        PlaybackRemote.detach(this);if(incoming!=null)incoming.dismiss();stopReading();clearNumber();backDeadline=0;if(exitPasswordDialog!=null)exitPasswordDialog.dismiss();if(episodePreview!=null)episodePreview.stop();LibraryService.cancelAutoOpen();handler.removeCallbacks(tick);handler.removeCallbacks(partBoundary);if(voice!=null)voice.stop();restReminderSpeaking=false;restReminderStarted=-100000;if(restReminderDialog!=null){restReminderDialog.dismiss();restReminderDialog=null;}announcing=false;if(video!=null){try{sample();state.watch.finish("background",position());}catch(Exception ignored){}video.pause();paused=true;wasPlaying=false;}active=false;super.onPause();}
    @Override public void onDestroy(){sourceGate.close();PlaybackRemote.detach(this);if(parentHub!=null)parentHub.dismiss();if(bear!=null)bear.close();if(exitPasswordDialog!=null)exitPasswordDialog.dismiss();if(audioLeveler!=null)audioLeveler.close();if(episodeArt!=null)episodeArt.close();if(episodePreview!=null)episodePreview.close();if(voice!=null)voice.stop();stopPlayer("closed");worker.shutdownNow();cancelShelf();shelves.shutdownNow();super.onDestroy();}
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int size,int color){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);return t;}
    private GradientDrawable shape(int color,int stroke){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(16));if(stroke!=0)d.setStroke(dp(3),stroke);return d;}
    private void focus(View v){v.setStateListAnimator(null);v.setElevation(0);v.setTranslationZ(0);v.setFocusable(true);v.setClickable(true);v.setOnFocusChangeListener((view,has)->{view.setBackground(shape(has?focusedSurface:surface,has?mint:0));view.setScaleX(1);view.setScaleY(1);view.setElevation(0);view.setTranslationZ(0);});}
    private Button button(String title,Runnable action){Button b=new Button(this);b.setText(title);b.setTextColor(ink);b.setTextSize(17);b.setAllCaps(false);b.setIncludeFontPadding(false);b.setPadding(dp(16),dp(8),dp(16),dp(8));b.setBackground(shape(surface,0));focus(b);b.setOnClickListener(v->action.run());return b;}
    private LinearLayout base(){networkStatus=null;macStatus=null;root=new FrameLayout(this);root.setBackgroundColor(bg);setContentView(root);LinearLayout page=new LinearLayout(this);page.setOrientation(1);page.setPadding(dp(32),dp(22),dp(32),dp(16));root.addView(page,new FrameLayout.LayoutParams(-1,-1));return page;}
    private void header(LinearLayout page,String title,String subtitle){
        LinearLayout row=new LinearLayout(this);row.setBaselineAligned(false);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(3),0,dp(3),0);LinearLayout labels=new LinearLayout(this);labels.setOrientation(1);TextView h=text(title,28,ink);h.setMaxLines(2);h.setEllipsize(android.text.TextUtils.TruncateAt.END);h.setTypeface(null,Typeface.BOLD);labels.addView(h);labels.addView(text(subtitle,16,dim));row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        Button nav=button(seriesKey.isEmpty()&&!historyOpen?"家长管理":selectedSeason!=null?"← 选择季":"← 所有系列",()->{if(seriesKey.isEmpty()&&!historyOpen)admin();else{if(selectedSeason!=null)selectedSeason=null;else seriesKey="";historyOpen=false;library();}});row.addView(nav,new LinearLayout.LayoutParams(dp(160),dp(54)));if(seriesKey.isEmpty()&&!historyOpen){Button exit=button("退出影院",this::exitCinema);LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(dp(140),dp(54));ep.setMargins(dp(12),0,0,0);row.addView(exit,ep);}page.addView(row);status=text("",17,mint);status.setPadding(dp(3),dp(16),dp(3),dp(18));page.addView(status);
    }
    private String softwareVersion(){
        try{return "酷酷影院 v"+getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(PackageManager.NameNotFoundException e){return "酷酷影院 · 版本未知";}
    }
    private void footer(LinearLayout page,String hint){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(3),dp(8),dp(3),0);
        TextView tips=text(hint,14,dim);row.addView(tips,new LinearLayout.LayoutParams(0,-2,1));
        TextView version=text(softwareVersion(),14,dim);version.setPadding(dp(20),0,0,0);row.addView(version,new LinearLayout.LayoutParams(-2,-2));page.addView(row);
    }
    private String kidsShelf="picks";
    private int kidsIndex;
    private boolean kidsOverride,wallOverride,quietBefore,homeSetting;
    private TvKidsView kids;
    private long longestSuggestion;
    private final ExecutorService shelves=Executors.newSingleThreadExecutor();
    private Future<?> shelfTask;
    private long shelfGeneration;
    private Runnable pendingShelf;
    private void cancelShelf(){
        shelfGeneration++;
        if(pendingShelf!=null){handler.removeCallbacks(pendingShelf);pendingShelf=null;}
        if(shelfTask!=null){shelfTask.cancel(true);shelfTask=null;}
    }
    private void openKids(String shelf){
        kidsShelf=shelf;kidsIndex=0;kidsOverride=true;wallOverride=false;
        seriesKey="";historyOpen=false;selectedSeason=null;library();
    }
    private void showKids(JSONObject s,boolean keepTab)throws Exception{
        root=new FrameLayout(this);setContentView(root);
        TvKidsView view=new TvKidsView(this,nightTheme,kidsShelf,s.optBoolean("quietActive"),softwareVersion(),new TvKidsView.Actions(){
            public void select(String shelf){
                if(kids==null||!shelf.equals(kids.shelf()))return;
                clearNumber();stopReading();kidsShelf=shelf;kidsIndex=0;
                loadShelf(kids,shelf,-1);
            }
            public void all(){kidsOverride=false;wallOverride=true;library();}
            public void history(){historyOpen=true;library();}
            public void admin(){MainActivity.this.admin();}
            public void exit(){exitCinema();}
            public void play(JSONObject card){
                String id=card.optString("id");
                if(card.optBoolean("resume")&&("picks".equals(kidsShelf)||"resume".equals(kidsShelf))){
                    try{
                        JSONObject point=state.playbackPoint(id);
                        MainActivity.this.play(id,point==null||point.optBoolean("completed")?0:Math.max(0,point.optInt("positionMs")));
                    }catch(Exception e){error("进度已更改，请重新选择");}
                }else choosePlayback(id);
            }
            public void save(String id){saveStory(id);}
            public void art(ImageView image,JSONObject card){
                if(episodeArt!=null)episodeArt.bindCover(image,card.optString("seriesKey"),card.optString("id"));
            }
            public void preview(ImageView image,String id){if(episodeArt!=null)episodeArt.bindStill(image,id);}
            public void read(JSONObject card,int index){kidsIndex=index;readCover(card,index,false);}
            public void leave(){if(bear!=null)bear.leaveCover();}
        });
        kids=view;longestSuggestion=0;root.addView(view,new FrameLayout.LayoutParams(-1,-1));
        status=view.statusView;networkStatus=view.networkView;macStatus=view.macView;status(s);
        if(keepTab)view.stayOnCategory();
        loadShelf(view,kidsShelf,kidsIndex);
    }
    private boolean shelfCurrent(TvKidsView view,long generation,String key){
        return generation==shelfGeneration&&kids==view&&key.equals(view.shelf())&&video==null&&!isFinishing()&&!shelves.isShutdown();
    }
    private void loadShelf(TvKidsView view,String key,int index){
        cancelShelf();longestSuggestion=0;
        final long generation=shelfGeneration;
        // Keep focus on the live row. Coalesce held keys and ignore stale completions, including A -> B -> A.
        pendingShelf=()->{
            if(!shelfCurrent(view,generation,key))return;
            pendingShelf=null;
            shelfTask=shelves.submit(()->{
                try{
                    FamilyLists.Shelf result=state.shelfResult(key);
                    JSONArray cards=result.cards;
                    if(Thread.currentThread().isInterrupted())return;
                    String reason=result.emptyReason;
                    handler.post(()->{
                        if(!shelfCurrent(view,generation,key))return;
                        if("picks".equals(key))for(int i=0;i<cards.length();i++)
                            longestSuggestion=Math.max(longestSuggestion,cards.optJSONObject(i).optLong("remainingMs"));
                        view.show(cards,index,reason);
                    });
                }catch(Exception unavailable){
                    handler.post(()->{if(shelfCurrent(view,generation,key))view.show(new JSONArray(),0,"暂时无法读取片单，请切换分类重试");});
                }
            });
        };
        if(index<0)handler.postDelayed(pendingShelf,65);
        else view.post(pendingShelf);
    }
    private void saveStory(String id){
        stopReading();
        try{
            JSONObject e=state.item(id);if(e==null)return;
            String[] labels={FamilyLists.has(state.list("favorites"),id)?"取消喜欢":"加入我喜欢",
                FamilyLists.has(state.list("later"),id)?"移出下次再看":"下次再看"};
            showMessage(prompt(Icon.SAVED,"保存这个故事",e.optString("title"))
                .action(BUTTON_POSITIVE,labels[0],()->toggleStory(id,true))
                .action(BUTTON_NEUTRAL,labels[1],()->toggleStory(id,false))
                .action(BUTTON_NEGATIVE,"返回",null));
        }catch(Exception ex){error("这个故事暂时不可用");}
    }
    private void toggleStory(String id,boolean favorite){
        try{
            boolean add=state.toggleSaved(favorite?"favorites":"later",id);
            library();
            hint(Icon.DONE,add?(favorite?"已加入我喜欢":"我们下次一起看这个故事吧"):"已从片单移出",2400);
            if(!favorite&&add&&bear!=null)bear.savedForLater();
        }catch(Exception ex){error(ex.getMessage());}
    }
    private int homeIndex=0,episodeIndex=0,historyIndex=1;
    private void library(){
        boolean keepTab=kids!=null&&kids.onCategory()&&video==null;
        cancelShelf();kids=null;computerEpisodes=false;
        clearNumber();stopReading();
        if(episodePreview!=null)episodePreview.stop();
        if(video!=null)stopPlayer("back");
        try{JSONObject s=state.snapshot();nightTheme=s.getJSONObject("display").optBoolean("dark");palette(nightTheme);JSONArray groups=s.getJSONArray("series");lastLibrary=signature(s);
            restView=null;
            boolean quiet=s.optBoolean("quietActive");
            if(quiet!=quietBefore||homeSetting!=s.optBoolean("kidsHome")){
                quietBefore=quiet;homeSetting=s.optBoolean("kidsHome");
                kidsOverride=wallOverride=false;kidsShelf=quiet?"bedtime":"picks";kidsIndex=0;
                if(quiet){seriesKey="";selectedSeason=null;historyOpen=false;}
            }
            if(wantsRest(s)){restPage(s);return;}
            if(historyOpen){historyPage(s);return;}
            if(!seriesKey.isEmpty()){try{detail(state.seriesByKey(seriesKey),s);return;}catch(IllegalArgumentException missing){seriesKey="";}}
            if(state.configured()&&groups.length()>0&&!wallOverride&&(homeSetting||quiet||kidsOverride)){
                showKids(s,keepTab);return;
            }
            root=new FrameLayout(this);setContentView(root);
            String setup="请家长用同一 Wi-Fi 下的手机打开\n"+addresses()+"\n电视配对码："+state.pairing();
            TvHomeView home=new TvHomeView(this,groups,state.homePlayback(),state.configured(),setup,softwareVersion(),new TvHomeView.Actions(){
                public Runnable children(){return state.configured()&&groups.length()>0?()->openKids(quietBefore?"bedtime":"picks"):null;}
                public boolean showNumbers(){return state.showNumbers();}
                public boolean fixedNumbers(){return state.preference("fixedNumbers");}
                public void series(String key){seriesKey=key;selectedSeason=null;episodeIndex=0;library();try{JSONObject now=state.statusSnapshot();if(!now.optString("restKind").isEmpty())showRestReminder(now);}catch(Exception ignored){}}
                public void play(String id){choosePlayback(id);}
                public void history(){historyOpen=true;library();}
                public void selected(int index){homeIndex=index;readCover(groups.optJSONObject(index),index,false);}
                public void stopReading(){if(bear!=null)bear.leaveCover();}
                public void admin(){MainActivity.this.admin();}
                public void exit(){exitCinema();}
                public View poster(JSONObject group)throws Exception{return posterView(group);}
                public View still(String id){ImageView image=new ImageView(MainActivity.this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);if(episodeArt!=null)episodeArt.bindCover(image,"",id);return image;}
            },nightTheme);
            root.addView(home,new FrameLayout.LayoutParams(-1,-1));status=home.statusView;networkStatus=home.networkView;macStatus=home.macView;status(s);home.focusInitial();
            View scroll=home.findViewWithTag("home-scroll");if(scroll instanceof GridView){GridView grid=(GridView)scroll;grid.setSelection(Math.min(homeIndex,groups.length()-1));if(homeIndex>0)grid.requestFocus();}
            // Metadata enrichment is limited to the nearby titles, not the entire 10k catalog.
            for(int i=Math.max(0,homeIndex-4);i<Math.min(groups.length(),homeIndex+12);i++)enrich(groups.getJSONObject(i));

        }catch(Exception e){error("片单读取失败，请家长检查");}
    }
    private String progressLabel(JSONObject point){return point.optBoolean("completed")?"已看完":"看到 "+timecode(point.optLong("positionMs"))+(point.optLong("durationMs")>0?" / "+timecode(point.optLong("durationMs")):"");}
    private void historyPage(JSONObject snapshot)throws Exception{
        LinearLayout page=base();header(page,"观看记录","按天整理 · 上下滚动查看所有记录");
        JSONArray records=state.watch.report(0,Long.MAX_VALUE,0,1000).getJSONArray("records");
        java.text.SimpleDateFormat dayFormat=new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.CHINA),clockFormat=new java.text.SimpleDateFormat("HH:mm",Locale.CHINA);
        dayFormat.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));clockFormat.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        LinkedHashMap<String,java.util.List<JSONObject>> days=new LinkedHashMap<>();
        for(int i=0;i<records.length();i++){JSONObject r=records.getJSONObject(i);String visibleId=state.visibleId(r.optString("itemId"));if(!state.approved(visibleId))continue;if(!visibleId.equals(r.optString("itemId")))r=new JSONObject(r.toString()).put("itemId",visibleId);String day=dayFormat.format(new Date(r.optLong("startedAt")));if(!days.containsKey(day))days.put(day,new ArrayList<>());days.get(day).add(r);}
        if(days.isEmpty()){TextView empty=text("还没有观看记录，先选一个故事吧。",22,dim);page.addView(empty,new LinearLayout.LayoutParams(-1,0,1));}
        else{TextView day=text("",17,dim);day.setTag("history-current-day");day.setPadding(dp(3),0,0,dp(8));page.addView(day);TvHistoryList list=new TvHistoryList(this,days,nightTheme,new TvHistoryList.Actions(){public void play(String id){choosePlayback(id);}public void selected(int index){historyIndex=index;}public void day(String summary){day.setText(summary);}});page.addView(list,new LinearLayout.LayoutParams(-1,0,1));list.setSelection(Math.min(historyIndex,list.getCount()-1));list.requestFocus();}
        footer(page,"上下滚动 · 确认续看或从头播放 · 返回系列片库");status(snapshot);
    }

    private void choosePlayback(String id){stopReading();try{
        String blocked=state.statusSnapshot().optString("reason");if(!blocked.isEmpty()){blockedPlayback(blocked);return;}
        JSONObject point=state.playbackPoint(id);
        if(point==null||point.optBoolean("completed")||point.optLong("positionMs")<=0){play(id,0);return;}
        int resume=(int)Math.min(Integer.MAX_VALUE,point.optLong("positionMs"));
        showMessage(prompt(Icon.PLAY,"接着上次的故事看？",
                point.optString("series")+" · "+point.optString("title")+"\n"+progressLabel(point))
            .action(BUTTON_POSITIVE,"继续观看",()->play(id,resume))
            .action(BUTTON_NEUTRAL,"从头播放",()->play(id,0))
            .action(BUTTON_NEGATIVE,"取消",null));
    }catch(Exception e){error("暂时无法读取播放进度");}}
    private FrameLayout posterView(JSONObject group)throws Exception{
        FrameLayout frame=new FrameLayout(this);int[] colors={Color.rgb(33,98,108),Color.rgb(109,72,103),Color.rgb(49,86,119),Color.rgb(123,89,53)};int shade=colors[Math.abs(group.getString("key").hashCode()%colors.length)];GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{shade,Color.rgb(17,34,46)});gradient.setCornerRadius(0);frame.setBackground(gradient);frame.setClipToOutline(false);
        frame.addView(new TvHomeView.StoryArt(this,Math.abs(group.getString("key").hashCode()%4)),new FrameLayout.LayoutParams(-1,-1));
        ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(image,new FrameLayout.LayoutParams(-1,-1));
        String fallback=!group.optBoolean("mac")&&group.getJSONArray("episodes").length()>0?
                group.getJSONArray("episodes").getJSONObject(0).getString("id"):"";
        if(episodeArt!=null)episodeArt.bindPoster(image,group.getString("key"),fallback);
        return frame;
    }
    private void detail(JSONObject group,JSONObject snapshot)throws Exception{
        JSONArray all=group.getJSONArray("episodes"),seasons=group.optJSONArray("seasons");
        computerEpisodes=group.optBoolean("mac");
        int fallback=seasons!=null&&seasons.length()>0?seasons.getJSONObject(0).optInt("number",1):all.length()>0?all.getJSONObject(0).optInt("season",1):1;
        if(selectedSeason==null)selectedSeason=fallback;
        JSONArray shown=new JSONArray();for(int i=0;i<all.length();i++)if(all.getJSONObject(i).optInt("season",1)==selectedSeason)shown.put(all.getJSONObject(i));
        if(shown.length()==0&&selectedSeason!=fallback){selectedSeason=fallback;for(int i=0;i<all.length();i++)if(all.getJSONObject(i).optInt("season",1)==selectedSeason)shown.put(all.getJSONObject(i));}
        episodeIndex=Math.max(0,Math.min(episodeIndex,shown.length()-1));
        networkStatus=null;macStatus=null;root=new FrameLayout(this);setContentView(root);
        TvEpisodeView view=new TvEpisodeView(this,group,shown,selectedSeason,episodeIndex,nightTheme,softwareVersion(),new TvEpisodeView.Actions(){
            public void save(String id){saveStory(id);}
            public JSONObject point(String id)throws Exception{return state.point(id);}
            public boolean showNumbers(){return state.showNumbers();}
                public boolean fixedNumbers(){return state.preference("fixedNumbers");}
            public void back(){seriesKey="";selectedSeason=null;episodeIndex=0;library();}
            public void season(int number){selectedSeason=number;episodeIndex=0;library();}
            public void selected(int index){episodeIndex=index;readCover(shown.optJSONObject(index),index,true);}
            public void play(String id){choosePlayback(id);}
            public void artwork(ImageView image,String id){if(episodeArt!=null)episodeArt.bind(image,id);}
            public void focusPreview(String id,FrameLayout picture){if(episodePreview!=null)episodePreview.select(id,picture);}
            public void stopPreview(){if(bear!=null)bear.leaveCover();if(episodePreview!=null)episodePreview.stop();}
        });root.addView(view,new FrameLayout.LayoutParams(-1,-1));status=view.statusView;status(snapshot);view.focusInitial();enrich(group);
    }
    private void enrich(JSONObject group)throws Exception{if(state.expandedMetadataEnabled())return;String key=group.getString("key");if(!group.optBoolean("mac")||group.optBoolean("scraped")||!attempted.add(key))return;worker.execute(()->{try{state.enrichSeries(key,false);handler.post(()->{if(active&&video==null)library();});}catch(Exception ignored){}});}
    private String signature(JSONObject s){return state.watch.clearRevision()+":"+s.optBoolean("configured")+":"+s.optBoolean("autoplay")+":"+s.optLong("libraryRevision")+":"+s.optBoolean("showNumbers")+":"+s.optBoolean("fixedNumbers")+":"+s.optBoolean("speakCovers")
        +":"+s.optBoolean("kidsHome")+":"+s.optBoolean("quietActive")+":"+s.optLong("listRevision")
        +":"+s.optString("fitMode")+":"+s.optInt("flexMinutes")+":"+s.optLong("windowUntil")+":"+s.optString("day")
        +":"+s.optInt("daily")+":"+s.optInt("single")+":"+s.optLong("slotSeconds")
        +":"+s.optInt("bonusMinutes")+":"+s.optBoolean("extraEpisode")+":"+s.optString("reason")
        +":"+state.networkOnline+":"+state.macOnline;}
    private static void updateLabel(TextView label,String value){
        if(!android.text.TextUtils.equals(label.getText(),value))label.setText(value);
    }
    private void status(JSONObject s){
        if(status==null)return;
        if(networkStatus!=null){
            updateLabel(networkStatus,state.networkLabel);
            updateLabel(macStatus,s.optBoolean("localOnly")?"本地片库 · 无需服务器":state.macLabel);
            int online=nightTheme?0xff98d0b3:0xff267761,offline=nightTheme?0xffe6b78b:0xff9a6529;
            int net=state.networkOnline?online:offline,computer=s.optBoolean("localOnly")||state.macOnline?online:offline;
            if(networkStatus.getCurrentTextColor()!=net)networkStatus.setTextColor(net);
            if(macStatus.getCurrentTextColor()!=computer)macStatus.setTextColor(computer);
        }
        String reason=s.optString("reason");
        if(reason.isEmpty()&&computerEpisodes&&!state.macOnline){
            updateLabel(status,state.macAddress().isEmpty()?"请先连接片库服务器，已缓存的节目仍可播放":
                state.networkNotice.isEmpty()?"正在检查服务器连接":"请检查服务器连接 · 已缓存的节目仍可播放");
            return;
        }
        if(reason.isEmpty()&&!s.optBoolean("localOnly")&&!state.networkNotice.isEmpty()){
            updateLabel(status,state.networkNotice);return;
        }
        String remaining=s.optBoolean("extraEpisode")?"今天可以多看一集":kids!=null?
            "本次还可以看 "+minutes(s.optLong("availableMs")/1000):"今天还可以看 "+minutes(s.optLong("remainingSeconds"))+"   ·   选一个故事吧";
        String rest=s.optBoolean("clockReady",true)&&s.optLong("restRemainingSeconds")>0?" · 还需休息 "+minutes(s.optLong("restRemainingSeconds")):"";
        updateLabel(status,!state.serverError.isEmpty()?state.serverError:reason.isEmpty()?remaining:reason+rest);
    }
    static String addresses(){try{for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces()))for(InetAddress a:Collections.list(n.getInetAddresses()))if(a instanceof Inet4Address&&!a.isLoopbackAddress()&&a.isSiteLocalAddress())return "http://"+a.getHostAddress()+":"+LibraryService.PORT;}catch(Exception ignored){}return "请先连接家庭 Wi-Fi";}
    private Dialog parentHub;
    private void admin(){
        if(parentHub!=null&&parentHub.isShowing())return;
        clearNumber();stopReading();
        if(episodePreview!=null)episodePreview.stop();
        Dialog screen=new Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        parentHub=screen;
        Window window=screen.getWindow();
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        if(!state.configured())window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        TvParentHub panel=new TvParentHub(this,nightTheme,softwareVersion(),new TvParentHub.Actions(){
            @Override public void close(){screen.dismiss();}
            @Override public void manage(){
                screen.dismiss();startActivity(new Intent(MainActivity.this,ParentActivity.class).putExtra("night",nightTheme));
            }
            @Override public void display(){displayDialog();}
            @Override public void sound(){
                TvParentHub hub=screen.findViewById(android.R.id.content).findViewWithTag("parent-hub");
                if(voice==null||hub==null)return;
                previewRest(hub);
            }
            @Override public void retry(){
                LibraryService.retryNetwork();
                hint(Icon.CONNECTING,"正在检查家庭网络",2400);
            }
            @Override public void wifi(){withParentExitPermission(()->{
                try{startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));}
                catch(Exception e){error("请使用遥控器打开电视设置 → 网络");}
            });}
        });
        screen.setContentView(panel);
        Runnable refresh=new Runnable(){
            private String previous;
            @Override public void run(){
                if(!screen.isShowing())return;
                String address=addresses(),code=state.pairing();
                boolean running=state.serverError.isEmpty()&&state.networkOnline;
                String current=address+"/"+code+"/"+running;
                if(!current.equals(previous))panel.update(address,code,running);
                previous=current;
                handler.postDelayed(this,3000);
            }
        };
        screen.setOnDismissListener(d->{
            handler.removeCallbacks(refresh);
            if(parentHub==screen){parentHub=null;hints.hide();}
            if(voice!=null)voice.stop();
        });
        screen.show();window.setLayout(-1,-1);refresh.run();panel.focusDefault();
    }
    // This is deliberately a preview only. No fabricated schedule, permit, watch log or timer.
    private void previewRest(TvParentHub hub){
        TvPrompt preview=prompt(Icon.REST,"休息时间到啦","")
            .action(BUTTON_POSITIVE,"试听休息",null)
            .action(BUTTON_NEUTRAL,"试听片尾",null)
            .action(BUTTON_NEGATIVE,"完成",null);
        TvNotice card=preview.card;
        card.rest(new JSONObject());
        TextView note=card.label("提醒预览，不会改变观看时间。",16,card.accent);
        note.setTag("preview-note");card.extra(note,14);
        boolean[] playing={false};
        for(int which:new int[]{BUTTON_POSITIVE,BUTTON_NEUTRAL}){
            boolean rest=which==BUTTON_POSITIVE;
            preview.getButton(which).setOnClickListener(v->{
                if(!preview.isShowing()||playing[0])return;
                if(restReminderSpeaking){note.setText("请等当前提醒播完再试听。");return;}
                card.title.setText(rest?"休息时间到啦":"看完这集就休息啦");
                if(rest)card.rest(new JSONObject());
                else card.detail.setText("小朋友，看完这一集我们就要休息了。");
                playing[0]=true;hub.preview(true);note.setText("正在试听，按返回键可停止。");
                voice.play(state.voiceAsset(rest?"rest-now.wav":"last-episode.wav"),completed->{
                    if(!preview.isShowing())return;
                    playing[0]=false;hub.preview(false);
                    note.setText(completed?"提醒已完整播放。":"提示音未能播完，请检查电视音频后重试。");
                });
            });
        }
        showMessage(preview,()->{
            if(playing[0]){voice.stop();hub.preview(false);}
        });
    }
    private void displayDialog(){try{
        DisplayControl display=DisplayControl.get(this);
        JSONObject theme=state.statusSnapshot().getJSONObject("display");
        TvPrompt dialog=prompt(Icon.DISPLAY,"显示与亮度",theme.optString("note"));
        TvNotice card=dialog.card;
        LinearLayout modes=new LinearLayout(this);modes.setBaselineAligned(false);
        String[] labels={"自动","日间","夜间"},values={"auto","light","dark"};
        TextView note=card.label("可在手机家长端设置所在城市。",16,card.muted);
        for(int i=0;i<values.length;i++){
            final String mode=values[i];
            Button option=card.action(labels[i]+(mode.equals(theme.optString("mode"))?" ✓":""),"theme-"+mode,()->{
                try{
                    state.displaySettings(new JSONObject().put("mode",mode));
                    for(int j=0;j<modes.getChildCount();j++)
                        ((Button)modes.getChildAt(j)).setText(labels[j]+(values[j].equals(mode)?" ✓":""));
                    card.detail.setText(state.statusSnapshot().getJSONObject("display").optString("note"));
                    note.setTextColor(card.accent);note.setText("配色已保存，可在手机家长端设置所在城市。");
                }catch(Exception e){error(e.getMessage());}
            });
            if(mode.equals(theme.optString("mode","auto")))dialog.prefer(option);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);if(i>0)p.leftMargin=dp(12);
            modes.addView(option,p);
        }
        card.extra(modes,16);card.extra(note,12);
        card.extra(card.label("在电视原厂面板上按左右键调节亮度，按返回键回到影院。",16,card.muted),18);
        card.extra(card.action("打开电视亮度面板","display-brightness",()->withParentExitPermission(()->{
            try{display.openSettings();}catch(Exception e){error(e.getMessage());}
        })),12);
        showMessage(dialog.action(BUTTON_POSITIVE,"完成",null));
    }catch(Exception e){error("显示设置暂不可用");}}

    private MediaPlayer preparedPlayer;
    private int seekSequence;
    private int sourceDuration(){
        try{return video!=null&&prepared?Math.max(0,video.getDuration()):0;}catch(Exception e){return 0;}
    }
    private int duration(){return VirtualEpisodes.length(playingItem,sourceDuration());}
    private int position(){
        if(video==null||!prepared)return 0;
        try{return VirtualEpisodes.relative(playingItem,video.getCurrentPosition(),sourceDuration());}catch(Exception e){return 0;}
    }
    private final Runnable partBoundary=new Runnable(){
        @Override public void run(){
            if(!active||video==null||!prepared||seeking||paused||announcing||!VirtualEpisodes.split(playingItem))return;
            int remaining=duration()-position();
            if(remaining<=0){
                try{sample();video.pause();}catch(Exception e){leave("error","分集结束时无法保存位置");return;}
                completeEpisode();return;
            }
            // Use the media position, not elapsed wall time: a stalled/paused player cannot finish a part.
            handler.postDelayed(this,Math.max(10,Math.min(500,remaining)));
        }
    };
    private void scheduleBoundary(){
        handler.removeCallbacks(partBoundary);
        if(VirtualEpisodes.split(playingItem))handler.post(partBoundary);
    }
    private void positionPlayer(int relative,boolean opening){
        final VideoView owner=video;final MediaPlayer player=preparedPlayer;
        int source=sourceDuration();
        final boolean part=VirtualEpisodes.split(playingItem);
        final long target=VirtualEpisodes.absolute(playingItem,relative,source);
        final int seq=++seekSequence;
        handler.removeCallbacks(partBoundary);
        if(part&&duration()<=0){leave("error","原片时长变化或不可读取，请家长重新确认分集点。");return;}
        if(opening&&target==0){requestedResumeMs=0;startVideo();return;}
        try{
            if(!opening)video.pause();
            seeking=true;wasPlaying=false;
            playerClock.setText(opening&&relative==0?"正在打开这一集…":"正在定位到 "+timecode(relative)+"…");
            player.setOnSeekCompleteListener(m->{
                if(video!=owner||m!=player||seq!=seekSequence||!seeking)return;
                if(part){
                    long actual=owner.getCurrentPosition();
                    if(actual<VirtualEpisodes.start(playingItem)-80||actual>=VirtualEpisodes.end(playingItem)||Math.abs(actual-target)>1000){
                        leave("error","电视未能准确定位到这一集，已停止播放。");return;
                    }
                }
                seeking=false;requestedResumeMs=0;lastPosition=position();lastTick=SystemClock.elapsedRealtime();wasPlaying=false;
                if(opening||!paused)startVideo();
            });
            player.seekTo(target,MediaPlayer.SEEK_CLOSEST);
            handler.postDelayed(()->{
                if(video!=owner||seq!=seekSequence||!seeking)return;
                if(watchdog!=null)streamFailure(PlaybackAccess.Failure.TIMEOUT);
                else leave("error","暂时无法定位到指定位置，请重新选择这一集。");
            },12000);
        }catch(Exception e){leave("error","这部影片暂时无法定位，请家长检查片源。");}
    }
    private void beginLog()throws Exception{if(!seeking&&!state.watch.isActive()&&playingItem!=null&&state.approved(currentId)){state.watch.begin(playingItem,seriesTitle,position(),duration());if(warned)state.watch.mark("last_episode",position(),"开播前已提醒：看完本集后休息");}}
    private void sample()throws Exception{if(video==null||seeking)return;long now=SystemClock.elapsedRealtime();int pos=position();boolean playing=active&&prepared&&!paused&&!buffering&&video.isPlaying();if(playing&&(rendering||pos>0)){boolean started=state.watch.isActive();beginLog();long delta=started&&wasPlaying?Math.min(Math.max(0,now-lastTick),Math.max(0,pos-lastPosition)+250L):0;creditMs-=delta;state.watch.progress(delta,pos,duration());}else if(state.watch.isActive())state.watch.progress(0,pos,duration());lastTick=now;lastPosition=pos;wasPlaying=playing;}
    private void stopPlayer(String reason){stopPlayer(reason,-1);}
    private void stopPlayer(String reason,int checkpoint){
        if(video==null||closing)return;
        hints.hide();closing=true;watchdog=null;handler.removeCallbacks(partBoundary);seekSequence++;preparedPlayer=null;
        try{
            // A failed network decoder can already report zero. Do not replace a saved resume point with it.
            if(checkpoint<0)sample();
            state.watch.finish(reason,checkpoint<0?position():checkpoint);
        }catch(Exception ignored){}
        try{state.endEpisode(episodeToken,false);}
        catch(Exception e){state.serverError="休息状态保存失败，请家长检查存储空间";}
        voice.stop();announcing=false;seeking=false;requestedResumeMs=0;episodeToken="";endingKind="";
        if(audioLeveler!=null)audioLeveler.close();
        state.volumeLevelingStatus=state.volumeLeveling()?"已开启，等待下次播放":"已关闭";
        VideoView old=video;video=null;
        try{old.stopPlayback();}catch(IllegalStateException alreadyStopped){/* Decoder has already failed. */}
        NetworkRecovery.playing=false;currentId="";playingItem=null;creditMs=0;prepared=false;wasPlaying=false;rendering=false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);closing=false;
    }
    private void leave(String reason,String message){
        stopPlayer(reason);library();
        if(message==null||message.isEmpty())return;
        if("limit".equals(reason)||"parent_stop".equals(reason))blockedPlayback(message);
        else error(message);
    }
    private void blockedPlayback(String reason){
        try{
            JSONObject now=state.statusSnapshot();
            if(!now.optString("restKind").isEmpty()){showRestReminder(now);return;}
            if(now.optBoolean("locked")&&now.optBoolean("clockReady",true)&&now.optBoolean("rulesSet")){
                showMessage(prompt(Icon.PAUSE,"家长已暂停观看","小朋友，先去休息一下吧。等家长恢复播放后，就能继续看了。")
                    .action(BUTTON_POSITIVE,"知道了",null));
                return;
            }
        }catch(Exception ignored){}
        error(reason);
    }
    private void showRestReminder(JSONObject status){
        stopReading();
        if(!active||isFinishing()||status.optString("restKind").isEmpty())return;
        if(restView==null&&(restReminderDialog==null||!restReminderDialog.isShowing())){
            TvPrompt dialog=prompt(Icon.REST,"休息时间到啦","").action(BUTTON_POSITIVE,"知道了",null);
            dialog.card.rest(status);
            dialog.setOnDismissListener(d->{if(restReminderDialog==dialog)restReminderDialog=null;});
            restReminderDialog=dialog;
            dialog.show();
        }
        // Closing the card never cuts the speech. Repeated selections do not overlap it.
        long now=SystemClock.elapsedRealtime();if(restReminderSpeaking||now-restReminderStarted<5000)return;
        restReminderSpeaking=true;restReminderStarted=now;
        voice.play(state.voiceAsset("rest-now.wav"),completed->{
            restReminderSpeaking=false;
            if(!completed&&active){
                if(restReminderDialog!=null&&restReminderDialog.isShowing())restReminderDialog.card.audioWarning();
                else if(restView!=null)restView.audioWarning();
            }
        });
    }
    // Share builds can fall back to the text that is already on screen if TTS is unavailable.
    boolean describeMissingVoice(){
        if(restReminderDialog!=null&&restReminderDialog.isShowing())restReminderDialog.card.missingVoice();
        else if(restView!=null)restView.missingVoice();
        else return false;
        return true;
    }
    boolean usesNightTheme(){return nightTheme;}
    private void play(String id){play(id,0);}
    private void play(String id,int resumeMs){openPlayback(id,Math.max(0,resumeMs),null);}
    private void openPlayback(String id,int resumeMs,String checkedUri){
        if(!active||isFinishing()||isDestroyed())return;
        sourceGate.cancel();
        clearNumber();backDeadline=0;stopReading();
        if(episodePreview!=null)episodePreview.stop();
        try{
            if(video!=null)stopPlayer("switch");
            JSONObject s=state.statusSnapshot();
            if(!s.optString("reason").isEmpty()){library();blockedPlayback(s.optString("reason"));return;}
            voice.stop();restReminderSpeaking=false;
            if(restReminderDialog!=null){restReminderDialog.dismiss();restReminderDialog=null;}
            // Re-read the approved item and limits after the asynchronous check. Never play a stale signed path.
            JSONObject item=state.item(id);
            if(item==null){library();error("这一集已从片单移除，请重新选择。");return;}
            if(PlaybackAccess.needsServer(item)){
                String uri=item.optString("uri");
                Runnable retry=()->play(id,resumeMs);
                if(checkedUri==null){
                    // A manual switch or autoplay can leave the released player's view on screen.
                    if(controls!=null&&controls.getParent()==root)library();
                    sourceGate.check(item,nightTheme,state.macOnline,()->openPlayback(id,resumeMs,uri),retry);
                    return;
                }
                if(!item.optBoolean("available",true)||!checkedUri.equals(uri)){
                    sourceGate.failure(PlaybackAccess.Failure.CHANGED,nightTheme,retry);return;
                }
            }
            if(!item.optBoolean("available",true)){
                if(controls!=null&&controls.getParent()==root)library();
                error("视频暂时不可读取，请检查存储设备和读取权限。片单和续看记录仍然保留。");return;
            }
            JSONObject group=state.seriesForItem(id);
            historyOpen=false;playingItem=item;
            seriesKey=group.getString("key");
            selectedSeason=group.optInt("seasonCount",1)>1?SeriesCatalog.season(SeriesCatalog.location(playingItem)):null;
            seriesTitle=group.getString("title");currentId=id;prepared=false;paused=false;buffering=false;
            rendering=false;wasPlaying=false;creditMs=0;episodeToken="";endingKind="";warned=false;
            announcing=false;seeking=false;requestedResumeMs=resumeMs;lastPosition=0;
            watchdog=PlaybackAccess.streamed(item)?new PlaybackAccess.Watchdog(SystemClock.elapsedRealtime()):null;
            palette(true);root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);setContentView(root);video=new VideoView(this);NetworkRecovery.playing=true;root.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));controls=new LinearLayout(this);controls.setOrientation(1);controls.setPadding(dp(26),dp(18),dp(26),dp(16));controls.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00101b27,0xee101b27}));root.addView(controls,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
            playerTitle=text(seriesTitle+"  ·  "+playingItem.getString("title"),22,Color.WHITE);controls.addView(playerTitle);playerClock=text("正在打开视频…  ·  按返回键取消",15,mint);controls.addView(playerClock);progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(1000);LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,dp(5));pp.setMargins(0,dp(12),0,dp(12));controls.addView(progress,pp);
            LinearLayout actions=new LinearLayout(this);Button prev=button("上一集",()->adjacent(-1));pauseButton=button("暂停",this::togglePause);Button next=button("下一集",()->adjacent(1));Button list=button("返回选集",this::guardedBack);prev.setTag("prev");next.setTag("next");for(Button b:new Button[]{prev,pauseButton,next,list}){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(135),dp(47));p.setMargins(0,0,dp(12),0);actions.addView(b,p);}controls.addView(actions);showControls(false);
            final VideoView sessionVideo=video;video.setOnPreparedListener(mp->{if(video!=sessionVideo)return;preparedPlayer=mp;audioLeveler.start(mp.getAudioSessionId(),state.volumeLeveling());prepared=true;if(watchdog!=null)watchdog.reset(SystemClock.elapsedRealtime(),0);mp.setOnInfoListener((m,what,extra)->{if(video!=sessionVideo)return false;try{if(what==3){rendering=true;if(active&&!paused&&!episodeToken.isEmpty())beginLog();}else if(what==701){sample();buffering=true;wasPlaying=false;state.watch.mark("buffering",position(),"");}else if(what==702){buffering=false;lastTick=SystemClock.elapsedRealtime();wasPlaying=false;state.watch.mark("buffered",position(),"");}}catch(Exception e){leave("error","观看记录保存失败");}return false;});
                int target=WatchLog.resumePosition(resumePoint(requestedResumeMs),duration());
                positionPlayer(target,true);
            });
            video.setOnCompletionListener(mp->{if(video==sessionVideo&&!seeking&&!episodeToken.isEmpty())completeEpisode();});
            video.setOnErrorListener((mp,what,extra)->{
                if(video!=sessionVideo)return true;
                try{if(state.watch.isActive())state.watch.mark("error",Math.max(lastPosition,position()),"播放器错误 "+what+" / "+extra);}
                catch(Exception ignored){}
                if(watchdog!=null){
                    streamFailure(extra==MediaPlayer.MEDIA_ERROR_TIMED_OUT?PlaybackAccess.Failure.TIMEOUT:PlaybackAccess.Failure.STREAM);
                }else leave("error","暂时无法播放。请检查存储设备和视频格式。");
                return true;
            });
            String uri=playingItem.getString("uri");
            video.setVideoURI(uri.startsWith("/")?Uri.fromFile(new File(uri)):Uri.parse(uri));
            if(video==sessionVideo){video.requestFocus();lastTick=SystemClock.elapsedRealtime();lastPosition=0;}
        }catch(Exception e){
            if(video!=null&&watchdog!=null)streamFailure(PlaybackAccess.Failure.STREAM);
            else leave("error","这一集暂时无法打开，请检查片源。");
        }
    }
    private void streamFailure(PlaybackAccess.Failure reason){
        String id=currentId;
        int resume=requestedResumeMs>0?requestedResumeMs:Math.max(position(),lastPosition);
        if(PlaybackAccess.needsServer(playingItem))LibraryService.refreshLibraryStatus();
        stopPlayer("error",resume);library();
        if(active&&restView==null)sourceGate.failure(reason,nightTheme,()->play(id,resume));
    }
    private void completeEpisode(){try{
                if(video==null||closing)return;
                handler.removeCallbacks(partBoundary);
                sample();String rest=state.endEpisode(episodeToken,true),nextId=state.nextItem(currentId);stopPlayer(rest.isEmpty()?"completed":"completed_limit");
                if(!rest.isEmpty()){dismissedRest="";library();showRestReminder(state.statusSnapshot());return;}
                if(!nextId.isEmpty()&&active){String reason=state.statusSnapshot().optString("reason");if(reason.isEmpty())playNext(nextId,true);else{library();blockedPlayback(reason);}}else library();
            }catch(Exception e){leave("error","下一集暂时不可用");}}
    private JSONObject resumePoint(int position){JSONObject point=new JSONObject();try{point.put("positionMs",position);}catch(Exception ignored){}return point;}
    private void offerLater(String id,String message){
        stopPlayer("limit");library();
        showMessage(prompt(Icon.SAVED,"换个故事吧",message).action(BUTTON_POSITIVE,"下次再看",()->{
            try{
                if(!FamilyLists.has(state.list("later"),id))state.toggleSaved("later",id);
                library();hint(Icon.DONE,"已放到下次再看",2400);bear.savedForLater();
            }catch(Exception e){error(e.getMessage());}
        }).action(BUTTON_NEGATIVE,"返回",null));
    }
    private void startVideo(){try{
        if(!prepared||video==null||!active||announcing||seeking)return;
        if(episodeToken.isEmpty()){String blocked=state.statusSnapshot().optString("reason");if(!blocked.isEmpty()){leave("limit",blocked);return;}long media=duration()>0?duration():playingItem.optLong("durationMs");
            String issue=state.openingIssue(currentId,media-position());
            if(!issue.isEmpty()){offerLater(currentId,issue);return;}
            JSONObject permit=state.beginEpisodeFromPosition(currentId,media,position());episodeToken=permit.getString("token");endingKind=permit.optString("ending");}
        if(!state.mayContinueEpisode(episodeToken,currentId)){leave("limit",state.statusSnapshot().optString("reason","休息时间到了"));return;}
        endingKind=state.episodeEnding(episodeToken,Math.max(0,duration()-position()-Math.max(0,creditMs)));
        if(!endingKind.isEmpty()&&!warned){paused=false;announceLastEpisode();return;}
        if(creditMs<=0)creditMs=state.reserveEpisode(episodeToken,currentId,1000);
        if(creditMs<=0){leave("limit",state.statusSnapshot().optString("reason","休息时间到了"));return;}
        if(paused)state.watch.mark("resume",position(),"");paused=false;buffering=false;video.start();scheduleBoundary();lastTick=SystemClock.elapsedRealtime();lastPosition=position();wasPlaying=false;pauseButton.setText("暂停");getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);showControls(false);
    }catch(Exception e){leave("error",e.getMessage()==null?"暂时无法开始播放":e.getMessage());}}
    private void announceLastEpisode()throws Exception{
        final VideoView target=video;sample();video.pause();wasPlaying=false;announcing=true;
        playerClock.setText("正在播放休息提醒…");showControls(false);
        hint(Icon.REST,"小朋友，看完这一集我们就要休息了。",0);
        voice.play(state.voiceAsset("last-episode.wav"),completed->{if(video!=target||!active||!announcing)return;announcing=false;
            hints.hide();
            if(!completed){
                warned=false;paused=true;pauseButton.setText("重试提醒");playerClock.setText("已暂停");showControls(false);
                hint(Icon.WARNING,"提示音未能播完，请按确认键重试。",0);return;
            }
            warned=true;try{state.watch.mark("last_episode",position(),"完整播报：看完本集后休息");}catch(Exception e){leave("error","观看记录保存失败");return;}
            if(paused){pauseButton.setText("继续播放");showControls(false);}else startVideo();});
    }
    private void togglePause(){if(video==null||!prepared||seeking)return;try{
        if(announcing){paused=!paused;pauseButton.setText(paused?"播报后继续":"播报后暂停");showControls(false);return;}
        if(!paused){sample();handler.removeCallbacks(partBoundary);video.pause();paused=true;wasPlaying=false;state.watch.mark("pause",position(),"");pauseButton.setText("继续播放");getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);showControls(false);}else startVideo();
    }catch(Exception e){leave("error","观看记录保存失败");}}
    private void showControls(boolean focus){if(controls==null)return;controls.setVisibility(View.VISIBLE);controlsUntil=SystemClock.elapsedRealtime()+6000;if(focus&&pauseButton!=null)pauseButton.requestFocus();}
    private void seek(int delta){seek(delta,false);}
    private void seek(int delta,boolean parent){if(!parent&&state.preference("gentleKeys"))return;if(video==null||!prepared||announcing||seeking)return;if(delta<0&&state.mustFinish(episodeToken)){hint(Icon.REST,"看完这一集就休息啦，暂不快退",2800);return;}try{sample();int old=position(),next=(int)Math.max(0,Math.min(duration(),(long)old+delta));
        state.watch.mark("seek",next,timecode(old)+" → "+timecode(next));
        if(VirtualEpisodes.split(playingItem)){
            if(next>=duration()){video.pause();completeEpisode();return;}
            positionPlayer(next,false);return;
        }
        video.seekTo(next);lastPosition=next;lastTick=SystemClock.elapsedRealtime();wasPlaying=false;showControls(false);}catch(Exception e){leave("error","快进失败");}}
    private void adjacent(int direction){
        if(seeking||state.preference("gentleKeys"))return;
        if(state.mustFinish(episodeToken)){hint(Icon.REST,"看完这一集就休息啦",2400);return;}
        try{
            String next=state.adjacentItem(currentId,direction);
            if(!next.isEmpty())playNext(next,false);
            else hint(Icon.INFO,direction>0?"已是最后一集":"已是第一集",2400);
        }catch(Exception e){leave("error","选集读取失败");}
    }
    private void playNext(String id,boolean automatic)throws Exception{
        JSONObject target=state.item(id);
        if(target==null){if(automatic)library();return;}
        long duration=target.optLong("durationMs");
        JSONObject point=state.point(id);
        if(duration<=0&&point!=null)duration=point.optLong("durationMs");
        int position=automatic?WatchLog.resumePosition(point,duration):0;
        if(duration>0){
            String issue=state.openingIssue(id,duration-position);
            if(!issue.isEmpty()){
                if(automatic)library();
                hint(Icon.INFO,issue,4000);return;
            }
        }
        play(id,position);
    }
    private void update(){
        if(state==null)return;try{JSONObject s=state.statusSnapshot();
            if(restReminderDialog!=null&&restReminderDialog.isShowing()){
                if(s.optString("restKind").isEmpty()||wantsRest(s))restReminderDialog.dismiss();
                else restReminderDialog.card.rest(s);
            }
            if(messageDialog!=null&&"notice-pause".equals(messageDialog.card.getTag())&&!s.optBoolean("locked"))messageDialog.dismiss();
            if(sourceGate.busy()){
                if(s.optString("reason").isEmpty()){status(s);return;}
                sourceGate.cancel();library();blockedPlayback(s.optString("reason"));return;
            }
            if(video!=null){sample();
            boolean allowed=episodeToken.isEmpty()?state.mayContinue(currentId):state.mayContinueEpisode(episodeToken,currentId);
            if(!allowed){String reason=!state.approved(currentId)?"removed":s.optBoolean("locked")?"parent_stop":"limit";leave(reason,s.optString("reason").isEmpty()?"这部动画已从片单移除":s.optString("reason"));return;}
            if(watchdog!=null&&watchdog.expired(SystemClock.elapsedRealtime(),prepared,paused||seeking||announcing,lastPosition)){
                streamFailure(PlaybackAccess.Failure.TIMEOUT);return;
            }
            if(prepared&&!seeking&&!episodeToken.isEmpty()){
                String previousEnding=endingKind;
                endingKind=state.episodeEnding(episodeToken,Math.max(0,duration()-position()-Math.max(0,creditMs)));
                if(!previousEnding.isEmpty()&&endingKind.isEmpty()){
                    warned=false;
                    if(announcing){voice.stop();announcing=false;if(!paused)startVideo();}
                }
                if(!endingKind.isEmpty()&&!warned&&!paused&&!announcing){announceLastEpisode();return;}
                if(!paused&&!buffering&&!announcing&&creditMs<=0){creditMs+=state.reserveEpisode(episodeToken,currentId,(int)Math.min(10000,1000-creditMs));if(creditMs<=0){leave("limit",state.statusSnapshot().optString("reason","休息时间到了"));return;}}
            }
            boolean guard=state.preference("gentleKeys");
            if(controls!=null)for(String tag:new String[]{"prev","next"}){
                View action=controls.findViewWithTag(tag);
                if(action!=null)action.setVisibility(guard?View.GONE:View.VISIBLE);
            }
            if(prepared&&!announcing&&!seeking)playerClock.setText(timecode(position())+" / "+timecode(duration())+"    ·    "+(buffering?"缓冲中":paused?"已暂停":guard?"防误触 · 确认暂停 · 两次返回选集":"↓ 显示操作   ← → 快进"));
            if(duration()>0)progress.setProgress((int)(position()*1000L/duration()));
            if(!paused&&!buffering&&!announcing&&!seeking&&prepared&&SystemClock.elapsedRealtime()>controlsUntil){controls.setVisibility(View.GONE);video.requestFocus();}
        }else if(wantsRest(s)!=(restView!=null))library();
        else if(restView!=null){if(nightTheme!=s.getJSONObject("display").optBoolean("dark"))library();else restView.refresh(s);}
        else if(kids!=null&&longestSuggestion>0&&hasWindowFocus()&&!s.optBoolean("extraEpisode")&&
            longestSuggestion>s.optLong("availableMs")+("flex".equals(s.optString("fitMode"))?60000L*s.optInt("flexMinutes"):0))library();
        else if(!signature(s).equals(lastLibrary))library();else if(nightTheme!=s.getJSONObject("display").optBoolean("dark"))refreshTheme();else status(s);}catch(Exception e){if(video!=null)leave("error","无法读取观看限制，已停止播放");}
    }
    private void refreshTheme(){
        View focused=getCurrentFocus();String label=focused==null||focused.getContentDescription()==null?"":focused.getContentDescription().toString();Object tag=focused==null?null:focused.getTag();
        View oldScroll=root==null?null:root.findViewWithTag("home-scroll");int offset=oldScroll==null?0:oldScroll.getScrollY();library();
        View target=label.isEmpty()?(tag==null?null:root.findViewWithTag(tag)):findDescription(root,label);if(target!=null)target.requestFocus();
        View scroll=root.findViewWithTag("home-scroll");if(scroll instanceof ScrollView)scroll.post(()->scroll.scrollTo(0,offset));
    }
    private View findDescription(View view,String label){if(label.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View found=findDescription(group.getChildAt(i),label);if(found!=null)return found;}}return null;}
    private String minutes(long seconds){return seconds/60+" 分 "+seconds%60+" 秒";}
    private String timecode(long ms){long seconds=Math.max(0,ms/1000);return String.format(Locale.US,"%02d:%02d",seconds/60,seconds%60);}
    private void error(String message){
        showMessage(prompt(Icon.WARNING,"小小提醒",message==null||message.isEmpty()?"暂时无法完成，请稍后再试。":message)
            .action(BUTTON_POSITIVE,"知道了",null));
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(sourceGate.busy())return true;
        if(bear!=null&&e.getAction()==MotionEvent.ACTION_DOWN)bear.navigate();
        if(restView!=null&&e.getAction()==MotionEvent.ACTION_DOWN&&restView.wake())return true;
        return super.dispatchTouchEvent(e);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(restView!=null){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0)waking=restView.wake();
            if(waking){if(e.getAction()==KeyEvent.ACTION_UP)waking=false;return true;}
        }
        if(bear!=null&&video==null&&e.getAction()==KeyEvent.ACTION_DOWN){
            int key=e.getKeyCode();
            if((key>=KeyEvent.KEYCODE_DPAD_UP&&key<=KeyEvent.KEYCODE_DPAD_CENTER)||
               (key>=KeyEvent.KEYCODE_0&&key<=KeyEvent.KEYCODE_9)||key==KeyEvent.KEYCODE_ENTER)bear.navigate();
        }
        if(sourceGate.busy()){
            if(e.getKeyCode()==KeyEvent.KEYCODE_BACK&&e.getAction()==KeyEvent.ACTION_DOWN)sourceGate.cancel();
            return true;
        }
        if(numberKey(e))return true;
        if(video!=null&&e.getAction()==KeyEvent.ACTION_DOWN&&state.preference("gentleKeys")){
            int key=e.getKeyCode();
            if(key==KeyEvent.KEYCODE_MEDIA_PREVIOUS||key==KeyEvent.KEYCODE_MEDIA_NEXT||
               key==KeyEvent.KEYCODE_MEDIA_FAST_FORWARD||key==KeyEvent.KEYCODE_MEDIA_REWIND)return true;
            if((key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT)
                &&(controls.getVisibility()!=View.VISIBLE||getCurrentFocus()==video))return true;
            if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE){
                long now=SystemClock.elapsedRealtime();
                if(e.getRepeatCount()>0||(key==lastActionKey&&now-lastActionKeyAt<300))return true;
                lastActionKey=key;lastActionKeyAt=now;
            }
        }
        if(video!=null&&e.getAction()==KeyEvent.ACTION_DOWN){int key=e.getKeyCode();if(key==KeyEvent.KEYCODE_MEDIA_PLAY){if(e.getRepeatCount()==0){if(announcing){paused=false;pauseButton.setText("播报后暂停");}else startVideo();}return true;}if(key==KeyEvent.KEYCODE_MEDIA_PAUSE){if(e.getRepeatCount()==0&&!paused)togglePause();return true;}if(key==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE){if(e.getRepeatCount()==0)togglePause();return true;}if(key==KeyEvent.KEYCODE_MEDIA_NEXT){if(e.getRepeatCount()==0)adjacent(1);return true;}if(key==KeyEvent.KEYCODE_MEDIA_PREVIOUS){if(e.getRepeatCount()==0)adjacent(-1);return true;}if(key==KeyEvent.KEYCODE_MENU){showControls(true);return true;}
            if(controls.getVisibility()!=View.VISIBLE||getCurrentFocus()==video){if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){seek(key==KeyEvent.KEYCODE_DPAD_RIGHT?10000:-10000);return true;}if(key==KeyEvent.KEYCODE_DPAD_DOWN){showControls(true);return true;}if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER){if(e.getRepeatCount()==0)togglePause();return true;}}else controlsUntil=SystemClock.elapsedRealtime()+6000;}
        return super.dispatchKeyEvent(e);
    }
    private void exitCinema(){stopReading();withParentExitPermission(this::performExitCinema);}
    private void performExitCinema(){
        LibraryService.cancelAutoOpen();stopPlayer("closed");
        TvPlatform.openHome(this);finishAndRemoveTask();
    }
    private void withParentExitPermission(Runnable action){
        if(!state.exitPasswordRequired()){action.run();return;}
        if(exitPasswordDialog!=null&&exitPasswordDialog.isShowing())return;
        if(episodePreview!=null)episodePreview.stop();
        final TvPrompt prompt=prompt(Icon.LOCK,"家长验证","请家长输入管理密码。取消后继续留在影院。")
            .action(BUTTON_NEGATIVE,"继续使用",null).action(BUTTON_POSITIVE,"验证并继续",null);
        exitPasswordDialog=prompt;
        TvNotice card=prompt.card;
        EditText password=new EditText(this);password.setTag("exit-password");
        password.setSingleLine(true);password.setSaveEnabled(false);
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(128)});
        password.setHint("家长密码");password.setHintTextColor(card.muted);password.setTextColor(card.ink);
        password.setTextSize(18);password.setMinHeight(dp(54));password.setPadding(dp(15),dp(8),dp(15),dp(8));
        password.setBackground(card.round(card.soft,13,0));
        password.setOnFocusChangeListener((v,f)->v.setBackground(card.round(card.soft,13,f?card.accent:0)));
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        card.extra(password,16);
        TextView message=card.label("",16,nightTheme?0xffffbca4:0xff9d3421);message.setTag("exit-password-error");
        message.setVisibility(View.GONE);message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.extra(message,10);
        boolean wasSecure=(getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0;
        prompt.setOnDismissListener(d->{
            password.setText("");
            if(exitPasswordDialog==prompt){
                exitPasswordDialog=null;
                if(!wasSecure)getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
        });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prompt.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Button verify=prompt.getButton(BUTTON_POSITIVE);
        password.setOnEditorActionListener((v,id,event)->{
            if(id!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
            if(verify.isEnabled())verify.performClick();
            return true;
        });
        verify.setOnClickListener(v->{
            if(!verify.isEnabled()||!prompt.isShowing())return;
            final String value=password.getText().toString();password.setText("");
            message.setVisibility(View.VISIBLE);message.setText("正在验证…");verify.setEnabled(false);
            worker.execute(()->{
                String error=null;
                try{state.authenticate(new JSONObject().put("password",value),false);}
                catch(Exception e){error=e.getMessage()==null?"暂时无法验证，请重试。":e.getMessage();}
                final String result=error;
                handler.post(()->{
                    if(isFinishing()||!active||!prompt.isShowing()||exitPasswordDialog!=prompt)return;
                    verify.setEnabled(true);
                    if(result==null){prompt.dismiss();action.run();}
                    else{message.setText(result);password.requestFocus();}
                });
            });
        });
        prompt.prefer(password).show();
    }
    @Override public void onBackPressed(){if(sourceGate.busy()){sourceGate.cancel();return;}stopReading();if(restView!=null){try{dismissedRest=state.restKind();library();}catch(Exception ignored){}return;}if(video!=null)guardedBack();else if(historyOpen){historyOpen=false;seriesKey="";library();}else if(!seriesKey.isEmpty()){seriesKey="";selectedSeason=null;library();}else if(kids!=null&&!kidsShelf.equals(quietBefore?"bedtime":"picks"))openKids(quietBefore?"bedtime":"picks");
        else if(wallOverride&&(homeSetting||quietBefore))openKids(quietBefore?"bedtime":"picks");
        else if(kidsOverride&&!homeSetting&&!quietBefore){kidsOverride=false;library();}
        else showMessage(prompt(Icon.EXIT,"退出酷酷影院？",state.autoStart()?
                "退出后会回到电视桌面。下次开机仍会自动进入影院，可在家长管理中关闭自动启动。":"退出后会回到电视桌面。")
            .action(BUTTON_NEGATIVE,"继续使用",null)
            .action(BUTTON_POSITIVE,"退出影院",this::exitCinema));
    }
}
