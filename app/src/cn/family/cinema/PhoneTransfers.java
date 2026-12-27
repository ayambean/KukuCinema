package cn.family.cinema;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** LAN inbox. Unapproved files are never projected into the children's catalog. */
final class PhoneTransfers {
    interface Probe { long duration(File path)throws Exception; }
    static final int CHUNK=384*1024;
    static final long RESERVE=256L*1024*1024,MAX=4L*1024*1024*1024;
    private static final int MAX_PENDING=30,MAX_FILES=500;
    private final File directory;
    private final State state;
    private final Probe probe;
    private final Set<String> scanning=new HashSet<>();
    private final Map<String,JSONObject> records=new LinkedHashMap<>();

    PhoneTransfers(File files,State state,Probe probe)throws Exception{
        this.state=state;this.probe=probe;directory=new File(files.getCanonicalFile(),"received-v1");
        if(!directory.getAbsoluteFile().equals(directory.getCanonicalFile()))throw new IOException("无效的收件箱目录");
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("无法建立本机收件箱");
        File[] filesOnDisk=directory.listFiles();
        if(filesOnDisk==null)throw new IOException("无法读取收件箱");
        for(File entry:filesOnDisk){
            String name=entry.getName();
            if(!name.matches("[0-9a-f]{48}[.]json([.]bak)?"))continue;
            String id=name.substring(0,48);
            if(records.containsKey(id))continue;
            try{
                JSONObject meta=new JSONObject(new String(index(id).readFully(),StandardCharsets.UTF_8));
                if(id.equals(meta.getString("id"))&&LocalFiles.video(meta.getString("name"))&&meta.getLong("size")>0)records.put(id,meta);
            }catch(Exception damaged){/* A damaged label cannot expose an unapproved file. */}
        }
    }
    private AtomicFile index(String id){return new AtomicFile(new File(directory,id+".json"));}
    private void save(JSONObject m)throws Exception{
        String id=m.getString("id");AtomicFile f=index(id);FileOutputStream out=f.startWrite();
        try{out.write(m.toString().getBytes(StandardCharsets.UTF_8));f.finishWrite(out);}
        catch(Exception e){f.failWrite(out);throw e;}
        records.put(id,m);
    }
    private JSONObject record(String id){
        JSONObject m=records.get(id);
        if(m==null)throw new IllegalArgumentException("传输任务不存在，请刷新收件箱");
        return m;
    }
    private File part(JSONObject m){return new File(directory,m.optString("id")+".part");}
    static File film(File files,String id,String suffix)throws IOException{
        if(!id.matches("[0-9a-f]{48}")||!suffix.matches("mp4|m4v|mkv|mov|webm|avi|ts"))
            throw new IOException("无效的手机片源");
        File f=new File(new File(files.getCanonicalFile(),"received-v1"),id+"."+suffix);
        if(!f.getCanonicalFile().equals(f.getAbsoluteFile()))throw new IOException("无效的存储位置");
        return f;
    }
    private File media(JSONObject m)throws IOException{return film(directory.getParentFile(),m.optString("id"),m.optString("extension"));}
    private void checkSpace(long bytes)throws IOException{
        if(directory.getUsableSpace()-RESERVE<bytes)throw new IOException("电视空间不足，需保留至少 256 MB 空闲空间");
    }
    private JSONObject info(JSONObject m,boolean approved)throws Exception{
        File movie=media(m);boolean done=movie.isFile()&&movie.length()==m.getLong("size")&&m.optLong("durationMs")>0;
        return new JSONObject().put("id",m.getString("id")).put("name",m.getString("name")).put("size",m.getLong("size"))
            .put("offset",done?movie.length():part(m).length()).put("ready",done).put("approved",approved)
            .put("scanning",scanning.contains(m.optString("id"))).put("durationMs",m.optLong("durationMs")).put("createdAt",m.optLong("createdAt"));
    }
    synchronized JSONObject list()throws Exception{
        JSONArray out=new JSONArray();Set<String> approved=state.phoneIds();
        List<JSONObject> sorted=new ArrayList<>(records.values());
        sorted.sort((a,b)->Long.compare(b.optLong("createdAt"),a.optLong("createdAt")));
        for(JSONObject m:sorted)out.put(info(m,approved.contains(m.getString("id"))));
        return new JSONObject().put("files",out).put("free",directory.getUsableSpace()).put("reserve",RESERVE).put("maxFile",MAX);
    }
    synchronized JSONObject start(JSONObject in)throws Exception{
        String name=in.getString("name").trim();
        if(name.length()>180||name.startsWith(".")||name.contains("/")||name.contains("\\")||name.matches("(?s).*\\p{Cntrl}.*")||!LocalFiles.video(name))
            throw new IllegalArgumentException("请选择 MP4、MOV、MKV、M4V、WEBM、AVI 或 TS 视频，文件名不超过 180 字");
        long size=in.getLong("size");
        if(size<32||size>MAX||in.getDouble("size")!=size)throw new IllegalArgumentException("视频无效或超过单个 4 GB 上限");
        String sample=in.getString("sample");
        if(sample.length()<12||sample.length()>24000||!sample.matches("[0-9a-zA-Z+/=,]+"))throw new IllegalArgumentException("文件识别信息不完整");
        String fingerprint=Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(sample.getBytes(StandardCharsets.US_ASCII)));
        Set<String> approved=state.phoneIds();int pending=0;
        for(JSONObject old:records.values()){
            String id=old.getString("id");
            if(!approved.contains(id))pending++;
            if(old.getLong("size")==size&&name.equals(old.optString("name"))&&fingerprint.equals(old.optString("sample"))){
                JSONObject result=info(old,approved.contains(id));
                // Mobile photo pickers may supply a new mtime for the same file.
                // Only permit this for an unfinished upload. The browser checks
                // the already written tail before sending the next byte.
                if(result.getBoolean("ready")&&old.optLong("modified")!=in.optLong("modified"))continue;
                if(!result.getBoolean("ready"))checkSpace(size-result.getLong("offset"));
                return result;
            }
        }
        if(pending>=MAX_PENDING||records.size()>=MAX_FILES)throw new IllegalArgumentException("收件箱已满，请先处理未完成的视频或清理不用的副本");
        checkSpace(size);
        JSONObject m=new JSONObject().put("id",State.token()).put("name",name).put("size",size).put("modified",in.optLong("modified"))
            .put("sample",fingerprint).put("extension",name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT))
            .put("createdAt",System.currentTimeMillis());
        save(m);return info(m,false);
    }
    synchronized JSONObject append(JSONObject in)throws Exception{
        String id=in.getString("id");JSONObject m=record(id);
        if(scanning.contains(id)||media(m).exists())throw new IllegalArgumentException("视频已进入校验或已传完");
        long offset=in.getLong("offset");String value=in.getString("data");
        if(value.isEmpty()||value.length()>CHUNK*4/3||offset<0||in.getDouble("offset")!=offset)throw new IllegalArgumentException("传输块无效");
        byte[] bytes=Base64.getDecoder().decode(value);
        if(bytes.length<1||bytes.length>CHUNK||offset>m.getLong("size")-bytes.length)throw new IllegalArgumentException("传输长度不匹配");
        File file=part(m);if(!file.getCanonicalFile().equals(file.getAbsoluteFile()))throw new IOException("存储位置异常");
        if(offset>file.length())throw new IllegalArgumentException("上传位置不一致，请重新选择原文件续传");
        boolean verify=in.optBoolean("verify");
        if(verify&&offset+bytes.length!=file.length())throw new IOException("续传位置已变化，请重新选择原文件");
        try(RandomAccessFile output=new RandomAccessFile(file,verify?"r":"rw")){
            long length=output.length();output.seek(offset);
            if(offset<length){
                if(offset+bytes.length>length)throw new IOException("传输位置不匹配，请续传");
                byte[] existing=new byte[bytes.length];output.readFully(existing);
                if(!Arrays.equals(existing,bytes))throw new IOException("文件内容与已传部分不符，请选择原视频，或取消原任务后重新传输");
            }else{
                if(verify)throw new IOException("无法确认已传内容");
                checkSpace(bytes.length);
                try{
                    output.write(bytes);
                    if((length>>22)!=(output.length()>>22)||output.length()==m.optLong("size"))output.getFD().sync();
                }catch(Exception e){output.setLength(length);throw e;}
            }
            return new JSONObject().put("offset",output.length());
        }
    }
    JSONObject finish(String id)throws Exception{
        final JSONObject m;final File file,target;
        synchronized(this){
            m=record(id);file=part(m);target=media(m);
            if(target.isFile()&&m.optLong("durationMs")>0)return info(m,state.phoneIds().contains(id));
            if(!file.isFile()||file.length()!=m.getLong("size"))throw new IOException("视频还没有传完，请继续传输");
            if(!scanning.add(id))throw new IOException("正在检查视频，请稍后刷新");
        }
        try{
            long duration=probe.duration(file);
            if(duration<1||duration>Integer.MAX_VALUE)throw new IOException("电视无法读取有效视频时长，请检查视频格式");
            synchronized(this){
                JSONObject completed=new JSONObject(m.toString()).put("durationMs",duration);
                save(completed);
                if(target.exists()||!file.renameTo(target))throw new IOException("保存视频失败，请检查电视存储");
                scanning.remove(id);return info(completed,false);
            }
        }finally{synchronized(this){scanning.remove(id);}}
    }
    synchronized JSONObject approve(JSONObject body)throws Exception{
        JSONArray ids=body.getJSONArray("ids"),candidates=new JSONArray();
        if(ids.length()==0||ids.length()>MAX_PENDING)throw new IllegalArgumentException("请选择待加入的影片");
        String album=body.optString("album","手机传片").trim();
        if(album.isEmpty())album="手机传片";
        if(album.length()>60||album.matches("(?s).*[\\\\/\\p{Cntrl}].*"))throw new IllegalArgumentException("系列名称最多 60 字，不能含路径或换行");
        for(int i=0;i<ids.length();i++){
            JSONObject m=record(ids.getString(i));
            if(!info(m,false).getBoolean("ready"))throw new IOException("还有影片未传完或文件已丢失，未加入片单");
            candidates.put(m);
        }
        return state.approvePhone(candidates,album);
    }
    synchronized JSONObject relink(JSONObject body)throws Exception{
        String id=body.getString("path");JSONObject m=record(id);
        if(scanning.contains(id)||state.phoneIds().contains(id)||!info(m,false).getBoolean("ready"))
            throw new IllegalArgumentException("请选择已传完且尚未入库的手机原片");
        return state.repairPhone(body,m);
    }
    synchronized JSONObject discard(String id)throws Exception{
        JSONObject m=record(id);
        if(scanning.contains(id)||state.phoneIds().contains(id))throw new IOException("请先从片单移出影片并等待校验结束");
        File file=media(m);
        for(File f:new File[]{file,part(m),new File(directory,id+".json.bak"),new File(directory,id+".json.new"),new File(directory,id+".json")})
            if(f.exists()&&!f.delete())throw new IOException("无法清理视频副本，请检查电视存储");
        records.remove(id);return new JSONObject().put("ok",true);
    }
}
