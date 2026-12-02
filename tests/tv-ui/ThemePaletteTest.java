package cn.family.cinema;
import android.widget.*;import android.view.*;import android.graphics.drawable.*;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import java.lang.reflect.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28)
public class ThemePaletteTest {
 Object call(MainActivity a,String name,Class<?>[] types,Object...args)throws Exception{Method m=MainActivity.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(a,args);}
 @Test public void secondaryPagesAndFocusUseSelectedPalette()throws Exception{
  MainActivity a=Robolectric.buildActivity(MainActivity.class).get();
  for(boolean dark:new boolean[]{false,true,false}){
   call(a,"palette",new Class[]{boolean.class},dark);
   LinearLayout page=(LinearLayout)call(a,"base",new Class[]{});
   assertEquals(dark?0xff111a2e:0xfff5f2e9,((ColorDrawable)((View)page.getParent()).getBackground()).getColor());
   Button button=(Button)call(a,"button",new Class[]{String.class,Runnable.class},"第 1 集",(Runnable)()->{});
   assertEquals(dark?0xfff5f0e6:0xff173f35,button.getCurrentTextColor());
   assertEquals(dark?0xff293652:0xffe5ead9,((GradientDrawable)button.getBackground()).getColor().getDefaultColor());
   assertNull(button.getStateListAnimator());assertEquals(0f,button.getElevation(),0);assertEquals(0f,button.getTranslationZ(),0);button.getOnFocusChangeListener().onFocusChange(button,true);
   assertEquals(dark?0xff3b4a68:0xffdce5cb,((GradientDrawable)button.getBackground()).getColor().getDefaultColor());
  }
 }
}
