package cn.family.cinema;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.widget.*;

/** A short in-window hint. It never takes the remote from the player or survives the app. */
final class TvHint {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable clear=this::hide;
    private View banner;

    void show(Window window,boolean night,TvNotice.Icon icon,String message,int millis){
        hide();
        if(window==null||message==null||message.isEmpty())return;
        View content=window.findViewById(android.R.id.content);
        if(!(content instanceof FrameLayout))return;
        FrameLayout layer=(FrameLayout)content;
        // Narration and action feedback can share a window. The latest message wins.
        View previous=layer.findViewWithTag("tv-hint");
        if(previous!=null&&previous.getParent()==layer)layer.removeView(previous);
        banner=new Banner(layer.getContext(),night,icon,message);
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        params.topMargin=Math.round(28*layer.getResources().getDisplayMetrics().density);
        layer.addView(banner,params);
        if(millis>0)handler.postDelayed(clear,millis);
    }
    void hide(){
        handler.removeCallbacks(clear);
        if(banner!=null&&banner.getParent() instanceof ViewGroup)((ViewGroup)banner.getParent()).removeView(banner);
        banner=null;
    }

    static final class Banner extends LinearLayout {
        Banner(Context c,boolean night,TvNotice.Icon icon,String message){
            super(c);
            setTag("tv-hint");setGravity(Gravity.CENTER_VERTICAL);setBaselineAligned(false);
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);setFocusable(false);setClickable(false);
            setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            setPadding(dp(13),dp(10),dp(21),dp(10));
            GradientDrawable bg=new GradientDrawable();
            bg.setCornerRadius(dp(20));bg.setColor(night?0xff19273c:0xfffffdf7);
            bg.setStroke(dp(1),night?0xff52637d:0xffc6d6c9);
            setBackground(bg);setElevation(dp(8));
            LayoutParams dot=new LayoutParams(dp(36),dp(36));dot.rightMargin=dp(12);
            addView(new TvNotice.Mark(c,night,icon),dot);
            TextView text=new TextView(c);text.setTag("hint-message");
            text.setText(message);text.setTextSize(18);text.setTypeface(null,Typeface.BOLD);
            text.setMaxLines(3);text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.setTextColor(night?0xfff5f7fc:0xff143e36);
            addView(text,new LayoutParams(-2,-2));
        }
        private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
        @Override protected void onMeasure(int w,int h){
            int max=Math.min(dp(590),Math.round(MeasureSpec.getSize(w)*.89f));
            super.onMeasure(MeasureSpec.makeMeasureSpec(max,MeasureSpec.AT_MOST),h);
        }
    }
}
