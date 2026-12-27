package cn.family.cinema;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;

/** Native TV home. All content stays inside measured slots; focus never scales a view. */
final class TvHomeView extends LinearLayout {
    interface Actions {
        void series(String key); void play(String id); void history(); void admin(); void exit();
        View poster(JSONObject group) throws Exception;
        default View still(String id){return null;}
        default void selected(int index){}
        default boolean showNumbers(){return false;}
        default boolean fixedNumbers(){return false;}
        default void stopReading(){}
        default Runnable children(){return null;}
    }
    private int ink=Color.rgb(36,65,64), muted=Color.rgb(94,114,108), teal=Color.rgb(28,111,99);
    private final boolean night;
    private int[] paper={0xffe4f2e8,0xffffedda,0xffe7eafa,0xffdff0f6,0xfff9e5eb};
    private int[] accents={0xff267761,0xffa75e29,0xff625891,0xff39788c,0xff9d526b};
    private final Actions actions;
    final TextView statusView,networkView,macView;
    private View initialFocus;
    private final float fontScale;
    private final int columns;
    private final boolean compact,shortWall;

    TvHomeView(Context context,JSONArray groups,JSONArray recent,boolean configured,String connection,String version,Actions actions)throws Exception {
        this(context,groups,recent,configured,connection,version,actions,false);
    }
    TvHomeView(Context context,JSONArray groups,JSONArray recent,boolean configured,String connection,String version,Actions actions,boolean night)throws Exception {
        super(context);this.night=night;this.actions=actions;setOrientation(VERTICAL);setTag("home");
        if(night){ink=0xfff5f0e6;muted=0xffaebbd0;teal=0xffffc454;paper=new int[]{0xff25324a,0xff293652,0xff303650,0xff24384c,0xff39324a};accents=new int[]{0xffc8d9e1,0xffffcd76,0xffc3c4ee,0xffb2d6e5,0xffe2bed7};}else{ink=0xff173f35;muted=0xff62776b;teal=0xff2e654e;}
        fontScale=getResources().getConfiguration().fontScale;
        int width=getResources().getConfiguration().screenWidthDp;
        columns=width>=1180?4:width>=860?3:2;
        compact=getResources().getConfiguration().screenHeightDp<640;
        boolean landscape=false;
        for(int i=0;i<groups.length();i++)if(groups.optJSONObject(i).optBoolean("curated")||groups.optJSONObject(i).optBoolean("wide")){landscape=true;break;}
        shortWall=landscape&&(compact||fontScale>1.25f&&getResources().getConfiguration().screenHeightDp<710);
        setPadding(dp(32),dp(shortWall?10:22),dp(32),dp(shortWall?9:16));setBackgroundColor(night?0xff111a2e:0xfff5f2e9);
        setClipChildren(true);setClipToPadding(true);
        addView(header(),new LayoutParams(-1,-2));
        LinearLayout hero=row();hero.setTag("home-status");hero.setGravity(Gravity.CENTER_VERTICAL);hero.setPadding(dp(3),dp(shortWall?6:12),dp(3),dp(shortWall?4:10));
        if(recent.length()>0){JSONObject point=recent.getJSONObject(0);for(int i=0;i<recent.length();i++)if(!recent.getJSONObject(i).optBoolean("completed")){point=recent.getJSONObject(i);break;}View resume=resumeCard(point);LayoutParams rp=new LayoutParams(0,-1,1.1f);rp.rightMargin=dp(22);hero.addView(resume,rp);initialFocus=resume;}
        LinearLayout welcome=column();welcome.setGravity(Gravity.CENTER_VERTICAL);TextView greeting=label("今天，想看哪个故事？",compact?21:25,ink,2);greeting.setTypeface(null,Typeface.BOLD);if(!shortWall)welcome.addView(greeting,new LayoutParams(-1,-2));
        LinearLayout connections=row();connections.setGravity(Gravity.CENTER_VERTICAL);connections.setPadding(0,dp(shortWall?0:10),0,dp(shortWall?4:8));networkView=label("Wi-Fi：检查中",13,muted,1);macView=label("服务器：检查中",13,muted,1);
        for(TextView badge:new TextView[]{networkView,macView}){badge.setPadding(dp(10),dp(shortWall?2:6),dp(10),dp(shortWall?2:6));badge.setBackground(round(night?0xff293652:0xfffbfaf5,0));LayoutParams cp=new LayoutParams(0,-2,1);if(badge==macView)cp.leftMargin=dp(8);connections.addView(badge,cp);}networkView.setTag("home-network");macView.setTag("home-mac");welcome.addView(connections,new LayoutParams(-1,-2));
        statusView=label("",14,night?0xffffd58a:0xff76512b,2);statusView.setTag("home-quota");if(shortWall)statusView.setMaxLines(1);statusView.setPadding(dp(12),dp(shortWall?3:8),dp(12),dp(shortWall?3:8));statusView.setBackground(round(night?0xff293652:0xffffe4bd,0));welcome.addView(statusView,new LayoutParams(-1,-2));hero.addView(welcome,new LayoutParams(0,-1,1));
        addView(hero,new LayoutParams(-1,dp(shortWall?Math.max(72,scaledHeight(14,2)+26):(compact?144:164)+Math.round(Math.max(0,fontScale-1)*110))));
        LinearLayout content=column();addView(content,new LayoutParams(-1,0,1));
        section(content,"我的动画世界","共 "+groups.length()+" 部动画 · 上下滚动选择");
        if(groups.length()==0){
            ScrollView scroll=new ScrollView(context);scroll.setTag("home-scroll");content.addView(scroll,new LayoutParams(-1,0,1));
            LinearLayout empty=column();empty.setPadding(dp(24),dp(24),dp(24),dp(24));empty.setBackground(round(paper[0],0));
            empty.addView(label(configured?"故事书架还空着":"欢迎来到酷酷影院",26,ink,2));
            TextView help=label(configured?"请家长用手机添加动画片，\n喜欢的故事就会出现在这里。":connection,18,muted,6);help.setPadding(0,dp(14),0,0);empty.addView(help);scroll.addView(empty);
        }else{
            int cellHeight=cardHeight();
            if(landscape){
                int cellWidth=(width-70-12*(columns-1))/columns;
                cellHeight=Math.round(cellWidth*9f/16)+coverCaptionHeight();
            }
            TvScrollGrid grid=new TvScrollGrid(context,groups.length(),columns,dp(cellHeight),false,new TvScrollGrid.Cells(){
                public View create(int index)throws Exception{return seriesCard(groups.getJSONObject(index),index);}
                public void activate(int index){actions.series(groups.optJSONObject(index).optString("key"));}
                public void selected(int index,View view){actions.selected(index);}
                public void stop(){actions.stopReading();}
            });grid.setTag("home-scroll");content.addView(grid,new LayoutParams(-1,0,1));if(initialFocus==null)initialFocus=grid;
        }
        LinearLayout footer=row();footer.setTag("home-footer");footer.setGravity(Gravity.CENTER_VERTICAL);footer.setPadding(dp(3),dp(8),dp(3),0);
        TextView help=label("方向键选择  ·  确认进入  ·  返回上一页",12,muted,1);footer.addView(help,new LayoutParams(0,-2,1));
        TextView build=label(version,12,muted,1);build.setPadding(dp(16),0,0,0);footer.addView(build,new LayoutParams(-2,-2));addView(footer,new LayoutParams(-1,-2));
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private int scaledHeight(int sp,int lines){return (int)Math.ceil(sp*Math.max(1,fontScale)*1.4*lines);}
    private int cardHeight(){int height=getResources().getConfiguration().screenHeightDp;return (compact?Math.max(190,Math.min(230,(int)(height*.36))):Math.max(230,Math.min(310,(int)(height*.43))))+Math.max(0,scaledHeight(18,2)-51);}
    private LinearLayout row(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(HORIZONTAL);v.setBaselineAligned(false);v.setClipChildren(true);return v;}
    private LinearLayout column(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(VERTICAL);v.setClipChildren(true);return v;}
    private TextView label(String value,int size,int color,int lines){TextView t=new TextView(getContext());t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setIncludeFontPadding(false);t.setMaxLines(lines);t.setEllipsize(TextUtils.TruncateAt.END);t.setGravity(Gravity.CENTER_VERTICAL);return t;}
    private GradientDrawable round(int fill,int border){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(18));d.setStroke(dp(3),border==0?Color.TRANSPARENT:border);return d;}
    private void focusable(View view,int fill){
        view.setStateListAnimator(null);view.setElevation(0);view.setTranslationZ(0);view.setId(View.generateViewId());view.setFocusable(true);view.setClickable(true);view.setBackground(round(fill,0));
        view.setOnFocusChangeListener((v,focused)->{v.setBackground(round(fill,focused?0xffffc454:0));v.setScaleX(1);v.setScaleY(1);});
    }
    private Button action(String text,int color,Runnable run){Button b=new Button(getContext());b.setText(text);b.setTextSize(15);b.setAllCaps(false);b.setTextColor(ink);b.setIncludeFontPadding(false);b.setPadding(dp(10),dp(8),dp(10),dp(8));b.setMinHeight(0);b.setMinimumHeight(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setSingleLine();b.setEllipsize(TextUtils.TruncateAt.END);focusable(b,color);b.setOnClickListener(v->run.run());return b;}
    private View header(){
        LinearLayout header=row();header.setTag("home-header");header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(3),0,dp(3),0);
        ImageView badge=new ImageView(getContext());badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        badge.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View view,Outline outline){outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),dp(14));}});
        badge.setClipToOutline(true);
        try(java.io.InputStream icon=getContext().getAssets().open("app-icon.png")){badge.setImageBitmap(BitmapFactory.decodeStream(icon));}catch(java.io.IOException ignored){badge.setBackgroundColor(teal);}LayoutParams bp=new LayoutParams(dp(46),dp(46));bp.rightMargin=dp(14);header.addView(badge,bp);
        LinearLayout titles=column();TextView name=label("酷酷影院",28,ink,1);name.setTypeface(null,Typeface.BOLD);titles.addView(name);TextView sub=label("每一天，都有一个好故事",14,muted,1);sub.setPadding(0,dp(8),0,0);sub.setVisibility(View.GONE);titles.addView(sub);LayoutParams tp=new LayoutParams(0,-2,1);tp.rightMargin=dp(20);header.addView(titles,tp);
        if(actions.children()!=null){
            Button kids=action("儿童首页",paper[2],actions.children());kids.setTag("home-children");
            LayoutParams lp=new LayoutParams(dp(columns==2?96:112),dp(Math.max(48,scaledHeight(15,1)+16)));lp.rightMargin=dp(10);header.addView(kids,lp);
        }
        Button[] buttons={action("观看记录",paper[1],actions::history),action("家长管理",paper[0],actions::admin),action("退出影院",night?0xff293652:0xffebece5,actions::exit)};
        for(int i=0;i<buttons.length;i++){buttons[i].setTag("home-action-"+i);LayoutParams lp=new LayoutParams(dp(columns==2?100:120),dp(Math.max(48,scaledHeight(15,1)+16)));if(i>0)lp.leftMargin=dp(10);header.addView(buttons[i],lp);}
        return header;
    }
    private void section(LinearLayout content,String title,String detail){
        LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(dp(3),dp(shortWall?5:12),dp(3),dp(shortWall?5:12));TextView h=label(title,shortWall?18:22,ink,1);h.setTypeface(null,Typeface.BOLD);line.addView(h,new LayoutParams(0,-2,1));TextView hint=label(detail,13,muted,1);hint.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);line.addView(hint,new LayoutParams(0,-2,1));content.addView(line,new LayoutParams(-1,-2));
    }
    static String displayTitle(JSONObject group){
        String alias=group.optString("coverTitle");
        return alias.isEmpty()?group.optString("title"):alias;
    }
    private int coverCaptionHeight(){return shortWall?Math.max(60,scaledHeight(18,1)+scaledHeight(14,1)+10):Math.max(78,scaledHeight(18,1)+scaledHeight(14,1)+28);}
    private View seriesCard(JSONObject group,int index)throws Exception {
        if(group.optBoolean("curated")||group.optBoolean("wide"))return landscapeCard(group,index);
        int color=paper[index%paper.length];FrameLayout card=new FrameLayout(getContext());card.setTag("series-card");card.setBackground(round(color,0));card.setClipToOutline(true);card.setStateListAnimator(null);card.setElevation(0);card.setTranslationZ(0);
        int captionHeight=dp(26+scaledHeight(18,2)+scaledHeight(14,1)+12);
        View image=actions.poster(group);image.setTag("series-poster");image.setClipToOutline(false);FrameLayout.LayoutParams imageParams=new FrameLayout.LayoutParams(-1,-1);imageParams.bottomMargin=captionHeight-dp(24);card.addView(image,imageParams);
        LinearLayout caption=column();caption.setPadding(dp(16),dp(26),dp(16),dp(12));caption.setTag("series-caption");caption.setBackground(new WaveSurface(color,index));
        TextView title=label(group.optString("title"),18,ink,2);title.setTag("series-title");title.setGravity(Gravity.CENTER);title.setTypeface(null,Typeface.BOLD);caption.addView(title,new LayoutParams(-1,dp(scaledHeight(18,2))));
        TextView meta=label(group.optInt("seasonCount",1)+" 季  ·  "+group.optInt("count")+" 集",14,accents[index%accents.length],1);meta.setGravity(Gravity.CENTER);meta.setTag("series-meta");caption.addView(meta,new LayoutParams(-1,dp(scaledHeight(14,1))));card.addView(caption,new FrameLayout.LayoutParams(-1,captionHeight,Gravity.BOTTOM));
        int ordinal=actions.fixedNumbers()?group.optInt("storyNumber",index+1):index+1;
        if(actions.showNumbers())StoryNumberBadge.add(card,ordinal);
        String key=group.getString("key");card.setContentDescription((actions.showNumbers()?"第 "+ordinal+" 个，":"")+group.optString("title")+"，"+meta.getText()+"，确认选择季和剧集");card.setOnClickListener(v->actions.series(key));return card;
    }
    /** Reserve a full 16:9 panel for the artwork. The number lives beside the text. */
    private View landscapeCard(JSONObject group,int index)throws Exception{
        int ordinal=actions.fixedNumbers()?group.optInt("storyNumber",index+1):index+1;
        FrameLayout card=new FrameLayout(getContext());card.setTag("series-card");
        card.setBackground(round(paper[index%paper.length],0));card.setClipToOutline(true);
        int height=dp(coverCaptionHeight());
        View image=actions.poster(group);image.setTag("series-poster");
        FrameLayout.LayoutParams photo=new FrameLayout.LayoutParams(-1,-1);
        photo.bottomMargin=height;card.addView(image,photo);
        LinearLayout caption=row();caption.setGravity(Gravity.CENTER_VERTICAL);caption.setTag("series-caption");
        caption.setPadding(dp(14),0,dp(12),0);
        if(actions.showNumbers()){
            int digits=String.valueOf(ordinal).length();
            LayoutParams badge=new LayoutParams(dp(Math.max(41,18+digits*12)),dp(46));
            badge.rightMargin=dp(10);caption.addView(new StoryNumberBadge(getContext(),ordinal),badge);
        }
        LinearLayout words=column();words.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=label(displayTitle(group),18,ink,1);title.setTypeface(null,Typeface.BOLD);title.setTag("series-title");
        title.setAutoSizeTextTypeUniformWithConfiguration(14,18,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        words.addView(title,new LayoutParams(-1,dp(scaledHeight(18,1))));
        TextView stats=label(group.optInt("seasonCount",1)+" 季  ·  "+group.optInt("count")+" 集",14,muted,1);
        stats.setTag("series-meta");stats.setPadding(0,dp(3),0,0);words.addView(stats,new LayoutParams(-1,dp(scaledHeight(14,1)+3)));
        caption.addView(words,new LayoutParams(0,-1,1));
        card.addView(caption,new FrameLayout.LayoutParams(-1,height,Gravity.BOTTOM));
        card.setContentDescription((actions.showNumbers()?"第 "+ordinal+" 个，":"")+displayTitle(group)+"，"+stats.getText()+"，确认选择季和剧集");
        card.setOnClickListener(v->actions.series(group.optString("key")));return card;
    }
    /** Crisp scalable wave, drawn over the poster instead of a rectangular color band. */
    final class WaveSurface extends android.graphics.drawable.Drawable {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);private final Path path=new Path();private final int variant;
        WaveSurface(int color,int variant){paint.setColor(color);this.variant=variant%2;}
        @Override public void draw(Canvas canvas){Rect b=getBounds();float w=b.width(),h=b.height(),a=dp(24);path.reset();path.moveTo(0,a*.58f);
            if(variant==0){path.cubicTo(w*.20f,-a*.12f,w*.37f,a*.18f,w*.55f,a*.47f);path.cubicTo(w*.73f,a*.83f,w*.87f,a*.79f,w,a*.33f);}
            else{path.cubicTo(w*.20f,a*.88f,w*.38f,a*.69f,w*.56f,a*.35f);path.cubicTo(w*.75f,-a*.08f,w*.89f,a*.18f,w,a*.56f);}
            path.lineTo(w,h);path.lineTo(0,h);path.close();canvas.save();canvas.translate(b.left,b.top);canvas.drawPath(path,paint);canvas.restore();}
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    private View resumeCard(JSONObject point)throws Exception{
        if(shortWall){
            LinearLayout bar=row();bar.setTag("recent-card");bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(dp(6),dp(6),dp(10),dp(6));focusable(bar,night?0xff25324a:0xfffcfaf2);
            View photo=actions.still(point.optString("itemId"));
            if(photo!=null){LayoutParams p=new LayoutParams(dp(96),-1);p.rightMargin=dp(12);bar.addView(photo,p);}
            LinearLayout words=column();words.setGravity(Gravity.CENTER_VERTICAL);
            String label=point.optBoolean("completed")?"再看一次":"接着看";
            TextView heading=label("▶  "+label+"  ·  "+point.optString("series"),15,teal,1);
            heading.setTypeface(null,Typeface.BOLD);words.addView(heading,new LayoutParams(-1,-2));
            TextView episode=label(cleanTitle(point.optString("title")),14,ink,1);
            episode.setTag("recent-title");words.addView(episode,new LayoutParams(-1,-2));
            bar.addView(words,new LayoutParams(0,-1,1));bar.setOnClickListener(v->actions.play(point.optString("itemId")));return bar;
        }
        LinearLayout card=row();card.setTag("recent-card");card.setGravity(Gravity.CENTER_VERTICAL);card.setPadding(dp(8),dp(8),dp(12),dp(8));focusable(card,night?0xff25324a:0xfffcfaf2);
        FrameLayout still=new FrameLayout(getContext());still.setBackground(round(paper[0],0));still.setClipToOutline(true);View image=actions.still(point.optString("itemId"));if(image==null)image=new StoryArt(getContext(),0);still.addView(image,new FrameLayout.LayoutParams(-1,-1));
        ProgressBar progress=new ProgressBar(getContext(),null,android.R.attr.progressBarStyleHorizontal);progress.setMax(1000);long duration=point.optLong("durationMs");progress.setProgress(point.optBoolean("completed")?1000:duration>0?(int)Math.min(1000,point.optLong("positionMs")*1000/duration):0);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(night?0xffffc454:0xff70a568));FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(-1,dp(5),Gravity.BOTTOM);pp.setMargins(dp(8),0,dp(8),dp(8));still.addView(progress,pp);LayoutParams ip=new LayoutParams(dp(columns==2?128:compact?176:224),-1);ip.rightMargin=dp(14);card.addView(still,ip);
        LinearLayout words=column();words.setGravity(Gravity.CENTER_VERTICAL);TextView heading=label("接着上次的故事",18,ink,1);heading.setTypeface(null,Typeface.BOLD);words.addView(heading,new LayoutParams(-1,-2));TextView series=label(point.optString("series"),14,muted,1);series.setPadding(0,dp(7),0,dp(3));words.addView(series,new LayoutParams(-1,-2));TextView title=label(cleanTitle(point.optString("title")),15,ink,1);title.setTag("recent-title");words.addView(title,new LayoutParams(-1,-2));TextView go=label(point.optBoolean("completed")?"▶ 再看一次":"▶ 继续观看",14,night?0xff111a2e:Color.WHITE,1);go.setGravity(Gravity.CENTER);go.setTag("recent-progress");go.setBackground(round(night?0xffffc454:0xff2e654e,0));go.setPadding(dp(14),dp(7),dp(14),dp(7));LayoutParams gp=new LayoutParams(-2,-2);gp.topMargin=dp(10);words.addView(go,gp);card.addView(words,new LayoutParams(0,-1,1));card.setContentDescription("接着上次的故事，"+point.optString("series")+"，"+point.optString("title"));card.setOnClickListener(v->actions.play(point.optString("itemId")));return card;
    }
    void focusInitial(){if(initialFocus!=null)initialFocus.requestFocus();}
    static String cleanTitle(String name){return name.replaceAll("(?i)\\.(?:mp4|mkv|avi|webm|mov|m4v|ts|m2ts|wmv|flv|mpg|mpeg)$","").replaceAll("[【\\[][^】\\]]*(?:加微|资源群|资源分享|进教育)[^】\\]]*[】\\]]","").trim();}
    private static String timecode(long ms){long seconds=Math.max(0,ms/1000);return String.format(java.util.Locale.US,"%02d:%02d",seconds/60,seconds%60);}
    static final class StoryArt extends View {
        private final int variant;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        StoryArt(Context context,int variant){super(context);this.variant=variant;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private void oval(Canvas c,int color,float l,float t,float r,float b){paint.setColor(color);c.drawOval(l,t,r,b,paint);}
        @Override protected void onDraw(Canvas c){
            c.save();
            int[] skies={0xffd4e9e1,0xffffe4c0,0xffe5dff3,0xffd7ecf5};int[] coats={0xff70af9e,0xffe9a35f,0xffa092c8,0xff71acc7};
            c.drawColor(skies[Math.floorMod(variant,4)]);
            float scale=Math.min(getWidth()/240f,getHeight()/180f);c.translate((getWidth()-240*scale)/2,(getHeight()-180*scale)/2);c.scale(scale,scale);
            oval(c,0x90ffffff,15,20,67,40);oval(c,0x90ffffff,37,12,61,38);oval(c,0x90ffffff,170,37,230,54);
            oval(c,0xffffd779,188,14,209,35);
            oval(c,0x50ffffff,-35,133,160,220);oval(c,0x80ffffff,100,122,290,230);
            int coat=coats[Math.floorMod(variant,4)];oval(c,coat,74,59,98,98);oval(c,coat,142,59,166,98);oval(c,coat,72,72,168,169);
            oval(c,0xfffffaf0,89,100,151,153);oval(c,0xff355b58,101,112,107,120);oval(c,0xff355b58,133,112,139,120);
            oval(c,0xffefb1a3,93,124,105,131);oval(c,0xffefb1a3,135,124,147,131);
            paint.setColor(0xff355b58);paint.setStrokeWidth(2.2f);paint.setStyle(Paint.Style.STROKE);c.drawArc(112,120,128,135,15,150,false,paint);paint.setStyle(Paint.Style.FILL);
            c.restore();
        }
    }
    private static final class PlayBadge extends View {
        final int color,paper;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        PlayBadge(Context c,int color,int paper){super(c);this.color=color;this.paper=paper;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){float w=getWidth(),h=getHeight();paint.setColor(paper);canvas.drawRoundRect(0,0,w,h,w*.3f,w*.3f,paint);paint.setColor(color);Path p=new Path();p.moveTo(w*.40f,h*.27f);p.lineTo(w*.73f,h*.5f);p.lineTo(w*.40f,h*.73f);p.close();canvas.drawPath(p,paint);}
    }
}
