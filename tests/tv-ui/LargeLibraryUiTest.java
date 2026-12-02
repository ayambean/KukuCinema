package cn.family.cinema;
import android.view.*;import android.widget.*;import android.content.*;import org.json.*;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;
import java.lang.reflect.*;import java.io.*;import java.nio.file.*;import java.util.*;import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28,qualifiers="w1280dp-h720dp-land-mdpi")
public class LargeLibraryUiTest {
 Object call(Object a,String n,Class<?>[] t,Object...v)throws Exception{Method m=a.getClass().getDeclaredMethod(n,t);m.setAccessible(true);return m.invoke(a,v);}
 void field(Object a,String n,Object v)throws Exception{Field f=a.getClass().getDeclaredField(n);f.setAccessible(true);f.set(a,v);}
 View root(MainActivity a)throws Exception{Field f=MainActivity.class.getDeclaredField("root");f.setAccessible(true);return (View)f.get(a);}
 List<View> views(View v){List<View> all=new ArrayList<>();all.add(v);if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)all.addAll(views(((ViewGroup)v).getChildAt(i)));return all;}
 Button next(View root){for(View v:views(root))if(v instanceof Button&&((Button)v).getText().toString().equals("下一页"))return (Button)v;throw new AssertionError("next page missing");}
 @Test public void largeCatalogCreatesBoundedViewsAndPagesRemainReachable()throws Exception{
  MainActivity a=Robolectric.buildActivity(MainActivity.class).get();File dir=Files.createTempDirectory("tv-large-").toFile();JSONArray items=new JSONArray(),episodes=new JSONArray();
  for(int i=0;i<10000;i++){items.put(new JSONObject().put("id","id-"+i).put("title","Episode "+i).put("uri","https://example.test/"+i+".mp4"));episodes.put(new JSONObject().put("id","id-"+i).put("title","Episode "+i).put("number",i+1).put("season",1));}
  Files.writeString(new File(dir,"family.json").toPath(),new JSONObject().put("items",items).put("catalogVersion",5).put("installationDefaultsV1",true).toString());
  Constructor<State> ctor=State.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);State state=ctor.newInstance(new ContextWrapper(a){@Override public File getFilesDir(){return dir;}});field(a,"state",state);
  call(a,"library",new Class[]{});layout(root(a));GridView home=root(a).findViewWithTag("home-scroll");assertEquals(10000,home.getCount());assertTrue(views(root(a)).size()<250);home.setSelection(9999);layout(root(a));assertEquals(9999,home.getSelectedItemPosition());assertTrue(home.getFirstVisiblePosition()>9900);
  JSONObject group=new JSONObject().put("key","a".repeat(24)).put("title","Story").put("episodes",episodes).put("seasonCount",1);
  call(a,"detail",new Class[]{JSONObject.class,JSONObject.class},group,state.statusSnapshot());layout(root(a));GridView grid=root(a).findViewWithTag("episode-scroll");assertEquals(10000,grid.getCount());assertTrue(grid.getChildCount()<=12);assertTrue(views(root(a)).size()<200);
  grid.setSelection(9999);layout(root(a));assertEquals(9999,grid.getSelectedItemPosition());assertTrue(grid.getFirstVisiblePosition()>9900);assertTrue(views(root(a)).size()<200);assertTrue(views(root(a)).stream().anyMatch(v->v instanceof Button&&((Button)v).getText().toString().contains("Episode 9999")));
  System.out.println("Native 10k catalog: bounded visible cells, final series and episode reachable without page buttons");
 }
 void layout(View root){root.measure(View.MeasureSpec.makeMeasureSpec(1280,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY));root.layout(0,0,1280,720);}
}
