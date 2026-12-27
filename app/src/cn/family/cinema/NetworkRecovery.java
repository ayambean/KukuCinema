package cn.family.cinema;

import android.content.*;
import android.net.*;
import android.net.wifi.*;
import android.os.*;
import android.provider.Settings;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** All polling, health checks and journal I/O run off the UI thread. */
final class NetworkRecovery {
    private final Context context;private final State state;private final WifiManager wifi;private final ConnectivityManager cm;
    private final SharedPreferences prefs;private final AtomicFile journal;
    private final HandlerThread thread=new HandlerThread("cinema-network");private final Handler handler;
    private final NetworkRecoveryPolicy policy=new NetworkRecoveryPolicy();
    private JSONArray events=new JSONArray();private JSONObject latest=new JSONObject();
    private volatile boolean closed;private boolean registered;private long manualUntil;private long lastProbe=-1,lastRestore=-1,restoreAfter;private String lastStatus="",lastAddress="",macState="checking";
    static volatile boolean playing;
    private final BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){kick();}};
    private final Runnable poll=()->check();
    NetworkRecovery(Context c,State state){
        context=c;this.state=state;wifi=(WifiManager)c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
        prefs=c.getSharedPreferences("network-recovery",0);journal=new AtomicFile(new File(c.getFilesDir(),"network-events.json"));restoreAfter=prefs.getInt("restartBoot",-2)==Startup.boot(c)?prefs.getLong("restoreAfter",0):0;thread.start();handler=new Handler(thread.getLooper());
        IntentFilter f=new IntentFilter(WifiManager.NETWORK_STATE_CHANGED_ACTION);f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);f.addAction(ConnectivityManager.CONNECTIVITY_ACTION);f.addAction(Intent.ACTION_SCREEN_ON);f.addAction(Intent.ACTION_SCREEN_OFF);
        c.registerReceiver(receiver,f);registered=true;
        handler.post(()->{try{events=new JSONArray(new String(journal.readFully(),StandardCharsets.UTF_8));}catch(Exception ignored){}record("monitor_started","网络自恢复监测已启动");check();});
    }
    void kick(){if(!closed){handler.removeCallbacks(poll);handler.post(poll);}}
    // Refresh the library status without granting the privileged manual Wi-Fi recovery window.
    void refreshLibraryStatus(){if(!closed)handler.post(()->{lastProbe=-1;check();});}
    void retry(){if(!closed)handler.post(()->{manualUntil=SystemClock.elapsedRealtime()+120000;policy.manualRetry();lastProbe=-1;record("manual_check","家长请求检查并重连网络");check();});}
    synchronized JSONObject report(){try{return new JSONObject(latest.toString()).put("events",new JSONArray(events.toString()));}catch(Exception e){return new JSONObject();}}
    private synchronized void record(String action,String detail){try{
        JSONArray next=new JSONArray();for(int i=Math.max(0,events.length()-59);i<events.length();i++)next.put(events.get(i));
        next.put(new JSONObject().put("time",System.currentTimeMillis()).put("uptimeMs",SystemClock.elapsedRealtime()).put("action",action).put("detail",detail));events=next;
        FileOutputStream out=null;try{out=journal.startWrite();out.write(events.toString().getBytes(StandardCharsets.UTF_8));journal.finishWrite(out);}catch(Exception e){if(out!=null)journal.failWrite(out);}
    }catch(Exception ignored){}exportDiagnostics();}
    private void exportDiagnostics(){try{File dir=context.getExternalFilesDir("diagnostics");if(dir==null)return;dir.mkdirs();AtomicFile file=new AtomicFile(new File(dir,"network-status.json"));FileOutputStream out=null;try{out=file.startWrite();out.write(report().toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}catch(Exception e){if(out!=null)file.failWrite(out);}}catch(Exception ignored){}}
    private String transport="Wi-Fi";
    private boolean lan(){
        if(cm==null)return false;
        for(Network n:cm.getAllNetworks()){
            NetworkCapabilities cap=cm.getNetworkCapabilities(n);NetworkInfo info=cm.getNetworkInfo(n);LinkProperties lp=cm.getLinkProperties(n);
            if(cap==null||info==null||!info.isConnected()||lp==null||!(cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))continue;
            for(LinkAddress a:lp.getLinkAddresses()){InetAddress ip=a.getAddress();if(ip instanceof Inet4Address&&!ip.isAnyLocalAddress()&&!ip.isLinkLocalAddress()&&!ip.isLoopbackAddress()){transport=cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)?"有线":"Wi-Fi";return true;}}
        }return false;
    }
    private boolean restartAllowed(long now){int boot=Startup.boot(context);return prefs.getInt("restartBoot",-2)!=boot||now-prefs.getLong("restartAt",0)>=(manualUntil>now?30000:180000);}
    private boolean restoreRadio(long now){
        if(!prefs.getBoolean("restoreRadio",false))return false;
        if(now<restoreAfter)return true;
        if(wifi!=null&&wifi.getWifiState()==WifiManager.WIFI_STATE_ENABLED){prefs.edit().putBoolean("restoreRadio",false).commit();record("radio_restored","Wi-Fi 已重新开启，正在选择上次成功的网络");reconnectSaved();return false;}
        if(wifi!=null&&(lastRestore<0||now-lastRestore>=10000)){lastRestore=now;try{boolean ok=wifi.setWifiEnabled(true);record("radio_restore_requested",ok?"已请求恢复 Wi-Fi 开关":"系统未接受 Wi-Fi 开启请求");}catch(Exception e){record("radio_restore_denied","系统限制了 Wi-Fi 开关，请使用电视网络设置");}}
        return true;
    }
    private void check(){if(closed)return;handler.removeCallbacks(poll);try{
        long now=SystemClock.elapsedRealtime();PowerManager power=(PowerManager)context.getSystemService(Context.POWER_SERVICE);boolean awake=power!=null&&power.isInteractive();
        boolean restoring=restoreRadio(now),connected=lan(),allowed=state.networkRecoveryEnabled();
        int radio=wifi==null?WifiManager.WIFI_STATE_UNKNOWN:wifi.getWifiState();boolean on=radio==WifiManager.WIFI_STATE_ENABLED,changing=radio==WifiManager.WIFI_STATE_ENABLING||radio==WifiManager.WIFI_STATE_DISABLING;
        boolean airplane=Settings.Global.getInt(context.getContentResolver(),Settings.Global.AIRPLANE_MODE_ON,0)!=0;
        String message;
        if(connected){
            manualUntil=0;rememberNetwork();int boot=Startup.boot(context);if(prefs.getInt("connectedBoot",-2)!=boot)prefs.edit().putInt("connectedBoot",boot).apply();String base=state.macAddress();
            if(!base.equals(lastAddress)){lastAddress=base;lastProbe=-1;macState="checking";}
            if(!base.isEmpty()&&awake&&(lastProbe<0||now-lastProbe>=30000)){
                lastProbe=now;boolean reachable=health(base);
                try{
                    if(state.rediscoverMac(!reachable)){
                        base=state.macAddress();lastAddress=base;reachable=health(base);
                        record("mac_address_recovered","已验证原配对片库，自动更新 服务器 地址为 "+base);
                    }
                }catch(Exception ignored){/* Keep previous settings and retry on the next bounded poll. */}
                macState=reachable?"online":"offline";
            }
            message=base.isEmpty()?"家庭网络已连接":macState.equals("offline")?"电视已联网，正在自动寻找已配对的 服务器；请确认电脑开机且未休眠":macState.equals("online")?"家庭网络与 服务器片库已连接":"家庭网络已连接，正在检查 服务器片库";
        }else {lastProbe=-1;macState="checking";message=restoring?"正在恢复 Wi-Fi，请稍候":airplane?"飞行模式已开启，请在电视设置中关闭":!awake?"电视待机，网络恢复已暂停":!allowed?"未连接家庭网络，自动恢复已关闭":!on&&!changing&&manualUntil<=now&&now>=180000?"Wi-Fi 已关闭，请在家长管理中检查网络":"未连接家庭网络，正在等待并尝试重连";}
        String code=connected?(macState.equals("offline")?"mac_offline":"connected"):restoring?"restoring":!allowed?"disabled":!on?"wifi_off":"disconnected";
        synchronized(this){latest=new JSONObject().put("code",code).put("message",message).put("lan",connected).put("mac",macState).put("checkedAt",System.currentTimeMillis()).put("autoRecovery",allowed).put("savedNetworkKnown",!prefs.getString("lastSsid","").isEmpty());}
        state.networkOnline=connected;state.macOnline=connected&&macState.equals("online");
        state.networkLabel=connected?transport+"：已连接":restoring?"Wi-Fi：恢复中":airplane?"网络：飞行模式":!on&&!changing?"Wi-Fi：已关闭":changing?"Wi-Fi：连接中":"Wi-Fi：未连接";
        state.macLabel=state.macAddress().isEmpty()?"服务器：未配置":!connected?"服务器：等待联网":macState.equals("online")?"服务器：在线":macState.equals("offline")?"服务器：未连接":"服务器：检查中";
        state.networkNotice=connected&&!macState.equals("offline")?"":message;
        if(!code.equals(lastStatus)){lastStatus=code;record(code,message);}
        if(!restoring&&wifi!=null){
            NetworkRecoveryPolicy.Action action=policy.next(now,awake,allowed||manualUntil>now,connected,on,changing,airplane,(now<180000&&prefs.getInt("connectedBoot",-2)!=Startup.boot(context))||manualUntil>now,playing,restartAllowed(now));
            if(action!=NetworkRecoveryPolicy.Action.NONE)act(action,now);
        }
    }catch(Exception e){record("check_failed","网络检查暂不可用，将稍后重试");}finally{if(!closed)handler.postDelayed(poll,5000);}}
    private void rememberNetwork(){try{
        if(wifi==null||!transport.equals("Wi-Fi"))return;WifiInfo info=wifi.getConnectionInfo();
        if(info==null||info.getNetworkId()<0)return;String ssid=info.getSSID();
        if(ssid==null||ssid.equals("<unknown ssid>")){
            java.util.List<WifiConfiguration> configurations=wifi.getConfiguredNetworks();
            if(configurations!=null)for(WifiConfiguration c:configurations)if(c.networkId==info.getNetworkId()){ssid=c.SSID;break;}
        }
        if(ssid==null||ssid.equals("<unknown ssid>")||ssid.isEmpty())return;
        if(!ssid.equals(prefs.getString("lastSsid",""))||info.getNetworkId()!=prefs.getInt("lastNetworkId",-1))
            prefs.edit().putString("lastSsid",ssid).putInt("lastNetworkId",info.getNetworkId()).commit();
    }catch(Exception ignored){}}
    private void reconnectSaved(){try{
        if(lan())return;
        String ssid=prefs.getString("lastSsid","");int target=-1;
        java.util.List<WifiConfiguration> configs=null;
        try{configs=wifi.getConfiguredNetworks();}catch(SecurityException denied){record("saved_network_access_denied","系统未提供保存的网络列表，仍尝试系统重连");}
        if(configs!=null){
            for(WifiConfiguration c:configs)if(!ssid.isEmpty()&&ssid.equals(c.SSID)){target=c.networkId;break;}
            if(target<0&&configs.size()==1)target=configs.get(0).networkId;
        }
        // Never select an unrelated remembered network merely because its numeric id was reused.
        if(target>=0){boolean selected=wifi.enableNetwork(target,true);record("select_saved_network",selected?"已显式选择上次保存的家庭 Wi-Fi":"系统未接受已保存网络的连接请求");}
        else record("saved_network_unavailable","未找到可验证的上次网络，交由系统选择已保存 Wi-Fi");
        boolean ok=wifi.reconnect();record("reconnect",ok?"已请求重新关联并获取局域网地址":"系统未接受 Wi-Fi 重连请求");
    }catch(Exception e){record("reconnect_denied","系统限制了已保存网络选择，请在网络设置连接一次以记录家庭 Wi-Fi");}}
    private void act(NetworkRecoveryPolicy.Action action,long now){try{
        if(lan())return; // Recheck immediately before any Wi-Fi mutation.
        if(action==NetworkRecoveryPolicy.Action.ENABLE){boolean ok=wifi.setWifiEnabled(true);record("enable",ok?"已请求开启 Wi-Fi":"系统未接受开启 Wi-Fi 请求");}
        else if(action==NetworkRecoveryPolicy.Action.RECONNECT){reconnectSaved();}
        else if(action==NetworkRecoveryPolicy.Action.RESTART){
            // Persist rollback intent before switching off. A restarted service restores it.
            if(!prefs.edit().putBoolean("restoreRadio",true).putInt("restartBoot",Startup.boot(context)).putLong("restartAt",now).putLong("restoreAfter",now+5000).commit()){record("restart_skipped","无法保存恢复状态，已跳过 Wi-Fi 重启");return;}
            boolean ok=wifi.setWifiEnabled(false);
            if(ok){restoreAfter=now+5000;record("restart","持续未连上网络，执行一次限频 Wi-Fi 重启");handler.postDelayed(poll,3000);}
            else{prefs.edit().putBoolean("restoreRadio",false).commit();record("restart_denied","系统未接受 Wi-Fi 重启请求");}
        }
    }catch(Exception e){record("action_denied","系统限制了网络修复，请使用电视网络设置");}}
    private boolean health(String address){HttpURLConnection c=null;try{
        c=(HttpURLConnection)new URL(MacLibrary.address(address)+"/health").openConnection(java.net.Proxy.NO_PROXY);c.setConnectTimeout(1500);c.setReadTimeout(1500);c.setInstanceFollowRedirects(false);
        if(c.getResponseCode()!=200)return false;ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[512];int n;while((n=in.read(b))!=-1){if(out.size()+n>4096)return false;out.write(b,0,n);}}
        JSONObject value=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));return value.optBoolean("ok")&&"family-library".equals(value.optString("service"));
    }catch(Exception e){return false;}finally{if(c!=null)c.disconnect();}}
    void close(){closed=true;if(registered)context.unregisterReceiver(receiver);handler.removeCallbacksAndMessages(null);handler.post(()->{if(prefs.getBoolean("restoreRadio",false)&&wifi!=null){try{wifi.setWifiEnabled(true);}catch(Exception ignored){}}thread.quitSafely();});}
}
