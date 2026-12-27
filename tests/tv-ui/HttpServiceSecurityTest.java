package cn.family.cinema;
import android.content.Context;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.io.*;
import java.net.*;
import java.lang.reflect.*;
import org.json.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28)
public class HttpServiceSecurityTest {
 LibraryService service;State state;Method handle;
 @Before public void setup()throws Exception{
  Context c=RuntimeEnvironment.getApplication();Constructor<State> constructor=State.class.getDeclaredConstructor(Context.class);constructor.setAccessible(true);state=constructor.newInstance(c);
  if(!state.configured())state.authenticate(new JSONObject().put("code",state.pairing()).put("password","test-parent-password").put("privacyAccepted",true),true);
  service=Robolectric.buildService(LibraryService.class).get();Field f=LibraryService.class.getDeclaredField("state");f.setAccessible(true);f.set(service,state);handle=LibraryService.class.getDeclaredMethod("handle",Socket.class);handle.setAccessible(true);
 }
 String request(String path,String body,String extra)throws Exception{
  return requestAt("192.168.0.2","192.168.0.3",path,body,extra);
 }
 String requestAt(String local,String peer,String path,String body,String extra)throws Exception{
  byte[] payload=body.getBytes("UTF-8");String h="POST "+path+" HTTP/1.1\r\nHost: "+local+":8765\r\nContent-Type: application/json\r\nContent-Length: "+payload.length+"\r\n"+extra+"\r\n";
  ByteArrayOutputStream input=new ByteArrayOutputStream();input.write(h.getBytes("ISO-8859-1"));input.write(payload);ByteArrayOutputStream output=new ByteArrayOutputStream();
  Socket fake=new Socket(){public InputStream getInputStream(){return new ByteArrayInputStream(input.toByteArray());}public OutputStream getOutputStream(){return output;}public InetAddress getLocalAddress(){try{return InetAddress.getByName(local);}catch(Exception e){throw new RuntimeException(e);}}public InetAddress getInetAddress(){try{return InetAddress.getByName(peer);}catch(Exception e){throw new RuntimeException(e);}}public void setSoTimeout(int t){}};
  handle.invoke(service,fake);return output.toString("UTF-8");
 }
 @Test public void tvLoopbackLoginPreservesOriginWithoutTrustingNull()throws Exception{
  String body="{\"password\":\"test-parent-password\"}";
  String login=requestAt("127.0.0.1","127.0.0.1","/api/login",body,"Origin: http://127.0.0.1:8765\r\n");
  assertTrue(login.startsWith("HTTP/1.1 200"));
  assertTrue(login.contains("Referrer-Policy: same-origin\r\n"));
  String cookie=login.split("Set-Cookie: ")[1].split(";")[0];
  assertTrue(requestAt("127.0.0.1","127.0.0.1","/api/state","{}","Origin: http://127.0.0.1:8765\r\nCookie: "+cookie+"\r\n").startsWith("HTTP/1.1 200"));
  for(String origin:new String[]{"null","https://evil.test","http://127.0.0.1:8766","https://127.0.0.1:8765"}){
   String denied=requestAt("127.0.0.1","127.0.0.1","/api/login",body,"Origin: "+origin+"\r\n");
   assertTrue(denied.contains("请求来源不允许"));assertFalse(denied.contains("Set-Cookie:"));
  }
  assertTrue(request("/api/login",body,"Origin: http://192.168.0.2:8765\r\n").startsWith("HTTP/1.1 200"));
 }
 @Test public void protectedEndpointsRequireAuthentication()throws Exception{for(String p:new String[]{"/api/children/settings","/api/parts/info","/api/parts/chapters","/api/parts/save","/api/phone/list","/api/phone/start","/api/phone/chunk","/api/phone/finish","/api/phone/approve","/api/phone/delete","/api/playback/finish","/api/local/import","/api/local/status","/api/local/cancel","/api/files","/api/family/settings","/api/state","/api/history/clear","/api/metadata/settings","/api/display/open-settings"})assertTrue(request(p,"{}","").startsWith("HTTP/1.1 401"));}
 @Test public void crossOriginAndDuplicateHeadersFailClosed()throws Exception{assertTrue(request("/api/login","{}","Origin: https://evil.test\r\n").startsWith("HTTP/1.1 403"));assertEquals("",request("/api/login","{}","Host: evil.test\r\n"));assertTrue(request("/api/login","{}","Transfer-Encoding: chunked\r\n").startsWith("HTTP/1.1 400"));}
 @Test public void loginSessionAndSettingsBoundary()throws Exception{
  String login=request("/api/login","{\"password\":\"test-parent-password\"}","");assertTrue(login.startsWith("HTTP/1.1 200"));String cookie=login.split("Set-Cookie: ")[1].split(";")[0];
  String extra="Cookie: "+cookie+"\r\n";String snapshot=request("/api/state","{}",extra);assertTrue(snapshot.startsWith("HTTP/1.1 200"));String body=snapshot.split("\r\n\r\n",2)[1];assertFalse(body.contains("test-parent-password"));assertFalse(body.contains("\"salt\""));
  assertTrue(request("/api/metadata/settings","{\"enabled\":true}",extra).startsWith("HTTP/1.1 200"));assertTrue(state.onlineMetadataEnabled());
  assertTrue(request("/api/history/clear","{\"password\":\"incorrect-password\"}",extra).startsWith("HTTP/1.1 400"));
  request("/api/logout","{}",extra);assertTrue(request("/api/state","{}",extra).startsWith("HTTP/1.1 401"));
 }

