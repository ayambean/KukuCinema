package cn.family.cinema;
import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28,qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ParentHubTest {
    private void layout(View root,int width,int height){
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        root.layout(0,0,width,height);
    }
    private void shot(View view,int w,int h,String type)throws Exception{
        layout(view,w,h);
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);view.draw(new Canvas(b));
        try(FileOutputStream out=new FileOutputStream("build/v162-hub-"+type+".png")){b.compress(Bitmap.CompressFormat.PNG,100,out);}b.recycle();
    }
    @Test public void dayAndNight()throws Exception{
        check(1280,720,1,false);check(1280,720,1,true);check(960,488,1.4f,true);check(960,540,1,false);
    }
    @Test public void addressOnly(){
        assertEquals(29,AddressQr.encode("http://192.168.255.254:8765").length);
        for(String url:new String[]{"https://example.com","http://10.0.0.1:8765/?pair=12345678","http://10.0.0.1:8765/#auth","http://203.0.113.5:8765","http://10.0.0.999:8765","http://010.0.0.1:8765"}){
            try{AddressQr.encode(url);fail("Never encode non-address fields");}catch(IllegalArgumentException expected){}
        }
    }
    private void check(int w,int h,float scale,boolean dark)throws Exception{
        RuntimeEnvironment.setQualifiers("w"+w+"dp-h"+h+"dp-land-mdpi");
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();a.setTheme(android.R.style.Theme_Material_NoActionBar);
        android.content.res.AssetManager.class.getMethod("addAssetPath",String.class).invoke(a.getAssets(),new File("dist/family-cinema.apk").getAbsolutePath());
        Configuration config=new Configuration(a.getResources().getConfiguration());config.fontScale=scale;
        a.getResources().updateConfiguration(config,a.getResources().getDisplayMetrics());
        List<String> calls=new ArrayList<>();
        TvParentHub view=new TvParentHub(a,dark,"酷酷影院 v1.6.2beta3",new TvParentHub.Actions(){
            public void manage(){calls.add("manage");}public void display(){calls.add("display");}
            public void sound(){calls.add("voice");}public void retry(){calls.add("retry");}
            public void wifi(){calls.add("wifi");}public void close(){calls.add("back");}
        });
        a.setContentView(view);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        view.update("http://192.168.50.54:8765","",true);layout(view,w,h);view.requestFocusFromTouch();view.focusDefault();
        assertTrue(view.findViewWithTag("parent-manage").hasFocus());
        shot(view,w,h,w+"-"+h+"-"+(dark?"night":"day"));validate(view);
        assertEquals(View.VISIBLE,view.findViewWithTag("parent-code").getVisibility());
        String[] names={"manage","display","voice","retry","wifi","back"};
        for(String name:names){
            View child=view.findViewWithTag("parent-"+name);assertTrue(child.requestFocus());assertTrue(child.hasFocus());
            for(int direction:new int[]{View.FOCUS_DOWN,View.FOCUS_LEFT,View.FOCUS_RIGHT,View.FOCUS_UP}){
                int dest=direction==View.FOCUS_UP?child.getNextFocusUpId():direction==View.FOCUS_DOWN?child.getNextFocusDownId():direction==View.FOCUS_LEFT?child.getNextFocusLeftId():child.getNextFocusRightId();
                assertTrue(view.findViewById(dest).isFocusable());
            }
            assertTrue(child.performClick());
        }
        assertEquals(Arrays.asList(names),calls);
        view.preview(true);assertFalse(view.findViewWithTag("parent-voice").isClickable());
        view.preview(false);assertTrue(view.findViewWithTag("parent-voice").isClickable());
        view.update("",null,false);layout(view,w,h);assertEquals(View.GONE,view.findViewWithTag("parent-code").getVisibility());
        view.update("http://192.168.255.254:8765","12345678",true);layout(view,w,h);validate(view);
    }
    private void validate(View root){
        if(root.getVisibility()!=View.VISIBLE)return;
        if(root instanceof TextView){
            TextView t=(TextView)root;
            if(t.getLayout()!=null&&t.length()>0){
                assertTrue("height "+t.getText(),t.getLayout().getHeight()<=t.getHeight()-t.getPaddingTop()-t.getPaddingBottom()+1);
                assertEquals("clipped "+t.getText(),0,t.getLayout().getEllipsisCount(0));
            }
        }
        if(root instanceof ViewGroup){
            ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++){
                View child=g.getChildAt(i);if(child.getVisibility()!=View.VISIBLE)continue;
                assertTrue("bounds "+child.getTag(),child.getLeft()>=0&&child.getTop()>=0&&child.getRight()<=g.getWidth()+1&&child.getBottom()<=g.getHeight()+1);
                validate(child);
            }
        }
    }
}
