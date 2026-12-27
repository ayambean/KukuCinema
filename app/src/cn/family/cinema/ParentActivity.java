package cn.family.cinema;
import android.app.*;
import android.os.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.*;
import android.webkit.*;
import android.widget.*;

/** Local-only parent dashboard. Every entry starts at password login, with no JS bridge. */
public final class ParentActivity extends Activity {
    private TvWebPrompts prompts;
    private WebView web;private final Handler handler=new Handler();
    private final Runnable expire=()->finish();
    private int dp(int value){return Math.round(getResources().getDisplayMetrics().density*value);}
    private TextView label(String value,int size,int color,boolean bold){
        TextView view=new TextView(this);view.setText(value);view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP,size);view.setSingleLine(true);
        view.setGravity(Gravity.CENTER_VERTICAL);if(bold)view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }
    private GradientDrawable panel(int fill,int border){
        GradientDrawable shape=new GradientDrawable();shape.setColor(fill);shape.setCornerRadius(dp(14));
        if(border!=0)shape.setStroke(dp(3),border);
        return shape;
    }
    @Override public void onCreate(Bundle state){super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        boolean night=getIntent().getBooleanExtra("night",false);
        boolean small=getResources().getConfiguration().screenHeightDp<610;
        int paper=night?0xff101a2b:0xfff4f6ee,ink=night?0xfff6f4eb:0xff173d35;
        int surface=night?0xff23324b:0xffffffff,muted=night?0xffbbc9da:0xff547069;
        LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(paper);
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setBaselineAligned(false);
        bar.setPadding(dp(small?28:46),dp(small?12:20),dp(small?28:46),dp(6));
        bar.addView(label("家长管理",small?23:27,ink,true));
        TextView tip=label("方向键选择   ·   确认键打开",small?14:16,muted,false);
        tip.setPadding(dp(25),0,0,0);bar.addView(tip,new LinearLayout.LayoutParams(0,-2,1));
        TextView close=label("退出管理",small?15:17,ink,true);close.setGravity(Gravity.CENTER);
        close.setFocusable(true);close.setClickable(true);close.setBackground(panel(surface,0));
        close.setOnFocusChangeListener((v,focus)->{
            close.setTextColor(focus?0xff342608:ink);
            close.setBackground(panel(focus?0xffffce72:surface,focus?(night?0xffffefca:0xff855609):0));
        });
        close.setOnClickListener(v->finish());
        bar.addView(close,new LinearLayout.LayoutParams(dp(small?118:142),dp(small?42:50)));page.addView(bar);
        web=new WebView(this);WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setDomStorageEnabled(false);settings.setSaveFormData(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setTextZoom(small?100:110);
        web.setBackgroundColor(paper);web.setId(View.generateViewId());close.setId(View.generateViewId());
        close.setNextFocusDownId(web.getId());web.setNextFocusUpId(close.getId());
        web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){return !TvWebPrompts.local(request.getUrl());}});
        prompts=new TvWebPrompts(this,night);web.setWebChromeClient(prompts);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        page.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(page);
        CookieManager.getInstance().removeAllCookies(ok->{if(web!=null)web.loadUrl("http://127.0.0.1:8765/?tv=1"+(night?"&night=1":""));});resetTimer();
    }
    private void resetTimer(){handler.removeCallbacks(expire);handler.postDelayed(expire,300000);}
    @Override public void onUserInteraction(){super.onUserInteraction();resetTimer();}
    @Override public void onPause(){if(prompts!=null)prompts.close();super.onPause();finish();}
    @Override public void onBackPressed(){finish();}
    @Override public void onDestroy(){if(prompts!=null)prompts.close();handler.removeCallbacksAndMessages(null);CookieManager.getInstance().removeAllCookies(null);if(web!=null){web.stopLoading();web.clearHistory();web.clearFormData();web.destroy();web=null;}super.onDestroy();}
}
