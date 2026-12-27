package cn.family.cinema;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;

/** The shelf selector stays in place while the grid loads on a background worker. */
final class TvKidsView extends LinearLayout {
    interface Actions {
        void select(String shelf);
        void play(JSONObject card);
        void save(String id);
        void art(ImageView image,JSONObject card);
        default void preview(ImageView image,String id){}
        void read(JSONObject card,int index);
        void leave();
        void all();
        void admin();
        void history();
        void exit();
    }
    static final String[] KEYS={"picks","resume","favorites","later","tonight","bedtime","new"};
    static final String[] TITLES={"今天看什么","接着看","我喜欢","下次再看","今晚片单","睡前故事","新朋友"};
    private static final String[] EMPTY={"暂无合适的短片，可以去全部动画看看","还没有看到一半的故事","长按确认键，把喜欢的故事放在这里",
        "长按确认键，把故事留到下次","家长可以用手机安排今晚的故事","家长可以在手机上添加睡前故事","新加入的故事会出现在这里"};
    final TextView statusView,networkView,macView;
    private final Actions actions;
    private final int ink,muted,surface,accent;
    private int selected;
    private final TextView[] categories=new TextView[KEYS.length];
    private final int[] positions=new int[KEYS.length];
    private final TextView[] tools=new TextView[4];
    private TvScrollGrid grid;
    private boolean loading=true,enterWhenReady=true;
    private final TextView instructions;
    private final boolean night;
    private final FrameLayout content;
    private final TextView hint;
    private final float scale;
    private final boolean compact;
    private int px(float size){return Math.round(size*getResources().getDisplayMetrics().density);}
    private LinearLayout row(){
        LinearLayout view=new LinearLayout(getContext());view.setGravity(Gravity.CENTER_VERTICAL);view.setBaselineAligned(false);return view;
    }
    private GradientDrawable pill(int color,int radius,boolean focus){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(px(radius));d.setStroke(px(3),focus?0xffffb63a:Color.TRANSPARENT);return d;
    }
    private TextView label(String text,int size,int color){
        TextView v=new TextView(getContext());v.setText(text);v.setTextSize(size);v.setTextColor(color);v.setMaxLines(1);
        v.setIncludeFontPadding(false);v.setEllipsize(TextUtils.TruncateAt.END);v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    private TextView chip(String title,boolean on,Runnable click){
        TextView v=label(title,compact?14:16,on?(night?0xff17253b:Color.WHITE):ink);v.setGravity(Gravity.CENTER);
        v.setTypeface(null,Typeface.BOLD);v.setFocusable(true);v.setId(View.generateViewId());
        v.setBackground(pill(on?accent:surface,16,false));v.setOnFocusChangeListener((a,f)->a.setBackground(pill(on?accent:surface,16,f)));
        v.setOnClickListener(a->click.run());v.setPadding(px(4),0,px(4),0);v.setContentDescription(title);return v;
    }
    TvKidsView(Context context,boolean dark,String shelf,boolean quiet,String version,Actions actions){
        super(context);this.actions=actions;this.night=dark;
        scale=Math.max(1,getResources().getConfiguration().fontScale);
        compact=getResources().getConfiguration().screenHeightDp<620;
        selected=Math.max(0,java.util.Arrays.asList(KEYS).indexOf(shelf));
        ink=dark?0xfff6f2e8:0xff163e34;muted=dark?0xffc0ccdf:0xff516b60;
        accent=dark?0xffffd47c:0xff22664c;surface=dark?0xff293652:0xffe0ebdf;
        setOrientation(VERTICAL);setTag("kids-home");setBackgroundColor(dark?0xff111a2e:0xfff5f2e9);
        setPadding(px(30),px(compact?12:24),px(30),px(compact?10:14));
        LinearLayout header=row();
        ImageView brand=new ImageView(context);brand.setScaleType(ImageView.ScaleType.FIT_CENTER);brand.setBackground(pill(surface,12,false));brand.setClipToOutline(true);
        try(java.io.InputStream in=context.getAssets().open("app-icon.png")){brand.setImageBitmap(BitmapFactory.decodeStream(in));}catch(Exception ignored){}
        header.addView(brand,new LayoutParams(px(46),px(46)));
        TextView title=label("酷酷影院",compact?22:26,ink);title.setTypeface(null,Typeface.BOLD);title.setPadding(px(12),0,0,0);
        header.addView(title,new LayoutParams(0,-2,1));
        String[] names={"全部动画","观看记录","家长管理","退出影院"};
        Runnable[] handlers={actions::all,actions::history,actions::admin,actions::exit};
        for(int i=0;i<names.length;i++){
            LayoutParams lp=new LayoutParams(px((compact?92:110)*scale),px((compact?40:44)*scale));lp.leftMargin=px(8);
            TextView b=chip(names[i],false,handlers[i]);b.setTag("kids-action-"+i);tools[i]=b;header.addView(b,lp);
        }
        addView(header,new LayoutParams(-1,-2));
        LinearLayout greeting=row();greeting.setPadding(px(2),px(compact?6:22),px(2),px(compact?6:10));
        TextView prompt=label(quiet?"晚安，来听个安静的故事":"选一个喜欢的故事吧",compact?21:27,ink);prompt.setTypeface(null,Typeface.BOLD);
        greeting.addView(prompt,new LayoutParams(0,-2,1));
        statusView=label("",14,muted);statusView.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        greeting.addView(statusView,new LayoutParams(0,-2,1.15f));addView(greeting);
        LinearLayout tabs=row();tabs.setTag("kids-tabs");
        for(int i=0;i<KEYS.length;i++){
            int index=i;TextView b=chip(TITLES[i],selected==i,()->{
                if(selected!=index){categories[index].requestFocus();activate(index);}
                enterCards();
            });
            categories[index]=b;
            b.setOnFocusChangeListener((v,has)->{
                if(has)activate(index);
                else enterWhenReady=false;
                paintTab(index);
            });
            b.setOnKeyListener((v,code,event)->{
                if(code==KeyEvent.KEYCODE_DPAD_DOWN){
                    if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)enterCards();
                    return true;
                }
                if(code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_DPAD_RIGHT){
                    int next=index+(code==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1);
                    if(event.getAction()==KeyEvent.ACTION_DOWN&&next>=0&&next<categories.length)categories[next].requestFocus();
                    return true;
                }
                return false;
            });
            if(getResources().getConfiguration().screenWidthDp>=1000&&scale<=1.15f){
                Mark icon=new Mark(index,b.getCurrentTextColor());icon.setBounds(0,0,px(19),px(19));b.setCompoundDrawables(icon,null,null,null);b.setCompoundDrawablePadding(px(4));b.setPadding(px(12),0,px(12),0);
            }
            b.setTag("kids-tab-"+KEYS[i]);paintTab(i);
            LayoutParams lp=new LayoutParams(0,px((compact?40:44)*scale),i==0?1.38f:1f);
            if(i!=0)lp.leftMargin=px(7);tabs.addView(b,lp);
        }
        addView(tabs,new LayoutParams(-1,-2));
        content=new FrameLayout(context);LayoutParams body=new LayoutParams(-1,0,1);body.topMargin=px(compact?10:14);body.bottomMargin=px(compact?6:8);addView(content,body);
        hint=label("正在整理故事…",18,muted);hint.setGravity(Gravity.CENTER);hint.setMaxLines(3);hint.setBackground(pill(surface,20,false));
        content.addView(hint,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout bottom=row();
        instructions=label("左右换分类    向下选故事    长按确认收藏",12,muted);
        bottom.addView(instructions,new LayoutParams(0,-2,2.4f));
        networkView=label("",12,muted);macView=label("",12,muted);
        bottom.addView(networkView,new LayoutParams(0,-2,1));bottom.addView(macView,new LayoutParams(0,-2,1.3f));
        bottom.addView(label(version.replace("酷酷影院 ",""),12,muted));addView(bottom);
        updateTargets();
        categories[selected].requestFocus();
    }
    private void updateTargets(){
        int id=categories[selected].getId();
        for(TextView tool:tools)tool.setNextFocusDownId(id);
        for(TextView b:categories)b.setNextFocusUpId(tools[0].getId());
    }
    private void paintTab(int index){
        TextView b=categories[index];
        boolean on=selected==index,focused=b.hasFocus();
        int text=focused?0xff212f35:on?(night?0xff17253b:Color.WHITE):ink;
        int fill=focused?0xffffcd67:on?accent:surface;
        b.setSelected(on);b.setTextColor(text);
        GradientDrawable d=pill(fill,16,false);
        if(focused)d.setStroke(px(3),night?0xfffff2c5:0xff7b4c12);
        b.setBackground(d);
        android.graphics.drawable.Drawable symbol=b.getCompoundDrawables()[0];
        if(symbol instanceof Mark)((Mark)symbol).tint(text);
    }
    String shelf(){return KEYS[selected];}
    boolean onCategory(){return categories[selected].hasFocus();}
    void stayOnCategory(){enterWhenReady=false;categories[selected].requestFocus();}
    private void activate(int index){
        if(index==selected)return;
        int previous=selected;
        if(grid!=null)positions[previous]=Math.max(0,grid.getSelectedItemPosition());
        selected=index;enterWhenReady=false;loading=true;
        paintTab(previous);paintTab(index);updateTargets();actions.leave();
        if(grid!=null){content.removeView(grid);grid=null;}
        hint.setText("正在整理故事…");hint.setVisibility(VISIBLE);
        instructions.setText("左右换分类    向下选故事    长按确认收藏");
        actions.select(KEYS[index]);
    }
    private void enterCards(){
        if(grid==null){enterWhenReady=loading;return;}
        enterWhenReady=false;
        int target=Math.min(positions[selected],grid.getCount()-1);
        grid.requestFocus();grid.setSelection(target);
    }
    void show(JSONArray values,int index,String message){
        if(grid!=null){content.removeView(grid);grid=null;}
        loading=false;
        if(values.length()==0){
            enterWhenReady=false;
            hint.setText(message.isEmpty()?EMPTY[selected]:message);hint.setVisibility(VISIBLE);
            return;
        }
        hint.setVisibility(GONE);
        final boolean takeFocus=enterWhenReady&&(onCategory()||!hasFocus());
        enterWhenReady=false;
        if(index>=0)positions[selected]=index;
        positions[selected]=Math.max(0,Math.min(positions[selected],values.length()-1));
        final boolean featured=values.length()<=3;
        int columns=featured||compact||getResources().getConfiguration().screenWidthDp<1150?3:4;
        int width=Math.max(px(180),(content.getWidth()-px(6)-px(12)*(columns-1))/columns);
        int height=featured?Math.max(px(158*scale),content.getHeight()-px(6)):
                Math.min(Math.round(width*9f/16)+px(62*scale),Math.max(px(132*scale),content.getHeight()-px(6)));
        grid=new TvScrollGrid(getContext(),values.length(),columns,height,!featured,new TvScrollGrid.Cells(){
            public View create(int i)throws Exception{return card(values.getJSONObject(i),i,featured,height,width);}
            public void activate(int i){actions.play(values.optJSONObject(i));}
            public void selected(int i,View v){
                positions[selected]=i;
                instructions.setText("确认播放    长按确认收藏    向上返回分类");
                actions.read(values.optJSONObject(i),i);
            }
            public void stop(){
                instructions.setText("左右换分类    向下选故事    长按确认收藏");
                actions.leave();
            }
        });
        final TvScrollGrid attached=grid;
        grid.useStrongFocus();grid.setTag("kids-grid");grid.setId(View.generateViewId());
        grid.setNextFocusUpId(categories[selected].getId());
        grid.setOnFocusChangeListener((v,focused)->instructions.setText(focused?"确认播放    长按确认收藏    向上返回分类":"左右换分类    向下选故事    长按确认收藏"));
        grid.setOnItemLongClickListener((p,v,i,id)->{actions.save(values.optJSONObject(i).optString("id"));return true;});
        grid.setOnKeyListener((v,k,event)->{
            if(k==KeyEvent.KEYCODE_DPAD_UP&&attached.getSelectedItemPosition()<columns){
                if(event.getAction()==KeyEvent.ACTION_DOWN)categories[selected].requestFocus();
                return true;
            }
            if(k!=KeyEvent.KEYCODE_MENU&&k!=KeyEvent.KEYCODE_BOOKMARK)return false;
            JSONObject c=values.optJSONObject(attached.getSelectedItemPosition());
            if(c!=null&&event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)actions.save(c.optString("id"));
            return true;
        });
        content.addView(grid,new FrameLayout.LayoutParams(-1,-1));
        grid.setSelection(positions[selected]);
        if(takeFocus)enterCards();
    }
    private static final class Mark extends android.graphics.drawable.Drawable {
        private final int kind;private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        Mark(int k,int color){kind=k;pen.setColor(color);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1.9f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);}
        void tint(int color){pen.setColor(color);invalidateSelf();}
        public void setAlpha(int a){pen.setAlpha(a);}
        public void setColorFilter(ColorFilter f){pen.setColorFilter(f);}
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        public void draw(Canvas c){
            Rect r=getBounds();c.save();c.translate(r.left,r.top);c.scale(r.width()/24f,r.height()/24f);Path p=new Path();
            switch(kind){
                case 0: c.drawRoundRect(3,9,21,21,2,2,pen);c.drawLine(3,13,21,13,pen);c.drawLine(12,9,12,21,pen);
                    p.moveTo(12,9);p.cubicTo(0,9,5,-4,12,9);p.cubicTo(19,-4,24,9,12,9);break;
                case 1: c.drawCircle(12,12,9,pen);p.moveTo(10,8);p.lineTo(16,12);p.lineTo(10,16);p.close();break;
                case 2: p.moveTo(12,21);p.cubicTo(8,17,2,13,2,8);p.cubicTo(2,2,9,1,12,6);p.cubicTo(16,1,22,2,22,8);p.cubicTo(22,13,16,17,12,21);break;
                case 3: p.moveTo(5,4);p.lineTo(19,4);p.lineTo(19,21);p.lineTo(12,16);p.lineTo(5,21);p.close();break;
                case 4: for(int i=5;i<21;i+=7){c.drawLine(4,i,5,i,pen);c.drawLine(10,i,20,i,pen);}break;
                case 5: p.moveTo(14,3);p.cubicTo(0,3,0,22,13,21);p.quadTo(20,20,21,13);p.cubicTo(15,17,8,9,14,3);break;
                case 6: for(int i=0;i<10;i++){double a=i*Math.PI/5;float s=i%2==0?10:4.8f;float x=(float)(12+s*Math.sin(a)),y=(float)(12-s*Math.cos(a));if(i==0)p.moveTo(x,y);else p.lineTo(x,y);}p.close();break;
            }
            c.drawPath(p,pen);c.restore();
        }
    }
    private static String duration(long ms){
        if(ms<=0)return "";
        return ms<60000?((ms+999)/1000)+" 秒":((ms+59999)/60000)+" 分钟";
    }
    private View card(JSONObject c,int index,boolean featured,int height,int width){
        String title=TvHomeView.cleanTitle(c.optString("title")),series=c.optString("coverTitle");
        if(series.isEmpty())series=c.optString("series");
        if(title.isEmpty())title=c.optString("title");
        int number=c.optInt("number");
        if(number>0){
            String text=title.replaceFirst("(?i)^\\s*(?:S\\d+[ ._-]*E)?0*"+number+"[.、_ -]+\\s*","").replace('_',' ');
            String ep=(c.optInt("seasons")>1?"第 "+c.optInt("season",1)+" 季  ":"")+"第 "+number+" 集";
            title=ep+(text.isEmpty()?"":"  ·  "+text);
        }
        boolean resume=c.optBoolean("resume"),same=series.equals(title)||series.isEmpty();
        String time=duration(c.optLong("remainingMs"));
        if(!time.isEmpty())time=(resume?"还剩 ":"约 ")+time;
        String badge=resume?"接着看":c.optBoolean("completed")?"看过了":"第 "+(index+1)+" 个";
        int[] colors=night?new int[]{0xff213849,0xff3a3348,0xff24334b}:new int[]{0xffe0eee3,0xffffebd2,0xffe4e9f9};
        int fill=colors[index%colors.length];
        LinearLayout box=new LinearLayout(getContext());box.setOrientation(VERTICAL);
        box.setContentDescription((same?"":series+"，")+title+"，"+badge+(time.isEmpty()?"":"，"+time));
        box.setBackground(pill(fill,18,false));box.setClipToOutline(true);
        FrameLayout art=new FrameLayout(getContext());
        ImageView picture=new ImageView(getContext());picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(new StoryLandscape(getContext(),index,night),new FrameLayout.LayoutParams(-1,-1));
        art.addView(picture,new FrameLayout.LayoutParams(-1,-1));
        actions.art(picture,c);
        // Preserve the first cover in each series. Give the other episodes a distinct image when possible.
        if(c.optBoolean("episodeStill")){
            ImageView still=new ImageView(getContext());still.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.addView(still,new FrameLayout.LayoutParams(-1,-1));actions.preview(still,c.optString("id"));
        }
        int ideal=Math.round(width*9f/16),available=height-ideal;
        boolean large=featured&&available>=px(116*scale);
        boolean synopsis=large&&available>=px(175*scale)&&!c.optString("summary").isEmpty();
        int artHeight=large?ideal:Math.min(ideal,height-px(62*scale));
        box.addView(art,new LayoutParams(-1,Math.max(px(48),artHeight)));
        if(resume&&c.optLong("positionMs")>0&&c.optLong("remainingMs")>0){
            long position=c.optLong("positionMs");
            FrameLayout rail=new FrameLayout(getContext());rail.setBackgroundColor(night?0xff53617b:0xffb7ccc6);
            View bar=new View(getContext());bar.setBackgroundColor(accent);
            rail.addView(bar,new FrameLayout.LayoutParams(Math.max(px(3),(int)(width*(double)position/(position+c.optLong("remainingMs")))),-1));
            box.addView(rail,new LayoutParams(-1,px(4)));
        }
        LinearLayout copy=new LinearLayout(getContext());copy.setOrientation(VERTICAL);copy.setGravity(Gravity.CENTER_VERTICAL);
        int inset=px(large?21:13);copy.setPadding(inset,0,inset,0);
        box.addView(copy,new LayoutParams(-1,0,1));
        LinearLayout header=row();
        TextView name=label(large?badge:(same?badge:series),large?14:13,large?(night?0xff222b3e:Color.WHITE):muted);
        name.setTypeface(null,Typeface.BOLD);
        if(large){
            name.setBackground(pill(accent,13,false));name.setGravity(Gravity.CENTER);
            name.setPadding(px(12),0,px(12),0);header.addView(name,new LayoutParams(-2,px(30*scale)));
        }else header.addView(name,new LayoutParams(0,-2,1));
        TextView length=label(time,large?15:13,muted);length.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        length.setPadding(px(6),0,0,0);header.addView(length,large?new LayoutParams(0,-2,1):new LayoutParams(-2,-2));
        copy.addView(header,new LayoutParams(-1,-2));
        TextView main=label(large&&!same?series:title,large?23:16,ink);
        main.setTag("kids-title");main.setTypeface(null,Typeface.BOLD);main.setPadding(0,px(large?12:3),0,0);copy.addView(main,new LayoutParams(-1,-2));
        if(large&&!same){
            TextView sub=label(title,17,ink);sub.setPadding(0,px(5),0,0);copy.addView(sub,new LayoutParams(-1,-2));
        }
        if(synopsis){
            TextView description=label(c.optString("summary"),15,muted);description.setMaxLines(2);
            description.setTag("kids-summary");description.setPadding(0,px(13),0,0);description.setLineSpacing(px(3),1);
            copy.addView(description,new LayoutParams(-1,-2));
        }
        return box;
    }
}
