package cn.family.cinema;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Non-exported receiver: accept system boot events, never app updates or service restarts. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action=intent.getAction();
        boolean early=Startup.TCL_EARLY_BOOT.equals(action);
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)&&!early) return;
        // Enable the firmware-specific path only where boot deduplication is available.
        if(early&&(!"TCL".equalsIgnoreCase(android.os.Build.MANUFACTURER)||Startup.boot(context)<0))return;
        try {
            if (State.get(context).autoStart()&&Startup.pending(context)) {
                Log.w("FamilyStartup","Received "+action+" at uptime "+android.os.SystemClock.elapsedRealtime());
                // TCL can silently reject startForeground while booting, then ANR the
                // entire app for missing the foreground-service deadline. Open the
                // visible activity first; it starts management after reaching RESUMED.
                context.startActivity(new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("automaticStart",true));
            }
        } catch (Exception e) { Log.e("FamilyStartup", "Could not handle boot", e); }
    }
}
