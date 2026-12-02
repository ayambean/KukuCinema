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
public class TvHomeLayoutTest {
    @Test public void layoutAndRemoteActions()throws Exception {
        check(1280,720,1f,true);check(960,540,1f,true);check(1280,668,1f,true);check(960,488,1f,true);check(1280,720,1.4f,true);check(960,540,1.4f,true);check(1280,720,1f,false);
    }
    private void check(int width,int height,float fontScale,boolean populated)throws Exception {check(width,height,fontScale,populated,false);check(width,height,fontScale,populated,true);}
    private void check(int width,int height,float fontScale,boolean populated,boolean night)throws Exception {
        RuntimeEnvironment.setQualifiers("w"+width+"dp-h"+height+"dp-land-mdpi");
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();activity.setTheme(android.R.style.Theme_Material_NoActionBar);
        android.content.res.AssetManager.class.getMethod("addAssetPath",String.class).invoke(activity.getAssets(),new File("dist/family-cinema.apk").getAbsolutePath());
        try(InputStream icon=activity.getAssets().open("app-icon.png")){assertNotNull("bear icon asset decodes",BitmapFactory.decodeStream(icon));}
        Configuration config=new Configuration(activity.getResources().getConfiguration());config.fontScale=fontScale;
        activity.getResources().updateConfiguration(config,activity.getResources().getDisplayMetrics());
        JSONArray groups=new JSONArray(),recent=new JSONArray();String[] names={"Didi’s Day","Yakka Dee","小熊的彩虹探险之旅：很长很长的动画系列名字", "Wow English", "森林里的好朋友", "一起去看星星", "第七部故事", "第八部故事", "第九部故事"};
        if(populated){for(int i=0;i<names.length;i++)groups.put(new JSONObject().put("key","series-"+i).put("title",names[i]).put("seasonCount",i+1).put("count",31+i*20));
            for(int i=0;i<3;i++)recent.put(new JSONObject().put("itemId","episode-"+i).put("series",names[i]).put("title",i==0?"小熊和朋友们寻找一颗会发光的星星，今晚的故事还没有结束":i==1?"下雨天的彩虹【加微进教育资源群】":"和好朋友分享一个快乐的故事").put("positionMs",81000).put("completed",i==2));}
        List<String> calls=new ArrayList<>();
        TvHomeView home=new TvHomeView(activity,groups,recent,false,"请家长打开 http://192.168.50.31:8765\n电视配对码：12345678","酷酷影院 v1.0.0beta1",new TvHomeView.Actions(){
            public boolean showNumbers(){return true;}
            public void series(String k){calls.add(k);}public void play(String id){calls.add(id);}public void history(){calls.add("history");}public void admin(){calls.add("admin");}public void exit(){calls.add("exit");}
            public View poster(JSONObject g){return new TvHomeView.StoryArt(activity,Integer.parseInt(g.optString("key").substring(7)));}
        },night);
        activity.setContentView(home);
        new android.app.Instrumentation().setInTouchMode(false);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        home.statusView.setText(populated?"电视时间异常，请联网校时后再观看":"今天还可以看 25 分钟  ·  选一个喜欢的故事吧");home.networkView.setText("Wi-Fi：已连接");home.macView.setText("Mac：在线");
        home.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));home.layout(0,0,width,height);
        home.requestFocusFromTouch();
        validate(home);

        View header=home.findViewWithTag("home-header"),status=home.findViewWithTag("home-status"),scroll=home.findViewWithTag("home-scroll"),footer=home.findViewWithTag("home-footer");
        assertTrue(header.getBottom()<=status.getTop());assertTrue(scroll.getBottom()<=footer.getTop());assertTrue(footer.getBottom()<=height);
        assertTrue("body has usable scroll space",scroll.getHeight()>height*.23);
        if(populated){
            GridView grid=(GridView)scroll;assertEquals(9,grid.getCount());List<View> cards=tagged(home,"series-card"),recents=tagged(home,"recent-card");assertTrue(cards.size()>0&&cards.size()<=9);assertEquals(1,recents.size());
            for(View card:cards){assertNotNull("number badge belongs to full list",card.findViewWithTag("story-number-"+(cards.indexOf(card)+1)));
                View caption=card.findViewWithTag("series-caption"),title=card.findViewWithTag("series-title"),meta=card.findViewWithTag("series-meta");assertEquals("wave caption fills card width",card.getWidth(),caption.getWidth());assertEquals("caption bottom aligned",card.getHeight(),caption.getBottom());assertEquals(title.getLeft(),meta.getLeft());assertEquals(title.getRight(),meta.getRight());
                android.graphics.drawable.Drawable wave=caption.getBackground();Bitmap mask=Bitmap.createBitmap(caption.getWidth(),caption.getHeight(),Bitmap.Config.ARGB_8888);wave.setBounds(0,0,mask.getWidth(),mask.getHeight());wave.draw(new Canvas(mask));boolean curved=false;for(int y=0;y<Math.min(24,mask.getHeight());y++){int filled=0;for(int x=0;x<mask.getWidth();x++)if(Color.alpha(mask.getPixel(x,y))>240)filled++;if(filled>mask.getWidth()/10&&filled<mask.getWidth()*9/10)curved=true;}assertTrue("poster/caption boundary is a real wave",curved);assertEquals(255,Color.alpha(mask.getPixel(mask.getWidth()/2,mask.getHeight()-1)));mask.recycle();
            }
            Rect headerBox=new Rect(),cardBox=new Rect(),sectionBox=new Rect();home.offsetDescendantRectToMyCoords(header,headerBox);headerBox.left+=header.getPaddingLeft();cards.get(0).getDrawingRect(cardBox);home.offsetDescendantRectToMyCoords(cards.get(0),cardBox);assertEquals("brand and first card share left edge",headerBox.left,cardBox.left);
            grid.requestFocus();grid.setSelection(0);grid.performItemClick(grid.getChildAt(0),0,0);recents.get(0).performClick();assertTrue(calls.contains("series-0"));assertTrue(calls.contains("episode-0"));
            grid.setSelection(8);home.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));home.layout(0,0,width,height);assertEquals(8,grid.getSelectedItemPosition());assertTrue(grid.getFirstVisiblePosition()>0);grid.setSelection(0);home.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));home.layout(0,0,width,height);

        }
        for(int i=0;i<3;i++){TextView button=home.findViewWithTag("home-action-"+i);assertNotNull("button text is laid out",button.getLayout());assertEquals("full button label fits",0,button.getLayout().getEllipsisCount(0));assertNull("no default lift animation",button.getStateListAnimator());assertEquals(0f,button.getElevation(),0);assertEquals(0f,button.getTranslationZ(),0);button.performClick();}assertTrue(calls.containsAll(Arrays.asList("history","admin","exit")));
        home.getViewTreeObserver().dispatchOnPreDraw();
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);home.draw(new Canvas(bitmap));
        String name="build/tv-home-"+width+"x"+height+"-font"+fontScale+(populated?"":"-empty")+(night?"-night":"-day")+".png";
        try(FileOutputStream out=new FileOutputStream(name)){assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));}
        System.out.println("PASS "+width+"x"+height+" font="+fontScale+" populated="+populated+"; measured bounds, text, focus, scroll and callbacks");
    }
    private void validate(View root){
        if(root instanceof TextView){TextView t=(TextView)root;if(t.getLayout()!=null&&t.getVisibility()==View.VISIBLE){int height=t.getLayout().getHeight();assertTrue("text clipped: "+t.getText()+" wanted="+height+" got="+t.getHeight(),height<=t.getHeight()-t.getPaddingTop()-t.getPaddingBottom()+1);}}
        if(!(root instanceof ViewGroup))return;ViewGroup parent=(ViewGroup)root;
        for(int i=0;i<parent.getChildCount();i++){
            View child=parent.getChildAt(i);if(child.getVisibility()==View.GONE)continue;
            if(!(parent instanceof ScrollView)&&!(parent instanceof AbsListView)){
                assertTrue("child exceeds width: "+child.getTag(),child.getLeft()>=0&&child.getRight()<=parent.getWidth()+1);
                assertTrue("child exceeds height: "+child.getTag(),child.getTop()>=0&&child.getBottom()<=parent.getHeight()+1);
                if(parent instanceof LinearLayout)for(int j=0;j<i;j++){View sibling=parent.getChildAt(j);if(sibling.getVisibility()==View.GONE)continue;assertFalse("siblings overlap: "+child.getTag()+" / "+sibling.getTag(),Rect.intersects(new Rect(child.getLeft(),child.getTop(),child.getRight(),child.getBottom()),new Rect(sibling.getLeft(),sibling.getTop(),sibling.getRight(),sibling.getBottom())));}
            }
            validate(child);
        }
    }
    private List<View> tagged(View root,String tag){List<View> result=new ArrayList<>();if(tag.equals(root.getTag()))result.add(root);if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++)result.addAll(tagged(((ViewGroup)root).getChildAt(i),tag));return result;}
}
