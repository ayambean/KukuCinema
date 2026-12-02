package cn.family.cinema;
import android.app.*;import android.content.*;import android.content.pm.*;import android.provider.Settings;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.shadows.*;import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28)
public class TvPlatformTest {
 Activity activity;ShadowPackageManager pm;
 @Before public void setup(){activity=Robolectric.buildActivity(Activity.class).setup().get();pm=Shadows.shadowOf(activity.getPackageManager());}
 @After public void cleanup(){activity.finish();}
 ResolveInfo target(String name,boolean system){ResolveInfo r=new ResolveInfo();r.activityInfo=new ActivityInfo();r.activityInfo.packageName=name;r.activityInfo.name="Home";r.activityInfo.exported=true;r.activityInfo.applicationInfo=new ApplicationInfo();r.activityInfo.applicationInfo.flags=system?ApplicationInfo.FLAG_SYSTEM:0;return r;}
 @Test public void standardDisplaySettingsWorkWithoutTcl(){Intent intent=new Intent(Settings.ACTION_DISPLAY_SETTINGS);pm.addResolveInfoForIntent(intent,target("vendor.settings",true));assertEquals(Settings.ACTION_DISPLAY_SETTINGS,TvPlatform.displayIntent(activity).getAction());}
 @Test public void fallsBackToGeneralSettings(){pm.addResolveInfoForIntent(new Intent(Settings.ACTION_SETTINGS),target("vendor.settings",true));assertEquals(Settings.ACTION_SETTINGS,TvPlatform.displayIntent(activity).getAction());}
 @Test public void exitsToSystemHomeWithoutRelaunchingCinemaOrPrivateBridge(){Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);pm.addResolveInfoForIntent(home,target(activity.getPackageName(),true));pm.addResolveInfoForIntent(home,target("third.party.redirect",false));pm.addResolveInfoForIntent(home,target("vendor.home",true));TvPlatform.openHome(activity);Intent launched=Shadows.shadowOf(activity).getNextStartedActivity();assertNotNull(launched);assertEquals("vendor.home",launched.getComponent().getPackageName());}
 @Test public void noHomeCapabilityDoesNotCrash(){TvPlatform.openHome(activity);assertNull(Shadows.shadowOf(activity).getNextStartedActivity());assertNull(TvPlatform.displayIntent(activity));}
}
