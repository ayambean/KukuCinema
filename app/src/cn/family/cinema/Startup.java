package cn.family.cinema;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;

final class Startup {
    static final String TCL_EARLY_BOOT="android.intent.action.BOOT_P0";
    static int boot(Context context){
        try{return Settings.Global.getInt(context.getContentResolver(),"boot_count",-1);}
        catch(Exception e){return -1;}
    }
    static boolean pending(Context context){return new BootSession(context.getFilesDir()).pending(boot(context));}
    static void handled(Context context){
        try{new BootSession(context.getFilesDir()).handled(boot(context));}
        catch(Exception e){Log.e("FamilyStartup","Could not remember handled boot",e);}
    }
}
