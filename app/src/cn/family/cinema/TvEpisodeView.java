package cn.family.cinema;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** A/C episode browser: continuous recycled grid, bounded season strip, identical day/night geometry. */
final class TvEpisodeView extends LinearLayout {
    interface Actions {
        default void save(String id){}
        default JSONObject point(String id)throws Exception{return null;}
        default boolean showNumbers(){return false;}
        default boolean fixedNumbers(){return false;}
        void back();void season(int number);void selected(int index);void play(String id);
        void artwork(ImageView image,String id);void focusPreview(String id,FrameLayout image);void stopPreview();
    }
    private final Actions actions;private final boolean night;private final int ink,muted,surface,accent;private final float fontScale;
    final TextView statusView;private TvScrollGrid grid;
    TvEpisodeView(Context context,JSONObject group,JSONArray episodes,int selectedSeason,int initialIndex,boolean night,String version,Actions actions)throws Exception{
        super(context);this.actions=actions;this.night=night;ink=night?0xfff5f0e6:0xff173f35;muted=night?0xffaebbd0:0xff62776b;surface=night?0xff293652:0xffe5ead9;accent=0xffffc454;fontScale=Math.max(1,getResources().getConfiguration().fontScale);
        setOrientation(VERTICAL);setTag("episode-page");setPadding(dp(32),dp(22),dp(32),dp(16));setBackgroundColor(night?0xff111a2e:0xfff5f2e9);
        LinearLayout top=row();top.setTag("episode-header");top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(dp(3),0,dp(3),0);ImageView logo=new ImageView(context);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setBackground(round(surface,0,12));logo.setClipToOutline(true);try(java.io.InputStream in=context.getAssets().open("app-icon.png")){logo.setImageBitmap(BitmapFactory.decodeStream(in));}catch(Exception ignored){}top.addView(logo,new LayoutParams(dp(46),dp(46)));
        TextView brand=text("酷酷影院",28,ink,1);brand.setTag("episode-brand");brand.setGravity(Gravity.CENTER_VERTICAL);brand.setTypeface(null,Typeface.BOLD);brand.setPadding(dp(14),0,0,0);top.addView(brand,new LayoutParams(-2,dp(Math.round(48*fontScale))));top.addView(new View(context),new LayoutParams(0,1,1));Button back=button("← 返回片库",false,actions::back);back.setTag("episode-back");top.addView(back,new LayoutParams(dp(150),dp(Math.round(48*fontScale))));addView(top,new LayoutParams(-1,-2));
        LinearLayout heading=row();heading.setGravity(Gravity.CENTER_VERTICAL);heading.setPadding(dp(3),dp(12),dp(3),dp(8));LinearLayout titles=column();TextView title=text(TvHomeView.displayTitle(group),28,ink,1);title.setTypeface(null,Typeface.BOLD);title.setTag("episode-series-title");titles.addView(title,new LayoutParams(-1,-2));
        TextView totals=text("片单共 "+group.optInt("seasonCount",1)+" 季 · "+group.optInt("count",group.getJSONArray("episodes").length())+" 集",16,muted,1);if((group.optBoolean("curated")||group.has("matchStatus"))&&!group.optString("summary").isEmpty())totals.append("     "+group.optString("summary"));
        totals.setTag("episode-total");totals.setPadding(0,dp(4),0,0);titles.addView(totals,new LayoutParams(-1,-2));heading.addView(titles,new LayoutParams(0,-2,1));
        statusView=text("",13,muted,2);statusView.setTag("episode-status");statusView.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);statusView.setPadding(dp(20),0,0,0);heading.addView(statusView,new LayoutParams(dp(310),-2));addView(heading,new LayoutParams(-1,-2));
        JSONArray seasons=group.optJSONArray("seasons");if(seasons==null||seasons.length()==0){seasons=new JSONArray().put(new JSONObject().put("number",selectedSeason).put("count",episodes.length()));}
        int selectedIndex=0;for(int i=0;i<seasons.length();i++)if(seasons.getJSONObject(i).optInt("number")==selectedSeason)selectedIndex=i;
        HorizontalScrollView strip=new HorizontalScrollView(context);strip.setTag("episode-seasons");strip.setPadding(dp(3),0,dp(3),0);strip.setHorizontalScrollBarEnabled(false);strip.setFillViewport(false);LinearLayout chips=row();chips.setGravity(Gravity.CENTER_VERTICAL);strip.addView(chips,new FrameLayout.LayoutParams(-2,-1));int start=selectedIndex/7*7,end=Math.min(seasons.length(),start+7);
        if(start>0){int number=seasons.getJSONObject(start-1).getInt("number");chips.addView(button("← 更多季",false,()->actions.season(number)),chipParams());}
        Button selectedChip=null;for(int i=start;i<end;i++){JSONObject season=seasons.getJSONObject(i);int number=season.getInt("number");Button chip=button("第"+number+"季 · "+season.optInt("count")+"集",number==selectedSeason,()->actions.season(number));chip.setTag("season-"+number);chips.addView(chip,chipParams());if(number==selectedSeason)selectedChip=chip;}
        if(end<seasons.length()){int number=seasons.getJSONObject(end).getInt("number");chips.addView(button("更多季 →",false,()->actions.season(number)),chipParams());}
        LayoutParams stripParams=new LayoutParams(-1,dp(Math.round(42*fontScale)));stripParams.topMargin=dp(6);stripParams.bottomMargin=dp(8);addView(strip,stripParams);final Button activeChip=selectedChip;if(activeChip!=null)strip.post(()->strip.smoothScrollTo(Math.max(0,activeChip.getLeft()-dp(20)),0));
        LinearLayout countRow=row();countRow.setTag("episode-range-row");countRow.setPadding(dp(3),0,dp(3),0);countRow.setGravity(Gravity.CENTER_VERTICAL);TextView seasonHeading=text("第 "+selectedSeason+" 季 · 共 "+episodes.length()+" 集",18,ink,1);seasonHeading.setTag("episode-season-count");seasonHeading.setTypeface(null,Typeface.BOLD);countRow.addView(seasonHeading,new LayoutParams(0,-2,1));TextView range=text("上下滚动选集",14,muted,1);range.setTag("episode-range");countRow.addView(range,new LayoutParams(-2,-2));LayoutParams countParams=new LayoutParams(-1,-2);countParams.bottomMargin=dp(6);addView(countRow,countParams);
        // Read only visible cards as the grid binds them, even in a season of 10,000 items.
        grid=new TvScrollGrid(context,episodes.length(),3,dp(Math.round(150*fontScale)),true,new TvScrollGrid.Cells(){
            public View create(int index)throws Exception{JSONObject ep=episodes.getJSONObject(index);return card(ep,actions.point(ep.optString("id")),actions.fixedNumbers()?ep.optInt("storyNumber",index+1):index+1);}
            public void activate(int index){actions.play(episodes.optJSONObject(index).optString("id"));}
            public void selected(int index,View cell){actions.selected(index);range.setText("第 "+(index+1)+" / "+episodes.length()+" 项 · 上下滚动");FrameLayout art=cell.findViewWithTag("episode-art");if(art!=null)actions.focusPreview(episodes.optJSONObject(index).optString("id"),art);}
            public void stop(){actions.stopPreview();}
        });grid.setTag("episode-scroll");
        grid.setOnItemLongClickListener((p,v,i,id)->{actions.stopPreview();actions.save(episodes.optJSONObject(i).optString("id"));return true;});
        grid.setOnKeyListener((v,k,event)->{
            if(k!=KeyEvent.KEYCODE_MENU&&k!=KeyEvent.KEYCODE_BOOKMARK)return false;
            JSONObject c=episodes.optJSONObject(grid.getSelectedItemPosition());
            if(c!=null&&event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0){actions.stopPreview();actions.save(c.optString("id"));}
            return true;
        });
        addView(grid,new LayoutParams(-1,0,1));grid.setSelection(Math.max(0,Math.min(initialIndex,episodes.length()-1)));
        LinearLayout bottom=row();bottom.setTag("episode-footer");bottom.setGravity(Gravity.CENTER_VERTICAL);bottom.setPadding(dp(3),dp(8),dp(3),0);TextView help=text("确认播放 · 长按确认或菜单键收藏、留到下次",12,muted,1);bottom.addView(help,new LayoutParams(0,-2,1));
        TextView build=text(version.replace("酷酷影院 ",""),11,muted,1);build.setPadding(dp(18),0,0,0);bottom.addView(build,new LayoutParams(-2,-2));addView(bottom,new LayoutParams(-1,-2));
    }
    private FrameLayout card(JSONObject episode,JSONObject point,int ordinal)throws Exception{
        String id=episode.getString("id");FrameLayout card=new FrameLayout(getContext());card.setTag("episode-card");card.setBackground(round(surface,0,18));card.setClipToOutline(true);
        FrameLayout art=new FrameLayout(getContext());art.setTag("episode-art");art.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);card.addView(art,new FrameLayout.LayoutParams(-1,-1));ImageView image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.CENTER_CROP);art.addView(image,new FrameLayout.LayoutParams(-1,-1));actions.artwork(image,id);
        View shade=new View(getContext());shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00081413,0x44081413,0xeb081413}));FrameLayout.LayoutParams shadeParams=new FrameLayout.LayoutParams(-1,dp(125),Gravity.BOTTOM);card.addView(shade,shadeParams);
        String title=TvHomeView.cleanTitle(episode.optString("title"));int number=episode.optInt("number");if(number>0)title=title.replaceFirst("^\\s*0*"+number+"[.、_ -]+\\s*","");String label=(number>0?"第 "+number+" 集":"")+(title.isEmpty()?"":(number>0?" · ":"")+title);if(point!=null)label+="\n"+(point.optBoolean("completed")?"已看完":"接着上次看");
        Button choice=button(label,false,()->actions.play(id));choice.setTag("episode-choice");choice.setContentDescription(label);choice.setTextSize(17);choice.setSingleLine(false);choice.setMaxLines(3);choice.setTextColor(Color.WHITE);choice.setGravity(Gravity.LEFT|Gravity.BOTTOM);choice.setPadding(dp(15),dp(10),dp(15),dp(12));choice.setShadowLayer(dp(2),0,dp(1),0x99000000);choice.setBackground(round(Color.TRANSPARENT,0,18));choice.setFocusable(false);choice.setClickable(false);card.addView(choice,new FrameLayout.LayoutParams(-1,-1));if(actions.showNumbers()){StoryNumberBadge.add(card,ordinal);card.setContentDescription("第 "+ordinal+" 个，"+label);}return card;
    }
    void focusInitial(){grid.requestFocus();}
    private LayoutParams chipParams(){LayoutParams p=new LayoutParams(-2,-1);p.rightMargin=dp(7);return p;}
    private Button button(String value,boolean selected,Runnable action){Button b=new Button(getContext());b.setId(View.generateViewId());b.setText(value);b.setTextSize(14);b.setAllCaps(false);b.setIncludeFontPadding(false);b.setSingleLine(true);b.setEllipsize(TextUtils.TruncateAt.END);b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(dp(12),dp(5),dp(12),dp(5));b.setStateListAnimator(null);b.setElevation(0);b.setTranslationZ(0);b.setFocusable(true);int fill=selected?(night?accent:0xff2e654e):surface;b.setTextColor(selected?(night?0xff111a2e:Color.WHITE):ink);b.setBackground(round(fill,0,15));b.setOnFocusChangeListener((v,focused)->b.setBackground(round(fill,focused?accent:0,15)));b.setOnClickListener(v->action.run());return b;}
    private TextView text(String s,int size,int color,int lines){TextView t=new TextView(getContext());t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setIncludeFontPadding(false);t.setMaxLines(lines);t.setEllipsize(TextUtils.TruncateAt.END);return t;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(HORIZONTAL);v.setBaselineAligned(false);return v;}
    private LinearLayout column(){LinearLayout v=row();v.setOrientation(VERTICAL);return v;}
    private GradientDrawable round(int fill,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));d.setStroke(dp(3),stroke);return d;}
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
}
