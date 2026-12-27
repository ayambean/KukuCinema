package cn.family.cinema;

import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;

/** Common TV notice surface. It has no playback or permission logic. */
class TvNotice extends LinearLayout {
    enum Icon { CONNECTING, OFFLINE, WARNING, REST, PLAY, SAVED, LOCK, EXIT, DISPLAY, DONE, INFO, PAUSE }
    final boolean night;
    final int ink,muted,soft,accent;
    final TextView title,detail;
    private TextView next,warning;
    private View initial;

    TvNotice(Context c,boolean dark,Icon kind,String heading,String message){
        super(c);
        night=dark;
        ink=night?0xfff5f7fc:0xff143e36;
        muted=night?0xffc0cde0:0xff41625b;
        soft=night?0xff2b3b55:0xffe8eee6;
        accent=night?0xffffcf78:0xff246752;
        setTag("notice-"+kind.name().toLowerCase(java.util.Locale.ROOT));
        setOrientation(VERTICAL);
        setPadding(dp(26),dp(23),dp(26),dp(22));
        setBackground(round(night?0xff19273c:0xfffffdf7,22,0));
        LinearLayout row=new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams icon=new LayoutParams(dp(48),dp(48));icon.rightMargin=dp(15);
        row.addView(new Mark(c,night,kind),icon);
        title=label(heading,24,ink);
        title.setTag("notice-title");title.setTypeface(null,Typeface.BOLD);
        row.addView(title,new LayoutParams(0,-2,1));
        addView(row,new LayoutParams(-1,-2));
        detail=label(message,18,muted);
        detail.setTag("notice-detail");detail.setLineSpacing(dp(3),1);
        detail.setVisibility(message==null||message.isEmpty()?GONE:VISIBLE);
        extra(detail,14);
    }

