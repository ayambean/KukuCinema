package cn.family.cinema;

import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Scans are read-only. A parent must preview and explicitly select each batch of reversible display changes. */
final class LibraryAudit {
    interface Inspector { String check(JSONObject entry)throws Exception; }
    private final State state;
    private final Inspector inspector;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService analyzer=Executors.newSingleThreadExecutor();
    private final List<JSONObject> issues=new ArrayList<>();
    private volatile boolean running,cancel;
    private volatile String phase="尚未检查";
    private volatile int scanned,total,mediaCount,skipped;
    private long revision;
    private Map<String,String> candidates=Collections.emptyMap();
    private String batch="",ticket="",reviewer="";
    private long previewTime,previewRevision;
    private boolean reversing;
    private static final long PREVIEW_TTL=TimeUnit.MINUTES.toNanos(5);
    private void invalidate(){
        candidates=Collections.emptyMap();batch="";ticket="";reviewer="";
    }
    LibraryAudit(State state,Inspector inspector){this.state=state;this.inspector=inspector;}
    synchronized JSONObject start(boolean deep,boolean links)throws Exception{
        if(running)throw new IllegalArgumentException("正在体检，请稍候");
        invalidate();running=true;cancel=false;issues.clear();phase="检查集数";scanned=total=mediaCount=skipped=0;
        revision=state.catalogRevision();
        worker.submit(()->scan(deep,links));return status(0);
    }
    synchronized JSONObject status(int offset)throws Exception{
        int first=Math.min(issues.size(),Math.max(0,offset));JSONArray page=new JSONArray();
        for(int i=first;i<Math.min(issues.size(),first+40);i++)page.put(issues.get(i));
        return new JSONObject().put("busy",running).put("phase",phase).put("scanned",scanned).put("total",total)
            .put("checkedFormats",mediaCount).put("skipped",skipped).put("issues",page).put("count",issues.size())
            .put("offset",first).put("stale",revision!=0&&revision!=state.catalogRevision())
            .put("revision",state.catalogRevision()).put("foldable",candidates.size()).put("batch",batch)
            .put("folded",state.foldedCount());
    }
    // Only indices into a stable server-side preview are accepted. Clients cannot substitute target titles or IDs.
    synchronized JSONObject review(String session,JSONObject request)throws Exception{
        boolean undo=request.getBoolean("undo");
        long version=request.getLong("revision");
        if(running||session.isEmpty()||version!=state.catalogRevision()||
           (!undo&&(version!=revision||batch.isEmpty()||!batch.equals(request.optString("batch")))))
            throw new IllegalArgumentException("片库或体检结果已变化，请重新核对");
        Map<String,String> pairs=undo?DuplicateLinks.stored(state.rawItems()):candidates;
        if(pairs.isEmpty())throw new IllegalArgumentException("没有可以处理的地址，请刷新");
        String action=request.getString("action");
        if("preview".equals(action)){
            JSONArray rows=new JSONArray();Map<String,JSONObject> points=state.watch.points();
            for(Map.Entry<String,String> e:pairs.entrySet()){
                rows.put(new JSONObject().put("old",e.getKey()).put("live",e.getValue())
                    .put("hasProgress",points.containsKey(e.getKey())));
            }
            ticket=State.token();reviewer=session;previewTime=System.nanoTime();previewRevision=version;reversing=undo;
            return new JSONObject().put("rows",rows).put("ticket",ticket).put("revision",version);
        }
        if(!"apply".equals(action)||!Boolean.TRUE.equals(request.opt("confirmed"))||
            ticket.isEmpty()||!ticket.equals(request.optString("ticket"))||!session.equals(reviewer)||
            previewRevision!=version||reversing!=undo||System.nanoTime()-previewTime>=PREVIEW_TTL)
            throw new IllegalArgumentException("请重新预览并确认所选地址");
        JSONArray indices=request.getJSONArray("selected");
        if(indices.length()==0||indices.length()>pairs.size())throw new IllegalArgumentException("请勾选要处理的地址");
        List<String> keys=new ArrayList<>(pairs.keySet());
        Map<String,String> selected=new LinkedHashMap<>();
        for(int i=0;i<indices.length();i++){
            int k=indices.optInt(i,-1);
            if(!(indices.get(i) instanceof Integer)||k<0||k>=keys.size()||selected.containsKey(keys.get(k)))
                throw new IllegalArgumentException("选择有误，请重新核对");
            String key=keys.get(k);selected.put(key,pairs.get(key));
        }
        JSONObject result=state.setLinks(version,selected,undo);
        invalidate();return result;
    }
    synchronized JSONObject cancel()throws Exception{if(running){cancel=true;invalidate();}return status(0);}
    void close(){cancel=true;worker.shutdownNow();analyzer.shutdownNow();}
    private synchronized void flag(String kind,JSONObject e,String message)throws Exception{
        issues.add(new JSONObject().put("kind",kind).put("id",e.optString("id")).put("title",e.optString("originalTitle",e.optString("title")))
            .put("source",e.optString("source")).put("message",message));
    }
    private void numbers(JSONArray groups)throws Exception{
        for(int i=0;i<groups.length()&&!cancel;i++){
            JSONObject group=groups.getJSONObject(i);JSONArray seasons=group.getJSONArray("seasons");
            for(int j=0;j<seasons.length();j++){
                JSONObject season=seasons.getJSONObject(j);JSONArray episodes=season.getJSONArray("episodes");
                SortedSet<Integer> seen=new TreeSet<>();
                Set<String> sources=new HashSet<>();
                for(int k=0;k<episodes.length();k++){
                    JSONObject e=episodes.getJSONObject(k);if(!sources.add(VirtualEpisodes.source(e)))continue;
                    int number=SeriesCatalog.episode(e.optString("originalTitle",e.optString("title")));
                    if(number>0&&!seen.add(number))flag("number",e,"与同季另一文件的集号相同，请核对第 "+number+" 集");
                }
                int previous=0;
                for(int num:seen){
                    if(previous>0&&num>previous+1)flag("gap",group,"第 "+season.getInt("number")+" 季可能缺少第 "+(previous+1)+(num==previous+2?"":"–"+(num-1))+" 集");
                    previous=num;
                }
            }
        }
    }
    private static HttpURLConnection direct(String uri)throws Exception{
        URL url=new URL(uri);
        if(!"http".equals(url.getProtocol())&&!"https".equals(url.getProtocol()))throw new IOException();
        HttpURLConnection c=(HttpURLConnection)url.openConnection(Proxy.NO_PROXY);
        c.setRequestMethod("HEAD");c.setInstanceFollowRedirects(false);c.setConnectTimeout(4000);c.setReadTimeout(5000);return c;
    }
    private static void sample(InputStream in,MessageDigest md,int count)throws IOException{
        byte[] chunk=new byte[8192];
        while(count>0){int n=in.read(chunk,0,Math.min(chunk.length,count));if(n<0)throw new EOFException();md.update(chunk,0,n);count-=n;}
    }
    static String fingerprint(File file,JSONObject mac,long size)throws Exception{
        if(size<=0)throw new IOException("视频为空");
        int amount=(int)Math.min(size,32768L);
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        for(long offset:new long[]{0L,(size-amount)/2,size-amount}){
            if(file!=null){
                try(FileInputStream in=new FileInputStream(file)){in.getChannel().position(offset);sample(in,md,amount);}
            }else{
                HttpURLConnection c=OfflineCopies.open(mac,false);
                try{
                    c.setRequestProperty("Range","bytes="+offset+"-"+(offset+amount-1));
                    if(c.getResponseCode()!=206||c.getContentLengthLong()!=amount)throw new IOException();
                    try(InputStream in=c.getInputStream()){sample(in,md,amount);}
                }finally{c.disconnect();}
            }
            if(size<=amount)break;
        }
        return size+":"+OfflineCopies.digest(md.digest());
    }
    private String sampleOf(JSONObject entry,long size)throws Exception{
        if("mac".equals(entry.optString("source"))&&!entry.optBoolean("offline"))
            return fingerprint(null,state.computerSource(entry.getString("id")),size);
        return fingerprint(new File(entry.getString("uri")),null,size);
    }
    private void scan(boolean deep,boolean links){
        try{
            numbers(state.series());
            LinkedHashMap<String,JSONObject> sources=new LinkedHashMap<>();
            JSONArray approved=state.rawItems();
            for(int i=0;i<approved.length();i++){
                JSONObject e=approved.getJSONObject(i);
                if(e.has(DuplicateLinks.FIELD))continue;
                String source=VirtualEpisodes.source(e);
                if(!sources.containsKey(source))sources.put(source,e);
            }
            total=sources.size();Map<String,JSONObject> uriSeen=new HashMap<>();
            Map<Long,JSONObject> sizes=new HashMap<>();Map<String,JSONObject> fingerprints=new HashMap<>();
            Set<Long> compared=new HashSet<>();boolean serverDown=false,probeStalled=false;
            Set<String> missing=new HashSet<>(),healthy=new HashSet<>();
            for(JSONObject raw:sources.values()){
                if(cancel||revision!=state.catalogRevision())break;
                phase="检查片源";String id=raw.getString("id");boolean mac="mac".equals(raw.optString("source"));
                try{
                    JSONObject e=state.item(id);if(e==null)continue;
                    if(!e.optBoolean("available",true)){
                        flag("missing",e,mac?"请重新关联电脑片库":"文件已移动、设备未连接或尚未授予读取权限");continue;
                    }
                    String uri=e.optString("uri");
                    JSONObject previous=uriSeen.put(uri,e);
                    if(previous!=null&&!uri.isEmpty())flag("duplicate",e,"与《"+previous.optString("title")+"》的来源地址相同");
                    long size=0;
                    if(uri.startsWith("/")){
                        File file=new File(uri);if(!file.isFile()||!file.canRead()||file.length()==0){flag("missing",e,"文件不存在、不可读取或为空");continue;}
                        size=file.length();
                    }else if(mac||links){
                        if(mac&&serverDown){skipped++;continue;}
                        HttpURLConnection c=null;
                        try{
                            c=mac?OfflineCopies.open(state.computerSource(id),true):direct(uri);
                            int code=c.getResponseCode();
                            if(code==404||code==410){if(mac)missing.add(id);flag("missing",e,"片源已失效或文件位置变化");continue;}
                            if(code<200||code>=300){flag("unknown",e,"服务器未确认可读，返回 "+code+"，请手动试播");continue;}
                            size=c.getContentLengthLong();
                            if(size==0){flag("missing",e,"文件为空");continue;}
                        }catch(IOException ex){
                            if(mac)serverDown=true;
                            flag("unknown",e,mac?"电脑暂时无法连接，其余电脑片源将跳过":"直链暂时无法确认，请手动试播");continue;
                        }finally{if(c!=null)c.disconnect();}
                    }else{skipped++;continue;}
                    long expected=raw.optLong("fileSize");
                    if(expected>0&&size>0&&size!=expected)flag("changed",e,"文件大小变化，请确认仍是原节目");
                    else if(mac&&size>0&&!e.optBoolean("offline")&&!uri.startsWith("/"))healthy.add(id);
                    if(size>0&&(mac||uri.startsWith("/"))){
                        JSONObject first=sizes.get(size);
                        if(first==null)sizes.put(size,raw);
                        else if(previous==null){
                            try{
                                if(compared.add(size)){
                                    JSONObject resolved=state.item(first.getString("id"));
                                    fingerprints.put(sampleOf(resolved,size),first);
                                }
                                String key=sampleOf(e,size);JSONObject same=fingerprints.get(key);
                                if(same!=null)flag("duplicate",e,"与《"+same.optString("title")+"》大小及内容抽样相同，请核对");
                                else fingerprints.put(key,raw);
                            }catch(Exception failed){flag("unknown",e,"大小相同，但内容抽样未完成");}
                        }
                    }
                    if(deep&&(mac||uri.startsWith("/"))){
                        if(probeStalled){skipped++;continue;}
                        phase="检查电视解码能力";
                        Future<String> task=analyzer.submit(()->inspector.check(e));
                        try{
                            String warning=task.get(6,TimeUnit.SECONDS);mediaCount++;
                            if(!warning.isEmpty())flag("format",e,warning);
                        }catch(TimeoutException stalled){
                            task.cancel(true);probeStalled=true;flag("unknown",e,"解码检查超时，后续仅检查文件");
                        }catch(ExecutionException failed){flag("unknown",e,"无法解析视频轨道，请手动试播");}
                    }
                }catch(Exception ex){flag("unknown",raw,"暂时无法检查此片源");}
                finally{scanned++;}
            }
            if(!cancel&&revision==state.catalogRevision()){
                phase="核对失效地址";
                Map<String,String> proposed=state.findLinks(revision,missing,healthy);
                synchronized(this){
                    if(!cancel&&revision==state.catalogRevision()&&!proposed.isEmpty()){
                        batch=State.token();candidates=proposed;
                    }
                }
            }
            phase=cancel?"已取消":revision!=state.catalogRevision()?"片单发生变化，请重新检查":"体检完成";
        }catch(Exception failure){phase="未能完成，请刷新后重试";}
        finally{running=false;}
    }
}
