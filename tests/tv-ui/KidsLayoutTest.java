package cn.family.cinema;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28,qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class KidsLayoutTest {
    private static void layout(View v,int w,int h){
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));v.layout(0,0,w,h);
    }
    @Test public void childrenShelves()throws Exception{
        check(1280,720,1f,false);check(1280,720,1f,true);check(960,540,1f,false);check(960,488,1.4f,true);
    }
    private void check(int w,int h,float scale,boolean dark)throws Exception{
        RuntimeEnvironment.setQualifiers("w"+w+"dp-h"+h+"dp-land-mdpi");
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();a.setTheme(android.R.style.Theme_Material_NoActionBar);
        android.content.res.AssetManager.class.getMethod("addAssetPath",String.class).invoke(a.getAssets(),new File("dist/family-cinema.apk").getAbsolutePath());
        Configuration config=new Configuration(a.getResources().getConfiguration());config.fontScale=scale;
        a.getResources().updateConfiguration(config,a.getResources().getDisplayMetrics());
        List<String> calls=new ArrayList<>();JSONArray cards=new JSONArray();
        String[] titles={"小熊的森林音乐会","小狐狸过河","萤火虫，晚安"};
        for(int i=0;i<3;i++)cards.put(new JSONObject().put("id","ep"+i).put("title",titles[i]).put("series",titles[i])
            .put("remainingMs",new long[]{360000,300000,420000}[i]).put("resume",i==0));
        TvKidsView view=new TvKidsView(a,dark,dark?"bedtime":"picks",dark,"酷酷影院 v1.6.2beta3",new TvKidsView.Actions(){
            public void select(String shelf){calls.add(shelf);}
            public void play(JSONObject c){calls.add(c.optString("id"));}
            public void save(String id){calls.add("save-"+id);}
            public void art(ImageView v,JSONObject card){}
            public void read(JSONObject c,int i){}
            public void leave(){}
            public void all(){calls.add("all");}
            public void admin(){calls.add("admin");}
            public void history(){}
            public void exit(){}
        });
        a.setContentView(view);new android.app.Instrumentation().setInTouchMode(false);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        view.statusView.setText("本次还可以看 8 分 0 秒");view.networkView.setText("Wi-Fi 已连接");view.macView.setText("电脑片库在线");
        layout(view,w,h);view.show(cards,0,"");layout(view,w,h);
        GridView grid=view.findViewWithTag("kids-grid");assertNotNull(grid);
        assertEquals(3,grid.getChildCount());assertTrue("first row visible",grid.getChildAt(0).getBottom()<=grid.getHeight()+2);
        assertTrue("focus starts on content",grid.hasFocus());assertTrue("title readable",view.statusView.getWidth()>0);
        view.findViewWithTag("kids-action-0").performClick();
        grid.performItemClick(grid.getChildAt(1),1,1);grid.getOnItemLongClickListener().onItemLongClick(grid,grid.getChildAt(1),1,1);
        assertTrue(calls.containsAll(Arrays.asList("all","ep1","save-ep1")));
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);view.draw(new Canvas(b));
        try(FileOutputStream out=new FileOutputStream("build/v162-tv-"+w+"-"+h+"-"+(dark?"night":"day")+".png")){b.compress(Bitmap.CompressFormat.PNG,100,out);}
        b.recycle();
        calls.clear();
        int start=dark?5:0;
        View active=view.findViewWithTag("kids-tab-"+TvKidsView.KEYS[start]);
        // Match the switch out of touch mode performed by a physical remote's first DPAD event.
        grid.requestFocusFromTouch();
        grid.setSelection(2);layout(view,w,h);
        assertEquals(2,grid.getSelectedItemPosition());
        press(grid,KeyEvent.KEYCODE_DPAD_UP);assertTrue("expected "+active.getTag()+" focus, got "+(view.findFocus()==null?"null":view.findFocus().getTag())+" / "+grid.getSelectedItemPosition()+" / "+calls,active.hasFocus());
        assertTrue(active.isSelected());assertTrue(calls.isEmpty());
        press(active,KeyEvent.KEYCODE_DPAD_RIGHT);
        View next=view.findViewWithTag("kids-tab-"+TvKidsView.KEYS[start+1]);
        assertTrue(next.hasFocus());assertTrue(next.isSelected());assertFalse(active.isSelected());
        assertEquals(Collections.singletonList(TvKidsView.KEYS[start+1]),calls);
        assertNull("no stale grid",view.findViewWithTag("kids-grid"));
        view.show(new JSONArray(),-1,"");layout(view,w,h);
        press(next,KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue("empty shelf keeps focus",next.hasFocus());
        press(next,KeyEvent.KEYCODE_DPAD_LEFT);
        view.show(cards,-1,"");layout(view,w,h);
        assertTrue("focus stays on the row",active.hasFocus());
        press(active,KeyEvent.KEYCODE_DPAD_DOWN);layout(view,w,h);
        GridView again=view.findViewWithTag("kids-grid");
        assertTrue(again.hasFocus());assertEquals("remembers card position",2,again.getSelectedItemPosition());
        press(again,KeyEvent.KEYCODE_DPAD_UP);
        press(active,KeyEvent.KEYCODE_DPAD_RIGHT);
        press(next,KeyEvent.KEYCODE_DPAD_DOWN);
        view.show(cards,-1,"");layout(view,w,h);
        assertTrue("down during load enters cards",view.findViewWithTag("kids-grid").hasFocus());
        View favorite=view.findViewWithTag("kids-tab-favorites");favorite.requestFocus();
        assertEquals("favorites",view.shelf());
        view.findViewWithTag("kids-tab-later").requestFocus();favorite.requestFocus();
        view.show(cards,-1,"");layout(view,w,h);assertTrue(favorite.hasFocus());
        assertEquals("favorites",calls.get(calls.size()-1));assertFalse(calls.contains("ep0"));
        assertTrue(favorite.performClick());assertTrue(view.findViewWithTag("kids-grid").hasFocus());
    }
    private static void press(View v,int code){
        assertTrue("key "+code+" accepted",v.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code)));
        v.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));
    }
}
