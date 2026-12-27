package cn.family.cinema;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Private, whole-source snapshots. Only approved computer streams can be pinned. */
final class OfflineCopies {
    private final State state;
    private final File root;
    private volatile boolean busy,cancelled;
    private volatile String title="",note="可预存已批准的电脑影片",current="";
    private volatile long bytes,total;
    private volatile int completed,failed,count;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    static final long CAP=8L*1024*1024*1024;
    private static final String DIR="offline-v1";
    OfflineCopies(State state)throws Exception{
        this.state=state;root=new File(state.filesDir().getCanonicalFile(),DIR);
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("无法建立离线目录");
        if(!root.getAbsoluteFile().equals(root.getCanonicalFile()))throw new IOException("离线目录无效");
        File[] files=root.listFiles();
        if(files!=null)for(File f:files)if(f.getName().matches("[0-9a-f]{64}\\.part"))f.delete();
    }
    static String digest(byte[] bytes){
        StringBuilder out=new StringBuilder();String chars="0123456789abcdef";
        for(byte b:bytes)out.append(chars.charAt((b>>4)&15)).append(chars.charAt(b&15));
        return out.toString();
    }
    static String key(JSONObject e)throws Exception{
        if(!"mac".equals(e.optString("source")))throw new IOException("仅支持已批准的电脑片源");
        String value=VirtualEpisodes.source(e)+"\n"+e.getString("macPath");
        return digest(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
    private static JSONObject read(File f)throws Exception{
        if(!f.isFile()||f.length()>8192||!f.getAbsoluteFile().equals(f.getCanonicalFile()))throw new IOException("无效的缓存记录");
        return new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8));
    }
    static File ready(File files,JSONObject e){
        if(!"mac".equals(e.optString("source")))return null;
        try{
            File root=new File(files.getCanonicalFile(),DIR);
            if(!root.isDirectory())return null;
            String id=key(e);File f=new File(root,id+".video");
            if(!f.isFile()||!f.canRead()||f.length()<=0||!f.getAbsoluteFile().equals(f.getCanonicalFile()))return null;
            JSONObject m=read(new File(root,id+".json"));
            if(!id.equals(m.optString("key"))||m.optLong("size")!=f.length()||m.optLong("modified")!=f.lastModified())return null;
            return f;
        }catch(Exception ignored){return null;}
    }
    static HttpURLConnection open(JSONObject e,boolean head)throws Exception{
        String base=MacLibrary.address(e.getString("base")),path=e.getString("streamPath");
        if(!path.startsWith("/stream/")||path.contains("\r")||path.contains("\n")||path.contains("\\"))
            throw new IOException("片源地址无效");
        HttpURLConnection c=(HttpURLConnection)new URL(base+path).openConnection(Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(4000);c.setReadTimeout(12000);
        c.setRequestProperty("Accept-Encoding","identity");c.setRequestMethod(head?"HEAD":"GET");return c;
    }
    synchronized JSONObject start(JSONArray ids)throws Exception{
        if(busy)throw new IllegalArgumentException("已有缓存任务正在运行");
        if(ids.length()<1||ids.length()>20)throw new IllegalArgumentException("每次选择 1–20 集电脑片源");
        Map<String,String> selected=new LinkedHashMap<>();
        for(int i=0;i<ids.length();i++){
            String id=ids.getString(i);JSONObject e=state.computerSource(id);
            selected.put(key(e),id);
        }
        busy=true;cancelled=false;completed=failed=0;count=selected.size();bytes=total=0;title="";note="正在准备";
        worker.submit(()->{
            String failure="";
            try{
                for(String id:selected.values()){
                    if(cancelled)break;
                    try{
                        JSONObject e=state.computerSource(id);
                        current=key(e);title=e.optString("originalTitle",e.optString("title"));bytes=total=0;
                        if(ready(state.filesDir(),e)==null)download(id,e);
                        completed++;
                    }catch(Exception ex){
                        if(cancelled)break;
                        failed++;failure=ex instanceof IllegalArgumentException?ex.getMessage():"电脑片库离线、源文件变化或传输不完整";
                    }
                }
                note=cancelled?"已取消，已完成的副本仍保留":failed==0?"缓存完成":"部分未完成 · "+failure;
            }finally{current="";busy=false;}
        });
        return status();
    }
    private void check()throws IOException{
        if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    private void download(String id,JSONObject e)throws Exception{
        File tmp=new File(root,current+".part"),movie=new File(root,current+".video"),meta=new File(root,current+".json");
        HttpURLConnection c=open(e,false);
        try{
            note="正在下载原片";
            if(c.getResponseCode()!=200)throw new IOException("下载失败");
            total=c.getContentLengthLong();String stamp=c.getHeaderField("ETag");
            if(total<=0||total>PhoneTransfers.MAX)throw new IllegalArgumentException("单个原片需在 4 GB 以内且有明确大小");
            if(total>root.getUsableSpace()-PhoneTransfers.RESERVE||total>CAP-occupied())
                throw new IllegalArgumentException("电视空间不足，请清理离线副本。总缓存上限 8 GB，至少预留 256 MB");
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            byte[] buf=new byte[128*1024];long nextSpace=0;
            try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(tmp)){
                int r;
                while((r=in.read(buf))!=-1){
                    check();if(bytes+r>total)throw new IOException();
                    if(bytes>=nextSpace){
                        if(root.getUsableSpace()-PhoneTransfers.RESERVE<total-bytes)throw new IllegalArgumentException("电视可用空间不足");
                        nextSpace=bytes+4*1024*1024;
                    }
                    out.write(buf,0,r);hash.update(buf,0,r);bytes+=r;
                }
                out.getFD().sync();
            }
            if(bytes!=total||tmp.length()!=total)throw new EOFException();
            note="正在校验完整性";
            String checksum=digest(hash.digest());
            try(InputStream in=new FileInputStream(tmp)){
                int r;while((r=in.read(buf))!=-1){check();hash.update(buf,0,r);}
            }
            if(!checksum.equals(digest(hash.digest())))throw new IOException();
            HttpURLConnection confirm=open(e,true);
            try{
                if(confirm.getResponseCode()!=200||confirm.getContentLengthLong()!=total||
                        stamp!=null&&!stamp.equals(confirm.getHeaderField("ETag")))throw new IOException();
            }finally{confirm.disconnect();}
            check();
            synchronized(state){
                JSONObject latest=state.computerSource(id);
                if(!key(latest).equals(current)||!e.getString("streamPath").equals(latest.getString("streamPath")))throw new IOException();
                if(!tmp.renameTo(movie))throw new IOException();
                try{
                    JSONObject data=new JSONObject().put("key",current).put("title",title).put("size",total)
                        .put("modified",movie.lastModified()).put("sha256",checksum).put("stamp",stamp);
                    try(FileOutputStream out=new FileOutputStream(meta)){
                        out.write(data.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();
                    }
                    state.offlineChanged();
                }catch(Exception ex){movie.delete();meta.delete();throw ex;}
            }
        }finally{c.disconnect();tmp.delete();}
    }
    private long occupied(){
        long size=0;File[] files=root.listFiles();
        if(files!=null)for(File f:files)if(f.getName().endsWith(".video"))size+=f.length();
        return size;
    }
    synchronized JSONObject status()throws Exception{
        JSONArray stored=new JSONArray();File[] files=root.listFiles();
        if(files!=null)for(File f:files){
            if(!f.getName().matches("[a-f0-9]{64}\\.video"))continue;
            String key=f.getName().substring(0,64);JSONObject m;
            try{m=read(new File(root,key+".json"));}catch(Exception ex){m=new JSONObject();}
            boolean valid=m.optLong("size")==f.length()&&m.optLong("modified")==f.lastModified()&&key.equals(m.optString("key"));
            stored.put(new JSONObject().put("key",key).put("title",m.optString("title","未完成的副本")).put("size",f.length()).put("valid",valid));
        }
        return new JSONObject().put("busy",busy).put("note",note).put("title",title).put("bytes",bytes).put("total",total)
            .put("completed",completed).put("failed",failed).put("count",count).put("copies",stored)
            .put("used",occupied()).put("cap",CAP).put("available",Math.max(0,root.getUsableSpace()-PhoneTransfers.RESERVE));
    }
    synchronized JSONObject remove(String key)throws Exception{
        if(!key.matches("[0-9a-f]{64}")||busy)throw new IllegalArgumentException("请等待缓存任务结束并刷新列表");
        synchronized(state){
            if(state.mediaInUse())throw new IllegalArgumentException("请先退出播放，再移除离线副本");
            File movie=new File(root,key+".video");
            if(!movie.isFile()||!movie.delete())throw new IOException("副本不存在或暂时无法移除");
            new File(root,key+".json").delete();state.offlineChanged();
        }
        return status();
    }
    synchronized JSONObject cancel()throws Exception{cancelled=true;return status();}
    void close(){cancelled=true;worker.shutdownNow();}
}
