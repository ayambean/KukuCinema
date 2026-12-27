package cn.family.cinema;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public class PhoneTransfersTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static JSONObject send(String id,long pos,byte[] data)throws Exception{
        return new JSONObject().put("id",id).put("offset",pos).put("data",Base64.getEncoder().encodeToString(data));
    }
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("phone-inbox-").toFile();
        State s=FamilyRestTest.fixture(dir);
        byte[] bytes=new byte[PhoneTransfers.CHUNK*2+31];new Random(8).nextBytes(bytes);
        JSONObject input=new JSONObject().put("name","01. 飞机.mp4").put("size",bytes.length).put("modified",1400).put("sample","abcdefabcdefabcdef==");
        PhoneTransfers a=new PhoneTransfers(dir,s,file->{check(Arrays.equals(Files.readAllBytes(file.toPath()),bytes),"byte-identical upload");return 42000;});
        for(String invalid:new String[]{"../file.mp4","a/b.mp4","a\\b.mp4","video.html","bad.m3u8",".private.avi"}){
            StateTest.deny(()->a.start(new JSONObject(input.toString()).put("name",invalid)));
        }
        StateTest.deny(()->a.start(new JSONObject(input.toString()).put("size",PhoneTransfers.MAX+1)));
        StateTest.deny(()->PhoneTransfers.film(dir,"x","mp4"));
        String id=a.start(input).getString("id");
        StateTest.deny(()->a.append(send(id,5,bytes)));
        StateTest.deny(()->a.finish(id));
        JSONObject list=new JSONObject().put("album","周末").put("ids",new JSONArray().put(id));
        StateTest.deny(()->a.approve(list));
        byte[] one=Arrays.copyOfRange(bytes,0,PhoneTransfers.CHUNK);
        JSONObject first=send(id,0,one);int length=one.length;
        check(a.append(first).getInt("offset")==length,"first chunk");
        check(a.append(first).getInt("offset")==length,"lost response retry idempotent");
        one[0]++;StateTest.deny(()->a.append(send(id,0,one)));
        StateTest.deny(()->a.append(send(id,length+1,one)));
        check(s.phoneIds().isEmpty(),"not visible before approval");
        PhoneTransfers b=new PhoneTransfers(dir,StateTest.open(dir),file->{
            check(Arrays.equals(Files.readAllBytes(file.toPath()),bytes),"byte-identical after resume");return 42000;
        });
        check(b.start(input).getInt("offset")==length,"resume after restart");
        check(b.start(new JSONObject(input.toString()).put("modified",8122)).getString("id").equals(id),"mobile picker mtime drift");
        byte[] tail=Arrays.copyOfRange(bytes,length-32768,length);
        check(b.append(send(id,length-tail.length,tail).put("verify",true)).getInt("offset")==length,"resume verifies without appending");
        tail[10]^=1;
        StateTest.deny(()->b.append(send(id,length-tail.length,tail).put("verify",true)));
        StateTest.deny(()->b.append(send(id,length,tail).put("verify",true)));
        check(b.start(input).getInt("offset")==length,"no bytes changed after mismatched verification");
        b.append(send(id,length,Arrays.copyOfRange(bytes,length,length*2)));
        b.append(send(id,length*2,Arrays.copyOfRange(bytes,length*2,bytes.length)));
        check(b.finish(id).getBoolean("ready")&&b.finish(id).getBoolean("ready"),"idempotent finish");
        State after=StateTest.open(dir);check(after.phoneIds().isEmpty(),"complete still not approved");
        check(b.approve(list).getInt("added")==1&&b.approve(list).getInt("added")==0,"approval and dedup");
        StateTest.deny(()->b.discard(id));
        after=StateTest.open(dir);
        JSONObject group=after.series().getJSONObject(1);
        check(group.getString("title").equals("周末"),"album grouping");
        String item=group.getJSONArray("episodes").getJSONObject(0).getString("id");
        File stored=new File(after.item(item).getString("uri"));
        check(stored.isFile()&&stored.getParentFile().getName().equals("received-v1"),"controlled private location");
        after.watch.begin(after.item(item),"周末",25000,42000);after.watch.finish("back",25000);
        after.toggleSaved("later",item);
        String phrase="test-only-transfer-restore";
        File dest=Files.createTempDirectory("phone-relink-").toFile();
        State migrated=FamilyRestTest.fixture(dest);
        migrated.restoreFamily(FamilyArchive.unpack(after.exportFamily(phrase),phrase,dest),migrated.revision,migrated.watch.clearRevision());
        check(!migrated.item(item).optBoolean("available",true),"backup did not carry private video");
        PhoneTransfers receiving=new PhoneTransfers(dest,migrated,file->42000);
        String replacement=receiving.start(input).getString("id");
        JSONObject repair=new JSONObject().put("id",item).put("path",replacement).put("revision",migrated.catalogRevision());
        StateTest.deny(()->receiving.relink(repair));
        for(int at=0;at<bytes.length;at+=length)receiving.append(send(replacement,at,Arrays.copyOfRange(bytes,at,Math.min(at+length,bytes.length))));
        receiving.finish(replacement);receiving.relink(repair);check(!migrated.phoneIds().contains(replacement),"preview not approval");
        receiving.relink(repair.put("confirm",true));
        check(migrated.item(item).getBoolean("available")&&migrated.list("later").getString(0).equals(item)&&
            migrated.watch.point(item).getLong("positionMs")==25000,"new phone file attached to old bookmark");
        StateTest.deny(()->receiving.discard(replacement));
        after.remove(item);check(stored.isFile(),"removing never deletes video");
        PhoneTransfers c=new PhoneTransfers(dir,after,f->0);c.discard(id);check(!stored.exists(),"explicit private copy removal only");
        String bad=c.start(input).getString("id");
        c.append(send(bad,0,Arrays.copyOfRange(bytes,0,length)));c.append(send(bad,length,Arrays.copyOfRange(bytes,length,2*length)));
        c.append(send(bad,2*length,Arrays.copyOfRange(bytes,2*length,bytes.length)));
        StateTest.deny(()->c.finish(bad));check(!c.list().getJSONArray("files").getJSONObject(0).getBoolean("ready"),"failed inspection not publishable");
        c.discard(bad);
        System.out.println("Phone inbox: byte comparison, interrupted resume, idempotent retries, approval, removal, storage and format boundaries passed");
    }
}
