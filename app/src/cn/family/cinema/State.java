package cn.family.cinema;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.text.SimpleDateFormat;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class State {
    static final int PLAYLIST_LIMIT=10000;
    volatile String volumeLevelingStatus="等待播放";
    private static State instance;
    static synchronized State get(Context c) { if (instance == null) instance = new State(c); return instance; }
    private final AtomicFile disk;
    private final AtomicFile usageDisk;
    private static final String[] USAGE_KEYS={"day","usedMs","sessionMs","lastPlay","lastSeen","gentleRest"};
    private JSONArray indexedItems;private final Map<String,JSONObject> itemIndex=new HashMap<>();
    private Object cachedItems,cachedMeta;private long libraryRevision=System.currentTimeMillis();
    private JSONObject data;
    private JSONObject activeEpisode;
    private final String pairing = String.format(Locale.US, "%08d", new SecureRandom().nextInt(100000000));
    private int failures;
    private long retryAfter;
    volatile long revision;
    volatile String serverError = "";
    volatile String networkNotice = "";
    volatile String networkLabel="网络：检查中",macLabel="服务器：检查中";
    volatile boolean networkOnline,macOnline;
    final WatchLog watch;
    private final File posterDirectory;
    private String displayCacheKey="";private JSONObject displayCache;
    private JSONArray catalogCache=new JSONArray();

    private State(Context c) {
        disk = new AtomicFile(new File(c.getFilesDir(), "family.json"));
        usageDisk=new AtomicFile(new File(c.getFilesDir(),"usage.json"));
        try { data = new JSONObject(new String(disk.readFully(), StandardCharsets.UTF_8)); }
        catch (FileNotFoundException e) { data = new JSONObject(); }
        catch (Exception e) { throw new IllegalStateException("观看记录无法读取，已停止启动以避免丢失限制", e); }
        try{JSONObject saved=new JSONObject(new String(usageDisk.readFully(),StandardCharsets.UTF_8));if(saved.optString("epoch").equals(data.optString("usageEpoch","legacy"))){JSONObject values=saved.getJSONObject("values");for(String key:USAGE_KEYS){data.remove(key);if(values.has(key))data.put(key,values.get(key));}}}
        catch(FileNotFoundException absent){}catch(Exception e){throw new IllegalStateException("观看计时无法读取，已保留数据并停止启动",e);}
        // Preserve the complete pre-upgrade state inside app-private storage before changing quota layout.
        for(String backupName:new String[]{"before-capacity-10000.json","before-beta6.json","before-v1.1.0.json"}){File capacityBackup=new File(c.getFilesDir(),backupName);
        if(data.has("items")&&!capacityBackup.exists()){AtomicFile backup=new AtomicFile(capacityBackup);FileOutputStream out=null;try{out=backup.startWrite();out.write(data.toString().getBytes(StandardCharsets.UTF_8));backup.finishWrite(out);}catch(Exception e){if(out!=null)try{backup.failWrite(out);}catch(Exception ignored){}throw new IllegalStateException("扩容前备份失败，原数据已保留",e);}}
        }
        posterDirectory=new File(c.getFilesDir(),"posters");posterDirectory.mkdirs();
        try{migrateSeries();}catch(Exception e){throw new IllegalStateException("系列资料升级失败，原有数据已保留",e);}
        // Preserve the existing household's explicit/legacy choices; fresh installs opt in.
        if(!data.has("installationDefaultsV1")){try{JSONObject n=stateCopy();boolean existing=n.has("password");if(!n.has("autoStart"))n.put("autoStart",existing);if(!n.has("networkRecovery"))n.put("networkRecovery",existing);n.put("installationDefaultsV1",true);commit(n);}catch(Exception e){throw new IllegalStateException("设置升级失败，原数据已保留",e);}}
        try{watch=new WatchLog(c.getFilesDir());}catch(Exception e){throw new IllegalStateException("观看日志无法读取",e);}
    }
    private void migrateSeries()throws Exception{
        if(data.optInt("catalogVersion")>=5)return;
        File before=new File(posterDirectory.getParentFile(),"catalog-before-v5.json");
        if(data.has("items")&&!before.exists()){AtomicFile backup=new AtomicFile(before);FileOutputStream out=null;try{out=backup.startWrite();out.write(data.toString().getBytes(StandardCharsets.UTF_8));backup.finishWrite(out);}catch(Exception e){if(out!=null)backup.failWrite(out);throw e;}}
        JSONObject n=stateCopy(),metadata=editableMetadata(n);if(metadata==null)metadata=new JSONObject();JSONArray items=n.optJSONArray("items");
        if(items!=null)for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);String old=data.optInt("catalogVersion")>=4?SeriesCatalog.previousKey(item):SeriesCatalog.legacyKey(item),key=SeriesCatalog.key(item);if(!old.equals(key)&&!metadata.has(key)&&metadata.has(old)){metadata.put(key,copy(metadata.getJSONObject(old)));File image=poster(old);if(image!=null){AtomicFile target=new AtomicFile(new File(posterDirectory,key+".img"));FileOutputStream out=null;try{out=target.startWrite();try(InputStream in=new FileInputStream(image)){byte[] bytes=new byte[8192];int count;while((count=in.read(bytes))!=-1)out.write(bytes,0,count);}target.finishWrite(out);}catch(Exception e){if(out!=null)target.failWrite(out);throw e;}}}}
        n.put("seriesMetadata",metadata).put("catalogVersion",5);commit(n);
    }
    synchronized boolean configured() { return data.has("password"); }
    synchronized String pairing() { return configured() ? "" : pairing; }
    private static JSONObject copy(JSONObject obj) throws JSONException { return new JSONObject(obj.toString()); }
    // Catalog objects are immutable between commits. Only catalog mutations clone them.
    private JSONObject stateCopy()throws JSONException{
        JSONObject small=new JSONObject();Iterator<String> keys=data.keys();while(keys.hasNext()){String k=keys.next();if(!k.equals("items")&&!k.equals("seriesMetadata"))small.put(k,data.get(k));}
        JSONObject result=copy(small);for(String k:new String[]{"items","seriesMetadata"})if(data.has(k))result.put(k,data.get(k));return result;
    }
    private JSONArray editableItems(JSONObject n)throws JSONException{JSONArray a=n.optJSONArray("items");a=a==null?new JSONArray():new JSONArray(a.toString());n.put("items",a);return a;}
    private JSONObject editableMetadata(JSONObject n)throws JSONException{JSONObject m=n.optJSONObject("seriesMetadata");m=m==null?new JSONObject():copy(m);n.put("seriesMetadata",m);return m;}
    private void commitUsage(JSONObject next)throws Exception{
        JSONObject values=new JSONObject();for(String key:USAGE_KEYS)if(next.has(key))values.put(key,next.get(key));
        JSONObject saved=new JSONObject().put("epoch",data.optString("usageEpoch","legacy")).put("values",values);FileOutputStream out=null;
        try{out=usageDisk.startWrite();out.write(saved.toString().getBytes(StandardCharsets.UTF_8));usageDisk.finishWrite(out);data=next;revision++;}
        catch(Exception e){if(out!=null)usageDisk.failWrite(out);throw e;}
    }
    private void commit(JSONObject next) throws Exception {
        FileOutputStream out = null;
        try {
            next.put("usageEpoch",UUID.randomUUID().toString());
            boolean changed=next.optJSONArray("items")!=data.optJSONArray("items")||next.optJSONObject("seriesMetadata")!=data.optJSONObject("seriesMetadata");
            out = disk.startWrite(); out.write(next.toString().getBytes(StandardCharsets.UTF_8));
            disk.finishWrite(out); data = next; revision++;if(changed)libraryRevision++;
        } catch (Exception e) { if (out != null) disk.failWrite(out); throw e; }
    }
    static String token() { byte[] b = new byte[24]; new SecureRandom().nextBytes(b); return hex(b); }
    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder(); for (byte b : bytes) s.append(String.format(Locale.US, "%02x", b & 255)); return s.toString();
    }
    private static String hash(String password, String salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt.getBytes(StandardCharsets.UTF_8), 120000, 256);
        try { return hex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded()); }
        finally { spec.clearPassword(); }
    }
    private static boolean equal(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
    synchronized void authenticate(JSONObject input, boolean setup) throws Exception {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now < retryAfter) throw new IllegalArgumentException("尝试次数过多，请 5 分钟后再试");
        String pass = input.optString("password");
        if(pass.length()<8||pass.length()>128)throw new IllegalArgumentException("管理员密码应为 8–128 位");
        boolean ok = setup ? !configured() && equal(pairing, input.optString("code"))
            : configured() && equal(data.optString("password"), hash(pass, data.optString("salt")));
        if (!ok) {
            if (++failures >= 5) { failures = 0; retryAfter = now + 300000; }
            throw new IllegalArgumentException("配对码或密码不正确");
        }
        if (setup) {
            if(!input.optBoolean("privacyAccepted",false))throw new IllegalArgumentException("请由监护人阅读并同意本地数据处理说明");
            if (pass.length() < 8 || pass.length() > 128) throw new IllegalArgumentException("请设置 8–128 位管理员密码");
            JSONObject next = stateCopy(); String salt = token();
            next.put("privacyAcceptedAt",System.currentTimeMillis()).put("privacyVersion",1);
            next.put("salt", salt).put("password", hash(pass, salt)).put("items", new JSONArray()).put("exitPasswordRequired",input.optBoolean("exitPasswordRequired",false));
            commit(next);
        }
        failures = 0;
    }
    synchronized JSONObject createParentGrant(String label)throws Exception{
        if(!configured())throw new IllegalStateException("请先设置家长密码");JSONObject n=stateCopy(),grants=n.optJSONObject("parentGrants");if(grants==null)grants=new JSONObject();if(grants.length()>=16)throw new IllegalArgumentException("最多保存 16 个通行密钥，请先删除旧设备");
        String id=token(),secret=token();grants.put(id,new JSONObject().put("secret",secret).put("label",label.substring(0,Math.min(60,label.length()))));n.put("parentGrants",grants);commit(n);return new JSONObject().put("id",id).put("secret",secret);
    }
    synchronized boolean hasParentGrant(String id){JSONObject grants=data.optJSONObject("parentGrants");return grants!=null&&id.matches("[a-f0-9]{48}")&&grants.has(id);}
    synchronized boolean verifyParentGrant(String id,String challenge,String proof)throws Exception{
        if(!hasParentGrant(id)||!challenge.matches("[a-f0-9]{48}")||!proof.matches("[a-f0-9]{64}"))return false;
        String secret=data.getJSONObject("parentGrants").getJSONObject(id).getString("secret");javax.crypto.Mac mac=javax.crypto.Mac.getInstance("HmacSHA256");mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(StandardCharsets.US_ASCII),"HmacSHA256"));byte[] bytes=mac.doFinal(("cinema-parent-v1|"+id+"|"+challenge).getBytes(StandardCharsets.US_ASCII));StringBuilder expected=new StringBuilder();for(byte b:bytes)expected.append(String.format(Locale.ROOT,"%02x",b&255));return equal(expected.toString(),proof);
    }
    synchronized void revokeParentGrant(String id)throws Exception{JSONObject n=stateCopy(),grants=n.optJSONObject("parentGrants");if(grants!=null){if(id.equals("all"))n.remove("parentGrants");else grants.remove(id);commit(n);}}
    private String day(long now) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(now)); }
    private JSONObject normalized(long now) throws Exception {
        JSONObject n = stateCopy(); String today = day(now), prior = n.optString("day", today);
        // A rollback never resets quota. A forward date permits the new day's allowance.
        if (today.compareTo(prior) > 0) n.put("usedMs", 0).put("sessionMs", 0);
        if (today.compareTo(prior) >= 0) n.put("day", today);
        long last = n.optLong("lastPlay", 0);
        if (last > 0 && now >= last && now - last >= n.optInt("rest", 10) * 60000L) n.put("sessionMs", 0);
        return n;
    }
    private boolean insideWindow(JSONObject n,long now){Calendar cal=Calendar.getInstance();cal.setTimeInMillis(now);return Quota.inWindow(cal.get(Calendar.HOUR_OF_DAY)*60+cal.get(Calendar.MINUTE),Quota.minute(n.optString("start","17:00")),Quota.minute(n.optString("end","20:00")));}
    private boolean clockReady(JSONObject n,long now){
        long last=Math.max(n.optLong("lastSeen",0),n.optLong("lastPlay",0));
        JSONObject rest=n.optJSONObject("gentleRest");
        if(rest!=null&&"session".equals(rest.optString("type")))last=Math.max(last,rest.optLong("until")-n.optInt("rest",10)*60000L);
        return now+120000>=last&&day(now).compareTo(n.optString("day",day(now)))>=0;
    }
    private String hardReason(JSONObject n,long now){
        return Quota.blocked(configured(),n.optBoolean("rulesSet"),n.optBoolean("locked"),!clockReady(n,now),true,0,0,n.optInt("daily",30),n.optInt("single",15));
    }
    private String heldRest(JSONObject n,long now){JSONObject rest=n.optJSONObject("gentleRest");if(rest==null)return "";String type=rest.optString("type");return type.equals("daily")?(day(now).equals(rest.optString("day"))?type:""):(now<rest.optLong("until")?type:"");}
    private String softKind(JSONObject n,long now){String held=heldRest(n,now);if(!held.isEmpty())return held;if(n.optLong("usedMs")>=n.optInt("daily",30)*60000L)return "daily";if(n.optLong("sessionMs")>=n.optInt("single",15)*60000L)return "session";return insideWindow(n,now)?"":"window";}
    synchronized String restKind()throws Exception{long now=System.currentTimeMillis();JSONObject n=normalized(now);return hardReason(n,now).isEmpty()?softKind(n,now):"";}
    static String restMessage(String type){return type.equals("daily")?"今天已达到观看上限啦，明天再看吧":type.equals("session")?"这次的观看时间到了，我们休息一下再看吧":"现在到休息时间了，我们下次再看吧";}
    private String reason(JSONObject n, long now) {String hard=hardReason(n,now);if(!hard.isEmpty())return hard;String soft=softKind(n,now);return soft.isEmpty()?"":restMessage(soft);}
    private long windowRemaining(JSONObject n,long now){if(!insideWindow(n,now))return 0;int end=Quota.minute(n.optString("end","20:00"));Calendar c=Calendar.getInstance();c.setTimeInMillis(now);c.set(Calendar.HOUR_OF_DAY,end/60);c.set(Calendar.MINUTE,end%60);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);if(c.getTimeInMillis()<=now)c.add(Calendar.DATE,1);return c.getTimeInMillis()-now;}
    private long available(JSONObject n,long now){return Math.max(0,Math.min(windowRemaining(n,now),Math.min(n.optInt("daily",30)*60000L-n.optLong("usedMs"),n.optInt("single",15)*60000L-n.optLong("sessionMs"))));}
    private String limitingKind(JSONObject n,long now){long daily=n.optInt("daily",30)*60000L-n.optLong("usedMs"),single=n.optInt("single",15)*60000L-n.optLong("sessionMs"),window=windowRemaining(n,now);return daily<=single&&daily<=window?"daily":single<=window?"session":"window";}
    synchronized JSONObject beginEpisodeFromPosition(String id,long durationMs,long positionMs)throws Exception{
        long remaining=durationMs>0?Math.max(1,durationMs-Math.max(0,Math.min(positionMs,durationMs))):0;
        return beginEpisode(id,remaining);
    }
    synchronized JSONObject beginEpisode(String id,long durationMs)throws Exception{
        long now=System.currentTimeMillis();JSONObject n=normalized(now);String blocked=reason(n,now);if(item(id)==null)throw new IllegalArgumentException("该视频已移出片单");if(!blocked.isEmpty())throw new IllegalArgumentException(blocked);
        activeEpisode=new JSONObject().put("id",id).put("token",token()).put("day",day(now)).put("finite",durationMs>0).put("ending",durationMs>0&&available(n,now)<durationMs?limitingKind(n,now):"");return copy(activeEpisode);
    }
    private boolean sameEpisode(String token,String id){return activeEpisode!=null&&activeEpisode.optString("token").equals(token)&&activeEpisode.optString("id").equals(id);}
    synchronized boolean mayContinueEpisode(String token,String id)throws Exception{
        if(!sameEpisode(token,id)||item(id)==null)return false;long now=System.currentTimeMillis();JSONObject n=normalized(now);
        if(!hardReason(n,now).isEmpty())return false;
        if(activeEpisode.optBoolean("finite"))return true;
        n.put("usedMs",Math.max(0,n.optLong("usedMs")-1)).put("sessionMs",Math.max(0,n.optLong("sessionMs")-1));return reason(n,now).isEmpty();
    }
    synchronized int reserveEpisode(String token,String id,int requestedMs)throws Exception{
        if(!sameEpisode(token,id)||item(id)==null)return 0;long now=System.currentTimeMillis();JSONObject n=normalized(now);
        if(!hardReason(n,now).isEmpty())return 0;int charge=Math.max(0,Math.min(10000,requestedMs));
        if(!activeEpisode.optBoolean("finite")){if(!reason(n,now).isEmpty())return 0;charge=(int)Math.min(charge,available(n,now));}
        if(charge==0)return 0;n.put("usedMs",n.optLong("usedMs")+charge).put("sessionMs",n.optLong("sessionMs")+charge).put("lastPlay",now).put("lastSeen",Math.max(now,n.optLong("lastSeen")));commitUsage(n);return charge;
    }
    synchronized String episodeEnding(String token,long remainingMediaMs)throws Exception{
        if(activeEpisode==null||!activeEpisode.optString("token").equals(token)||!activeEpisode.optBoolean("finite"))return "";
        if(activeEpisode.optString("ending").isEmpty()){long now=System.currentTimeMillis();JSONObject n=normalized(now);String soft=softKind(n,now);if(!soft.isEmpty()||available(n,now)<remainingMediaMs)activeEpisode.put("ending",soft.isEmpty()?limitingKind(n,now):soft);}
        return activeEpisode.optString("ending");
    }
    synchronized String endEpisode(String token,boolean completed)throws Exception{
        if(activeEpisode==null||!activeEpisode.optString("token").equals(token))return "";
        JSONObject episode=activeEpisode;activeEpisode=null;if(!completed)return "";long now=System.currentTimeMillis();JSONObject n=normalized(now);String type=softKind(n,now);
        if(type.isEmpty()&&!episode.optString("ending").isEmpty())type=day(now).equals(episode.optString("day"))?episode.optString("ending"):"session";if(type.isEmpty())return "";
        JSONObject rest=new JSONObject().put("type",type).put("day",day(now));
        if(type.equals("session"))rest.put("until",now+n.optInt("rest",10)*60000L);
        if(type.equals("window")){int start=Quota.minute(n.optString("start","17:00"));Calendar c=Calendar.getInstance();c.setTimeInMillis(now);c.set(Calendar.HOUR_OF_DAY,start/60);c.set(Calendar.MINUTE,start%60);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);if(c.getTimeInMillis()<=now)c.add(Calendar.DATE,1);rest.put("until",c.getTimeInMillis());}
        n.put("gentleRest",rest);commitUsage(n);return type;
    }
    synchronized JSONObject snapshot() throws Exception {
        return snapshotAt(System.currentTimeMillis());
    }
    // Explicit time keeps boot clock rollback and subsequent correction reproducible in tests.
    synchronized JSONObject snapshotAt(long now) throws Exception {return snapshotAt(now,true);}
    synchronized JSONObject statusSnapshot()throws Exception{return snapshotAt(System.currentTimeMillis(),false);}
    synchronized JSONObject clientSnapshot(long known,boolean statusOnly)throws Exception{
        JSONObject out=snapshotAt(System.currentTimeMillis(),!statusOnly&&known!=libraryRevision);
        if(out.has("items")){JSONArray full=out.getJSONArray("items"),small=new JSONArray();for(int i=0;i<full.length();i++){JSONObject item=full.getJSONObject(i),entry=new JSONObject();for(String key:new String[]{"id","source","macPath","localVolume","localPath"})if(item.has(key))entry.put(key,item.get(key));small.put(entry);}out.put("items",small);}return out;
    }
    private JSONObject snapshotAt(long now,boolean catalog) throws Exception {
        JSONObject n = normalized(now);boolean ready=clockReady(n,now);
        JSONObject out = new JSONObject();
        for (String key : new String[]{"items", "rulesSet", "locked", "daily", "single", "rest", "start", "end", "day", "usedMs", "sessionMs"})
            if (n.has(key)&&(!key.equals("items")||catalog)) out.put(key, n.get(key));
        out.put("voice",voicePreset()).put("episodePreviews",episodePreviews()).put("showNumbers",showNumbers()).put("volumeLeveling",volumeLeveling()).put("exitPasswordRequired",exitPasswordRequired()).put("volumeLevelingStatus",volumeLevelingStatus);
        out.put("localOnly",localOnly());
        out.put("playlistLimit",PLAYLIST_LIMIT).put("configured", configured()).put("reason", reason(n, now)).put("revision", revision).put("clockReady",ready);
        if(catalog)out.put("series",series()).put("catalogRevision",libraryRevision);
        out.put("libraryRevision",libraryRevision).put("autoplay",data.optBoolean("autoplay",true)).put("autoStart",autoStart()).put("networkRecovery",networkRecoveryEnabled()).put("onlineMetadata",onlineMetadataEnabled()).put("networkNotice",networkNotice);
        JSONObject mac=n.optJSONObject("macLibrary");
        out.put("macLibrary",new JSONObject().put("connected",mac!=null).put("address",mac==null?"":mac.optString("address")).put("label",mac==null?"电脑片库":mac.optString("label")).put("folder",mac==null?"":mac.optString("folder")).put("rootPath",mac==null?"":mac.optString("rootPath")));
        out.put("remainingSeconds", Math.max(0, (n.optInt("daily",30)*60000L-n.optLong("usedMs"))/1000));
        out.put("sessionRemainingSeconds", Math.max(0, (n.optInt("single",15)*60000L-n.optLong("sessionMs"))/1000));
        long until=n.optLong("sessionMs")>=n.optInt("single",15)*60000L?n.optLong("lastPlay")+n.optInt("rest",10)*60000L:0;
        String restType=heldRest(n,now);if(restType.equals("daily"))out.put("remainingSeconds",0);
        if(restType.equals("session")){out.put("sessionRemainingSeconds",0);until=n.getJSONObject("gentleRest").optLong("until");}
        // Unknown wall time is not a multi-year rest. Preserve the stored deadline and quotas;
        // once the system clock is corrected the next snapshot resumes the real countdown.
        out.put("restRemainingSeconds",ready?Math.min(n.optInt("rest",10)*60L,Math.max(0,(until-now+999)/1000)):0);
        out.put("display",displaySnapshot(now,ready));
        out.put("finishEpisode",true).put("finishingEpisode",activeEpisode!=null&&!activeEpisode.optString("ending").isEmpty());
        JSONObject current=watch.currentPlayback();out.put("currentPlayback",current==null?JSONObject.NULL:current);
        return out;
    }
    private JSONObject displaySnapshot(long now,boolean ready)throws Exception{
        JSONObject config=data.optJSONObject("display");if(config==null)config=new JSONObject();
        String key=(now/1000)+":"+ready+":"+config.toString();
        if(!key.equals(displayCacheKey)){displayCache=SolarTheme.snapshot(config,now,ready);displayCacheKey=key;}return copy(displayCache);
    }
    synchronized void displaySettings(JSONObject input)throws Exception{
        JSONObject existing=data.optJSONObject("display"),merged=existing==null?new JSONObject():copy(existing);
        for(String key:new String[]{"mode","city","latitude","longitude","timezone"})if(input.has(key))merged.put(key,input.get(key));
        JSONObject validated=SolarTheme.validate(merged);
        if("auto".equals(validated.optString("mode"))&&!validated.has("latitude"))throw new IllegalArgumentException("请先在家长手机端选择电视所在城市，再启用自动切换");
        JSONObject next=stateCopy();next.put("display",validated);commit(next);
    }
    // Reserve playback time before starting. Crashes may lose unused seconds, never grant extra time.
    synchronized int reserve(String id, int requestedMs) throws Exception {
        long now = System.currentTimeMillis(); JSONObject n = normalized(now);
        if (item(id) == null || !reason(n, now).isEmpty()) return 0;
        long left = Math.min(n.optInt("daily",30)*60000L-n.optLong("usedMs"), n.optInt("single",15)*60000L-n.optLong("sessionMs"));
        int charge = (int)Math.min(requestedMs, Math.max(0, left));
        if (charge == 0) return 0;
        n.put("usedMs", n.optLong("usedMs")+charge).put("sessionMs", n.optLong("sessionMs")+charge);
        n.put("lastPlay", now).put("lastSeen", Math.max(now,n.optLong("lastSeen")));
        commitUsage(n); return charge;
    }
    synchronized boolean mayContinue(String id) throws Exception {
        JSONObject n = normalized(System.currentTimeMillis());
        // Existing reserved seconds remain valid at the exact quota boundary.
        n.put("usedMs", Math.max(0,n.optLong("usedMs")-1)).put("sessionMs",Math.max(0,n.optLong("sessionMs")-1));
        return item(id) != null && reason(n,System.currentTimeMillis()).isEmpty();
    }
    synchronized JSONObject item(String id) throws Exception {
        JSONArray a=data.optJSONArray("items");if(a!=indexedItems){itemIndex.clear();if(a!=null)for(int i=0;i<a.length();i++){JSONObject item=a.getJSONObject(i);itemIndex.put(item.optString("id"),item);}indexedItems=a;}
        JSONObject found=itemIndex.get(id);if(found==null)return null;JSONObject result=copy(found);
        if("mac".equals(result.optString("source")))result.put("uri",macConfig().getString("address")+result.getString("streamPath"));
        if("local".equals(result.optString("source"))){try{File file=LocalFiles.device().resolve(result);result.put("uri",file.getPath()).put("available",file.isFile()&&file.canRead());}catch(Exception e){result.put("available",false);}}
        return result;
    }
    synchronized void rules(JSONObject input) throws Exception {
        int daily=input.getInt("daily"), single=input.getInt("single"), rest=input.getInt("rest");
        if (daily<1||daily>240||single<1||single>daily||rest<1||rest>120) throw new IllegalArgumentException("每天 1–240 分钟；单次不超过每天；休息 1–120 分钟");
        String start=input.getString("start"),end=input.getString("end");
        if (Quota.minute(start)==Quota.minute(end)) throw new IllegalArgumentException("开始和结束时间不能相同");
        JSONObject n=normalized(System.currentTimeMillis());
        n.remove("gentleRest");
        n.put("daily",daily).put("single",single).put("rest",rest).put("start",start).put("end",end).put("rulesSet",true);
        commit(n);
    }
    synchronized void lock(boolean locked) throws Exception { JSONObject n=stateCopy(); n.put("locked",locked); commit(n); }
    synchronized JSONArray series()throws Exception{
        JSONArray items=data.optJSONArray("items");JSONObject meta=data.optJSONObject("seriesMetadata");
        if(items!=cachedItems||meta!=cachedMeta){catalogCache=SeriesCatalog.build(items==null?new JSONArray():items,meta==null?new JSONObject():meta);cachedItems=items;cachedMeta=meta;}
        return catalogCache; // Read-only cache; callers must not modify it.
    }
    synchronized JSONObject seriesByKey(String key)throws Exception{JSONArray list=series();for(int i=0;i<list.length();i++)if(list.getJSONObject(i).getString("key").equals(key))return list.getJSONObject(i);throw new IllegalArgumentException("该系列已不在片单中");}
    synchronized JSONObject seriesForItem(String id)throws Exception{JSONObject item=item(id);return item==null?null:seriesByKey(SeriesCatalog.key(item));}
    synchronized String nextItem(String id)throws Exception{
        if(!data.optBoolean("autoplay",true))return "";JSONObject group=seriesForItem(id);if(group==null)return "";JSONArray episodes=group.getJSONArray("episodes");
        for(int i=0;i<episodes.length()-1;i++)if(episodes.getJSONObject(i).getString("id").equals(id))return episodes.getJSONObject(i+1).getString("id");return "";
    }
    synchronized JSONArray playbackHistory()throws Exception{
        JSONArray approved=data.optJSONArray("items");if(approved==null)approved=new JSONArray();
        JSONArray points=watch.recent(approved,300),groups=series();Map<String,JSONObject> lookup=new HashMap<>();
        for(int i=0;i<groups.length();i++){JSONObject group=groups.getJSONObject(i);JSONArray episodes=group.getJSONArray("episodes");for(int j=0;j<episodes.length();j++){JSONObject e=episodes.getJSONObject(j);lookup.put(e.getString("id"),new JSONObject().put("title",e.optString("title")).put("series",group.optString("title")).put("seriesKey",group.getString("key")));}}
        for(int i=0;i<points.length();i++){JSONObject point=points.getJSONObject(i),meta=lookup.get(point.getString("itemId"));if(meta!=null)for(String key:new String[]{"title","series","seriesKey"})point.put(key,meta.get(key));}
        return points;
    }
    synchronized JSONObject playbackPoint(String id)throws Exception{JSONArray recent=playbackHistory();for(int i=0;i<recent.length();i++)if(recent.getJSONObject(i).getString("itemId").equals(id))return recent.getJSONObject(i);return null;}
    synchronized boolean onlineMetadataEnabled(){return data.optBoolean("onlineMetadata",false);}
    synchronized void onlineMetadataSettings(boolean enabled)throws Exception{JSONObject n=stateCopy();n.put("onlineMetadata",enabled);commit(n);}
    synchronized boolean networkRecoveryEnabled(){return data.optBoolean("networkRecovery",true);}
    synchronized void networkRecoverySettings(boolean enabled)throws Exception{JSONObject n=stateCopy();n.put("networkRecovery",enabled);commit(n);}
    synchronized String macAddress(){JSONObject mac=data.optJSONObject("macLibrary");return mac==null?"":mac.optString("address");}
    synchronized boolean autoStart(){return data.optBoolean("autoStart",true);}
    synchronized void startupSettings(boolean enabled)throws Exception{JSONObject n=stateCopy();n.put("autoStart",enabled);commit(n);}
    synchronized boolean showNumbers(){return data.optBoolean("showNumbers",false);}
    synchronized boolean volumeLeveling(){return data.optBoolean("volumeLeveling",false);}
    synchronized boolean exitPasswordRequired(){return data.optBoolean("exitPasswordRequired",false);}
    synchronized void familySettings(JSONObject body)throws Exception{
        JSONObject n=stateCopy();
        for(String key:new String[]{"showNumbers","volumeLeveling","exitPasswordRequired"})if(body.has(key)){
            Object value=body.get(key);if(!(value instanceof Boolean))throw new IllegalArgumentException("设置必须为开或关");
            if(key.equals("exitPasswordRequired")&&(Boolean)value&&!configured())throw new IllegalArgumentException("请先设置家长密码");n.put(key,value);
        }
        commit(n);
    }
    synchronized String voicePreset(){return data.optString("voice","gentle");}
    synchronized boolean episodePreviews(){return data.optBoolean("episodePreviews",true);}
    synchronized void comfortSettings(JSONObject body)throws Exception{
        JSONObject n=stateCopy();if(body.has("voice")){String v=body.getString("voice");if(!v.equals("gentle")&&!v.equals("sweet")&&!v.equals("male"))throw new IllegalArgumentException("请选择支持的提示声音");n.put("voice",v);}
        if(body.has("episodePreviews"))n.put("episodePreviews",body.getBoolean("episodePreviews"));commit(n);
    }
    synchronized String voiceAsset(String original){String preset=voicePreset();return preset.equals("gentle")?original:preset+"/"+original.replace(".m4a",".wav");}
    synchronized void playbackSettings(boolean autoplay)throws Exception{JSONObject n=stateCopy();n.put("autoplay",autoplay);commit(n);}
    synchronized void editSeries(JSONObject input)throws Exception{
        String key=input.getString("key");seriesByKey(key);String title=input.optString("title").trim(),summary=input.optString("summary").trim();
        if(title.isEmpty()||title.length()>120||summary.length()>600)throw new IllegalArgumentException("系列名称为 1–120 字，简介不超过 600 字");
        JSONObject n=stateCopy(),meta=editableMetadata(n);if(meta==null)meta=new JSONObject();JSONObject existing=meta.optJSONObject(key);if(existing==null)existing=new JSONObject();existing.put("title",title).put("summary",summary).put("manual",true);meta.put(key,existing);n.put("seriesMetadata",meta);commit(n);
    }
    File poster(String key){if(!key.matches("[a-f0-9]{24}"))return null;File f=new File(posterDirectory,key+".img");return f.isFile()?f:null;}
    JSONObject enrichSeries(String key,boolean force)throws Exception{
        JSONObject series=seriesByKey(key);if(series.optBoolean("scraped")&&!force)return series;
        if(!series.optBoolean("mac"))throw new IllegalArgumentException("在线资料和本地封面提取目前支持 服务器片库系列；其他来源可以手动编辑名称");
        JSONObject mac=macConfig();JSONObject result=MacLibrary.request(mac.getString("address"),"/v1/metadata",mac.getString("token"),new JSONObject().put("path",series.getString("samplePath")).put("refresh",force).put("online",onlineMetadataEnabled()));
        boolean hasPoster=false;String encoded=result.optString("posterBase64");
        if(!encoded.isEmpty()){
            byte[] bytes=Base64.getDecoder().decode(encoded);if(bytes.length>384000)throw new IOException("海报文件过大");
            if(!(bytes.length>8&&((bytes[0]==(byte)0xff&&bytes[1]==(byte)0xd8)||(bytes[0]==(byte)0x89&&bytes[1]==0x50))))throw new IOException("海报格式不可用");
            AtomicFile file=new AtomicFile(new File(posterDirectory,key+".img"));FileOutputStream out=null;
            try{out=file.startWrite();out.write(bytes);file.finishWrite(out);hasPoster=true;}catch(Exception e){if(out!=null)file.failWrite(out);throw e;}
        }
        synchronized(this){
            seriesByKey(key);JSONObject n=stateCopy(),all=editableMetadata(n);if(all==null)all=new JSONObject();JSONObject meta=all.optJSONObject(key);if(meta==null)meta=new JSONObject();
            if(!meta.optBoolean("manual")){meta.put("title",result.optString("title",series.getString("title"))).put("summary",result.optString("summary",""));}
            meta.put("source",result.optString("source","文件夹与文件名")).put("sourceUrl",result.optString("sourceUrl","")).put("artSource",result.optString("artSource","")).put("poster",hasPoster||poster(key)!=null).put("scraped",true).put("updatedAt",System.currentTimeMillis());all.put(key,meta);n.put("seriesMetadata",all);commit(n);
        }
        return seriesByKey(key);
    }
    synchronized void add(JSONObject input) throws Exception {
        String title=input.optString("title").trim(), uri=input.optString("uri").trim();
        if(title.isEmpty()||title.length()>100) throw new IllegalArgumentException("片名为 1–100 字");
        if(uri.startsWith("/")) {
            File f = allowedFile(uri); if(!f.isFile()||!video(f.getName())) throw new IllegalArgumentException("请选择支持的视频文件");
            uri=f.getCanonicalPath();
        } else {
            URI u=new URI(uri);
            if(!Arrays.asList("http","https").contains(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||uri.length()>4096)
                throw new IllegalArgumentException("请输入 http/https 视频直链，或从 U 盘选择");
        }
        JSONObject n=stateCopy(); JSONArray a=editableItems(n);
        if(a.length()>=PLAYLIST_LIMIT)throw new IllegalArgumentException("片单最多 10000 项");
        a.put(new JSONObject().put("id",UUID.randomUUID().toString()).put("title",title).put("uri",uri)); n.put("items",a); commit(n);
    }
    synchronized void remove(String id) throws Exception {
        JSONObject n=stateCopy(); JSONArray a=n.optJSONArray("items"), b=new JSONArray();
        if(a!=null)for(int i=0;i<a.length();i++)if(!a.getJSONObject(i).optString("id").equals(id))b.put(a.get(i));
        n.put("items",b);commit(n);
    }
    private synchronized JSONObject macConfig() throws Exception {
        JSONObject mac=data.optJSONObject("macLibrary");
        if(mac==null)throw new IllegalArgumentException("请先连接 服务器片库");return copy(mac);
    }
    void connectMac(JSONObject input) throws Exception {
        String address=MacLibrary.address(input.getString("address"));
        JSONObject result=MacLibrary.request(address,"/v1/pair","",new JSONObject().put("code",input.optString("code")));
        String token=result.getString("token");
        if(!token.matches("[a-f0-9]{64}"))throw new IOException("服务器返回了无效的配对信息");
        synchronized(this){JSONObject n=stateCopy();n.put("macLibrary",new JSONObject().put("address",address).put("token",token).put("label",result.optString("label","电脑片库")).put("rootPath",result.optString("rootPath")).put("folder",""));commit(n);}
    }
    void updateMacAddress(String address) throws Exception {
        String normalized=MacLibrary.address(address);JSONObject mac=macConfig();
        JSONObject info=MacLibrary.request(normalized,"/v1/list",mac.getString("token"),new JSONObject().put("path",""));
        mac.put("rootPath",info.optString("rootPath")).put("label",info.optString("label","电脑片库"));
        synchronized(this){JSONObject n=stateCopy();mac.put("address",normalized);n.put("macLibrary",mac);commit(n);}
    }
    boolean rediscoverMac(boolean broadcast) throws Exception {
        JSONObject before=macConfig();String old=before.getString("address"),token=before.getString("token");
        String found=LanDiscovery.discover(token,old,broadcast);
        return acceptDiscoveredMac(before,found);
    }
    boolean acceptDiscoveredMac(JSONObject before,String found) throws Exception {
        String old=before.getString("address"),token=before.getString("token");
        if(found.isEmpty()||found.equals(old))return false;
        found=MacLibrary.address(found);
        // Prove the new endpoint also accepts the existing credential before persisting.
        MacLibrary.request(found,"/v1/list",token,new JSONObject().put("path",""));
        synchronized(this){
            JSONObject current=macConfig();
            if(!token.equals(current.optString("token"))||!old.equals(current.optString("address")))return false;
            JSONObject n=stateCopy();current.put("address",found);n.put("macLibrary",current);commit(n);
        }
        return true;
    }
    void updateMacFolder(String folder) throws Exception {
        JSONObject mac=macConfig();
        JSONObject root=MacLibrary.request(mac.getString("address"),"/v1/list",mac.getString("token"),new JSONObject().put("path",""));
        String base=root.optString("rootPath"), value=LibraryPath.relative(base,folder);
        JSONObject selected=MacLibrary.request(mac.getString("address"),"/v1/list",mac.getString("token"),new JSONObject().put("path",value));
        synchronized(this){JSONObject n=stateCopy();mac.put("folder",selected.getString("path")).put("rootPath",base).put("label",root.optString("label","电脑片库"));n.put("macLibrary",mac);commit(n);}
    }
    boolean mayPreview(String id)throws Exception{return episodePreviews()&&item(id)!=null&&statusSnapshot().optString("reason").isEmpty();}
    byte[] macPreview(String id)throws Exception{
        JSONObject item=item(id);if(item==null||!"mac".equals(item.optString("source")))return null;
        JSONObject mac=macConfig();JSONObject response=MacLibrary.request(mac.getString("address"),"/v1/preview",mac.getString("token"),new JSONObject().put("path",item.getString("macPath")));
        byte[] bytes=Base64.getDecoder().decode(response.getString("clip"));
        if(bytes.length<32||bytes.length>700000||bytes[4]!='f'||bytes[5]!='t'||bytes[6]!='y'||bytes[7]!='p')throw new IOException("预览格式无效");return bytes;
    }
    byte[] macThumbnail(String id)throws Exception{JSONObject item=item(id);if(item==null||!"mac".equals(item.optString("source")))return null;JSONObject mac=macConfig();JSONObject response=MacLibrary.request(mac.getString("address"),"/v1/thumbnail",mac.getString("token"),new JSONObject().put("path",item.getString("macPath")));byte[] bytes=Base64.getDecoder().decode(response.getString("image"));if(bytes.length>128000)throw new IOException("截图过大");return bytes;}
    JSONObject macFiles(String path)throws Exception{return macFiles(path,0);}
    JSONObject macFiles(String path,int offset) throws Exception {
        JSONObject mac=macConfig();
        String folder=mac.optString("folder");
        if(path.isEmpty())path=folder;
        if(!folder.isEmpty()&&!path.equals(folder)&&!path.startsWith(folder+"/"))throw new IllegalArgumentException("请选择配置的电影文件夹内的内容");
        JSONObject result=MacLibrary.request(mac.getString("address"),"/v1/list",mac.getString("token"),new JSONObject().put("path",path).put("offset",Math.max(0,Math.min(10000,offset))));
        if(path.equals(folder))result.put("parent",folder);
        return result;
    }
    JSONObject macCatalog(boolean refresh)throws Exception{return macCatalog(refresh,0);}
    JSONObject macCatalog(boolean refresh,int offset)throws Exception{
        JSONObject mac=macConfig();JSONObject result=MacLibrary.request(mac.getString("address"),"/v1/catalog",mac.getString("token"),new JSONObject().put("refresh",refresh).put("offset",Math.max(0,Math.min(10000,offset))));
        synchronized(this){
            JSONObject current=data.optJSONObject("macLibrary");
            if(current!=null&&current.optString("address").equals(mac.optString("address"))&&!result.optString("rootPath").isEmpty()&&(!current.optString("rootPath").equals(result.optString("rootPath"))||!current.optString("label").equals(result.optString("label")))){
                JSONObject n=stateCopy(),updated=n.getJSONObject("macLibrary");updated.put("rootPath",result.optString("rootPath")).put("label",result.optString("label"));commit(n);
            }
        }
        if(!result.optBoolean("scanning")&&result.optString("error").isEmpty()){
            Map<String,JSONObject> files=new HashMap<>();JSONArray entries=result.getJSONArray("entries");for(int i=0;i<entries.length();i++){JSONObject e=entries.getJSONObject(i);files.put(e.getString("path"),e);}
            synchronized(this){JSONObject n=stateCopy();JSONArray items=n.optJSONArray("items");boolean changed=false;
                if(items!=null)for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);if(!"mac".equals(item.optString("source")))continue;JSONObject e=files.get(item.optString("macPath"));if(e!=null){long duration=Math.max(0,e.optLong("durationMs",0));if(duration>0&&item.optLong("durationMs",0)!=duration){if(!changed){items=editableItems(n);item=items.getJSONObject(i);}item.put("durationMs",duration);changed=true;}}}
                if(changed)commit(n);
            }
        }
        String folder=mac.optString("folder");
        if(!folder.isEmpty()){
            JSONArray filtered=new JSONArray(),entries=result.optJSONArray("entries");
            if(entries!=null)for(int i=0;i<entries.length();i++)if(entries.getJSONObject(i).optString("path").startsWith(folder+"/"))filtered.put(entries.getJSONObject(i));
            result.put("entries",filtered).put("label",mac.optString("label")+" / "+folder);
        }
        return result;
    }
    JSONObject addMac(JSONArray paths) throws Exception {
        JSONObject mac=macConfig();
        JSONObject resolved=MacLibrary.request(mac.getString("address"),"/v1/resolve",mac.getString("token"),new JSONObject().put("paths",paths));
        JSONArray selected=resolved.getJSONArray("items");int added=0;
        synchronized(this){
            JSONObject n=stateCopy();JSONArray items=editableItems(n);
            Set<String> existing=new HashSet<>();for(int i=0;i<items.length();i++)if("mac".equals(items.getJSONObject(i).optString("source")))existing.add(items.getJSONObject(i).optString("macPath"));
            for(int i=0;i<selected.length();i++){
                JSONObject file=selected.getJSONObject(i);String path=file.getString("path"),stream=file.getString("streamPath");
                if(!stream.startsWith("/stream/")||stream.contains("\r")||stream.contains("\n"))throw new IOException("服务器返回无效的视频地址");
                if(!existing.add(path))continue;
                if(items.length()>=PLAYLIST_LIMIT)throw new IllegalArgumentException("片单最多 10000 项，请减少选择或移除旧片");
                String title=file.getString("title");if(title.length()>100)title=title.substring(0,100);
                items.put(new JSONObject().put("id",UUID.randomUUID().toString()).put("title",title).put("durationMs",Math.max(0,file.optLong("durationMs",0))).put("source","mac").put("macPath",path).put("streamPath",stream).put("uri",mac.getString("address")+stream));added++;
            }
            n.put("items",items);commit(n);
        }
        return new JSONObject().put("added",added).put("skipped",selected.length()-added);
    }
    static boolean video(String name) { return name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4v|mkv|webm|avi|mov|ts|m3u8)$"); }
    static List<File> roots() throws IOException {List<File> result=new ArrayList<>();for(LocalFiles.Root root:LocalFiles.device().roots)result.add(root.folder);return result;}
    static File allowedFile(String path) throws Exception {return LocalFiles.device().allowed(path);}
    JSONObject files(String path) throws Exception {return LocalFiles.device().list(path,0);}
    private JSONArray localModeItems;private boolean localMode;
    synchronized boolean localOnly(){JSONArray items=data.optJSONArray("items");if(items!=localModeItems){localMode=items!=null&&items.length()>0;if(items!=null)for(int i=0;i<items.length();i++){JSONObject item=items.optJSONObject(i);if(item==null||!item.optString("uri").startsWith("/")||"mac".equals(item.optString("source")))localMode=false;}localModeItems=items;}return localMode;}
    synchronized Set<String> localIdentities(){Set<String> result=new HashSet<>();JSONArray items=data.optJSONArray("items");if(items!=null)for(int i=0;i<items.length();i++){JSONObject e=items.optJSONObject(i);if(e!=null){result.add(e.optString("uri"));if(e.has("localVolume"))result.add(e.optString("localVolume")+"/"+e.optString("localPath"));}}return result;}
    synchronized JSONObject addLocal(JSONArray selected,LocalFiles storage)throws Exception{
        JSONObject n=stateCopy();JSONArray items=editableItems(n);Set<String> identities=new HashSet<>(),paths=new HashSet<>();
        for(int i=0;i<items.length();i++){JSONObject e=items.getJSONObject(i);paths.add(e.optString("uri"));if(e.has("localVolume"))identities.add(e.optString("localVolume")+"/"+e.optString("localPath"));}
        int added=0;for(int i=0;i<selected.length();i++){
            JSONObject candidate=selected.getJSONObject(i);File file=storage.resolve(candidate);if(!file.isFile()||!file.canRead()||!LocalFiles.video(file.getName()))throw new IOException("视频已移除或不可读取，片单未更改");
            JSONObject entry=storage.describe(file);String identity=entry.getString("localVolume")+"/"+entry.getString("localPath");
            if(identities.contains(identity)||paths.contains(file.getPath()))continue;
            if(items.length()>=PLAYLIST_LIMIT)throw new IllegalArgumentException("片单最多 10000 集，请减少选择；本次未添加");
            String title=candidate.optString("title",file.getName());if(title.isEmpty()||title.length()>100)throw new IllegalArgumentException("片名为 1–100 字");
            entry.put("id",UUID.randomUUID().toString()).put("title",title).put("durationMs",Math.max(0,candidate.optLong("durationMs")));items.put(entry);identities.add(identity);paths.add(file.getPath());added++;
        }
        if(added>0){n.put("items",items);commit(n);}return new JSONObject().put("added",added).put("skipped",selected.length()-added);
    }
}
