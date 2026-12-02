package cn.family.cinema;
import android.content.*;
import org.json.*;
import java.io.IOException;
/** The TV ignores third-party backlight writes. Use its exported factory panel. */
final class DisplayControl {
 private static DisplayControl instance;
 static synchronized DisplayControl get(Context c){if(instance==null)instance=new DisplayControl(c.getApplicationContext());return instance;}
 private final Context context;
 private DisplayControl(Context c){context=c;}
 static Intent settingsIntent(){return new Intent("com.tcl.settings.SHOW_WINDOW").setClassName("com.tcl.settings","com.tcl.settings.ShowWindowService").putExtra("Type","Settings").putExtra("ITEM","picture_backlight");}
 private boolean vendorPanel(){return "TCL".equalsIgnoreCase(android.os.Build.MANUFACTURER)&&context.getPackageManager().resolveService(settingsIntent(),0)!=null;}
 JSONObject report(){JSONObject r=new JSONObject();try{r.put("available",false).put("settingsAvailable",vendorPanel()||TvPlatform.displayIntent(context)!=null).put("message","请打开电视显示设置，用遥控器调节；影院不直接修改机型专用背光参数。");}catch(Exception ignored){}return r;}
 JSONObject openSettings()throws Exception{
  if(vendorPanel())try{if(context.startService(settingsIntent())!=null)return new JSONObject().put("ok",true).put("message","已打开电视亮度面板，请用遥控器调节。");}catch(Exception ignored){}
  Intent intent=TvPlatform.displayIntent(context);
  if(intent!=null)try{context.startActivity(intent);return new JSONObject().put("ok",true).put("message","已打开电视显示设置，请用遥控器选择亮度。");}catch(Exception ignored){}
  throw new IOException("此机型限制打开设置，请用遥控器进入电视图像设置");
 }
 JSONObject set(int value,boolean restore)throws IOException{throw new IOException("此机型不支持直接背光调节，请打开电视亮度面板");}
}
