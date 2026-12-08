package cn.family.cinema;

import android.Manifest;
import android.media.MediaPlayer;
import android.app.*;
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

public class MainActivity extends Activity {
    private State state;
    private Announcement voice;
    private EpisodeArt episodeArt;private EpisodePreview episodePreview;
    private String episodeToken="",endingKind="";
    private boolean warned,announcing,seeking,historyOpen;
    private boolean restReminderSpeaking;
    private long restReminderStarted=-100000;
    private AlertDialog restReminderDialog;
    private static final String REST_REMINDER="小朋友，现在该休息了，暂时不能继续观看哦。我们休息一下，活动活动身体吧。";
    private boolean nightTheme;
    private int requestedResumeMs;
    private Integer selectedSeason;
    private final Handler handler=new Handler();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Set<String> attempted=new HashSet<>();
    private final LinkedHashMap<String,Bitmap> artwork=new LinkedHashMap<String,Bitmap>(16,.75f,true){protected boolean removeEldestEntry(Map.Entry<String,Bitmap> e){return size()>12;}};
    private AudioLeveler audioLeveler;private AlertDialog exitPasswordDialog;
    private VideoView video; private FrameLayout root; private TextView status,playerTitle,playerClock,networkStatus,macStatus;
    private LinearLayout controls; private ProgressBar progress; private Button pauseButton; private JSONObject playingItem;
    private String currentId="",seriesKey="",lastLibrary="",seriesTitle="";
    private boolean prepared,paused,active,buffering,rendering,wasPlaying,closing;
    private long creditMs,lastTick,controlsUntil; private int lastPosition;
    private int bg=0xff12201e,mint=0xff98d0b3,dim=0xffa7bbb2,ink=0xffe1e9df,surface=0xff203d34,focusedSurface=0xff325848;
    private void palette(boolean dark){bg=dark?0xff111a2e:0xfff5f2e9;mint=dark?0xffffc454:0xff2e654e;dim=dark?0xffaebbd0:0xff62776b;ink=dark?0xfff5f0e6:0xff173f35;surface=dark?0xff293652:0xffe5ead9;focusedSurface=dark?0xff3b4a68:0xffdce5cb;}
    private AlertDialog.Builder dialog(){return new AlertDialog.Builder(this,nightTheme?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);}
    private final Runnable tick=new Runnable(){public void run(){update();if(active)handler.postDelayed(this,250);}};
    @Override public void onCreate(Bundle bundle){
        super.onCreate(bundle);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        voice=new Announcement(this);state=State.get(this);audioLeveler=new AudioLeveler(value->state.volumeLevelingStatus=value);episodeArt=new EpisodeArt(this,state);episodePreview=new EpisodePreview(this,state);DisplayControl.get(this);
        if(checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE},1);library();
    }
    private boolean homeEntry(){Intent i=getIntent();return i!=null&&Intent.ACTION_MAIN.equals(i.getAction())&&i.hasCategory(Intent.CATEGORY_HOME);}
    @Override public void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);if(intent.getBooleanExtra("automaticStart",false)&&active&&video!=null)return;if(intent.getBooleanExtra("automaticStart",false)||homeEntry()){stopPlayer("background");seriesKey="";selectedSeason=null;historyOpen=false;library();}}
    @Override public void onResume(){super.onResume();Startup.handled(this);LibraryService.cancelAutoOpen();if(homeEntry()&&!state.autoStart()&&!state.exitPasswordRequired()){performExitCinema();return;}active=true;lastTick=SystemClock.elapsedRealtime();handler.removeCallbacks(tick);handler.post(tick);
        handler.post(()->{if(!active||isFinishing())return;try{
            // The activity is visible: ordinary startService is allowed, and avoids
            // a pending FGS deadline if the vendor rejects foreground promotion.
            startService(new Intent(this,LibraryService.class));
            android.util.Log.w("FamilyStartup","Cinema resumed; management requested at uptime "+SystemClock.elapsedRealtime());
        }catch(Exception e){state.serverError="管理服务未启动，请重新打开影院";android.util.Log.e("FamilyStartup","Management start failed",e);}});
    }
    @Override public void onPause(){if(exitPasswordDialog!=null)exitPasswordDialog.dismiss();if(episodePreview!=null)episodePreview.stop();LibraryService.cancelAutoOpen();handler.removeCallbacks(tick);if(voice!=null)voice.stop();restReminderSpeaking=false;restReminderStarted=-100000;if(restReminderDialog!=null){restReminderDialog.dismiss();restReminderDialog=null;}announcing=false;if(video!=null){try{sample();state.watch.finish("background",position());}catch(Exception ignored){}video.pause();paused=true;wasPlaying=false;}active=false;super.onPause();}
    @Override public void onDestroy(){if(exitPasswordDialog!=null)exitPasswordDialog.dismiss();if(audioLeveler!=null)audioLeveler.close();if(episodeArt!=null)episodeArt.close();if(episodePreview!=null)episodePreview.close();if(voice!=null)voice.stop();stopPlayer("closed");worker.shutdownNow();super.onDestroy();}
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
    private int homeIndex=0,episodeIndex=0,historyIndex=1;
    private void library(){
        if(episodePreview!=null)episodePreview.stop();
        if(video!=null)stopPlayer("back");
        try{JSONObject s=state.snapshot();nightTheme=s.getJSONObject("display").optBoolean("dark");palette(nightTheme);JSONArray groups=s.getJSONArray("series");lastLibrary=signature(s);
            if(historyOpen){historyPage(s);return;}
            if(!seriesKey.isEmpty()){try{detail(state.seriesByKey(seriesKey),s);return;}catch(IllegalArgumentException missing){seriesKey="";}}
            root=new FrameLayout(this);setContentView(root);
            String setup="请家长用同一 Wi-Fi 下的手机打开\n"+addresses()+"\n电视配对码："+state.pairing();
            TvHomeView home=new TvHomeView(this,groups,state.playbackHistory(),state.configured(),setup,softwareVersion(),new TvHomeView.Actions(){
                public boolean showNumbers(){return state.showNumbers();}
                public void series(String key){seriesKey=key;selectedSeason=null;episodeIndex=0;library();try{if(!state.restKind().isEmpty())showRestReminder(state.statusSnapshot().optString("reason"));}catch(Exception ignored){}}
                public void play(String id){choosePlayback(id);}
                public void history(){historyOpen=true;library();}
                public void selected(int index){homeIndex=index;}
                public void admin(){MainActivity.this.admin();}
                public void exit(){exitCinema();}
                public View poster(JSONObject group)throws Exception{return posterView(group);}
                public View still(String id){ImageView image=new ImageView(MainActivity.this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);if(episodeArt!=null)episodeArt.bind(image,id);return image;}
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
        for(int i=0;i<records.length();i++){JSONObject r=records.getJSONObject(i);if(state.item(r.optString("itemId"))==null)continue;String day=dayFormat.format(new Date(r.optLong("startedAt")));if(!days.containsKey(day))days.put(day,new ArrayList<>());days.get(day).add(r);}
        if(days.isEmpty()){TextView empty=text("还没有观看记录，先选一个故事吧。",22,dim);page.addView(empty,new LinearLayout.LayoutParams(-1,0,1));}
        else{TextView day=text("",17,dim);day.setTag("history-current-day");day.setPadding(dp(3),0,0,dp(8));page.addView(day);TvHistoryList list=new TvHistoryList(this,days,nightTheme,new TvHistoryList.Actions(){public void play(String id){choosePlayback(id);}public void selected(int index){historyIndex=index;}public void day(String summary){day.setText(summary);}});page.addView(list,new LinearLayout.LayoutParams(-1,0,1));list.setSelection(Math.min(historyIndex,list.getCount()-1));list.requestFocus();}
        footer(page,"上下滚动 · 确认续看或从头播放 · 返回系列片库");status(snapshot);
    }

    private void choosePlayback(String id){try{
        String blocked=state.statusSnapshot().optString("reason");if(!blocked.isEmpty()){blockedPlayback(blocked);return;}
        JSONObject point=state.playbackPoint(id);
        if(point==null||point.optBoolean("completed")||point.optLong("positionMs")<=0){historyOpen=false;play(id,0);return;}
        int resume=(int)Math.min(Integer.MAX_VALUE,point.optLong("positionMs"));
        dialog().setTitle("接着上次的故事看？").setMessage(point.optString("series")+" · "+point.optString("title")+"\n"+progressLabel(point)).setPositiveButton("继续观看",(d,w)->{historyOpen=false;play(id,resume);}).setNeutralButton("从头播放",(d,w)->{historyOpen=false;play(id,0);}).setNegativeButton("取消",null).show();
    }catch(Exception e){error("暂时无法读取播放进度");}}
    private FrameLayout posterView(JSONObject group)throws Exception{
        FrameLayout frame=new FrameLayout(this);int[] colors={Color.rgb(33,98,108),Color.rgb(109,72,103),Color.rgb(49,86,119),Color.rgb(123,89,53)};int shade=colors[Math.abs(group.getString("key").hashCode()%colors.length)];GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{shade,Color.rgb(17,34,46)});gradient.setCornerRadius(0);frame.setBackground(gradient);frame.setClipToOutline(false);
        File file=state.poster(group.getString("key"));Bitmap bitmap=null;if(file!=null){String key=file.getPath()+file.lastModified();bitmap=artwork.get(key);if(bitmap==null){BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),options);options.inSampleSize=PosterLimits.sample(options.outWidth,options.outHeight);if(options.inSampleSize==0)return frame;options.inJustDecodeBounds=false;bitmap=BitmapFactory.decodeFile(file.getPath(),options);if(bitmap!=null)artwork.put(key,bitmap);}}
        if(bitmap!=null){ImageView image=new ImageView(this);image.setImageBitmap(bitmap);image.setScaleType(ImageView.ScaleType.CENTER_CROP);frame.addView(image,new FrameLayout.LayoutParams(-1,-1));}else{frame.addView(new TvHomeView.StoryArt(this,Math.abs(group.getString("key").hashCode()%4)),new FrameLayout.LayoutParams(-1,-1));if(!group.optBoolean("mac")&&group.getJSONArray("episodes").length()>0){ImageView local=new ImageView(this);local.setScaleType(ImageView.ScaleType.CENTER_CROP);frame.addView(local,new FrameLayout.LayoutParams(-1,-1));episodeArt.bind(local,group.getJSONArray("episodes").getJSONObject(0).getString("id"));}}return frame;
    }
    private void detail(JSONObject group,JSONObject snapshot)throws Exception{
        JSONArray all=group.getJSONArray("episodes"),seasons=group.optJSONArray("seasons");
        int fallback=seasons!=null&&seasons.length()>0?seasons.getJSONObject(0).optInt("number",1):all.length()>0?all.getJSONObject(0).optInt("season",1):1;
        if(selectedSeason==null)selectedSeason=fallback;
        JSONArray shown=new JSONArray();for(int i=0;i<all.length();i++)if(all.getJSONObject(i).optInt("season",1)==selectedSeason)shown.put(all.getJSONObject(i));
        if(shown.length()==0&&selectedSeason!=fallback){selectedSeason=fallback;for(int i=0;i<all.length();i++)if(all.getJSONObject(i).optInt("season",1)==selectedSeason)shown.put(all.getJSONObject(i));}
        episodeIndex=Math.max(0,Math.min(episodeIndex,shown.length()-1));
        networkStatus=null;macStatus=null;root=new FrameLayout(this);setContentView(root);
        TvEpisodeView view=new TvEpisodeView(this,group,shown,state.playbackHistory(),selectedSeason,episodeIndex,nightTheme,softwareVersion(),new TvEpisodeView.Actions(){
            public boolean showNumbers(){return state.showNumbers();}
            public void back(){seriesKey="";selectedSeason=null;episodeIndex=0;library();}
            public void season(int number){selectedSeason=number;episodeIndex=0;library();}
            public void selected(int index){episodeIndex=index;}
            public void play(String id){choosePlayback(id);}
            public void artwork(ImageView image,String id){if(episodeArt!=null)episodeArt.bind(image,id);}
            public void focusPreview(String id,FrameLayout picture){if(episodePreview!=null)episodePreview.select(id,picture);}
            public void stopPreview(){if(episodePreview!=null)episodePreview.stop();}
        });root.addView(view,new FrameLayout.LayoutParams(-1,-1));status=view.statusView;status(snapshot);view.focusInitial();enrich(group);
    }
    private void enrich(JSONObject group)throws Exception{String key=group.getString("key");if(!group.optBoolean("mac")||group.optBoolean("scraped")||!attempted.add(key))return;worker.execute(()->{try{state.enrichSeries(key,false);handler.post(()->{if(active&&video==null)library();});}catch(Exception ignored){}});}
    private String signature(JSONObject s){return s.optBoolean("configured")+":"+s.optBoolean("autoplay")+":"+s.optLong("libraryRevision")+":"+s.optBoolean("showNumbers");}
    private void status(JSONObject s){if(status==null)return;if(networkStatus!=null){networkStatus.setText(state.networkLabel);networkStatus.setTextColor(state.networkOnline?(nightTheme?0xff98d0b3:0xff267761):(nightTheme?0xffe6b78b:0xff9a6529));macStatus.setText(s.optBoolean("localOnly")?"本地片库 · 无需服务器":state.macLabel);macStatus.setTextColor((s.optBoolean("localOnly")||state.macOnline)?(nightTheme?0xff98d0b3:0xff267761):(nightTheme?0xffe6b78b:0xff9a6529));}String reason=s.optString("reason");if(reason.isEmpty()&&!s.optBoolean("localOnly")&&!state.networkNotice.isEmpty()){status.setText(state.networkNotice);return;}status.setText(!state.serverError.isEmpty()?state.serverError:reason.isEmpty()?"今天还可以看 "+minutes(s.optLong("remainingSeconds"))+"   ·   选一个故事吧":reason+(s.optBoolean("clockReady",true)&&s.optLong("restRemainingSeconds")>0?" · 还需休息 "+minutes(s.optLong("restRemainingSeconds")):""));}
    static String addresses(){try{for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces()))for(InetAddress a:Collections.list(n.getInetAddresses()))if(a instanceof Inet4Address&&!a.isLoopbackAddress()&&a.isSiteLocalAddress())return "http://"+a.getHostAddress()+":"+LibraryService.PORT;}catch(Exception ignored){}return "请先连接家庭 Wi-Fi";}
    private void admin(){
        episodePreview.stop();
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);panel.setPadding(dp(24),dp(8),dp(24),dp(8));
        panel.addView(text("同一 Wi-Fi 下的手机打开：\n"+addresses()+(state.configured()?"\n使用管理员密码登录。":"\n首次配对码："+state.pairing())+"\n"+softwareVersion(),16,dim));
        panel.addView(button("在电视上详细管理 · 输入家长密码",()->startActivity(new Intent(this,ParentActivity.class))));
        panel.addView(button("显示与亮度 · 日夜配色",this::displayDialog));
        Button preview=button("试听休息提醒",()->{});preview.setOnClickListener(v->{preview.setEnabled(false);preview.setText("正在播报…");voice.play(state.voiceAsset("last-episode.wav"),completed->{preview.setEnabled(true);preview.setText("试听休息提醒");Toast.makeText(this,completed?"提醒已完整播放":"提示音未能播完，请检查电视音频后重试",Toast.LENGTH_LONG).show();});});panel.addView(preview);
        AlertDialog adminDialog=dialog().setTitle("家长管理").setView(panel).setNeutralButton("检查网络",(d,w)->{LibraryService.retryNetwork();Toast.makeText(this,"已开始检查，网络状态会在首页更新",Toast.LENGTH_LONG).show();}).setNegativeButton("网络设置",(d,w)->withParentExitPermission(()->{try{startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));}catch(Exception e){error("请使用遥控器打开电视设置 → 网络");}})).setPositiveButton("返回影院",null).show();
        adminDialog.setOnDismissListener(d->{voice.stop();});
    }
    private void displayDialog(){try{
        DisplayControl display=DisplayControl.get(this);JSONObject current=display.report();
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);panel.setPadding(dp(24),dp(8),dp(24),dp(8));
        JSONObject theme=state.statusSnapshot().getJSONObject("display");TextView themeInfo=text(theme.optString("note")+"\n城市可在家长手机端的“显示与亮度”中自行设置。",15,dim);panel.addView(themeInfo);
        LinearLayout modes=new LinearLayout(this);String[] labels={"自动","日间","夜间"},values={"auto","light","dark"};
        for(int i=0;i<3;i++){final String mode=values[i];modes.addView(button(labels[i]+(mode.equals(theme.optString("mode"))?" ✓":""),()->{try{state.displaySettings(new JSONObject().put("mode",mode));for(int j=0;j<modes.getChildCount();j++)((Button)modes.getChildAt(j)).setText(labels[j]+(values[j].equals(mode)?" ✓":""));themeInfo.setText(state.statusSnapshot().getJSONObject("display").optString("note"));Toast.makeText(this,"配色已保存",Toast.LENGTH_SHORT).show();}catch(Exception e){error(e.getMessage());}}),new LinearLayout.LayoutParams(0,dp(52),1));}panel.addView(modes);
        panel.addView(text("亮度由电视原厂面板调节。打开后使用遥控器左右键调整，返回键回到影院。",16,dim));
        panel.addView(button("打开电视亮度面板",()->withParentExitPermission(()->{try{display.openSettings();}catch(Exception e){error(e.getMessage());}})));
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        AlertDialog dialog=dialog().setTitle("显示与亮度").setView(scroll).setPositiveButton("完成",null).show();
    }catch(Exception e){error("显示设置暂不可用");}}

    private int position(){try{return video!=null&&prepared?Math.max(0,video.getCurrentPosition()):0;}catch(Exception e){return 0;}}
    private int duration(){try{return video!=null&&prepared?Math.max(0,video.getDuration()):0;}catch(Exception e){return 0;}}
    private void beginLog()throws Exception{if(!seeking&&!state.watch.isActive()&&playingItem!=null){state.watch.begin(playingItem,seriesTitle,position(),duration());if(warned)state.watch.mark("last_episode",position(),"开播前已提醒：看完本集后休息");}}
    private void sample()throws Exception{if(video==null||seeking)return;long now=SystemClock.elapsedRealtime();int pos=position();boolean playing=active&&prepared&&!paused&&!buffering&&video.isPlaying();if(playing&&(rendering||pos>0)){boolean started=state.watch.isActive();beginLog();long delta=started&&wasPlaying?Math.min(Math.max(0,now-lastTick),Math.max(0,pos-lastPosition)+250L):0;creditMs-=delta;state.watch.progress(delta,pos,duration());}else if(state.watch.isActive())state.watch.progress(0,pos,duration());lastTick=now;lastPosition=pos;wasPlaying=playing;}
    private void stopPlayer(String reason){if(video==null||closing)return;closing=true;try{sample();state.watch.finish(reason,position());state.endEpisode(episodeToken,false);}catch(Exception ignored){}voice.stop();announcing=false;seeking=false;requestedResumeMs=0;episodeToken="";endingKind="";if(audioLeveler!=null)audioLeveler.close();state.volumeLevelingStatus=state.volumeLeveling()?"已开启，等待下次播放":"已关闭";video.stopPlayback();video=null;NetworkRecovery.playing=false;currentId="";playingItem=null;creditMs=0;prepared=false;wasPlaying=false;rendering=false;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);closing=false;}
    private void leave(String reason,String message){stopPlayer(reason);library();if(message!=null&&!message.isEmpty()){if("limit".equals(reason))blockedPlayback(message);else error(message);}}
    private void blockedPlayback(String reason){try{if(!state.restKind().isEmpty()){showRestReminder(reason);return;}}catch(Exception ignored){}error(reason);}
    private void showRestReminder(String detail){
        if(!active||isFinishing())return;
        if(restReminderDialog==null||!restReminderDialog.isShowing()){
            restReminderDialog=dialog().setTitle("休息时间到啦").setMessage(REST_REMINDER+"\n\n"+detail).setPositiveButton("知道了",null).create();
            restReminderDialog.show();
        }
        // Repeated selections must not restart or overlap a sentence. Dismissing the text does not cut speech.
        long now=SystemClock.elapsedRealtime();if(restReminderSpeaking||now-restReminderStarted<5000)return;
        restReminderSpeaking=true;restReminderStarted=now;
        voice.play(state.voiceAsset("rest-now.wav"),completed->{restReminderSpeaking=false;if(!completed&&active&&restReminderDialog!=null&&restReminderDialog.isShowing())restReminderDialog.setMessage(REST_REMINDER+"\n\n"+detail+"\n提示音未能完整播放，请检查电视音量。");});
    }
    private void play(String id){play(id,0);}
    private void play(String id,int resumeMs){
        episodePreview.stop();
        try{if(video!=null)stopPlayer("switch");JSONObject s=state.statusSnapshot();if(!s.optString("reason").isEmpty()){library();blockedPlayback(s.optString("reason"));return;}voice.stop();restReminderSpeaking=false;if(restReminderDialog!=null){restReminderDialog.dismiss();restReminderDialog=null;}playingItem=state.item(id);if(playingItem==null){library();return;}if(!playingItem.optBoolean("available",true)){library();error("视频暂时不可读取，请插回原来的存储设备，并检查存储权限。片单和续看记录仍然保留。");return;}JSONObject group=state.seriesForItem(id);seriesKey=group.getString("key");selectedSeason=group.optInt("seasonCount",1)>1?SeriesCatalog.season(SeriesCatalog.location(playingItem)):null;seriesTitle=group.getString("title");currentId=id;prepared=false;paused=false;buffering=false;rendering=false;wasPlaying=false;creditMs=0;episodeToken="";endingKind="";warned=false;announcing=false;seeking=false;requestedResumeMs=Math.max(0,resumeMs);
            palette(true);root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);setContentView(root);video=new VideoView(this);NetworkRecovery.playing=true;root.addView(video,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));controls=new LinearLayout(this);controls.setOrientation(1);controls.setPadding(dp(26),dp(18),dp(26),dp(16));controls.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00101b27,0xee101b27}));root.addView(controls,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
            playerTitle=text(seriesTitle+"  ·  "+playingItem.getString("title"),22,Color.WHITE);controls.addView(playerTitle);playerClock=text("正在打开视频…",15,mint);controls.addView(playerClock);progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(1000);LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,dp(5));pp.setMargins(0,dp(12),0,dp(12));controls.addView(progress,pp);
            LinearLayout actions=new LinearLayout(this);Button prev=button("上一集",()->adjacent(-1));pauseButton=button("暂停",this::togglePause);Button next=button("下一集",()->adjacent(1));Button list=button("返回选集",()->leave("back",null));for(Button b:new Button[]{prev,pauseButton,next,list}){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(135),dp(47));p.setMargins(0,0,dp(12),0);actions.addView(b,p);}controls.addView(actions);showControls(false);
            final VideoView sessionVideo=video;video.setOnPreparedListener(mp->{if(video!=sessionVideo)return;audioLeveler.start(mp.getAudioSessionId(),state.volumeLeveling());prepared=true;mp.setOnInfoListener((m,what,extra)->{try{if(what==3){rendering=true;if(active&&!paused)beginLog();}else if(what==701){sample();buffering=true;wasPlaying=false;state.watch.mark("buffering",position(),"");}else if(what==702){buffering=false;lastTick=SystemClock.elapsedRealtime();wasPlaying=false;state.watch.mark("buffered",position(),"");}}catch(Exception e){leave("error","观看记录保存失败");}return false;});
                int target=WatchLog.resumePosition(resumePoint(requestedResumeMs),duration());
                if(target>0){seeking=true;playerClock.setText("正在回到上次的位置 "+timecode(target)+"…");mp.setOnSeekCompleteListener(m->{if(video!=sessionVideo||!seeking)return;seeking=false;requestedResumeMs=0;lastPosition=position();lastTick=SystemClock.elapsedRealtime();wasPlaying=false;startVideo();});mp.seekTo((long)target,MediaPlayer.SEEK_CLOSEST);handler.postDelayed(()->{if(video==sessionVideo&&seeking)leave("error","暂时无法定位到上次位置，请重新选择续看，或从头播放。");},12000);}
                else{requestedResumeMs=0;startVideo();}
            });
            video.setOnCompletionListener(mp->{if(video==sessionVideo)completeEpisode();});
            video.setOnErrorListener((mp,what,extra)->{if(video!=sessionVideo)return true;try{beginLog();state.watch.mark("error",position(),"播放器错误 "+what+" / "+extra);}catch(Exception ignored){}leave("error","暂时无法播放。请检查 服务器或 U 盘连接，以及视频格式。");return true;});String uri=playingItem.getString("uri");video.setVideoURI(uri.startsWith("/")?Uri.fromFile(new File(uri)):Uri.parse(uri));video.requestFocus();lastTick=SystemClock.elapsedRealtime();lastPosition=0;
        }catch(Exception e){leave("error","打开失败："+e.getMessage());}
    }
    private void completeEpisode(){try{
                sample();String rest=state.endEpisode(episodeToken,true),nextId=state.nextItem(currentId);stopPlayer(rest.isEmpty()?"completed":"completed_limit");
                if(!rest.isEmpty()){library();showRestReminder(State.restMessage(rest));return;}
                if(!nextId.isEmpty()&&active){String reason=state.statusSnapshot().optString("reason");if(reason.isEmpty())play(nextId);else{library();blockedPlayback(reason);}}else library();
            }catch(Exception e){leave("error","下一集暂时不可用");}}
    private JSONObject resumePoint(int position){JSONObject point=new JSONObject();try{point.put("positionMs",position);}catch(Exception ignored){}return point;}
    private void startVideo(){try{
        if(!prepared||video==null||!active||announcing||seeking)return;
        if(episodeToken.isEmpty()){String blocked=state.statusSnapshot().optString("reason");if(!blocked.isEmpty()){leave("limit",blocked);return;}JSONObject permit=state.beginEpisodeFromPosition(currentId,duration()>0?duration():playingItem.optLong("durationMs"),position());episodeToken=permit.getString("token");endingKind=permit.optString("ending");}
        if(!state.mayContinueEpisode(episodeToken,currentId)){leave("limit",state.statusSnapshot().optString("reason","休息时间到了"));return;}
        if(!endingKind.isEmpty()&&!warned){paused=false;announceLastEpisode();return;}
        if(creditMs<=0)creditMs=state.reserveEpisode(episodeToken,currentId,1000);
        if(creditMs<=0){leave("limit",state.statusSnapshot().optString("reason","休息时间到了"));return;}
        if(paused)state.watch.mark("resume",position(),"");paused=false;buffering=false;video.start();lastTick=SystemClock.elapsedRealtime();lastPosition=position();wasPlaying=false;pauseButton.setText("暂停");getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);showControls(false);
    }catch(Exception e){leave("error",e.getMessage()==null?"暂时无法开始播放":e.getMessage());}}
    private void announceLastEpisode()throws Exception{
        final VideoView target=video;sample();video.pause();wasPlaying=false;announcing=true;
        playerClock.setText("小朋友，看完这一集我们就要休息了。");showControls(false);
        voice.play(state.voiceAsset("last-episode.wav"),completed->{if(video!=target||!active||!announcing)return;announcing=false;
            if(!completed){warned=false;paused=true;pauseButton.setText("重试提醒");playerClock.setText("提示音未能播完，请按确认键重试。");showControls(false);return;}
            warned=true;try{state.watch.mark("last_episode",position(),"完整播报：看完本集后休息");}catch(Exception e){leave("error","观看记录保存失败");return;}
            if(paused){pauseButton.setText("继续播放");showControls(false);}else startVideo();});
    }
    private void togglePause(){if(video==null||!prepared||seeking)return;try{
        if(announcing){paused=!paused;pauseButton.setText(paused?"播报后继续":"播报后暂停");showControls(false);return;}
        if(!paused){sample();video.pause();paused=true;wasPlaying=false;state.watch.mark("pause",position(),"");pauseButton.setText("继续播放");getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);showControls(false);}else startVideo();
    }catch(Exception e){leave("error","观看记录保存失败");}}
    private void showControls(boolean focus){if(controls==null)return;controls.setVisibility(View.VISIBLE);controlsUntil=SystemClock.elapsedRealtime()+6000;if(focus&&pauseButton!=null)pauseButton.requestFocus();}
    private void seek(int delta){if(video==null||!prepared||announcing||seeking)return;if(delta<0&&!endingKind.isEmpty()){Toast.makeText(this,"看完这一集就休息啦，暂不快退",Toast.LENGTH_SHORT).show();return;}try{sample();int old=position(),next=Math.max(0,Math.min(duration(),old+delta));video.seekTo(next);state.watch.mark("seek",next,timecode(old)+" → "+timecode(next));lastPosition=next;lastTick=SystemClock.elapsedRealtime();wasPlaying=false;showControls(false);}catch(Exception e){leave("error","快进失败");}}
    private void adjacent(int direction){if(!endingKind.isEmpty()){Toast.makeText(this,"看完这一集就休息啦",Toast.LENGTH_SHORT).show();return;}try{JSONObject group=state.seriesForItem(currentId);JSONArray episodes=group.getJSONArray("episodes");for(int i=0;i<episodes.length();i++)if(episodes.getJSONObject(i).getString("id").equals(currentId)){int index=i+direction;if(index>=0&&index<episodes.length())play(episodes.getJSONObject(index).getString("id"));else Toast.makeText(this,direction>0?"已是最后一集":"已是第一集",Toast.LENGTH_SHORT).show();return;}}catch(Exception e){leave("error","选集读取失败");}}
    private void update(){
        if(state==null)return;try{JSONObject s=state.statusSnapshot();if(video!=null){sample();
            boolean allowed=episodeToken.isEmpty()?state.mayContinue(currentId):state.mayContinueEpisode(episodeToken,currentId);
            if(!allowed){String reason=state.item(currentId)==null?"removed":s.optBoolean("locked")?"parent_stop":"limit";leave(reason,s.optString("reason").isEmpty()?"这部动画已从片单移除":s.optString("reason"));return;}
            if(prepared&&!seeking&&!episodeToken.isEmpty()){
                endingKind=state.episodeEnding(episodeToken,Math.max(0,duration()-position()-Math.max(0,creditMs)));
                if(!endingKind.isEmpty()&&!warned&&!paused&&!announcing){announceLastEpisode();return;}
                if(!paused&&!buffering&&!announcing&&creditMs<=0){creditMs+=state.reserveEpisode(episodeToken,currentId,(int)Math.min(10000,1000-creditMs));if(creditMs<=0){leave("limit",state.statusSnapshot().optString("reason","休息时间到了"));return;}}
            }
            if(!announcing&&!seeking)playerClock.setText(timecode(position())+" / "+timecode(duration())+"    ·    "+(buffering?"缓冲中":paused?"已暂停":"↓ 显示操作   ← → 快进"));
            if(duration()>0)progress.setProgress((int)(position()*1000L/duration()));
            if(!paused&&!buffering&&!announcing&&!seeking&&prepared&&SystemClock.elapsedRealtime()>controlsUntil){controls.setVisibility(View.GONE);video.requestFocus();}
        }else if(!signature(s).equals(lastLibrary))library();else if(nightTheme!=s.getJSONObject("display").optBoolean("dark"))refreshTheme();else status(s);}catch(Exception e){if(video!=null)leave("error","无法读取观看限制，已停止播放");}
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
    private void error(String message){if(!isFinishing())dialog().setTitle("小小提醒").setMessage(message).setPositiveButton("知道了",null).show();}
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(video!=null&&e.getAction()==KeyEvent.ACTION_DOWN){int key=e.getKeyCode();if(key==KeyEvent.KEYCODE_MEDIA_PLAY){if(e.getRepeatCount()==0){if(announcing){paused=false;pauseButton.setText("播报后暂停");}else startVideo();}return true;}if(key==KeyEvent.KEYCODE_MEDIA_PAUSE){if(e.getRepeatCount()==0&&!paused)togglePause();return true;}if(key==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE){if(e.getRepeatCount()==0)togglePause();return true;}if(key==KeyEvent.KEYCODE_MEDIA_NEXT){if(e.getRepeatCount()==0)adjacent(1);return true;}if(key==KeyEvent.KEYCODE_MEDIA_PREVIOUS){if(e.getRepeatCount()==0)adjacent(-1);return true;}if(key==KeyEvent.KEYCODE_MENU){showControls(true);return true;}
            if(controls.getVisibility()!=View.VISIBLE||getCurrentFocus()==video){if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){seek(key==KeyEvent.KEYCODE_DPAD_RIGHT?10000:-10000);return true;}if(key==KeyEvent.KEYCODE_DPAD_DOWN){showControls(true);return true;}if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER){if(e.getRepeatCount()==0)togglePause();return true;}}else controlsUntil=SystemClock.elapsedRealtime()+6000;}
        return super.dispatchKeyEvent(e);
    }
    private void exitCinema(){withParentExitPermission(this::performExitCinema);}
    private void performExitCinema(){
        LibraryService.cancelAutoOpen();stopPlayer("closed");
        TvPlatform.openHome(this);finishAndRemoveTask();
    }
    private void withParentExitPermission(Runnable action){
        if(!state.exitPasswordRequired()){action.run();return;}
        if(exitPasswordDialog!=null&&exitPasswordDialog.isShowing())return;
        if(episodePreview!=null)episodePreview.stop();
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(24),dp(8),dp(24),0);
        TextView hint=text("请家长输入管理密码。取消后继续留在影院。",16,dim);form.addView(hint);
        EditText password=new EditText(this);password.setTag("exit-password");password.setSingleLine(true);password.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);password.setHint("家长密码");password.setTextColor(ink);password.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(128)});form.addView(password,new LinearLayout.LayoutParams(-1,dp(56)));
        TextView message=text("",15,0xffd05c40);message.setTag("exit-password-error");form.addView(message);
        final AlertDialog prompt=dialog().setTitle("家长验证").setView(form).setNegativeButton("继续使用",null).setPositiveButton("验证并继续",null).create();exitPasswordDialog=prompt;
        prompt.setOnDismissListener(d->{password.setText("");if(exitPasswordDialog==prompt)exitPasswordDialog=null;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);});
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);prompt.show();prompt.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            final String value=password.getText().toString();password.setText("");message.setText("正在验证…");prompt.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            worker.execute(()->{String error=null;try{state.authenticate(new JSONObject().put("password",value),false);}catch(Exception e){error=e.getMessage();}final String result=error;
                handler.post(()->{if(isFinishing()||!active||!prompt.isShowing())return;prompt.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);if(result==null){prompt.dismiss();action.run();}else{message.setText(result);password.requestFocus();}});
            });
        });
    }
    @Override public void onBackPressed(){if(video!=null)leave("back",null);else if(historyOpen){historyOpen=false;seriesKey="";library();}else if(!seriesKey.isEmpty()){seriesKey="";selectedSeason=null;library();}else dialog().setTitle("退出酷酷影院？").setMessage("回到电视原厂桌面。下次开机仍会自动进入影院，可在家长端关闭自动启动。").setNegativeButton("继续使用",null).setPositiveButton("退出影院",(d,w)->exitCinema()).show();}
}
