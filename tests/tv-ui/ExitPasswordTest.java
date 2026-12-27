package cn.family.cinema;
import android.app.*;import android.content.Context;import android.os.Looper;import android.widget.*;import org.json.*;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.shadows.ShadowAlertDialog;import java.lang.reflect.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28)
public class ExitPasswordTest {
 MainActivity a;State state;AtomicInteger actions;
 @Before public void setup()throws Exception{a=Robolectric.buildActivity(MainActivity.class).get();a.setTheme(android.R.style.Theme_Material_Light_NoActionBar);Constructor<State> c=State.class.getDeclaredConstructor(Context.class);c.setAccessible(true);state=c.newInstance(a);if(!state.configured())state.authenticate(new JSONObject().put("code",state.pairing()).put("password","exit-test-password").put("privacyAccepted",true),true);state.familySettings(new JSONObject().put("exitPasswordRequired",true));field("state").set(a,state);field("active").set(a,true);actions=new AtomicInteger();}
 Field field(String name)throws Exception{Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f;}
 void request()throws Exception{Method m=MainActivity.class.getDeclaredMethod("withParentExitPermission",Runnable.class);m.setAccessible(true);m.invoke(a,(Runnable)actions::incrementAndGet);}
 @After public void close()throws Exception{AlertDialog p=(AlertDialog)field("exitPasswordDialog").get(a);if(p!=null)p.dismiss();((ExecutorService)field("worker").get(a)).shutdownNow();}
 @Test public void secureWindowMasksAndClearsInputOnBack()throws Exception{
   request();TvPrompt d=(TvPrompt)ShadowAlertDialog.getLatestAlertDialog();Shadows.shadowOf(Looper.getMainLooper()).idle();
   int secure=android.view.WindowManager.LayoutParams.FLAG_SECURE;
   assertNotEquals(0,d.getWindow().getAttributes().flags&secure);assertNotEquals(0,a.getWindow().getAttributes().flags&secure);
   EditText p=d.card.findViewWithTag("exit-password");
   assertTrue(p.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod);
   assertFalse(p.isSaveEnabled());p.setText("x".repeat(160));assertEquals(128,p.length());
   d.cancel();Shadows.shadowOf(Looper.getMainLooper()).idle();
   assertEquals(0,actions.get());assertEquals(0,p.length());assertEquals(0,a.getWindow().getAttributes().flags&secure);
 }
 @Test public void cancelAndWrongPasswordNeverExit()throws Exception{request();AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();d.getButton(-2).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals(0,actions.get());request();d=ShadowAlertDialog.getLatestAlertDialog();EditText pass=d.findViewById(android.R.id.edit);pass=d.getWindow().getDecorView().findViewWithTag("exit-password");pass.setText("incorrect-password");d.getButton(-1).performClick();waitFor(d);assertTrue("wrong password must keep dialog open",d.isShowing());assertEquals(0,actions.get());TextView error=d.getWindow().getDecorView().findViewWithTag("exit-password-error");assertTrue("actual error: "+error.getText(),error.getText().toString().contains("不正确"));assertEquals("",pass.getText().toString());}
 @Test public void correctPasswordOrDisabledOptionAllowsAction()throws Exception{request();AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();((EditText)d.getWindow().getDecorView().findViewWithTag("exit-password")).setText("exit-test-password");d.getButton(-1).performClick();waitFor(d);assertEquals(1,actions.get());assertFalse(d.isShowing());state.familySettings(new JSONObject().put("exitPasswordRequired",false));request();assertEquals(2,actions.get());}
 void waitFor(AlertDialog d)throws Exception{for(int i=0;i<100&&d.isShowing()&&!d.getButton(-1).isEnabled();i++){Thread.sleep(20);Shadows.shadowOf(Looper.getMainLooper()).idle();}assertTrue(!d.isShowing()||d.getButton(-1).isEnabled());}
}
