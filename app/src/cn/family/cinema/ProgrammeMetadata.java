package cn.family.cinema;

import java.io.*;
import java.net.URI;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** A programme lookup is an overlay. It can never rewrite an episode or a parent's original files. */
final class ProgrammeMetadata {
    interface Client {
        JSONObject request(JSONObject mac,JSONObject query)throws Exception;
    }
    interface Validator { void check(byte[] bytes)throws Exception; }
    static final Client SERVER=(mac,query)->MacLibrary.request(mac.getString("address"),"/v1/metadata",mac.getString("token"),query);
    private static final Set<String> HOSTS=new HashSet<>(Arrays.asList(
            "www.bluey.tv","www.peppapig.com","www.pawpatrol.com","www.cbeebies.com","www.blocksuniverse.tv",
            "steveandmaggie.com","www.pbs.org","www.shaunthesheep.com","animotion.media","www.octonauts.com",
            "animaccord.com","www.nick.com","iview.abc.net.au","www.tvmaze.com","zh.wikipedia.org"));
    private static final Set<String> STATES=new HashSet<>(Arrays.asList("review","temporary","none","partial","matched"));
    private static String field(JSONObject result,String key,int max){
        String value=result.optString(key,"").trim();
        return value.length()>max||value.matches("(?s).*\\p{Cntrl}.*")?"":value;
    }
    private static String link(JSONObject response,String key){
        String s=field(response,key,512);
        try{
            URI u=new URI(s);
            if("https".equals(u.getScheme())&&HOSTS.contains(u.getHost())&&u.getHost().equals(u.getRawAuthority()))return s;
        }catch(Exception ignored){}
        return "";
    }
    final JSONObject info;
    final byte[] picture;
    ProgrammeMetadata(JSONObject result,Validator validator)throws Exception{
        String status=result.optString("matchStatus");
        if(result.optInt("metadataVersion")!=2||!STATES.contains(status))
            throw new IOException("请先将电脑片库更新到 1.6.2，再匹配中文资料");
        boolean matched=status.equals("matched")||status.equals("partial");
        info=new JSONObject().put("matchStatus",status).put("matched",matched)
            .put("metadataVersion",2).put("lookupUnavailable",result.optBoolean("lookupUnavailable"))
            .put("title",field(result,"title",100)).put("summary",matched?field(result,"summary",400):"")
            .put("source",matched?field(result,"source",64):"").put("sourceUrl",matched?link(result,"sourceUrl"):"");
        JSONArray years=result.optJSONArray("years"),clean=new JSONArray();
        if(years!=null)for(int i=0;i<Math.min(10,years.length());i++){
            String y=years.optString(i);
            if(y.matches("(19|20)[0-9]{2}"))clean.put(y);
        }
        if(clean.length()>0)info.put("years",clean);
        String encoded=result.optString("posterBase64"),art=field(result,"artSource",64);
        boolean local=art.equals("同文件夹封面")||art.equals("本地视频画面");
        if(!encoded.isEmpty()&&(matched||local)){
            picture=SeriesCover.bytes(new JSONObject().put("action","set").put("data",encoded));
            validator.check(picture);
            StringBuilder digest=new StringBuilder();
            for(byte b:MessageDigest.getInstance("SHA-256").digest(picture))digest.append(String.format(Locale.ROOT,"%02x",b&255));
            info.put("digest",digest.toString()).put("artSource",art).put("artUrl",local?"":link(result,"artUrl"))
                .put("wide",result.optBoolean("wide"));
        }else picture=null;
    }
    JSONObject preview()throws Exception{
        JSONObject out=new JSONObject(info.toString());
        if(picture!=null)out.put("posterBase64",Base64.getEncoder().encodeToString(picture));
        return out;
    }
    void stage(File target)throws Exception{
        if(picture==null)return;
        if(target==null)throw new IOException("系列编号有误");
        File dir=target.getParentFile();
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("无法创建资料目录");
        if(target.isFile())return;
        long bytes=picture.length;
        File[] files=dir.listFiles();
        if(files!=null)for(File f:files)bytes+=f.length();
        if(bytes>SeriesCover.DISK_LIMIT)throw new IOException("自动封面空间已满，请先在家长管理中还原部分封面");
        File tmp=File.createTempFile("art-",".tmp",dir);
        try{
            try(FileOutputStream stream=new FileOutputStream(tmp)){
                stream.write(picture);stream.getFD().sync();
            }
            if(!tmp.renameTo(target))throw new IOException("无法保存节目封面");
        }finally{if(tmp.exists())tmp.delete();}
    }
    static void display(JSONObject group,JSONObject meta)throws JSONException{
        JSONObject info=meta.optJSONObject("discovery");
        if(info==null)return;
        if(!meta.has("cover")){
            group.put("scraped",true).put("matchStatus",info.optString("matchStatus"))
                .put("lookupUnavailable",info.optBoolean("lookupUnavailable"));
            if(info.has("years"))group.put("years",info.getJSONArray("years"));
        }
        if(!meta.has("cover")&&info.has("digest")){
            group.put("poster",true).put("wide",info.optBoolean("wide"))
                .put("artSource",info.optString("artSource")).put("artUrl",info.optString("artUrl"));
        }
        if(meta.optBoolean("manual")||!info.optBoolean("matched"))return;
        if(!info.optString("title").isEmpty()){
            group.put("title",info.optString("title")).put("coverTitle",info.optString("title"));
        }
        if(!info.optString("summary").isEmpty()){
            group.put("summary",info.optString("summary")).put("source",info.optString("source"))
                .put("sourceUrl",info.optString("sourceUrl"));
        }
    }
}
