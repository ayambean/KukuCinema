package cn.family.cinema;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.file.*;
public class SecurityRegressionTest {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("cinema-security-").toFile();State s=StateTest.open(dir);
  check(!s.autoStart()&&!s.networkRecoveryEnabled(),"fresh install does not autostart or change Wi-Fi");
  JSONObject setup=new JSONObject().put("code",s.pairing()).put("password","test-only-password");
  StateTest.deny(()->s.authenticate(setup,true));check(!s.configured(),"consent required before storing account");
  s.authenticate(setup.put("privacyAccepted",true),true);
  check(!s.onlineMetadataEnabled(),"no implicit remote title disclosure");s.onlineMetadataSettings(true);check(StateTest.open(dir).onlineMetadataEnabled(),"explicit choice persists");s.onlineMetadataSettings(false);
  long started=System.nanoTime();StateTest.deny(()->s.authenticate(new JSONObject().put("password",new String(new char[60000])),false));check(System.nanoTime()-started<1000000000L,"oversized password rejected before KDF");
  s.add(new JSONObject().put("title","example").put("uri","https://example.com/1.mp4"));JSONObject item=s.snapshot().getJSONArray("items").getJSONObject(0);
  s.watch.begin(item,"example",0,60000);StateTest.deny(()->s.watch.clear());s.watch.progress(1000,1000,60000);s.watch.finish("back",1000);
  JSONObject disk=StateTest.read(dir);disk.put("usedMs",12000);StateTest.write(dir,disk);State reloaded=StateTest.open(dir);reloaded.watch.clear();check(reloaded.watch.report(0,Long.MAX_VALUE,0,10).getInt("total")==0,"records removed");check(StateTest.read(dir).getLong("usedMs")==12000,"clearing history preserves quota");
  check(HttpSafety.localPeer(InetAddress.getByName("192.168.50.1")),"private LAN allowed");check(!HttpSafety.localPeer(InetAddress.getByName("8.8.8.8")),"public source blocked");
  check(PosterLimits.sample(8,30000)>=32,"tall compressed poster is downsampled on height");
  check(PosterLimits.sample(30000,8)>=32,"wide poster is downsampled on width");
  check(PosterLimits.sample(100000,100000)==0&&PosterLimits.sample(-1,100)==0&&PosterLimits.sample(8000,8000)==0,"invalid or decompression-bomb dimensions rejected");
  Socket fake=new Socket(){public InputStream getInputStream(){return new ByteArrayInputStream(new byte[]{1,2});}public void setSoTimeout(int n){}};
  HttpSafety.DeadlineInput input=new HttpSafety.DeadlineInput(fake,15);check(input.read()==1,"within deadline");Thread.sleep(25);StateTest.deny(()->input.read());
  System.out.println("Security: guardian consent, metadata opt-in, password bounds, history deletion preserves quota, LAN source and total request deadline passed");
 }
}
