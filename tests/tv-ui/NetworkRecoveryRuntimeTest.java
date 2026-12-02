package cn.family.cinema;
import android.content.*;
import android.net.*;
import android.net.wifi.*;
import android.os.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.lang.reflect.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public class NetworkRecoveryRuntimeTest {
 @Test public void rollbackIntentAndPermissionFailures()throws Exception{
  Context c=RuntimeEnvironment.getApplication();WifiManager wifi=(WifiManager)c.getSystemService(Context.WIFI_SERVICE);ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
  Shadows.shadowOf(cm).clearAllNetworks();Shadows.shadowOf(wifi).setWifiState(WifiManager.WIFI_STATE_ENABLED);
  State state=State.get(c);NetworkRecovery n=new NetworkRecovery(c,state);
  Field f=NetworkRecovery.class.getDeclaredField("handler");f.setAccessible(true);Handler h=(Handler)f.get(n);Shadows.shadowOf(h.getLooper()).pause();h.removeCallbacksAndMessages(null);
  SharedPreferences p=c.getSharedPreferences("network-recovery",0);p.edit().clear().commit();
  Method act=NetworkRecovery.class.getDeclaredMethod("act",NetworkRecoveryPolicy.Action.class,long.class);act.setAccessible(true);
  Method restore=NetworkRecovery.class.getDeclaredMethod("restoreRadio",long.class);restore.setAccessible(true);
  act.invoke(n,NetworkRecoveryPolicy.Action.RESTART,100000L);
  assertTrue(p.getBoolean("restoreRadio",false));assertEquals(WifiManager.WIFI_STATE_DISABLED,wifi.getWifiState());
  // A delayed firmware disable must not clear rollback intent while still ON.
  Shadows.shadowOf(wifi).setWifiState(WifiManager.WIFI_STATE_ENABLED);assertEquals(true,restore.invoke(n,101000L));assertTrue(p.getBoolean("restoreRadio",false));
  Shadows.shadowOf(wifi).setWifiState(WifiManager.WIFI_STATE_DISABLED);restore.invoke(n,106000L);assertTrue(wifi.isWifiEnabled());restore.invoke(n,107000L);assertFalse(p.getBoolean("restoreRadio",true));
  WifiConfiguration unrelated=new WifiConfiguration();unrelated.SSID="\"Other home\"";wifi.addNetwork(unrelated);
  WifiConfiguration remembered=new WifiConfiguration();remembered.SSID="\"Family home\"";int saved=wifi.addNetwork(remembered);
  p.edit().putString("lastSsid",remembered.SSID).putInt("lastNetworkId",999).commit();
  Method reconnect=NetworkRecovery.class.getDeclaredMethod("reconnectSaved");reconnect.setAccessible(true);reconnect.invoke(n);
  assertTrue(n.report().toString().contains("select_saved_network"));
  assertEquals(saved,wifi.getConnectionInfo().getNetworkId());
  // A persisted rollback marker restores Wi-Fi without using wall clock.
  p.edit().putBoolean("restoreRadio",true).putLong("restoreAfter",0).commit();Shadows.shadowOf(wifi).setWifiState(WifiManager.WIFI_STATE_DISABLED);
  Field due=NetworkRecovery.class.getDeclaredField("restoreAfter");due.setAccessible(true);due.setLong(n,0);restore.invoke(n,120000L);assertTrue(wifi.isWifiEnabled());
  Shadows.shadowOf(wifi).setAccessWifiStatePermission(false);act.invoke(n,NetworkRecoveryPolicy.Action.ENABLE,130000L);assertTrue(n.report().toString().contains("action_denied"));Shadows.shadowOf(wifi).setAccessWifiStatePermission(true);
  restore.invoke(n,140000L);
  for(int transport:new int[]{NetworkCapabilities.TRANSPORT_WIFI,NetworkCapabilities.TRANSPORT_ETHERNET}){
   Network network=new Network(100+transport);NetworkInfo info=org.robolectric.shadows.ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,ConnectivityManager.TYPE_WIFI,0,true,true);
   NetworkCapabilities caps=new NetworkCapabilities().addTransportType(transport); // no Internet VALIDATED capability
   LinkProperties lp=new LinkProperties();lp.addLinkAddress(new LinkAddress(java.net.InetAddress.getByName("192.168.50.31"),24));
   Shadows.shadowOf(cm).addNetwork(network,info);Shadows.shadowOf(cm).setNetworkCapabilities(network,caps);Shadows.shadowOf(cm).setLinkProperties(network,lp);
   act.invoke(n,NetworkRecoveryPolicy.Action.RESTART,150000L);assertTrue(wifi.isWifiEnabled());assertFalse(p.getBoolean("restoreRadio",true));Shadows.shadowOf(cm).clearAllNetworks();
  }
  Shadows.shadowOf(wifi).setChangeWifiStatePermission(true);n.close();Shadows.shadowOf(h.getLooper()).idle();
  System.out.println("Network Android runtime: rollback-before-disable, delayed radio transition, persisted restore and denied mutation passed");
 }
}
