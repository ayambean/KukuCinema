package cn.family.cinema;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.FrameLayout;

/** Non-interactive bear sticker; the number is the position in the whole current list. */
final class StoryNumberBadge extends View {
    final int number;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int fill;
    StoryNumberBadge(Context c,int number){super(c);this.number=number;fill=new int[]{0xffffdc83,0xffbce7d5,0xffffc9bb,0xffcdd7ff}[(number-1)%4];setTag("story-number-"+number);setFocusable(false);setClickable(false);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    static void add(FrameLayout card,int number){
        StoryNumberBadge badge=new StoryNumberBadge(card.getContext(),number);float d=card.getResources().getDisplayMetrics().density;
        int digits=String.valueOf(number).length();FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(Math.round((Math.max(46,22+digits*14))*d),Math.round(52*d),Gravity.TOP|Gravity.RIGHT);p.setMargins(0,Math.round(8*d),Math.round(8*d),0);card.addView(badge,p);
    }
    @Override protected void onDraw(Canvas c){super.onDraw(c);float w=getWidth(),h=getHeight(),u=h/52f;paint.setStyle(Paint.Style.FILL);paint.setColor(0xfffffff3);
        c.drawCircle(12*u,11*u,10*u,paint);c.drawCircle(w-12*u,11*u,10*u,paint);c.drawRoundRect(1*u,9*u,w-1*u,h-1*u,16*u,16*u,paint);
        paint.setColor(fill);c.drawCircle(12*u,11*u,7*u,paint);c.drawCircle(w-12*u,11*u,7*u,paint);c.drawRoundRect(4*u,12*u,w-4*u,h-4*u,13*u,13*u,paint);
        paint.setColor(0x60ffffff);c.drawOval(9*u,16*u,w-9*u,23*u,paint);
        paint.setColor(0xff254c45);paint.setTypeface(Typeface.create("sans-serif-rounded",Typeface.BOLD));paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(27*u);String text=String.valueOf(number);if(paint.measureText(text)>w-16*u)paint.setTextSize(paint.getTextSize()*(w-16*u)/paint.measureText(text));Paint.FontMetrics fm=paint.getFontMetrics();c.drawText(text,w/2,31*u-(fm.ascent+fm.descent)/2,paint);
    }
}
