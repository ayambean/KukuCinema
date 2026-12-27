package cn.family.cinema;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** Remote-first entrance. No password is present in the QR or the destination URL. */
final class TvParentHub extends LinearLayout {
    interface Actions {
        void manage();
        void display();
        void sound();
        void retry();
        void wifi();
        void close();
    }
    private final boolean dark,small;
    private final float scale;
    private final int ink,muted,paper,brand;
    private final View[] controls=new View[6];
    private final TextView[] titles=new TextView[5],notes=new TextView[5];
    private final TextView addressText,loginHelp,status,scanTitle,offline,tip;
    private final Code code;
    private final Icon signal;
    private String last="";
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private LayoutParams space(int width,int height,float weight){return new LayoutParams(width,height,weight);}
    private LinearLayout stack(int orientation){
        LinearLayout row=new LinearLayout(getContext());row.setOrientation(orientation);
        row.setGravity(Gravity.CENTER_VERTICAL);row.setBaselineAligned(false);return row;
    }
    private GradientDrawable panel(int fill,int radius,int border){
        GradientDrawable shape=new GradientDrawable();shape.setColor(fill);shape.setCornerRadius(dp(radius));
        if(border!=0)shape.setStroke(dp(3),border);
        return shape;
    }
    private TextView label(String value,int size,int color,boolean bold){
        TextView t=new TextView(getContext());t.setText(value);t.setTextColor(color);t.setIncludeFontPadding(false);
        t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);t.setGravity(Gravity.CENTER_VERTICAL);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP,size*scale);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;
    }
    private void center(LinearLayout parent,TextView t,int above){
        t.setGravity(Gravity.CENTER);
        LayoutParams lp=space(-1,-2,0);lp.topMargin=dp(above);parent.addView(t,lp);
    }
    TvParentHub(Context c,boolean night,String version,Actions actions){
        super(c);dark=night;setTag("parent-hub");setOrientation(VERTICAL);
        small=getResources().getConfiguration().screenHeightDp<610||getResources().getConfiguration().screenWidthDp<1000;
        scale=Math.max(1,Math.min(1.24f,getResources().getConfiguration().fontScale));
        ink=dark?0xfff6f4eb:0xff173d35;muted=dark?0xffbbc9da:0xff547069;
        paper=dark?0xff23324b:0xfffffefa;brand=dark?0xff95ddc1:0xff236451;
        setBackgroundColor(dark?0xff101a2c:0xfff5f3ea);
        setPadding(dp(small?26:48),dp(small?15:28),dp(small?26:48),dp(small?12:22));
        LinearLayout header=stack(HORIZONTAL);
        ImageView logo=new ImageView(c);logo.setBackground(panel(brand,14,0));logo.setClipToOutline(true);
        try(java.io.InputStream input=c.getAssets().open("app-icon.png")){logo.setImageBitmap(BitmapFactory.decodeStream(input));}
        catch(Exception ignored){}
        int head=dp(small?42:52);header.addView(logo,space(head,head,0));
        TextView name=label("家长管理",small?25:31,ink,true);name.setPadding(dp(14),0,0,0);
        header.addView(name,space(0,-1,1));
        LinearLayout connection=stack(HORIZONTAL);connection.setPadding(dp(12),0,dp(14),0);
        connection.setBackground(panel(dark?0xff1c2a41:0xffe9eee5,20,0));
        signal=new Icon(c,3,brand);connection.addView(signal,space(dp(22),dp(22),0));
        status=label("正在检查网络",small?13:15,muted,false);status.setTag("parent-network");status.setPadding(dp(7),0,0,0);
        connection.addView(status);header.addView(connection,space(-2,dp(small?35:42),0));
        TextView back=label("返回影院",small?15:17,ink,true);back.setGravity(Gravity.CENTER);
        back.setId(View.generateViewId());back.setTag("parent-back");back.setFocusable(true);controls[5]=back;
        back.setBackground(panel(paper,16,0));back.setOnFocusChangeListener((v,f)->{
            v.setBackground(panel(f?0xffffce72:paper,16,f?(dark?0xffffefca:0xff855609):0));
            back.setTextColor(f?0xff342608:ink);
        });
        back.setOnClickListener(v->actions.close());
        LayoutParams backLp=space(dp(small?118:142),-1,0);backLp.leftMargin=dp(14);header.addView(back,backLp);
        addView(header,space(-1,head,0));

        LinearLayout columns=stack(HORIZONTAL);
        LayoutParams body=space(-1,0,1);body.topMargin=dp(small?15:27);body.bottomMargin=dp(small?12:20);
        addView(columns,body);
        FrameLayout left=new FrameLayout(c);left.setTag("parent-phone");
        GradientDrawable background=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                dark?new int[]{0xff194c50,0xff183c47,0xff183346}:new int[]{0xff1d6554,0xff1c5249,0xff163f3d});
        background.setCornerRadius(dp(27));left.setBackground(background);left.setClipToOutline(true);
        left.addView(new Orbits(c),new FrameLayout.LayoutParams(-1,-1));
        LinearLayout phone=stack(VERTICAL);phone.setGravity(Gravity.CENTER);
        phone.setPadding(dp(16),dp(small?16:30),dp(16),dp(small?17:30));
        scanTitle=label("用手机管理",small?23:28,0xfffffff6,true);center(phone,scanTitle,0);
        loginHelp=label("",small?14:17,0xffd7eee4,false);center(phone,loginHelp,small?6:10);
        FrameLayout image=new FrameLayout(c);
        code=new Code(c);image.addView(code,new FrameLayout.LayoutParams(-1,-1));
        offline=label("连接网络后显示二维码",small?16:18,0xffffdf97,true);offline.setGravity(Gravity.CENTER);
        image.addView(offline,new FrameLayout.LayoutParams(-1,-1));
        LayoutParams holder=space(-1,0,1);holder.topMargin=holder.bottomMargin=dp(small?12:21);phone.addView(image,holder);
        tip=label("也可以在浏览器输入",small?13:15,0xffbedcd3,false);center(phone,tip,0);
        addressText=label("",small?18:23,0xfffff2c6,true);addressText.setTag("parent-address");
        addressText.setAutoSizeTextTypeUniformWithConfiguration(14,small?21:25,1,TypedValue.COMPLEX_UNIT_DIP);
        addressText.setGravity(Gravity.CENTER);
        LayoutParams url=space(-1,dp(small?32:39),0);url.topMargin=dp(4);phone.addView(addressText,url);
        left.addView(phone,new FrameLayout.LayoutParams(-1,-1));columns.addView(left,space(0,-1,.41f));
        LinearLayout right=stack(VERTICAL);
        LayoutParams buttons=space(0,-1,.59f);buttons.leftMargin=dp(small?15:23);columns.addView(right,buttons);
        String[] names={"在电视上管理","显示与亮度","试听休息提醒","检查网络","网络设置"};
        String[] hints={"输入家长密码，管理片单和观看时间","日夜配色和电视亮度","预览弹窗，试听两种提醒","重新检查家庭网络","打开电视 Wi-Fi 设置"};
        Runnable[] callbacks={actions::manage,actions::display,actions::sound,actions::retry,actions::wifi};
        for(int i=0;i<5;i++)controls[i]=tile(i,names[i],hints[i],callbacks[i]);
        right.addView(controls[0],space(-1,0,.95f));
        int gap=dp(small?11:16);
        for(int first:new int[]{1,3}){
            LinearLayout pair=stack(HORIZONTAL);
            LayoutParams pairLp=space(-1,0,1);pairLp.topMargin=gap;right.addView(pair,pairLp);
            pair.addView(controls[first],space(0,-1,1));
            LayoutParams second=space(0,-1,1);second.leftMargin=gap;pair.addView(controls[first+1],second);
        }
        int[][] next={{5,1,0,0},{0,3,1,2},{0,4,1,2},{1,3,3,4},{2,4,3,4},{5,0,5,5}};
        for(int i=0;i<next.length;i++){
            View v=controls[i];
            v.setNextFocusUpId(controls[next[i][0]].getId());v.setNextFocusDownId(controls[next[i][1]].getId());
            v.setNextFocusLeftId(controls[next[i][2]].getId());v.setNextFocusRightId(controls[next[i][3]].getId());
        }
        LinearLayout footer=stack(HORIZONTAL);
        footer.addView(label("方向键选择      确认打开      返回关闭",small?12:14,muted,false),space(0,-2,1));
        footer.addView(label(version,small?12:14,muted,false));addView(footer);
        update("",null,false);
    }
    private View tile(int i,String name,String detail,Runnable callback){
        Context c=getContext();boolean main=i==0;
        int[] tints=dark?new int[]{0xffa4e4c8,0xffffd28c,0xffd0bdff,0xff92dfd2,0xffa2caff}:
                new int[]{0xff28745c,0xff9c5b13,0xff72509c,0xff146f67,0xff396397};
        int[] wells=dark?new int[]{0xff2d4c50,0xff584636,0xff463e62,0xff254d53,0xff2a4363}:
                new int[]{0xffd9f0e3,0xffffedcf,0xffeee6fa,0xffd7f0ec,0xffe1ecff};
        LinearLayout tile=stack(HORIZONTAL);tile.setId(View.generateViewId());tile.setFocusable(true);
        tile.setTag(new String[]{"parent-manage","parent-display","parent-voice","parent-retry","parent-wifi"}[i]);
        int inset=dp(small?14:23);tile.setPadding(inset,dp(5),inset,dp(5));
        int side=dp(main?(small?58:76):(small?39:52));
        Icon icon=new Icon(c,i,tints[i]);icon.setBackground(panel(wells[i],main?21:16,0));
        tile.addView(icon,space(side,side,0));
        LinearLayout copy=stack(VERTICAL);
        copy.setPadding(dp(main?(small?14:22):(small?10:16)),0,0,0);
        TextView title=label(name,main?(small?22:27):(small?17:21),ink,true),note=label(detail,small?13:15,muted,false);
        titles[i]=title;notes[i]=note;title.setTag("parent-title-"+i);
        note.setTag("parent-note-"+i);note.setPadding(0,dp(small?5:8),0,0);
        copy.addView(title,space(-1,-2,0));copy.addView(note,space(-1,-2,0));
        tile.addView(copy,space(0,-2,1));
        Icon arrow=new Icon(c,5,muted);
        if(main)tile.addView(arrow,space(dp(37),dp(43),0));
        tile.setContentDescription(name+"，"+detail);
        tile.setBackground(panel(paper,22,0));
        tile.setOnFocusChangeListener((v,f)->{
            int fill=f?0xffffce72:paper;
            v.setBackground(panel(fill,22,f?(dark?0xffffefca:0xff79511e):0));
            title.setTextColor(f?0xff28281c:ink);note.setTextColor(f?0xff5d4822:muted);
            icon.tint(f?0xff664317:tints[i]);icon.setBackground(panel(f?0xffffebbe:wells[i],main?21:16,0));
            arrow.tint(f?0xff5d4120:muted);
        });
        tile.setOnClickListener(v->callback.run());return tile;
    }
    void focusDefault(){controls[0].requestFocus();}
    void preview(boolean playing){
        controls[2].setClickable(!playing);
        titles[2].setText(playing?"正在试听…":"试听休息提醒");
        notes[2].setText(playing?"返回可停止播放":"预览弹窗，试听两种提醒");
    }
    void update(String address,String pairing,boolean running){
        boolean ready=running&&AddressQr.valid(address);
        String value=ready?address:"";
        if(!last.equals(value)){last=value;code.setUrl(value);}
        code.setVisibility(ready?VISIBLE:GONE);offline.setVisibility(ready?GONE:VISIBLE);
        signal.tint(ready?brand:(dark?0xffffce72:0xff9c5b13));
        status.setText(ready?"家庭网络已连接":"等待连接");
        addressText.setText(ready?address:"请检查电视的网络连接");
        tip.setText(ready?"也可以在浏览器输入":"网络连接后地址将自动更新");
        scanTitle.setText(ready?"手机扫码管理":"用手机管理");
        boolean first=pairing!=null&&!pairing.isEmpty();
        loginHelp.setText(first?"首次配对码   "+pairing:!ready?"也可以选择右侧的电视管理":"手机和电视连接同一 Wi-Fi，扫码后登录");
        titles[0].setText(first?"在电视上配对":"在电视上管理");
        notes[0].setText(first?"完成首次设置，创建家长密码":"输入家长密码，管理片单和观看时间");
        controls[0].setContentDescription(titles[0].getText()+"，"+notes[0].getText());
    }
    private static final class Code extends View {
        private final Paint p=new Paint();private boolean[][] matrix;
        Code(Context c){super(c);setTag("parent-code");setContentDescription("手机打开家长管理的二维码");}
        void setUrl(String address){matrix=address.isEmpty()?null:AddressQr.encode(address);invalidate();}
        @Override protected void onDraw(Canvas canvas){
            if(matrix==null)return;
            int modules=AddressQr.SIDE+2*AddressQr.QUIET,unit=Math.min(getWidth(),getHeight())/modules;
            if(unit<1)return;
            int side=unit*modules,x=(getWidth()-side)/2,y=(getHeight()-side)/2;
            p.setColor(Color.WHITE);canvas.drawRoundRect(x,y,x+side,y+side,unit*2,unit*2,p);
            p.setColor(0xff112c2a);
            for(int a=0;a<matrix.length;a++)for(int b=0;b<matrix.length;b++)if(matrix[a][b]){
                int left=x+(b+AddressQr.QUIET)*unit,top=y+(a+AddressQr.QUIET)*unit;
                canvas.drawRect(left,top,left+unit,top+unit,p);
            }
        }
    }
    private static final class Orbits extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Orbits(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){
            float w=getWidth(),h=getHeight();p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w*.0025f);p.setColor(0x227edac4);
            for(int i=0;i<4;i++){
                canvas.drawCircle(.02f*w,.08f*h,(.13f+i*.065f)*w,p);
                canvas.drawCircle(w*.99f,h*1.04f,(.17f+i*.078f)*w,p);
            }
        }
    }
    private static final class Icon extends View {
        private final int kind;private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(Context c,int kind,int color){super(c);this.kind=kind;tint(color);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(2.3f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);}
        void tint(int color){pen.setColor(color);invalidate();}
        @Override protected void onDraw(Canvas c){
            c.save();c.translate(getWidth()/2f,getHeight()/2f);
            float s=Math.min(getWidth(),getHeight())/(kind==3&&getWidth()<getResources().getDisplayMetrics().density*30?29f:41f);
            c.scale(s,s);Path path=new Path();
            switch(kind){
                case 0:
                    c.drawRoundRect(-13,-10,13,7,3,3,pen);c.drawLine(-5,11,5,11,pen);c.drawLine(0,7,0,11,pen);
                    c.drawCircle(0,-3,2.4f,pen);c.drawArc(-5,1,5,9,200,140,false,pen);break;
                case 1:
                    c.drawCircle(0,0,5.6f,pen);
                    for(int i=0;i<8;i++){c.drawLine(0,9,0,12,pen);c.rotate(45);}break;
                case 2:
                    path.moveTo(-11,-4);path.lineTo(-6,-4);path.lineTo(0,-9);path.lineTo(0,9);
                    path.lineTo(-6,4);path.lineTo(-11,4);path.close();c.drawPath(path,pen);
                    c.drawArc(-3,-7,7,7,-57,114,false,pen);c.drawArc(-6,-11,12,11,-55,110,false,pen);break;
                case 3:
                    for(int r:new int[]{7,12,17})c.drawArc(-r,9-r,r,9+r,228,84,false,pen);
                    c.drawCircle(0,7,1,pen);break;
                case 4:
                    for(int i=0;i<3;i++){
                        int y=i*8-8,x=i==1?5:-4;
                        c.drawLine(-11,y,x-3,y,pen);c.drawLine(x+3,y,11,y,pen);c.drawCircle(x,y,2.4f,pen);
                    }break;
                case 5:path.moveTo(-4,-9);path.lineTo(5,0);path.lineTo(-4,9);c.drawPath(path,pen);break;
            }
            c.restore();
        }
    }
}
