package cn.family.cinema;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.time.Duration;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28)
@GraphicsMode(GraphicsMode.Mode.NATIVE) @LooperMode(LooperMode.Mode.PAUSED)
public class RestLayoutTest {
    @Test public void calmLayouts()throws Exception{
        for(boolean dark:new boolean[]{false,true}){
            render(1280,720,1,dark);
            render(960,540,1.4f,dark);
        }
    }
    private void render(int w,int h,float font,boolean dark)throws Exception{
        RuntimeEnvironment.setQualifiers("w"+w+"dp-h"+h+"dp-land-mdpi");
        Activity host=Robolectric.buildActivity(Activity.class).setup().get();
        Configuration config=new Configuration(host.getResources().getConfiguration());config.fontScale=font;
        host.getResources().updateConfiguration(config,host.getResources().getDisplayMetrics());
        List<String> taps=new ArrayList<>();
        TvRestView v=new TvRestView(host,dark,()->taps.add("home"),()->taps.add("admin"));
        host.setContentView(v);v.refresh(new JSONObject().put("restKind","session").put("nextWatchLabel","今天 18:30"));
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        v.layout(0,0,w,h);v.focusInitial();List<Button> buttons=new ArrayList<>();walk(v,buttons);
        assertEquals(2,buttons.size());assertTrue("home has initial DPAD focus",buttons.get(0).hasFocus());
        assertTrue(buttons.get(1).requestFocus());assertTrue(buttons.get(0).requestFocus());
        TextView next=v.findViewWithTag("next-watch");assertTrue(next.getText().toString().endsWith("18:30"));
        assertEquals(1,next.getLineCount());
        Bitmap screen=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);v.draw(new Canvas(screen));
        try(OutputStream os=new FileOutputStream("build/v130-rest-"+w+"-"+(dark?"night":"day")+".png")){screen.compress(Bitmap.CompressFormat.PNG,100,os);}
        screen.recycle();for(Button b:buttons)b.performClick();assertEquals(Arrays.asList("home","admin"),taps);
        assertFalse(v.wake());Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(61));
        v.refresh(new JSONObject().put("restKind","daily").put("nextWatchLabel","明天 08:00"));
        assertTrue(v.wake());assertEquals(1f,v.getChildAt(0).getAlpha(),.001f);host.finish();
    }
    private void walk(View view,List<Button> buttons){
        if(view instanceof Button)buttons.add((Button)view);
        if(view instanceof TextView){
            TextView t=(TextView)view;assertTrue(t.getWidth()>0);assertTrue(t.getHeight()>0);
            assertTrue("Clipped "+t.getText(),t.getLayout().getHeight()<=t.getHeight()+1);
        }
        if(view instanceof ViewGroup){
            ViewGroup g=(ViewGroup)view;
            for(int i=0;i<g.getChildCount();i++){
                View child=g.getChildAt(i);
                assertTrue("outside parent",child.getLeft()>=0&&child.getRight()<=g.getWidth());
                walk(child,buttons);
            }
        }
    }
}
