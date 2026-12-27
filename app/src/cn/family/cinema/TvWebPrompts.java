package cn.family.cinema;

import android.app.Activity;
import android.content.DialogInterface;
import android.net.Uri;
import android.view.WindowManager;
import android.webkit.*;

/** Only the local TV dashboard may request confirmation. No bridge is exposed to JavaScript. */
final class TvWebPrompts extends WebChromeClient {
    private final Activity host;
    private final boolean night;
    private TvPrompt current;
    private JsResult pending;
    private boolean closed;

    TvWebPrompts(Activity host,boolean night){this.host=host;this.night=night;}
    static boolean local(Uri u){
        return u!=null&&"http".equals(u.getScheme())&&"127.0.0.1".equals(u.getHost())
            &&u.getPort()==8765&&u.getUserInfo()==null;
    }
    @Override public boolean onJsConfirm(WebView view,String url,String message,JsResult result){
        return show(url,message,result,true);
    }
    @Override public boolean onJsAlert(WebView view,String url,String message,JsResult result){
        return show(url,message,result,false);
    }
    private boolean show(String url,String text,JsResult result,boolean confirm){
        if(closed||current!=null||host.isFinishing()||host.isDestroyed()||url==null||!local(Uri.parse(url))){
            result.cancel();return true;
        }
        TvPrompt dialog=new TvPrompt(host,night,confirm?TvNotice.Icon.LOCK:TvNotice.Icon.INFO,
                confirm?"请家长确认":"家长提醒",text);
        current=dialog;pending=result;
        if(confirm)dialog.action(DialogInterface.BUTTON_NEGATIVE,"取消",()->resolve(dialog,false));
        dialog.action(DialogInterface.BUTTON_POSITIVE,confirm?"确认":"知道了",()->resolve(dialog,true));
        dialog.setOnDismissListener(d->resolve(dialog,false));
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();return true;
    }
    private void resolve(TvPrompt dialog,boolean yes){
        if(current!=dialog)return;
        JsResult result=pending;pending=null;current=null;
        if(yes&&!closed&&!host.isFinishing()&&!host.isDestroyed())result.confirm();
        else result.cancel();
    }
    void close(){
        closed=true;
        TvPrompt dialog=current;
        if(dialog!=null){resolve(dialog,false);dialog.dismiss();}
    }
}
