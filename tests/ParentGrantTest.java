package cn.family.cinema;
import org.json.*;
import android.content.Context;
import java.nio.file.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
public class ParentGrantTest {
 public static void main(String[] args)throws Exception{
  Constructor<State> ctor=State.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);Context c=new Context(Files.createTempDirectory("grant-test").toFile());State s=ctor.newInstance(c);
  s.authenticate(new JSONObject().put("code",s.pairing()).put("password","parent-test-password").put("privacyAccepted",true),true);
  JSONObject grant=s.createParentGrant("Test iPhone");String id=grant.getString("id"),secret=grant.getString("secret"),challenge=State.token();
  Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.US_ASCII),"HmacSHA256"));byte[] signature=mac.doFinal(("cinema-parent-v1|"+id+"|"+challenge).getBytes(StandardCharsets.US_ASCII));StringBuilder proof=new StringBuilder();for(byte b:signature)proof.append(String.format("%02x",b&255));
  if(!s.verifyParentGrant(id,challenge,proof.toString()))throw new AssertionError("valid proof rejected");
  if(s.snapshot().toString().contains(secret)||s.statusSnapshot().toString().contains(id))throw new AssertionError("grant secret leaked");
  s=ctor.newInstance(c);if(!s.hasParentGrant(id)||!s.verifyParentGrant(id,challenge,proof.toString()))throw new AssertionError("grant not persistent");
  if(s.verifyParentGrant(id,State.token(),proof.toString()))throw new AssertionError("wrong challenge accepted");
  s.revokeParentGrant(id);if(s.hasParentGrant(id)||s.verifyParentGrant(id,challenge,proof.toString()))throw new AssertionError("revoked grant accepted");
  s.comfortSettings(new JSONObject().put("voice","male").put("episodePreviews",false));if(!s.voiceAsset("daily-end.m4a").equals("male/daily-end.wav")||s.episodePreviews())throw new AssertionError("comfort settings");
  System.out.println("Parent grants: signed challenge, persistence, no secret exposure, revocation and voice settings passed");
 }
}
