package cn.family.cinema;

import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.zip.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;

/** Portable data only. Per-device credentials, signed computer URLs, logs and videos never enter it. */
final class FamilyArchive {
    static final int MAX_BYTES=12*1024*1024,MAX_RAW=32*1024*1024;
    private static final byte[] MAGIC="KUKU16\n".getBytes(StandardCharsets.US_ASCII);
    private static final int HEADER=MAGIC.length+16+12;
    static final String[] SETTINGS={"daily","single","rest","start","end","rulesSet","autoplay","episodePreviews",
        "volumeLeveling","restScreen","bearGreeting","speakCovers","showNumbers","fixedNumbers","gentleKeys","kidsHome",
        "fitMode","flexMinutes","schedule","bedtimeEnabled","quietFrom","quietTo","display","voice","favorites","later","bedtime","nextStory"};
    private static final String[] FIELDS={"id","title","source","album","phoneId","extension","macPath","localVolume","localPath",
        "shelfPath","fileSize","durationMs","storyNumber","originalNumber","collectionId","originalTitle","sourceDurationMs",
        "clipStartMs","clipEndMs","part","layoutId",DuplicateLinks.FIELD};
    private static final String[] META={"title","summary","storyNumber","manual","numberCounters"};
    static final class Plan {
        final JSONObject config=new JSONObject(),metadata=new JSONObject();
        final JSONArray items=new JSONArray();
        final List<JSONObject> points=new ArrayList<>();
        long created;
        int computers,phone,usb,links;
        JSONObject report()throws Exception{
            return new JSONObject().put("created",created).put("items",items.length()).put("points",points.size())
                .put("mac",computers).put("phone",phone).put("local",usb).put("links",links);
        }
    }
    private static JSONObject only(JSONObject obj,String[] keys)throws Exception{
        JSONObject result=new JSONObject();
        for(String key:keys)if(obj.has(key))result.put(key,obj.get(key));return result;
    }
    private static Cipher cipher(int mode,String phrase,byte[] header)throws Exception{
        if(phrase.length()<10||phrase.length()>128)throw new IllegalArgumentException("备份口令为 10–128 位");
        byte[] salt=Arrays.copyOfRange(header,MAGIC.length,MAGIC.length+16),iv=Arrays.copyOfRange(header,HEADER-12,HEADER);
        PBEKeySpec spec=new PBEKeySpec(phrase.toCharArray(),salt,210000,256);
        try{
            SecretKeyFactory f=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] key=f.generateSecret(spec).getEncoded();
            try{
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));cipher.updateAAD(header);return cipher;
            }finally{Arrays.fill(key,(byte)0);}
        }finally{spec.clearPassword();}
    }
    private static class Records {
        int size;
        void put(DataOutputStream out,JSONObject row)throws Exception{
            byte[] buf=row.toString().getBytes(StandardCharsets.UTF_8);size+=buf.length;
            if(size>MAX_RAW||buf.length>262144)throw new IOException("配置过大，无法打包");
            out.writeInt(buf.length);out.write(buf);
        }
        JSONObject get(DataInputStream in)throws Exception{
            int n=in.readInt();
            if(n<2||n>262144||(size+=n)>MAX_RAW)throw new IOException("备份内容过大");
            byte[] buf=new byte[n];in.readFully(buf);
            String text=new String(buf,StandardCharsets.UTF_8);
            int depth=0;boolean quoted=false;
            for(int i=0;i<text.length();i++){
                char ch=text.charAt(i);
                if(quoted&&ch=='\\'){i++;continue;}
                if(ch=='"')quoted=!quoted;
                if(!quoted){if(ch=='['||ch=='{')depth++;else if(ch==']'||ch=='}')depth--;}
                if(depth>12||depth<0)throw new IOException("无效的备份层级");
            }
            return new JSONObject(text);
        }
    }
    static byte[] pack(JSONObject data,Map<String,JSONObject> points,String pass)throws Exception{
        JSONArray items=data.getJSONArray("items");JSONObject meta=data.optJSONObject("seriesMetadata");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        Records records=new Records();
        try(DataOutputStream out=new DataOutputStream(new GZIPOutputStream(bytes))){
            out.writeLong(System.currentTimeMillis());records.put(out,only(data,SETTINGS));
            out.writeInt(items.length());
            for(int i=0;i<items.length();i++){
                JSONObject e=items.getJSONObject(i),clean=only(e,FIELDS);
                if(e.optString("source").isEmpty())clean.put("uri",e.getString("uri"));
                JSONObject p=points.get(e.getString("id"));if(p!=null)clean.put("checkpoint",p);
                records.put(out,clean);
            }
            out.writeInt(meta==null?0:meta.length());
            if(meta!=null)for(Iterator<String> it=meta.keys();it.hasNext();){
                String key=it.next();records.put(out,only(meta.getJSONObject(key),META).put("key",key));
            }
        }
        if(bytes.size()>MAX_BYTES-HEADER-16)throw new IOException("备份内容过大");
        byte[] header=new byte[HEADER];new SecureRandom().nextBytes(header);System.arraycopy(MAGIC,0,header,0,MAGIC.length);
        byte[] encrypted=cipher(Cipher.ENCRYPT_MODE,pass,header).doFinal(bytes.toByteArray());
        byte[] file=Arrays.copyOf(header,HEADER+encrypted.length);
        System.arraycopy(encrypted,0,file,HEADER,encrypted.length);return file;
    }
    private static String string(JSONObject row,String k,int max)throws Exception{
        if(!(row.opt(k) instanceof String))throw new IOException("无效的字段");
        String value=row.getString(k);
        if(value.isEmpty()||value.length()>max||value.matches("(?s).*[\\p{Cntrl}].*"))throw new IOException("字段长度异常");
        return value;
    }
    private static String path(JSONObject row,String k)throws Exception{
        String value=string(row,k,4096);
        if(value.startsWith("/")||value.contains("\\"))throw new IOException("不是相对路径");
        for(String part:value.split("/",-1))if(part.isEmpty()||part.startsWith(".")||part.equalsIgnoreCase("Android"))throw new IOException("路径无效");
        return value;
    }
    private static String identity(JSONObject row,String field)throws Exception{
        String value=string(row,field,100);
        if(!value.matches("[A-Za-z0-9_-]+"))throw new IOException("编号无效");return value;
    }
    private static void checkRange(JSONObject obj,String field,long min,long max)throws Exception{
        if(!obj.has(field))return;
        if(!(obj.get(field) instanceof Number)||obj.getDouble(field)!=obj.getLong(field)||obj.getLong(field)<min||obj.getLong(field)>max)
            throw new IOException("数值超出范围");
    }
    private static void checkConfig(JSONObject cfg)throws Exception{
        for(String flag:new String[]{"rulesSet","autoplay","episodePreviews","volumeLeveling","restScreen","bearGreeting","speakCovers",
            "showNumbers","fixedNumbers","gentleKeys","kidsHome","bedtimeEnabled"})if(cfg.has(flag))FamilySchedule.flag(cfg,flag);
        if(cfg.optBoolean("rulesSet")){
            FamilySchedule.integer(cfg,"daily",1,240);FamilySchedule.integer(cfg,"single",1,cfg.getInt("daily"));FamilySchedule.integer(cfg,"rest",1,120);
            if(Quota.minute(cfg.getString("start"))==Quota.minute(cfg.getString("end")))throw new IOException("时间无效");
        }
        if(cfg.has("fitMode"))FamilySchedule.validateFit(cfg,cfg);
        if(cfg.has("schedule"))cfg.put("schedule",FamilySchedule.validate(cfg.getJSONObject("schedule")));
        if(cfg.has("display"))cfg.put("display",SolarTheme.validate(cfg.getJSONObject("display")));
        if(cfg.has("voice")&&!Arrays.asList("gentle","sweet","male").contains(cfg.optString("voice")))throw new IOException("声音无效");
        if(cfg.optBoolean("bedtimeEnabled")&&Quota.minute(cfg.getString("quietFrom"))==Quota.minute(cfg.getString("quietTo")))throw new IOException("睡前时间无效");
        checkRange(cfg,"nextStory",1,100000);
    }
    private static JSONObject item(JSONObject row,Plan result,File root)throws Exception{
        JSONObject e=only(row,FIELDS);String id=identity(e,"id");string(e,"title",100);
        for(String key:new String[]{"storyNumber","originalNumber"})checkRange(e,key,1,99999);
        checkRange(e,"durationMs",0,Long.MAX_VALUE);checkRange(e,"fileSize",0,Long.MAX_VALUE);
        if(e.has("shelfPath"))string(e,"shelfPath",8192);
        switch(e.optString("source")){
            case "mac":
                path(e,"macPath");e.put("uri","").put("streamPath","");result.computers++;break;
            case "local":{
                String volume=string(e,"localVolume",128);if(volume.contains("/")||volume.contains("\\")||volume.startsWith("."))throw new IOException();
                String relative=path(e,"localPath");if(!LocalFiles.video(relative))throw new IOException();
                e.put("uri",("internal".equals(volume)?"/storage/emulated/0":"/storage/"+volume)+"/"+relative);result.usb++;break;
            }
            case "phone":
                e.put("uri",PhoneTransfers.film(root,string(e,"phoneId",48),string(e,"extension",5)).getPath());
                if(e.has("album"))string(e,"album",60);result.phone++;break;
            case "":{
                String uri=string(row,"uri",4096);
                if(uri.startsWith("/")){
                    if(!State.video(uri))throw new IOException();
                    File file=State.allowedFile(uri);
                    LocalFiles device=LocalFiles.device();JSONObject info=device.describe(file);
                    for(String key:new String[]{"source","localVolume","localPath","uri"})e.put(key,info.get(key));result.usb++;
                }else{
                    URI url=new URI(uri);if(!Arrays.asList("http","https").contains(url.getScheme())||url.getHost()==null||url.getUserInfo()!=null)throw new IOException();
                    e.put("uri",uri);result.links++;
                }
                break;
            }
            default:throw new IOException("不支持的片源");
        }
        if(VirtualEpisodes.split(e)){
            identity(e,"collectionId");identity(e,"layoutId");string(e,"originalTitle",100);
            FamilySchedule.integer(e,"part",1,VirtualEpisodes.LIMIT);
            long a=e.getLong("clipStartMs"),b=e.getLong("clipEndMs"),total=e.getLong("sourceDurationMs");
            if(total<2000||total>Integer.MAX_VALUE||a<0||b>total||b-a<1000||b-a!=e.getLong("durationMs"))throw new IOException("分集异常");
        }
        JSONObject p=row.optJSONObject("checkpoint");
        if(p!=null){
            for(String k:new String[]{"durationMs","positionMs","lastSeenAt"})checkRange(p,k,0,Long.MAX_VALUE);
            JSONObject clean=only(p,new String[]{"positionMs","durationMs","lastSeenAt"});
            clean.put("itemId",id).put("endReason",p.optBoolean("completed")?"completed":"mapped");result.points.add(clean);
        }
        return e;
    }
    static Plan unpack(byte[] file,String pass,File root)throws Exception{
        if(file.length<=HEADER+16||file.length>MAX_BYTES||!Arrays.equals(MAGIC,Arrays.copyOf(file,MAGIC.length)))
            throw new IllegalArgumentException("请选择酷酷影院 1.6 的加密备份文件");
        byte[] compressed;
        try{compressed=cipher(Cipher.DECRYPT_MODE,pass,Arrays.copyOf(file,HEADER)).doFinal(file,HEADER,file.length-HEADER);}
        catch(Exception e){throw new IllegalArgumentException("备份口令不正确或文件已损坏");}
        Plan result=new Plan();Records records=new Records();Set<String> ids=new HashSet<>();
        Map<String,JSONObject> lastPart=new HashMap<>();
        try(DataInputStream input=new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(compressed)))){
            result.created=input.readLong();
            JSONObject settings=only(records.get(input),SETTINGS);checkConfig(settings);
            for(String key:SETTINGS)if(settings.has(key))result.config.put(key,settings.get(key));
            int count=input.readInt();if(count<0||count>State.PLAYLIST_LIMIT)throw new IOException("片单过大");
            for(int i=0;i<count;i++){
                JSONObject e=item(records.get(input),result,root);
                if(!ids.add(e.getString("id")))throw new IOException("节目编号重复");
                if(VirtualEpisodes.split(e)){
                    JSONObject previous=lastPart.put(VirtualEpisodes.source(e),e);
                    if(previous==null){
                        if(e.getInt("part")!=1||VirtualEpisodes.start(e)!=0)throw new IOException();
                    }else if(e.getInt("part")!=previous.getInt("part")+1||VirtualEpisodes.end(previous)!=VirtualEpisodes.start(e)||
                            !previous.getString("layoutId").equals(e.getString("layoutId"))||previous.getLong("sourceDurationMs")!=e.getLong("sourceDurationMs")||
                            !previous.getString("uri").equals(e.getString("uri"))||!previous.optString("macPath").equals(e.optString("macPath")))throw new IOException();
                }
                result.items.put(e);
            }
            DuplicateLinks.validate(result.items,settings);
            for(JSONObject e:lastPart.values())if(ids.contains(VirtualEpisodes.source(e))||e.getInt("part")<2||
                    VirtualEpisodes.end(e)!=e.getLong("sourceDurationMs"))throw new IOException("分集缺失");
            for(String key:new String[]{"favorites","later","bedtime"})if(settings.has(key))FamilyLists.checked(settings.getJSONArray(key),ids);
            if(settings.optBoolean("bedtimeEnabled")&&settings.getJSONArray("bedtime").length()==0)throw new IOException();
            int meta=input.readInt();if(meta<0||meta>50000)throw new IOException();
            for(int i=0;i<meta;i++){
                JSONObject row=records.get(input);String key=string(row,"key",24);
                if(!key.matches("[a-f0-9]{24}"))throw new IOException();
                JSONObject clean=only(row,META);checkRange(clean,"storyNumber",1,99999);
                if(clean.has("title")&&clean.optString("title").length()>150||clean.optString("summary").length()>2000)throw new IOException();
                if(clean.has("numberCounters")){
                    JSONObject counters=clean.getJSONObject("numberCounters");
                    for(Iterator<String> keys=counters.keys();keys.hasNext();){String k=keys.next();if(!k.matches("[0-9]{1,5}"))throw new IOException();checkRange(counters,k,1,100000);}
                }
                result.metadata.put(key,clean);
            }
            if(input.read()!=-1)throw new IOException("多余内容");
        }catch(Exception malformed){throw new IllegalArgumentException("备份内容或分集信息异常，未更改片单");}
        return result;
    }
}
