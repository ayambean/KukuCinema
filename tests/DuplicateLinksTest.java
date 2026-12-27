package cn.family.cinema;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import org.json.*;
import static cn.family.cinema.StateTest.*;

public class DuplicateLinksTest {
    static JSONObject row(String label)throws Exception{
        String id=UUID.randomUUID().toString();
        return new JSONObject().put("id",id).put("source","mac").put("title","S02E01 小船"+label)
            .put("macPath","小熊/第二季/S02E01 小船"+label+".mp4").put("durationMs",200000).put("fileSize",99)
            .put("streamPath","/stream/"+id).put("uri","http://example.test/stream/"+id);
    }
    static JSONObject request(boolean undo,long revision)throws Exception{
        return new JSONObject().put("action","preview").put("undo",undo).put("revision",revision);
    }
    static JSONObject apply(JSONObject req,JSONObject preview)throws Exception{
        return new JSONObject(req.toString()).put("action","apply").put("ticket",preview.getString("ticket"))
            .put("selected",new JSONArray().put(0)).put("confirmed",true);
    }
    public static void main(String[] args)throws Exception{
        JSONObject a=row("【原】"),b=row("[现]"),other=row("[二]");
        String old=a.getString("id"),live=b.getString("id");
        Map<String,String> match=Collections.singletonMap(old,live);
        Set<String> missing=Collections.singleton(old),healthy=Collections.singleton(live),none=Collections.emptySet();
        JSONArray all=new JSONArray().put(a).put(b);
        check(match.equals(DuplicateLinks.suggest(all,missing,healthy,none)),"unique approved pair");
        check(DuplicateLinks.suggest(all,missing,healthy,missing).isEmpty(),"saved item kept separate");
        check(DuplicateLinks.suggest(all,missing,none,none).isEmpty()&&DuplicateLinks.suggest(all,none,healthy,none).isEmpty(),"no offline or unknown candidate");
        check(DuplicateLinks.suggest(new JSONArray(all.toString()).put(other),missing,healthy,none).isEmpty(),"ambiguous originals");
        for(Object[] diff:new Object[][]{{"durationMs",200001},{"fileSize",80},{"title","S02E01 小鸟"},{"source","phone"},
                {"macPath","小熊/第三季/S02E01 小船.mp4"},{"macPath","另一个系列/第二季/S02E01 小船.mp4"}})
            check(!DuplicateLinks.eligible(a,new JSONObject(b.toString()).put((String)diff[0],diff[1])),"reject "+diff[0]);
        deny(()->DuplicateLinks.validate(new JSONArray(all.toString()).put(other.put(DuplicateLinks.FIELD,old)),new JSONObject().put("favorites",new JSONArray().put(other.getString("id")))));
        JSONArray bad=new JSONArray(all.toString());bad.getJSONObject(0).put(DuplicateLinks.FIELD,live);bad.getJSONObject(1).put(DuplicateLinks.FIELD,old);
        deny(()->DuplicateLinks.validate(bad,new JSONObject()));
        File dir=Files.createTempDirectory("cinema-display-links").toFile();
        FamilyRestTest.fixture(dir);write(dir,read(dir).put("items",all));State s=open(dir);
        s.watch.begin(a,"小熊",81680,200000);
        deny(()->s.setLinks(s.catalogRevision(),match,false));
        s.watch.finish("back",81680);
        long before=s.catalogRevision();
        s.toggleSaved("later",old);
        deny(()->s.setLinks(before,match,false));s.toggleSaved("later",old);
        check(s.rawItems().length()==2&&s.foldedCount()==0,"failed operation atomic");
        s.setLinks(before,match,false);
        check(s.rawItems().length()==2&&s.series().getJSONObject(0).getInt("count")==1,"display only");
        check(s.visibleId(old).equals(live)&&s.item(old)==null&&s.approved(live)&&!s.approved(old),"whitelist");
        check(s.watch.point(live)==null&&s.watch.point(old).getString("itemId").equals(old),"no point rewritten");
        check(s.homePlayback().getJSONObject(0).getString("itemId").equals(live)&&s.playbackHistory().length()==1,"home & recent");
        check(s.point(live).getLong("positionMs")==81680&&s.playbackPoint(live).getString("itemId").equals(live),"project old progress");
        deny(()->s.remove(live));deny(()->s.remove(old));deny(()->s.changeParts(new JSONObject().put("id",live)));
        deny(()->s.setLinks(before,match,true));
        s.watch.begin(b,"小熊",90000,200000);s.watch.finish("back",90000);
        State saved=open(dir);
        check(saved.foldedCount()==1&&saved.point(live).getLong("positionMs")==90000,"newest point after restart");
        check(saved.watch.point(old).getLong("positionMs")==81680&&saved.watch.points().size()==2,"original intact");
        check(saved.watch.report(0,Long.MAX_VALUE,0,10).getInt("total")==2,"raw history untouched");
        String phrase=FamilyRecoveryTest.PHRASE;
        File fresh=Files.createTempDirectory("cinema-display-migration").toFile();
        FamilyArchive.Plan restored=FamilyArchive.unpack(saved.exportFamily(phrase),phrase,fresh);
        State migrated=FamilyRestTest.fixture(fresh);
        migrated.restoreFamily(restored,migrated.revision,migrated.watch.clearRevision());
        check(migrated.foldedCount()==1&&migrated.point(live).getLong("positionMs")==90000,"migration");
        LibraryAudit audit=new LibraryAudit(migrated,e->"");
        try{
            JSONObject req=request(true,migrated.catalogRevision()),review=audit.review("parent",req);
            check(review.getJSONArray("rows").getJSONObject(0).getBoolean("hasProgress"),"review has progress flag");
            JSONObject accepted=apply(req,review);
            deny(()->audit.review("stranger",accepted));deny(()->audit.review("parent",new JSONObject(accepted.toString()).put("undo",false)));
            deny(()->audit.review("parent",new JSONObject(accepted.toString()).put("confirmed",false)));
            for(JSONArray selection:new JSONArray[]{new JSONArray(),new JSONArray().put(2),new JSONArray().put(-1),new JSONArray().put(0).put(0),new JSONArray().put("0")})
                deny(()->audit.review("parent",new JSONObject(accepted.toString()).put("selected",selection)));
            check(migrated.foldedCount()==1,"invalid review cannot mutate");
            audit.review("parent",accepted);deny(()->audit.review("parent",accepted));
            check(migrated.foldedCount()==0&&migrated.series().getJSONObject(0).getInt("count")==2,"undo");
            check(migrated.point(old).getLong("positionMs")==81680&&migrated.point(live).getLong("positionMs")==90000,"two original checkpoints");
        }finally{audit.close();}
        System.out.println("Display links: strict match, stale and invalid selections, playback guard, restart, latest progress, encrypted migration and undo passed");
    }
}
