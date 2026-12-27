package cn.family.cinema;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28,qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PlaybackNoticeLayoutTest {
    @Test public void focusTextAndLargeType()throws Exception{
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        check(a,1280,720,1,false);
        check(a,960,540,1,true);
        check(a,854,390,1.4f,false);
        check(a,640,360,1.4f,true);
    }
    private void verify(View root){
        if(root instanceof TextView){
            TextView label=(TextView)root;
            assertNotNull(label.getLayout());
            for(int i=0;i<label.getLineCount();i++)assertEquals("cut off "+label.getText(),0,label.getLayout().getEllipsisCount(i));
            assertTrue(label.getText().toString(),label.getLayout().getHeight()+label.getPaddingTop()+label.getPaddingBottom()<=label.getHeight()+2);
        }
        if(root instanceof ViewGroup){
            ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++){
                View v=g.getChildAt(i);assertTrue(v.getWidth()>0&&v.getHeight()>0);
                assertTrue(v.getBottom()<=g.getHeight()&&v.getRight()<=g.getWidth());verify(v);
            }
        }
    }
    private void assertActionText(Bitmap frame,View parent,View action){
        Rect area=new Rect();
        action.getDrawingRect(area);((ViewGroup)parent).offsetDescendantRectToMyCoords(action,area);
        area.inset(10,5);
        int target=((TextView)action).getCurrentTextColor(),hits=0;
        for(int y=area.top;y<area.bottom;y++)for(int x=area.left;x<area.right;x++){
            int p=frame.getPixel(x,y);
            if(Math.abs(Color.red(target)-Color.red(p))+Math.abs(Color.green(target)-Color.green(p))
                    +Math.abs(Color.blue(target)-Color.blue(p))<50)hits++;
        }
        assertTrue("button label should actually paint: "+action.getTag(),hits>24);
    }
    private void check(Activity a,int wide,int high,float scale,boolean night)throws Exception{
        Configuration config=new Configuration(a.getResources().getConfiguration());
        config.fontScale=scale;a.getResources().updateConfiguration(config,a.getResources().getDisplayMetrics());
        int width=Math.min(565,Math.round(.89f*wide));
        for(int i=-1;i<PlaybackAccess.Failure.values().length;i++){
            PlaybackAccess.Failure failure=i<0?null:PlaybackAccess.Failure.values()[i];
            AtomicInteger retry=new AtomicInteger(),back=new AtomicInteger();
            TvPlaybackNotice notice=new TvPlaybackNotice(a,night,failure,retry::incrementAndGet,back::incrementAndGet);
            a.setContentView(notice);
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            notice.requestFocusFromTouch();notice.focusAction();
            notice.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            int height=notice.getMeasuredHeight();notice.layout(0,0,width,height);verify(notice);
            assertTrue("oversized "+failure+" "+height+" at "+scale,height<=high);
            View cancel=notice.findViewWithTag("source-back"),again=notice.findViewWithTag("source-retry");
            assertTrue((failure==null?cancel:again).hasFocus());
            if(failure==null)assertNull(again);
            else{
                assertEquals(cancel.getId(),again.getNextFocusRightId());
                assertEquals(again.getId(),cancel.getNextFocusLeftId());
            }
            if(failure==null||failure==PlaybackAccess.Failure.OFFLINE||failure==PlaybackAccess.Failure.MISSING||failure==PlaybackAccess.Failure.TIMEOUT){
                Bitmap b=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);notice.draw(new Canvas(b));
                assertActionText(b,notice,cancel);if(again!=null)assertActionText(b,notice,again);
                String name="build/v162b3-"+(failure==null?"CHECK":failure.name())+"-"+wide+"-"+(night?"night":"day")+".png";
                try(FileOutputStream out=new FileOutputStream(name)){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,out));}
                b.recycle();
            }
            if(again!=null){again.performClick();assertEquals(1,retry.get());}
            assertTrue(cancel.requestFocus());cancel.performClick();assertEquals(1,back.get());
        }
    }
}
