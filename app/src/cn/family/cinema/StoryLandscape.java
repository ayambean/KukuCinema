package cn.family.cinema;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Drawn while artwork is being read, and retained for videos that have no still. */
final class StoryLandscape extends View {
    private final int theme;
    private final boolean dark;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    StoryLandscape(Context context,int theme,boolean dark){
        super(context);this.theme=Math.floorMod(theme,3);this.dark=dark;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private void color(int fill){p.setStyle(Paint.Style.FILL);p.setColor(fill);}
    private void circle(float x,float y,float r,int fill){color(fill);getCanvas().drawCircle(x,y,r,p);}
    private void oval(float x,float y,float w,float h,int fill){
        color(fill);getCanvas().drawOval(x-w,y-h,x+w,y+h,p);
    }
    private Canvas target;
    private Canvas getCanvas(){return target;}
    private void tri(float a,float b,float c,float d,float e,float f,int fill){
        path.reset();path.moveTo(a,b);path.lineTo(c,d);path.lineTo(e,f);path.close();
        color(fill);target.drawPath(path,p);
    }
    private void cloud(float x,float y,float scale){
        target.save();target.translate(x,y);target.scale(scale,scale);
        int white=dark?0x32f8f6ed:0xb8fffdf4;
        color(white);path.reset();path.moveTo(-36,7);path.cubicTo(-36,-10,-21,-12,-15,-10);
        path.cubicTo(-10,-35,14,-30,19,-10);path.cubicTo(25,-12,36,-8,36,7);
        path.close();target.drawPath(path,p);target.restore();
    }
    private void star(float x,float y,float size){
        int light=dark?0xffffdc88:0xfffffff3;
        path.reset();path.moveTo(x,y-size);path.quadTo(x,y,x+size*.75f,y);
        path.quadTo(x,y,x,y+size);path.quadTo(x,y,x-size*.75f,y);path.quadTo(x,y,x,y-size);
        color(light);target.drawPath(path,p);
    }
    private void tree(float x,float y,float scale,int shade){
        target.save();target.translate(x,y);target.scale(scale,scale);
        color(0x806e5442);target.drawRoundRect(-3,-58,3,0,2,2,p);
        tri(-29,-15,0,-70,29,-15,shade);tri(-21,-37,0,-86,21,-37,shade);target.restore();
    }
    private void smile(float x,float y){
        p.setColor(0xff433733);p.setStrokeCap(Paint.Cap.ROUND);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.7f);
        target.drawArc(x-10,y-5,x+10,y+7,20,140,false,p);
    }
    private void friend(int which){
        final int cream=0xffffefd7,ink=0xff443631;
        int coat=which==0?0xffc8854e:which==1?0xffdf6833:0xfff8f2e9;
        int inside=which==0?0xff844e37:0xffffb497;
        oval(0,68,70,10,0x230a2d30);
        if(which==1){
            oval(41,39,37,20,coat);tri(63,22,88,4,76,42,cream);
        }
        oval(0,32,41,42,coat);oval(0,36,29,31,cream);
        oval(-32,60,17,12,coat);oval(32,60,17,12,coat);
        for(int d:new int[]{-1,1}){
            if(which==0){circle(39*d,-55,20,coat);circle(39*d,-55,13,inside);}
            else if(which==1){tri(14*d,-49,52*d,-87,55*d,-17,coat);tri(23*d,-47,47*d,-72,48*d,-32,cream);}
            else{
                target.save();target.rotate(11*d,22*d,-62);oval(22*d,-65,15,39,coat);
                oval(22*d,-66,8,26,0xffffbfae);target.restore();
            }
        }
        oval(0,-20,56,48,coat);
        if(which==1){
            for(int d:new int[]{-1,1}){
                target.save();target.rotate(-18*d,25*d,4);oval(25*d,4,31,19,cream);target.restore();
            }
        }else if(which==0)oval(0,0,32,23,cream);
        for(int d:new int[]{-1,1}){
            oval(d*35,-3,9,5,0xfffaada0);
            oval(d*20,-17,4.4f,6,ink);circle(d*20-1,-19,1.4f,Color.WHITE);
        }
        oval(0,-5,6.2f,4.4f,ink);smile(0,3);
        int cloth=which==0?0xff227665:which==1?0xff426a8b:0xff9c6997;
        target.save();target.rotate(-10,0,23);color(cloth);target.drawRoundRect(-35,18,36,31,7,7,p);
        target.rotate(-22,18,28);target.drawRoundRect(13,24,27,59,6,6,p);
        color(0x91fff7e4);target.drawRect(13,46,27,49,p);target.restore();
    }
    @Override protected void onDraw(Canvas canvas){
        target=canvas;canvas.save();float w=getWidth(),h=getHeight();if(w<=0||h<=0){canvas.restore();target=null;return;}
        int sky=dark?new int[]{0xff25475c,0xff585076,0xff3a4877}[theme]:new int[]{0xffaddfda,0xffffd4a1,0xffbebbec}[theme];
        int ground=dark?0xff234558:new int[]{0xff88c6a2,0xffe7af70,0xff9aaccf}[theme];
        canvas.drawColor(sky);canvas.translate(w/2,h/2);float factor=Math.min(w/300,h/270);canvas.scale(factor,factor);
        if(dark||theme==2){circle(87,-80,20,0xffffdf93);circle(95,-87,18,sky);star(-91,-67,9);star(48,-90,7);star(108,-23,10);}
        else{circle(88,-76,30,0x35fffdf1);circle(88,-76,22,0xffffe690);cloud(62,-59,.55f);cloud(-87,-60,.7f);}
        oval(-106,202,335,196,ground);oval(120,218,345,194,0x3bfaeed9);
        color(ground);canvas.drawRect(-1000,110,1000,1000,p);
        tree(-109,46,.9f,dark?0xff1d384e:0x8c3d836e);tree(-77,47,.63f,dark?0xff25435b:0x79347567);
        tree(109,45,.8f,dark?0xff25435b:0x7d33766b);tree(134,60,.54f,dark?0xff1d384e:0x8c3d836e);
        oval(-100,195,344,127,0x40356468);oval(120,230,350,145,0x4afff3d6);
        star(-71,-13,8);star(68,-40,6);
        canvas.save();canvas.translate(0,13);friend(theme);canvas.restore();
        for(int i=0;i<8;i++){
            int x=(i*43)%262-131,y=100+((i*53)%27);
            circle(x,y,2.3f,i%2==0?0xfff8dc8b:0xfff6ead7);
        }
        canvas.restore();target=null;
    }
}
