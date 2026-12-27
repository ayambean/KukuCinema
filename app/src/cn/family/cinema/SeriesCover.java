package cn.family.cinema;

import java.io.File;
import java.net.URI;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Optional local artwork. The original poster and scraped / user fields are never overwritten. */
final class SeriesCover {
    static final int MAX_BYTES=384000;
    static final int BODY_LIMIT=MAX_BYTES*4/3+8192;
    static final long DISK_LIMIT=96L*1024*1024;
    private static final Set<String> HOSTS=new HashSet<>(Arrays.asList(
            "www.youtube.com","www.cbeebies.com","www.yakkadee.com","steveandmaggie.com",
            "www.blocksuniverse.tv","www.wowenglish.com"));

    static byte[] bytes(JSONObject input){
        if("restore".equals(input.optString("action")))return null;
        if(!"set".equals(input.optString("action")))throw new IllegalArgumentException("请选择更换或恢复原封面");
        String encoded=input.optString("data");
        if(encoded.length()>MAX_BYTES*4/3)throw new IllegalArgumentException("封面图片太大");
        byte[] data;
        try{data=Base64.getDecoder().decode(encoded);}catch(IllegalArgumentException e){throw new IllegalArgumentException("图片编码有误");}
        if(data.length<16||data.length>MAX_BYTES||
                !((data[0]==(byte)255&&data[1]==(byte)216&&data[2]==(byte)255)||
                 (data[0]==(byte)137&&data[1]==80&&data[2]==78&&data[3]==71)))
            throw new IllegalArgumentException("请选择 JPG 或 PNG 封面");
        return data;
    }

    private static String field(JSONObject input,String key,int max){
        String text=input.optString(key).trim();
        if(text.length()>max||text.matches("(?s).*\\p{Cntrl}.*"))throw new IllegalArgumentException("封面文字过长或含有特殊字符");
        return text;
    }
    static JSONObject metadata(JSONObject input,byte[] bytes)throws Exception{
        String url=field(input,"url",512),source=field(input,"source",64);
        if(!url.isEmpty()){
            URI origin=new URI(url);
            if(!"https".equals(origin.getScheme())||!HOSTS.contains(origin.getHost())||
                    !origin.getHost().equals(origin.getRawAuthority())||source.isEmpty())
                throw new IllegalArgumentException("请选择可信的节目来源");
        }
        StringBuilder digest=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))digest.append(String.format(Locale.ROOT,"%02x",b&255));
        return new JSONObject().put("digest",digest.toString()).put("title",field(input,"caption",80))
                .put("summary",field(input,"summary",400)).put("source",source.isEmpty()?"家长上传":source).put("url",url);
    }
    static File file(File dir,String key,JSONObject cover){
        if(cover==null||key==null||!key.matches("[a-f0-9]{24}"))return null;
        String digest=cover.optString("digest");
        return digest.matches("[a-f0-9]{64}")?new File(dir,key+"-"+digest+".img"):null;
    }
    static void display(JSONObject group,JSONObject meta)throws JSONException{
        ProgrammeMetadata.display(group,meta);
        JSONObject cover=meta.optJSONObject("cover");
        if(cover==null)return;
        group.put("curated",true).put("poster",true).put("scraped",true)
                .put("artSource",cover.optString("source")).put("artUrl",cover.optString("url"));
        if(meta.optBoolean("manual"))return;
        if(!cover.optString("title").isEmpty())group.put("coverTitle",cover.optString("title"));
        if(!cover.optString("summary").isEmpty())group.put("summary",cover.optString("summary"));
    }
}
