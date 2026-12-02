package cn.family.cinema;
import org.json.*;
import java.nio.file.*;
import java.io.*;
public class FamilyFeaturesTest {
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("cinema-family-").toFile();State state=StateTest.open(dir);
  StateTest.check(!state.showNumbers()&&!state.volumeLeveling()&&!state.exitPasswordRequired(),"new optional settings default off");
  StateTest.deny(()->state.familySettings(new JSONObject().put("exitPasswordRequired",true)));
  state.authenticate(new JSONObject().put("code",state.pairing()).put("password","family-test-password").put("privacyAccepted",true).put("exitPasswordRequired",true),true);
  StateTest.check(state.exitPasswordRequired(),"first setup can opt into exit password");
  state.familySettings(new JSONObject().put("showNumbers",true).put("volumeLeveling",true));
  State reload=StateTest.open(dir);StateTest.check(reload.showNumbers()&&reload.volumeLeveling()&&reload.exitPasswordRequired(),"all flags persisted, partial update retains others");
  StateTest.deny(()->reload.familySettings(new JSONObject().put("showNumbers",false).put("volumeLeveling","true")));
  StateTest.check(reload.showNumbers(),"invalid mixed update is atomic");
  reload.authenticate(new JSONObject().put("password","family-test-password"),false);
  JSONObject snapshot=reload.clientSnapshot(-1,false);StateTest.check(snapshot.getBoolean("exitPasswordRequired")&&!snapshot.has("password")&&!snapshot.has("salt"),"settings reported without password verifier");
  reload.familySettings(new JSONObject().put("exitPasswordRequired",false));StateTest.check(!StateTest.open(dir).exitPasswordRequired(),"can disable while retaining parent password");
  System.out.println("Family features: defaults, setup opt-in, persistence, atomic validation and password privacy passed");
 }
}
