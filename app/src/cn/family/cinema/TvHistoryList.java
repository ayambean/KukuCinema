package cn.family.cinema;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** A single continuous date-grouped timeline with recycled rows. */
final class TvHistoryList extends ListView {
    interface Actions {void play(String id);void selected(int index);default void day(String summary){}}
    private final ArrayList<String> titles=new ArrayList<>(),details=new ArrayList<>(),ids=new ArrayList<>(),daySummaries=new ArrayList<>();
    TvHistoryList(Context context,LinkedHashMap<String,List<JSONObject>> days,boolean night,Actions actions){
        super(context);setTag("history-scroll");setDivider(null);setDividerHeight(0);setCacheColorHint(Color.TRANSPARENT);setPadding(dp(3),dp(3),dp(3),dp(3));setDrawSelectorOnTop(true);
        GradientDrawable selector=shape(Color.TRANSPARENT);selector.setStroke(dp(3),0xffffc454);StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_focused},selector);states.addState(new int[]{android.R.attr.state_pressed},selector);states.addState(new int[]{},new ColorDrawable(Color.TRANSPARENT));setSelector(states);
        java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm",Locale.CHINA);clock.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        for(Map.Entry<String,List<JSONObject>> day:days.entrySet()){
            long watched=0;for(JSONObject record:day.getValue())watched+=record.optLong("watchedMs");
            String summary=day.getKey()+"  ·  "+day.getValue().size()+" 次  ·  实际观看 "+duration(watched);titles.add(summary);details.add("");ids.add("");daySummaries.add(summary);
            for(JSONObject r:day.getValue()){
                titles.add((r.optBoolean("preview")?"预览 · ":"")+r.optString("series")+"  ·  "+TvHomeView.cleanTitle(r.optString("title")));
                details.add(clock.format(new Date(r.optLong("startedAt")))+"—"+(r.optLong("endedAt")>0?clock.format(new Date(r.optLong("endedAt"))):"进行中")+"   ·   看了 "+duration(r.optLong("watchedMs"))+"   ·   确认播放");ids.add(r.optString("itemId"));daySummaries.add(summary);
            }
        }
        setAdapter(new BaseAdapter(){
            public int getCount(){return ids.size();}public Object getItem(int p){return ids.get(p);}public long getItemId(int p){return p;}
            public boolean areAllItemsEnabled(){return false;}public boolean isEnabled(int p){return !ids.get(p).isEmpty();}
            public int getViewTypeCount(){return 2;}public int getItemViewType(int p){return ids.get(p).isEmpty()?0:1;}
            public View getView(int p,View reusable,ViewGroup parent){
                boolean header=ids.get(p).isEmpty();LinearLayout row=reusable instanceof LinearLayout?(LinearLayout)reusable:new LinearLayout(context);
                if(row.getChildCount()==0){row.setOrientation(LinearLayout.VERTICAL);row.setGravity(Gravity.CENTER_VERTICAL);row.addView(new TextView(context),new LinearLayout.LayoutParams(-1,-2));row.addView(new TextView(context),new LinearLayout.LayoutParams(-1,-2));}
                row.setPadding(dp(16),dp(10),dp(16),dp(10));row.setTag(header?"history-day":"history-record");row.setBackground(shape(header?Color.TRANSPARENT:night?0xff293652:0xffe5ead9));
                TextView title=(TextView)row.getChildAt(0),detail=(TextView)row.getChildAt(1);title.setText(titles.get(p));title.setTextColor(night?0xfff5f0e6:0xff173f35);title.setTextSize(header?19:17);title.setMaxLines(header?1:2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);title.setTypeface(null,header?Typeface.BOLD:Typeface.NORMAL);
                detail.setVisibility(header?GONE:VISIBLE);detail.setText(details.get(p));detail.setTextSize(13);detail.setTextColor(night?0xffaebbd0:0xff62776b);detail.setPadding(0,dp(4),0,0);detail.setSingleLine(true);
                row.setLayoutParams(new AbsListView.LayoutParams(-1,dp(Math.round((header?46:82)*Math.max(1,getResources().getConfiguration().fontScale)))));return row;
            }
        });
        if(!daySummaries.isEmpty())actions.day(daySummaries.get(0));
        setOnScrollListener(new OnScrollListener(){public void onScrollStateChanged(AbsListView view,int state){}public void onScroll(AbsListView view,int first,int visible,int total){if(first>=0&&first<daySummaries.size())actions.day(daySummaries.get(first));}});
        setOnItemClickListener((parent,view,p,id)->{if(!ids.get(p).isEmpty())actions.play(ids.get(p));});
        setOnItemSelectedListener(new OnItemSelectedListener(){public void onItemSelected(AdapterView<?> parent,View view,int p,long id){actions.selected(p);}public void onNothingSelected(AdapterView<?> parent){}});
    }
    private static String duration(long ms){long s=Math.max(0,ms/1000);return s/60+" 分 "+s%60+" 秒";}
    private GradientDrawable shape(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(12));return d;}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
}
