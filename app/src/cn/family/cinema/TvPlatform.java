package cn.family.cinema;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
/** Resolve standard TV capabilities; never assume the brand implies an exported API. */
final class TvPlatform {
 static Intent displayIntent(Context context){
  for(String action:new String[]{Settings.ACTION_DISPLAY_SETTINGS,Settings.ACTION_SETTINGS}){
   Intent intent=new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
   if(context.getPackageManager().resolveActivity(intent,0)!=null)return intent;
  }
  return null;
 }
 static void openHome(Context context){
  Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  ResolveInfo preferred=context.getPackageManager().resolveActivity(home,0);
  if(launch(context,home,preferred))return;
  for(ResolveInfo candidate:context.getPackageManager().queryIntentActivities(home,0))if(launch(context,home,candidate))return;
 }
 private static boolean launch(Context context,Intent home,ResolveInfo target){
  if(target==null||target.activityInfo==null||!target.activityInfo.exported)return false;
  String name=target.activityInfo.packageName;
  if(name.equals(context.getPackageName())||name.equals("android")||(target.activityInfo.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM)==0)return false;
  try{context.startActivity(new Intent(home).setComponent(new ComponentName(name,target.activityInfo.name)));return true;}
  catch(RuntimeException ignored){return false;}
 }
}