 @Test public void passkeyGrantChallengeIsSingleUseAndRevocable()throws Exception{
  assertTrue(request("/api/passkey/grant","{}","").startsWith("HTTP/1.1 401"));
  String login=request("/api/login","{\"password\":\"test-parent-password\"}","");String cookie=login.split("Set-Cookie: ")[1].split(";")[0],extra="Cookie: "+cookie+"\r\n";
  JSONObject grant=new JSONObject(request("/api/passkey/grant","{\"label\":\"Test device\"}",extra).split("\r\n\r\n",2)[1]);
  String id=grant.getString("id"),secret=grant.getString("secret");
  JSONObject challenge=new JSONObject(request("/api/passkey/challenge",new JSONObject().put("id",id).toString(),"").split("\r\n\r\n",2)[1]);String nonce=challenge.getString("challenge");
  javax.crypto.Mac mac=javax.crypto.Mac.getInstance("HmacSHA256");mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes("US-ASCII"),"HmacSHA256"));StringBuilder proof=new StringBuilder();for(byte b:mac.doFinal(("cinema-parent-v1|"+id+"|"+nonce).getBytes("US-ASCII")))proof.append(String.format("%02x",b&255));
  String body=new JSONObject().put("id",id).put("challenge",nonce).put("proof",proof.toString()).toString();String result=request("/api/passkey/login",body,"");assertTrue(result.startsWith("HTTP/1.1 200"));assertTrue(result.contains("Set-Cookie: family="));
  assertTrue(request("/api/passkey/login",body,"").startsWith("HTTP/1.1 403"));
  assertTrue(request("/api/passkey/revoke",new JSONObject().put("id",id).toString(),extra).startsWith("HTTP/1.1 200"));assertTrue(request("/api/passkey/challenge",new JSONObject().put("id",id).toString(),"").startsWith("HTTP/1.1 403"));
 }
 @Test public void independentClearsRequirePasswordAndNeverEraseDuringPlayback()throws Exception{
  String login=request("/api/login","{\"password\":\"test-parent-password\"}","");
  String extra="Cookie: "+login.split("Set-Cookie: ")[1].split(";")[0]+"\r\n";
  state.add(new JSONObject().put("title","清理范围测试").put("uri","https://example.test/check.mp4"));
  JSONObject item=state.snapshot().getJSONArray("items").getJSONObject(0);
  String id=item.getString("id"),endpoint="/api/history/clear";
  JSONObject body=new JSONObject().put("scope","history").put("password","test-parent-password");
  long quota=state.statusSnapshot().optLong("usedMs");
  state.watch.begin(item,"测试",4000,30000);
  assertTrue(request(endpoint,body.toString(),extra).startsWith("HTTP/1.1 400"));
  state.watch.finish("back",9000);
  assertTrue(request(endpoint,body.toString(),extra).startsWith("HTTP/1.1 200"));
  assertEquals(0,state.watch.report(0,Long.MAX_VALUE,0,1).getInt("total"));
  assertEquals(9000,state.watch.point(id).getLong("positionMs"));
  state.watch.begin(item,"测试",9000,30000);state.watch.finish("back",11000);
  assertTrue(request(endpoint,body.put("scope","x").toString(),extra).startsWith("HTTP/1.1 400"));
  assertTrue(request(endpoint,body.put("scope","progress").toString(),extra).startsWith("HTTP/1.1 200"));
  assertNull(state.watch.point(id));assertEquals(1,state.watch.report(0,Long.MAX_VALUE,0,1).getInt("total"));
  assertEquals(quota,state.statusSnapshot().optLong("usedMs"));
 }
}
