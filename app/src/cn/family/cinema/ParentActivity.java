package cn.family.cinema;
import android.app.*;
import android.os.*;
import android.graphics.Color;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import android.net.Uri;

/** Local-only parent dashboard. Every entry starts at password login, with no JS bridge. */
public final class ParentActivity extends Activity {
    private WebView web;private final Handler handler=new Handler();
    private final Runnable expire=()->finish();
    @Override public void onCreate(Bundle state){super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout page=new LinearLayout(this);page.setOrientation(1);page.setBackgroundColor(0xffeef3e8);
        LinearLayout bar=new LinearLayout(this);TextView title=new TextView(this);title.setText("家长详细管理 · 遥控器方向键选择，确认键进入");title.setTextColor(0xff244140);title.setTextSize(19);title.setPadding(20,12,12,12);bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));Button close=new Button(this);close.setStateListAnimator(null);close.setElevation(0);close.setTranslationZ(0);close.setText("退出管理");close.setOnClickListener(v->finish());bar.addView(close);page.addView(bar);
        web=new WebView(this);WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setDomStorageEnabled(false);settings.setSaveFormData(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setTextZoom(115);
        web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){Uri u=request.getUrl();return !"http".equals(u.getScheme())||!"127.0.0.1".equals(u.getHost())||u.getPort()!=8765;}});
        web.setWebChromeClient(new WebChromeClient());CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        page.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(page);
        CookieManager.getInstance().removeAllCookies(ok->{if(web!=null)web.loadUrl("http://127.0.0.1:8765/?tv=1");});resetTimer();
    }
    private void resetTimer(){handler.removeCallbacks(expire);handler.postDelayed(expire,300000);}
    @Override public void onUserInteraction(){super.onUserInteraction();resetTimer();}
    @Override public void onPause(){super.onPause();finish();}
    @Override public void onBackPressed(){finish();}
    @Override public void onDestroy(){handler.removeCallbacksAndMessages(null);CookieManager.getInstance().removeAllCookies(null);if(web!=null){web.stopLoading();web.clearHistory();web.clearFormData();web.destroy();web=null;}super.onDestroy();}
}
