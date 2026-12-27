package cn.family.cinema;
import android.content.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28,qualifiers="w1280dp-h720dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class KidsFocusRuntimeTest {
    private Object get(MainActivity app,String name)throws Exception{
        Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(app);
    }
    private void run(MainActivity app,String name)throws Exception{
        Method f=MainActivity.class.getDeclaredMethod(name);f.setAccessible(true);f.invoke(app);
    }
    private void advance(long millis){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));}
    private void ready(MainActivity app)throws Exception{
        Future<?> task=(Future<?>)get(app,"shelfTask");assertNotNull(task);task.get(4,TimeUnit.SECONDS);
    }
    private void layout(View root){
        root.measure(View.MeasureSpec.makeMeasureSpec(1280,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY));
        root.layout(0,0,1280,720);
    }
    @Test public void staleDataCannotStealFocusOrReplaceNewerSelection()throws Exception{
        MainActivity app=Robolectric.buildActivity(MainActivity.class).get();
        File dir=Files.createTempDirectory("kids-focus-").toFile();
        JSONObject entry=new JSONObject().put("id","story").put("title","小熊").put("uri","https://example.test/bear.mp4").put("durationMs",60000);
        JSONObject data=new JSONObject().put("items",new JSONArray().put(entry)).put("password","fixture")
                .put("catalogVersion",5).put("installationDefaultsV1",true).put("kidsHome",true)
                .put("favorites",new JSONArray().put("story")).put("rulesSet",true).put("start","00:00").put("end","23:59");
        Files.writeString(new File(dir,"family.json").toPath(),data.toString());
        Constructor<State> ctor=State.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);
        State state=ctor.newInstance(new ContextWrapper(app){@Override public File getFilesDir(){return dir;}});
        Field f=MainActivity.class.getDeclaredField("state");f.setAccessible(true);f.set(app,state);
        try{
            run(app,"library");
            TvKidsView view=(TvKidsView)get(app,"kids");assertNotNull(view);layout(view);
            View favorites=view.findViewWithTag("kids-tab-favorites"),later=view.findViewWithTag("kids-tab-later");
            favorites.requestFocusFromTouch();assertTrue(favorites.requestFocus());advance(75);
            // Finished worker, but hold its completion on the paused main looper.
            ready(app);assertEquals("favorites",view.shelf());
            assertTrue(later.requestFocus());assertTrue(favorites.requestFocus());
            advance(1);assertNull("ignore even a stale callback for the same shelf",view.findViewWithTag("kids-grid"));
            advance(75);ready(app);advance(0);layout(view);
            GridView cards=view.findViewWithTag("kids-grid");assertNotNull(cards);
            assertTrue(favorites.hasFocus());assertEquals(1,cards.getCount());
            assertTrue(later.requestFocus());advance(75);ready(app);advance(0);layout(view);
            assertTrue(later.hasFocus());assertNull(view.findViewWithTag("kids-grid"));
            for(int i=0;i<35;i++){favorites.requestFocus();later.requestFocus();}
            favorites.requestFocus();
            favorites.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN));
            advance(75);ready(app);advance(0);layout(view);
            assertSame(view,get(app,"kids"));assertTrue(view.findViewWithTag("kids-grid").hasFocus());
            assertEquals(0,state.watch.report(0,Long.MAX_VALUE,0,10).getInt("total"));
            assertNull(get(app,"video"));
        }finally{run(app,"cancelShelf");((ExecutorService)get(app,"shelves")).shutdownNow();}
    }
}
