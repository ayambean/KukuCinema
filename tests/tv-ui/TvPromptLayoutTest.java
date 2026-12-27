package cn.family.cinema;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.webkit.JsResult;
import android.widget.*;
import java.io.*;
import java.time.Duration;
import java.util.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static android.content.DialogInterface.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28,qualifiers="w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) @LooperMode(LooperMode.Mode.PAUSED)
public class TvPromptLayoutTest {
    private Activity host;
    @Before public void start(){host=Robolectric.buildActivity(Activity.class).setup().get();}
    @After public void stop(){host.finish();}
    private void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
    private void send(TvPrompt p,int code){
        p.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,code));
        p.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,code));idle();
    }
    private void check(View v){
        if(v.getVisibility()==View.GONE)return;
        assertTrue(v.getTag()+" invisible",v.getWidth()>0&&v.getHeight()>0);
        if(v instanceof TextView){
            TextView t=(TextView)v;
            assertTrue("cropped "+t.getText(),t.getLayout().getHeight()+t.getPaddingTop()+t.getPaddingBottom()<=t.getHeight()+2);
            for(int i=0;i<t.getLineCount();i++)assertEquals("ellipsized "+t.getText(),0,t.getLayout().getEllipsisCount(i));
        }else if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){
                View child=group.getChildAt(i);
                assertTrue("outside "+child.getTag(),child.getLeft()>=0&&child.getRight()<=v.getWidth()&&child.getBottom()<=v.getHeight());
                check(child);
            }
        }
    }
    private void capture(View view,String name,int w,int h)throws Exception{
        view.measure(View.MeasureSpec.makeMeasureSpec(w,view instanceof TvHint.Banner?View.MeasureSpec.AT_MOST:View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        view.layout(0,0,view.getMeasuredWidth(),view.getMeasuredHeight());check(view);
        assertTrue(name+" height="+view.getHeight(),view.getHeight()<=h);
        Bitmap frame=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(frame));
        try(OutputStream file=new FileOutputStream("build/v162b3-"+name+".png")){
            frame.compress(Bitmap.CompressFormat.PNG,100,file);
        }finally{frame.recycle();}
    }
    @Test public void restAndActionsAreLegibleAtLargeScale()throws Exception{
        for(boolean night:new boolean[]{false,true})for(float font:new float[]{1,1.4f}){
            Configuration config=new Configuration(host.getResources().getConfiguration());
            config.fontScale=font;host.getResources().updateConfiguration(config,host.getResources().getDisplayMetrics());
            String mode=(night?"night":"day")+(font>1?"-large":"");
            JSONObject status=new JSONObject().put("restKind","session").put("nextWatchLabel","今天 18:30");
            TvPrompt p=new TvPrompt(host,night,TvNotice.Icon.REST,"休息时间到啦","").action(BUTTON_POSITIVE,"知道了",null);
            p.card.rest(status);p.show();idle();
            assertTrue("focus="+p.getCurrentFocus()+" touch="+p.card.isInTouchMode(),p.getButton(BUTTON_POSITIVE).hasFocus());
            assertEquals(565,p.getWindow().getAttributes().width);
            assertEquals(.53f,p.getWindow().getAttributes().dimAmount,.001f);
            assertTrue(p.card.detail.getText().toString().contains("小朋友"));
            capture(p.card,"rest-"+mode,565,360);
            TextView next=p.card.findViewWithTag("next-watch");
            assertTrue(next.getText().toString().contains("今天 18:30"));
            p.card.rest(status.put("restKind","daily").put("nextWatchLabel","明天 09:15"));
            assertTrue(next.getText().toString().contains("明天 09:15"));
            assertTrue(p.card.detail.getText().toString().contains("用完"));
            capture(p.card,"daily-"+mode,565,360);
            p.card.rest(status.put("restKind","window").put("nextWatchLabel",""));
            assertTrue(p.card.detail.getText().toString().contains("时段"));
            assertEquals(View.GONE,next.getVisibility());
            p.card.audioWarning();p.card.audioWarning();capture(p.card,"window-"+mode,565,360);
            p.dismiss();idle();
            TvPrompt saved=new TvPrompt(host,night,TvNotice.Icon.SAVED,"保存这个故事","森林里的朋友 · 一起去散步")
                .action(BUTTON_POSITIVE,"加入我喜欢",null).action(BUTTON_NEUTRAL,"移出下次再看",null).action(BUTTON_NEGATIVE,"返回",null);
            saved.show();idle();capture(saved.card,"save-"+mode,565,360);saved.dismiss();idle();
            TvHint.Banner hint=new TvHint.Banner(host,night,TvNotice.Icon.REST,"小朋友，看完这一集我们就要休息了。");
            capture(hint,"hint-"+mode,640,150);
        }
    }
    @Test public void remoteFocusCancellationAndSingleCommit()throws Exception{
        ArrayList<String> actions=new ArrayList<>();
        TvPrompt dialog=new TvPrompt(host,true,TvNotice.Icon.PLAY,"接着上次的故事看？","森林里的朋友 · 一起去散步\n看到 03:15 / 12:00")
            .action(BUTTON_POSITIVE,"继续观看",()->actions.add("continue"))
            .action(BUTTON_NEUTRAL,"从头播放",()->actions.add("begin"))
            .action(BUTTON_NEGATIVE,"取消",null);
        dialog.show();idle();assertTrue("focus="+dialog.getCurrentFocus()+" touch="+dialog.card.isInTouchMode(),dialog.getButton(BUTTON_POSITIVE).hasFocus());
        capture(dialog.card,"resume-night",565,360);
        send(dialog,KeyEvent.KEYCODE_DPAD_RIGHT);assertTrue(dialog.getButton(BUTTON_NEUTRAL).hasFocus());
        send(dialog,KeyEvent.KEYCODE_DPAD_RIGHT);assertTrue(dialog.getButton(BUTTON_NEGATIVE).hasFocus());
        send(dialog,KeyEvent.KEYCODE_DPAD_LEFT);assertTrue(dialog.getButton(BUTTON_NEUTRAL).hasFocus());
        send(dialog,KeyEvent.KEYCODE_DPAD_CENTER);
        assertFalse(dialog.isShowing());dialog.getButton(BUTTON_NEUTRAL).performClick();
        assertEquals(Collections.singletonList("begin"),actions);
        TvPrompt quit=new TvPrompt(host,false,TvNotice.Icon.EXIT,"退出酷酷影院？","退出后会回到电视桌面。")
            .action(BUTTON_NEGATIVE,"继续使用",null).action(BUTTON_POSITIVE,"退出影院",()->actions.add("exit"));
        quit.show();idle();assertTrue(quit.getButton(BUTTON_NEGATIVE).hasFocus());
        capture(quit.card,"exit-day",565,360);
        send(quit,KeyEvent.KEYCODE_BACK);assertFalse(quit.isShowing());assertEquals(1,actions.size());
    }
    @Test public void transientHintReplacesAndExpiresWithoutStealingFocus(){
        Button focus=new Button(host);focus.setFocusableInTouchMode(true);host.setContentView(focus);focus.requestFocus();
        TvHint hint=new TvHint();
        hint.show(host.getWindow(),true,TvNotice.Icon.DONE,"已加入我喜欢",2000);
        View first=host.getWindow().getDecorView().findViewWithTag("tv-hint");
        assertNotNull(first);assertFalse(first.isFocusable());assertTrue(focus.hasFocus());
        hint.show(host.getWindow(),false,TvNotice.Icon.INFO,"已是最后一集",3000);
        assertNull(first.getParent());Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2100));
        assertNotNull(host.getWindow().getDecorView().findViewWithTag("tv-hint"));
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000));
        assertNull(host.getWindow().getDecorView().findViewWithTag("tv-hint"));assertTrue(focus.hasFocus());
    }
    @Test public void localParentChecksAreSecureAndCancelByDefault()throws Exception{
        TvWebPrompts client=new TvWebPrompts(host,true);
        ArrayList<Boolean> events=new ArrayList<>();
        JsResult.ResultReceiver results=r->events.add(r.getResult());
        String local="http://127.0.0.1:8765/?tv=1";
        for(String url:new String[]{"https://127.0.0.1:8765/","http://127.0.0.1:80/","http://example.invalid:8765/","http://someone@127.0.0.1:8765/"}){
            JsResult blocked=new JsResult(results);client.onJsConfirm(null,url,"unsafe",blocked);
            assertTrue(Shadows.shadowOf(blocked).wasCancelled());
        }
        assertTrue(events.isEmpty());JsResult back=new JsResult(results);
        client.onJsConfirm(null,local,"允许下一次多看一整集？即便超出剩余额度，也会在本集结束后休息。",back);idle();
        TvPrompt p=(TvPrompt)ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(p.getButton(BUTTON_NEGATIVE).hasFocus());
        assertNotEquals(0,p.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE);
        capture(p.card,"parent-night",565,360);
        send(p,KeyEvent.KEYCODE_BACK);assertTrue(Shadows.shadowOf(back).wasCancelled());assertTrue(events.isEmpty());
        client.onJsConfirm(null,local,"确认继续？",new JsResult(results));idle();
        p=(TvPrompt)ShadowAlertDialog.getLatestAlertDialog();p.getButton(BUTTON_POSITIVE).performClick();idle();
        assertEquals(Collections.singletonList(true),events);events.clear();
        JsResult paused=new JsResult(results);
        client.onJsConfirm(null,local,"确认继续？",paused);idle();
        client.close();idle();assertTrue(Shadows.shadowOf(paused).wasCancelled());assertTrue(events.isEmpty());
    }
}
