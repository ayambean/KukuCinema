package cn.family.cinema;
import android.content.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28)
public class DisplayControlTest {
 @Test public void factoryIntentIsRestrictedToBrightness(){Intent i=DisplayControl.settingsIntent();assertEquals("com.tcl.settings.SHOW_WINDOW",i.getAction());assertEquals("com.tcl.settings",i.getComponent().getPackageName());assertEquals("Settings",i.getStringExtra("Type"));assertEquals("picture_backlight",i.getStringExtra("ITEM"));assertFalse(i.hasExtra("MOTION"));}
 @Test public void neverReportsUnverifiedBrightness(){DisplayControl c=DisplayControl.get(RuntimeEnvironment.getApplication());assertFalse(c.report().optBoolean("available"));assertFalse(c.report().has("value"));}
 @Test public void refusesUnsupportedWrite()throws Exception{DisplayControl c=DisplayControl.get(RuntimeEnvironment.getApplication());try{c.set(50,false);fail();}catch(java.io.IOException expected){}assertFalse(c.report().has("value"));}
}
