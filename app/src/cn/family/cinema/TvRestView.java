package cn.family.cinema;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;

/** A static, quiet screen. Dimming is local to this layout; it never changes TV settings. */
final class TvRestView extends FrameLayout {
    private final LinearLayout layout;
    private final TvNotice card;
    private long touched;
    private boolean asleep;

    TvRestView(Context c,boolean dark,Runnable goHome,Runnable admin){
        super(c);setTag("rest-screen");setBackgroundColor(Color.BLACK);
        layout=new LinearLayout(c);layout.setGravity(Gravity.CENTER_VERTICAL);layout.setBaselineAligned(false);
        layout.setBackgroundColor(dark?0xff101b30:0xffeef1e7);
        boolean compact=getResources().getConfiguration().screenWidthDp<900;
        int edge=dp(compact?12:26);
        layout.setPadding(edge,dp(12),edge,dp(12));addView(layout,new LayoutParams(-1,-1));
        layout.addView(new SleepingBear(c,dark),new LinearLayout.LayoutParams(0,-1,compact?.34f:.45f));
        card=new TvNotice(c,dark,TvNotice.Icon.REST,"小熊也要休息啦","");
        card.rest(new JSONObject());
        Button home=card.action("返回首页","rest-home",goHome);
        Button manage=card.action("家长管理","rest-admin",admin);
        home.setFocusableInTouchMode(true);manage.setFocusableInTouchMode(true);
        card.actions(home,home,manage);
        ScrollView scroller=card.scrollable();
        layout.addView(scroller,new LinearLayout.LayoutParams(0,-2,compact?.66f:.55f));
        touched=SystemClock.elapsedRealtime();
    }
    void focusInitial(){card.focusAction();}
    boolean wake(){
        touched=SystemClock.elapsedRealtime();boolean old=asleep;
        if(asleep){asleep=false;layout.setAlpha(1f);}
        return old;
    }
    void refresh(JSONObject s){
        card.rest(s);
        if(!asleep&&SystemClock.elapsedRealtime()-touched>=60000){asleep=true;layout.setAlpha(.09f);}
    }
    void audioWarning(){card.audioWarning();}
    void missingVoice(){card.missingVoice();}
    private int dp(int size){return Math.round(size*getResources().getDisplayMetrics().density);}

    private static final class SleepingBear extends View {
        private final boolean night;private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        SleepingBear(Context c,boolean night){super(c);this.night=night;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private void disk(Canvas c,int color,float x,float y,float r){p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawCircle(x,y,r,p);}
        private void star(Canvas c,float x,float y,float r){
            Path a=new Path();a.moveTo(x,y-r);a.quadTo(x+r*.15f,y-r*.12f,x+r*.78f,y);
            a.quadTo(x+r*.13f,y+r*.12f,x,y+r);a.quadTo(x-r*.13f,y+r*.12f,x-r*.78f,y);
            a.quadTo(x-r*.13f,y-r*.12f,x,y-r);p.setColor(night?0xffffd788:0xffd18943);p.setStyle(Paint.Style.FILL);c.drawPath(a,p);
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float scale=Math.min(getWidth()/470f,getHeight()/420f);
            c.translate(getWidth()/2f,getHeight()/2f);c.scale(scale,scale);c.translate(-235,-210);
            int sky=night?0xff223858:0xffe1eadd;
            disk(c,sky,230,208,171);disk(c,0xffffd789,305,101,44);disk(c,sky,321,85,40);
            star(c,140,109,12);star(c,210,80,6);star(c,362,186,11);star(c,73,180,9);star(c,403,146,7);
            disk(c,0xffb9673c,154,188,40);disk(c,0xffb9673c,299,171,39);
            disk(c,0xff663d36,154,188,25);disk(c,0xff663d36,299,171,24);
            p.setColor(0xffe8a360);c.drawRoundRect(124,147,331,311,96,85,p);
            disk(c,0xfff19973,164,243,13);disk(c,0xfff19973,294,243,13);
            p.setColor(0xffffdfa7);c.drawOval(190,219,266,278,p);
            p.setColor(0xff523834);c.drawRoundRect(214,224,242,241,10,10,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(5);p.setStrokeCap(Paint.Cap.ROUND);
            for(int x:new int[]{183,273})c.drawArc(x-15,201,x+15,222,15,150,false,p);
            c.drawLine(228,240,228,248,p);c.drawArc(208,238,228,255,5,160,false,p);c.drawArc(228,238,248,255,15,160,false,p);
            p.setStyle(Paint.Style.FILL);p.setColor(night?0xff527b93:0xff70a38a);c.drawRoundRect(73,274,393,356,48,48,p);
            p.setColor(night?0xff7ca5b4:0xffa2c5a3);c.drawRoundRect(65,270,401,300,16,16,p);
            for(int x:new int[]{164,299}){
                p.setColor(0xfff0b371);c.drawRoundRect(x-29,257,x+29,301,23,24,p);
                for(int d:new int[]{-8,8}){p.setColor(0xffcf874e);c.drawRoundRect(x+d-2,288,x+d+2,300,2,2,p);}
            }
            star(c,230,324,11);star(c,139,333,5);star(c,327,319,6);
        }
    }
}