    /** Keep the child-facing text and the actual time in sync on both rest surfaces. */
    void rest(JSONObject s){
        String kind=s.optString("restKind");
        String text="daily".equals(kind)?"小朋友，今天的观看时间用完啦。\n放下遥控器，和小熊一起休息吧。":
                "window".equals(kind)?"小朋友，现在是休息时间。\n先去玩一会儿，下个观看时段再回来吧。":
                "小朋友，先休息一会儿再看吧。\n站起来伸个懒腰，看看远处的风景。";
        if(!text.contentEquals(detail.getText()))detail.setText(text);
        detail.setVisibility(VISIBLE);
        if(next==null){
            next=label("",18,accent);
            next.setTag("next-watch");next.setTypeface(null,Typeface.BOLD);
            next.setGravity(Gravity.CENTER);
            next.setPadding(dp(10),dp(11),dp(10),dp(11));
            next.setBackground(round(soft,13,0));
            extra(next,15);
        }
        String when=s.optString("nextWatchLabel").trim();
        String value=when.isEmpty()?"":"下次可以看　"+when;
        if(!value.contentEquals(next.getText()))next.setText(value);
        next.setVisibility(when.isEmpty()?GONE:VISIBLE);
    }
    void audioWarning(){warning("提示音未能完整播放，请检查电视音量。");}
    void missingVoice(){warning("本机暂无可用的中文离线语音，已用文字提醒。");}
    private void warning(String text){
        if(warning!=null)return;
        warning=label(text,16,night?0xffffcf93:0xff914922);
        warning.setTag("notice-audio-warning");
        LayoutParams p=new LayoutParams(-1,-2);p.topMargin=dp(12);
        addView(warning,getChildCount()-1,p);
    }
    void extra(View child,int top){
        LayoutParams p=new LayoutParams(-1,-2);p.topMargin=dp(top);addView(child,p);
    }
    void actions(View focus,Button... buttons){
        initial=focus;
        LinearLayout row=new LinearLayout(getContext());
        row.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        for(int i=0;i<buttons.length;i++){
            LayoutParams p=buttons.length==1?new LayoutParams(dp(172),-2):new LayoutParams(0,-2,1);
            if(i>0){
                p.leftMargin=dp(14);
                buttons[i-1].setNextFocusRightId(buttons[i].getId());
                buttons[i].setNextFocusLeftId(buttons[i-1].getId());
            }
            // Some TV dialogs consume horizontal keys before Android's fallback focus search.
            final int index=i;
            buttons[i].setOnKeyListener((v,key,event)->{
                if(key!=KeyEvent.KEYCODE_DPAD_LEFT&&key!=KeyEvent.KEYCODE_DPAD_RIGHT)return false;
                int target=index+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1);
                if(target<0||target>=buttons.length)return false;
                if(event.getAction()==KeyEvent.ACTION_DOWN)buttons[target].requestFocus();
                return true;
            });
            row.addView(buttons[i],p);
        }
        extra(row,22);
    }
    void focusAction(){
        if(initial==null)return;
        initial.requestFocusFromTouch();
        // A window may still be in touch mode until the first layout finishes.
        post(()->{if(isAttachedToWindow()&&!hasFocus())initial.requestFocusFromTouch();});
    }
    Button action(String label,String tag,Runnable run){
        Button b=new Button(getContext());
        b.setTag(tag);b.setId(View.generateViewId());b.setText(label);b.setAllCaps(false);
        b.setFocusable(true);b.setMaxLines(1);b.setHorizontallyScrolling(false);b.setGravity(Gravity.CENTER);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);b.setTextSize(label.length()>5?16:18);b.setTypeface(null,Typeface.BOLD);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(10),dp(10),dp(10),dp(10));b.setMinHeight(dp(52));
        b.setStateListAnimator(null);b.setElevation(0);b.setDefaultFocusHighlightEnabled(false);
        b.setOnClickListener(v->run.run());
        b.setOnFocusChangeListener((v,focused)->paint(b,focused));
        paint(b,false);return b;
    }
    private void paint(Button b,boolean selected){
        b.setTextColor(selected?(night?0xff292414:Color.WHITE):ink);
        b.setBackground(round(selected?accent:soft,14,selected?(night?0xfffff0c9:0xff114438):0));
    }
    TextView label(String value,int size,int color){
        TextView t=new TextView(getContext());
        t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setIncludeFontPadding(false);
        return t;
    }
    GradientDrawable round(int color,int radius,int line){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));
        if(line!=0)d.setStroke(dp(3),line);
        return d;
    }
    int dp(int size){return Math.round(size*getResources().getDisplayMetrics().density);}

    ScrollView scrollable(){
        ScrollView scroll=new ScrollView(getContext());
        scroll.addView(this,new ScrollView.LayoutParams(-1,-2));
        return scroll;
    }
    void style(Dialog dialog){
        dialog.setCanceledOnTouchOutside(false);
        Window w=dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setDimAmount(.53f);
        DisplayMetrics dm=getResources().getDisplayMetrics();
        w.setLayout(Math.min(Math.round(565*dm.density),Math.round(dm.widthPixels*.89f)),ViewGroup.LayoutParams.WRAP_CONTENT);
        w.setTitle(title.getText());
    }

    /** Vector strokes keep the icons sharp on the TV even when the font scale changes. */
    static final class Mark extends View {
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean night;
        private final Icon kind;
        Mark(Context c,boolean dark,Icon kind){
            super(c);night=dark;this.kind=kind;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas c){
            c.save();c.scale(getWidth()/48f,getHeight()/48f);
            boolean warm=kind==Icon.OFFLINE||kind==Icon.WARNING||kind==Icon.REST||kind==Icon.PAUSE||kind==Icon.LOCK;
            int fill=warm?(night?0xff493c30:0xffffebc8):(night?0xff294558:0xffdcefe9);
            int tint=warm?(night?0xffffd68b:0xff864b12):(night?0xff91dfcc:0xff216b5b);
            pen.setStyle(Paint.Style.FILL);pen.setColor(fill);c.drawCircle(24,24,24,pen);pen.setColor(tint);
            pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(2.6f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
            Path path=new Path();
            switch(kind){
                case CONNECTING:case OFFLINE:
                    c.drawRoundRect(10.5f,13,37.5f,31,3,3,pen);
                    c.drawLine(24,32,24,35,pen);c.drawLine(18,35,30,35,pen);
                    if(kind==Icon.CONNECTING){
                        pen.setStrokeWidth(3.4f);
                        for(int x=18;x<=30;x+=6)c.drawPoint(x,22,pen);
                    }else{
                        c.drawLine(21,19,27,25,pen);c.drawLine(21,25,27,19,pen);
                    }
                    break;
                case REST:
                    pen.setStyle(Paint.Style.FILL);
                    c.drawCircle(23,25,13,pen);pen.setColor(fill);c.drawCircle(28,20,12,pen);
                    pen.setColor(tint);
                    path.moveTo(30,9);path.lineTo(31.8f,14);path.lineTo(37,16);path.lineTo(31.8f,18);
                    path.lineTo(30,23);path.lineTo(28,18);path.lineTo(23,16);path.lineTo(28,14);path.close();
                    c.drawPath(path,pen);c.drawCircle(37,24,1.6f,pen);break;
                case PLAY:
                    path.moveTo(18,13);path.lineTo(35,24);path.lineTo(18,35);path.close();c.drawPath(path,pen);break;
                case PAUSE:
                    pen.setStrokeWidth(5);c.drawLine(19,15,19,33,pen);c.drawLine(29,15,29,33,pen);break;
                case SAVED:
                    path.moveTo(24,35);path.cubicTo(1,21,15,7,24,17);path.cubicTo(33,7,47,21,24,35);
                    c.drawPath(path,pen);break;
                case LOCK:
                    c.drawRoundRect(13,21,35,36,4,4,pen);c.drawArc(17,10,31,26,180,180,false,pen);
                    c.drawLine(17,18,17,21,pen);c.drawLine(31,18,31,21,pen);c.drawLine(24,27,24,30,pen);break;
                case EXIT:
                    path.moveTo(24,12);path.lineTo(13,12);path.lineTo(13,36);path.lineTo(24,36);c.drawPath(path,pen);
                    c.drawLine(21,24,37,24,pen);c.drawLine(31,18,37,24,pen);c.drawLine(31,30,37,24,pen);break;
                case DISPLAY:
                    c.drawCircle(24,24,7,pen);
                    for(int i=0;i<8;i++){c.drawLine(24,10,24,13,pen);c.rotate(45,24,24);}
                    break;
                case DONE:
                    path.moveTo(13,24);path.lineTo(21,32);path.lineTo(35,16);c.drawPath(path,pen);break;
                case INFO:case WARNING:
                    c.drawCircle(24,24,13,pen);
                    boolean info=kind==Icon.INFO;
                    c.drawLine(24,info?23:17,24,info?31:25,pen);
                    pen.setStrokeWidth(3.4f);c.drawPoint(24,info?17:30,pen);break;
            }
            c.restore();
        }
    }
}
