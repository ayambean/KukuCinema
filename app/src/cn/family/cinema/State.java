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
    volatile String bearStatus="等待点读";
    volatile String volumeLevelingStatus="等待播放";
    private static State instance;
    static synchronized State get(Context c) { if (instance == null) instance = new State(c); return instance; }
    private final AtomicFile disk;
    private final AtomicFile usageDisk;
    private static final String[] USAGE_KEYS={"day","usedMs","sessionMs","lastPlay","lastSeen","gentleRest","parentFinishAt","plannedFinishDay","slotUsage","bonus","extraEpisode"};
    private final Map<String,String> folded=new HashMap<>(),originals=new HashMap<>();
    private JSONArray indexedItems;private final Map<String,JSONObject> itemIndex=new HashMap<>();
    private Object cachedItems,cachedMeta;private long libraryRevision=System.currentTimeMillis();
    private JSONObject data;
    private JSONObject activeEpisode;
    private final String pairing = String.format(Locale.US, "%08d", new SecureRandom().nextInt(100000000));
    private int failures;
    private long retryAfter;
    private long listRevision=System.currentTimeMillis();
    volatile long revision;
    volatile String serverError = "";
    volatile String networkNotice = "";
    volatile String metadataNotice = "";
    private long metadataEpoch;
    ProgrammeMetadata.Client programmeClient=ProgrammeMetadata.SERVER;
    ProgrammeMetadata.Validator posterValidator=bytes->{};
    private final LinkedHashMap<String,ProgrammeJob> previews=new LinkedHashMap<>();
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
        // A killed process cannot restore a permit. Count the requested break from
        // the last charged second, never from a later power-on.
        if(data.has("parentFinishAt")){
            try{
                long last=Math.max(data.getLong("parentFinishAt"),data.optLong("lastPlay"));
                boolean endDay=day(last).equals(data.optString("plannedFinishDay"));
                data.remove("parentFinishAt");data.remove("plannedFinishDay");
                data.put("gentleRest",new JSONObject().put("type",endDay?"daily":"session").put("day",day(last))
                    .put("until",last+data.optInt("rest",10)*60000L));
                commitUsage(data);
            }catch(Exception e){throw new IllegalStateException("恢复家长指定的休息失败",e);}
        }
        // Preserve the complete pre-upgrade state inside app-private storage before changing quota layout.
        for(String backupName:new String[]{"before-capacity-10000.json","before-beta6.json","before-v1.1.0.json","before-v1.3.0.json","before-v1.6.0.json"}){File capacityBackup=new File(c.getFilesDir(),backupName);
        if(data.has("items")&&!capacityBackup.exists()){AtomicFile backup=new AtomicFile(capacityBackup);FileOutputStream out=null;try{out=backup.startWrite();out.write(data.toString().getBytes(StandardCharsets.UTF_8));backup.finishWrite(out);}catch(Exception e){if(out!=null)try{backup.failWrite(out);}catch(Exception ignored){}throw new IllegalStateException("扩容前备份失败，原数据已保留",e);}}
        }
        posterDirectory=new File(c.getFilesDir(),"posters");posterDirectory.mkdirs();
        try{migrateSeries();}catch(Exception e){throw new IllegalStateException("系列资料升级失败，原有数据已保留",e);}
        // Preserve the existing household's explicit/legacy choices; fresh installs opt in.
        if(!data.has("installationDefaultsV1")){try{JSONObject n=stateCopy();boolean existing=n.has("password");if(!n.has("autoStart"))n.put("autoStart",existing);if(!n.has("networkRecovery"))n.put("networkRecovery",existing);n.put("installationDefaultsV1",true);commit(n);}catch(Exception e){throw new IllegalStateException("设置升级失败，原数据已保留",e);}}
        try{watch=new WatchLog(c.getFilesDir(),data.optString("progressSlot","progress-v1"));}catch(Exception e){throw new IllegalStateException("观看日志无法读取",e);}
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
        JSONObject small=new JSONObject();Iterator<String> keys=data.keys();while(keys.hasNext()){String k=keys.next();if(!k.equals("items")&&!k.equals("seriesMetadata")&&!Arrays.asList(FamilyLists.KEYS).contains(k)&&!k.equals("schedule"))small.put(k,data.get(k));}
        JSONObject result=copy(small);for(String k:FamilyLists.KEYS)if(data.has(k))result.put(k,data.get(k));for(String k:new String[]{"items","seriesMetadata","schedule"})if(data.has(k))result.put(k,data.get(k));return result;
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
            if(next.optJSONArray("items")!=data.optJSONArray("items")&&next.optJSONArray("items")!=null){
                Set<String> approved=new HashSet<>();JSONArray all=next.getJSONArray("items");
                for(int i=0;i<all.length();i++)approved.add(all.getJSONObject(i).getString("id"));
                FamilyLists.prune(next,approved);
            }
            if(next.optBoolean("fixedNumbers")&&(!data.optBoolean("fixedNumbers")||next.optJSONArray("items")!=data.optJSONArray("items"))){
                // Never edit objects still used by the read-only catalog or an HTTP response.
                JSONArray entries=editableItems(next);JSONObject meta=editableMetadata(next);
                StoryNumbers.assign(next,entries,meta);
            }
            next.put("usageEpoch",UUID.randomUUID().toString());
            boolean changed=next.optJSONArray("items")!=data.optJSONArray("items")||next.optJSONObject("seriesMetadata")!=data.optJSONObject("seriesMetadata");
            out = disk.startWrite(); out.write(next.toString().getBytes(StandardCharsets.UTF_8));
            disk.finishWrite(out);
            boolean shelfChanged=changed||!next.optString("finalId").equals(data.optString("finalId"));
            for(String k:FamilyLists.KEYS)if(next.optJSONArray(k)!=data.optJSONArray(k))shelfChanged=true;
            data=next;revision++;if(changed)libraryRevision++;if(shelfChanged)listRevision++;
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
            next.put("kidsHome",true).put("restScreen",true).put("privacyAcceptedAt",System.currentTimeMillis()).put("privacyVersion",5);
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
        if(today.compareTo(prior)>0){
            n.put("usedMs",0).put("sessionMs",0);
            n.remove("slotUsage");n.remove("bonus");n.remove("extraEpisode");
        }
        if (today.compareTo(prior) >= 0) n.put("day", today);
        long last = n.optLong("lastPlay", 0);
        if(last>0&&now>=last&&now-last>=n.optInt("rest",10)*60000L){
            n.put("sessionMs",0);
            JSONObject b=n.optJSONObject("bonus");
            if(b!=null&&b.optLong("issuedAt")<=last)b.remove("sessionCap");
        }
        return n;
    }
    private boolean insideWindow(JSONObject n,long now){return FamilySchedule.current(n,now)!=null;}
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
    private String softKind(JSONObject n,long now){
        FamilySchedule.Slot slot=FamilySchedule.current(n,now);
        if(FamilySchedule.oneMore(n)&&slot!=null)return "";
        String held=heldRest(n,now);if(!held.isEmpty())return held;
        if(n.optLong("usedMs")>=FamilySchedule.dailyCap(n))return "daily";
        if(n.optLong("sessionMs")>=FamilySchedule.sessionCap(n))return "session";
        return slot!=null&&slot.left(n)>0?"":"window";
    }
    synchronized String restKind()throws Exception{long now=System.currentTimeMillis();JSONObject n=normalized(now);return hardReason(n,now).isEmpty()?softKind(n,now):"";}
    static String restMessage(String type){return type.equals("daily")?"今天已达到观看上限啦，明天再看吧":type.equals("session")?"这次的观看时间到了，我们休息一下再看吧":"现在到休息时间了，我们下次再看吧";}
    private String reason(JSONObject n, long now) {String hard=hardReason(n,now);if(!hard.isEmpty())return hard;String soft=softKind(n,now);return soft.isEmpty()?"":restMessage(soft);}
    private long available(JSONObject n,long now){return FamilySchedule.allowance(n,now);}
    private String limitingKind(JSONObject n,long now){
        long daily=FamilySchedule.dailyCap(n)-n.optLong("usedMs"),single=FamilySchedule.sessionCap(n)-n.optLong("sessionMs");
        FamilySchedule.Slot slot=FamilySchedule.current(n,now);
        long window=slot==null?0:Math.min(slot.left(n),slot.until-now);
        return daily<=single&&daily<=window?"daily":single<=window?"session":"window";
    }
    synchronized void scheduleSettings(JSONObject input)throws Exception{
        JSONObject n=normalized(System.currentTimeMillis());
        if(input.has("schedule")){
            n.put("schedule",FamilySchedule.validate(input.getJSONObject("schedule")));
            if("window".equals(heldRest(n,System.currentTimeMillis())))n.remove("gentleRest");
        }
        if(input.has("fitMode"))FamilySchedule.validateFit(n,input);
        if(input.has("bedtimeEnabled")){
            String from=input.getString("quietFrom"),to=input.getString("quietTo");
            if(Quota.minute(from)==Quota.minute(to))throw new IllegalArgumentException("睡前故事开始和结束时间不能相同");
            boolean enabled=FamilySchedule.flag(input,"bedtimeEnabled");
            if(enabled&&list("bedtime").length()==0)throw new IllegalArgumentException("请先在家庭片单添加睡前故事");
            n.put("bedtimeEnabled",enabled).put("quietFrom",from).put("quietTo",to);
        }
        commit(n);
    }
    synchronized void grantToday(String action)throws Exception{
        long now=System.currentTimeMillis();JSONObject n=normalized(now);
        if(!clockReady(n,now)||!n.optBoolean("rulesSet"))throw new IllegalArgumentException("请先校准电视时间并设置观看规则");
        if(action.equals("reset")){
            n.remove("bonus");n.remove("extraEpisode");commitUsage(n);return;
        }
        if(n.has("parentFinishAt"))throw new IllegalArgumentException("请先完成或撤销本集休息安排");
        FamilySchedule.Slot slot=FamilySchedule.current(n,now);
        if(action.equals("episode")){
            if(activeEpisode!=null&&activeEpisode.optBoolean("oneMore"))throw new IllegalArgumentException("加看的一集尚未结束");
            n.put("extraEpisode",true);
        }else{
            int minutes=action.equals("five")?5:action.equals("ten")?10:0;
            if(minutes==0)throw new IllegalArgumentException("请选择有效的临时授权");
            long ms=minutes*60000L;
            JSONObject b=n.optJSONObject("bonus");if(b==null)b=new JSONObject();
            long total=b.optLong("added")+ms;
            if(total>240*60000L)throw new IllegalArgumentException("今日临时加时已达到 240 分钟");
            if(slot!=null&&!slot.key.isEmpty())b.put("slotCap",slot.used(n)+slot.left(n)+ms).put("slot",slot.key);
            b.put("added",total).put("issuedAt",now)
                .put("dailyCap",Math.max(FamilySchedule.dailyCap(n),n.optLong("usedMs"))+ms)
                .put("sessionCap",Math.max(FamilySchedule.sessionCap(n),n.optLong("sessionMs"))+ms);
            n.put("bonus",b);
            if(!"window".equals(heldRest(n,now))||slot!=null)n.remove("gentleRest");
            if(activeEpisode!=null&&!activeEpisode.optBoolean("oneMore")&&!activeEpisode.optBoolean("plannedFinal"))
                activeEpisode.put("ending","");
        }
        commitUsage(n);
    }
    private void charge(JSONObject n,long now,int ms)throws Exception{
        FamilySchedule.Slot slot=FamilySchedule.current(n,now);if(slot!=null)slot.charge(n,ms);
        n.put("usedMs",n.optLong("usedMs")+ms).put("sessionMs",n.optLong("sessionMs")+ms);
        n.put("lastPlay",now).put("lastSeen",Math.max(now,n.optLong("lastSeen")));commitUsage(n);
    }
    private void checkStart(JSONObject n,long now,String id,long durationMs)throws Exception{
        String blocked=reason(n,now);
        if(!approved(id))throw new IllegalArgumentException("该视频已移出片单");
        if(!blocked.isEmpty())throw new IllegalArgumentException(blocked);
        if(FamilySchedule.quiet(n,now)&&!FamilyLists.has(n.optJSONArray("bedtime"),id))
            throw new IllegalArgumentException("现在是睡前故事时间，请从睡前片单选择");
        if(!FamilySchedule.fits(n,now,durationMs,false))throw new IllegalArgumentException(durationMs<=0?
            "这部影片的时长还不确定，请换一个有时长的故事":"这个故事有点长，先留到下次吧");
    }
    synchronized String openingIssue(String id,long remainingMs)throws Exception{
        long now=System.currentTimeMillis();JSONObject n=normalized(now);
        try{checkStart(n,now,id,remainingMs);return "";}catch(IllegalArgumentException ex){return ex.getMessage();}
    }
    synchronized JSONObject beginEpisodeFromPosition(String id,long durationMs,long positionMs)throws Exception{
        long remaining=durationMs>0?Math.max(1,durationMs-Math.max(0,Math.min(positionMs,durationMs))):0;
        return beginEpisode(id,remaining);
    }
    synchronized JSONObject beginEpisode(String id,long durationMs)throws Exception{
        long now=System.currentTimeMillis();JSONObject n=normalized(now);checkStart(n,now,id,durationMs);
        if(data.has("parentFinishAt"))throw new IllegalArgumentException("请先完成家长指定的休息");
        boolean granted=FamilySchedule.oneMore(n),planned=id.equals(FamilyLists.last(n,day(now)));
        if(planned&&durationMs<=0)throw new IllegalArgumentException("最后一个节目需要有明确时长");
        JSONObject episode=new JSONObject().put("id",id).put("requestId",UUID.randomUUID().toString()).put("token",token())
            .put("day",day(now)).put("finite",durationMs>0).put("oneMore",granted).put("plannedFinal",planned)
            .put("ending",durationMs>0&&available(n,now)<durationMs?limitingKind(n,now):"");
        if(granted||planned){
            if(granted)n.remove("extraEpisode");
            n.put("parentFinishAt",now);if(planned)n.put("plannedFinishDay",day(now));commitUsage(n);
        }
        activeEpisode=episode;return copy(activeEpisode);
    }
    private boolean sameEpisode(String token,String id){return activeEpisode!=null&&activeEpisode.optString("token").equals(token)&&activeEpisode.optString("id").equals(id);}
    synchronized boolean mayContinueEpisode(String token,String id)throws Exception{
        if(!sameEpisode(token,id)||!approved(id))return false;long now=System.currentTimeMillis();JSONObject n=normalized(now);
        if(!hardReason(n,now).isEmpty())return false;
        if(activeEpisode.optBoolean("finite"))return true;
        n.put("usedMs",Math.max(0,n.optLong("usedMs")-1)).put("sessionMs",Math.max(0,n.optLong("sessionMs")-1));return reason(n,now).isEmpty();
    }
    synchronized int reserveEpisode(String token,String id,int requestedMs)throws Exception{
        if(!sameEpisode(token,id)||!approved(id))return 0;long now=System.currentTimeMillis();JSONObject n=normalized(now);
        if(!hardReason(n,now).isEmpty())return 0;int charge=Math.max(0,Math.min(10000,requestedMs));
        if(!activeEpisode.optBoolean("finite")){if(!reason(n,now).isEmpty())return 0;charge=(int)Math.min(charge,available(n,now));}
        if(charge==0)return 0;charge(n,now,charge);return charge;
    }
    synchronized boolean controls(String id,String requestId){
        return !data.optBoolean("locked")&&activeEpisode!=null&&activeEpisode.optString("id").equals(id)&&activeEpisode.optString("requestId").equals(requestId);
    }
    synchronized void requestFinish(String requestId,boolean enabled)throws Exception{
        if(activeEpisode==null||!activeEpisode.optBoolean("finite")||!activeEpisode.optString("requestId").equals(requestId)
            ||item(activeEpisode.optString("id"))==null)throw new IllegalArgumentException("这集已切换或时长未知，请刷新后再试");
        long now=System.currentTimeMillis();
        JSONObject n=normalized(now);
        if(!hardReason(n,now).isEmpty())throw new IllegalArgumentException("播放已暂停或受限");
        if(activeEpisode.optBoolean("oneMore")||activeEpisode.optBoolean("plannedFinal"))throw new IllegalArgumentException("这是已指定的最后一集");
        if(enabled==n.has("parentFinishAt"))return;
        if(enabled){
            if(!activeEpisode.optString("ending").isEmpty()||!softKind(n,now).isEmpty())
                throw new IllegalArgumentException("这集已经是最后一集了");
            n.put("parentFinishAt",now);
        }else n.remove("parentFinishAt");
        commitUsage(n);
    }
    synchronized boolean mustFinish(String token){
        return activeEpisode!=null&&activeEpisode.optString("token").equals(token)
            &&(data.has("parentFinishAt")||!activeEpisode.optString("ending").isEmpty());
    }
    synchronized String episodeEnding(String token,long remainingMediaMs)throws Exception{
        if(activeEpisode==null||!activeEpisode.optString("token").equals(token)||!activeEpisode.optBoolean("finite"))return "";
        if(activeEpisode.optString("ending").isEmpty()){long now=System.currentTimeMillis();JSONObject n=normalized(now);String soft=softKind(n,now);if(!soft.isEmpty()||available(n,now)<remainingMediaMs)activeEpisode.put("ending",soft.isEmpty()?limitingKind(n,now):soft);}
        return activeEpisode.optString("ending").isEmpty()&&data.has("parentFinishAt")?"parent":activeEpisode.optString("ending");
    }
    synchronized String endEpisode(String token,boolean completed)throws Exception{
        if(activeEpisode==null||!activeEpisode.optString("token").equals(token))return "";
        JSONObject episode=activeEpisode;activeEpisode=null;
        boolean requested=data.has("parentFinishAt");
        if(!completed&&!requested)return "";
        long now=System.currentTimeMillis();JSONObject n=normalized(now);String type=softKind(n,now);
        if(requested){
            if(day(now).equals(n.optString("plannedFinishDay")))type="daily";
            n.remove("parentFinishAt");n.remove("plannedFinishDay");
            // Parent-initiated rest cannot be avoided by backing out, switching or a failed source.
            if(!"daily".equals(type))type="session";
        }
        if(type.isEmpty()&&!episode.optString("ending").isEmpty())type=day(now).equals(episode.optString("day"))?episode.optString("ending"):"session";if(type.isEmpty())return "";
        JSONObject rest=new JSONObject().put("type",type).put("day",day(now));
        if(type.equals("session"))rest.put("until",now+n.optInt("rest",10)*60000L);
        if(type.equals("window")){
            FamilySchedule.Slot current=FamilySchedule.current(n,now);
            long from=current==null?now:current.until;
            rest.put("until",FamilySchedule.next(n,from,now));
        }
        n.put("gentleRest",rest);commitUsage(n);return type;
    }
    /** Earliest reopening given all three constraints, including an overnight window. */
    private long nextWatch(JSONObject n,long now,String kind,long sessionUntil){
        if(kind.isEmpty())return 0;
        long at=Math.max(now,sessionUntil);
        if("daily".equals(kind)||n.optLong("usedMs")>=FamilySchedule.dailyCap(n)){
            Calendar c=Calendar.getInstance();c.setTimeInMillis(now);c.add(Calendar.DAY_OF_MONTH,1);
            c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);
            at=Math.max(at,c.getTimeInMillis());
        }
        if("window".equals(heldRest(n,now)))at=Math.max(at,n.optJSONObject("gentleRest").optLong("until"));
        return FamilySchedule.next(n,at,now);
    }
    synchronized JSONObject snapshot() throws Exception {
        return snapshotAt(System.currentTimeMillis());
    }
    // Explicit time keeps boot clock rollback and subsequent correction reproducible in tests.
    synchronized JSONObject snapshotAt(long now) throws Exception {return snapshotAt(now,true);}
    synchronized JSONObject statusSnapshot()throws Exception{return snapshotAt(System.currentTimeMillis(),false);}
    synchronized JSONObject clientSnapshot(long known,boolean statusOnly)throws Exception{
        JSONObject out=snapshotAt(System.currentTimeMillis(),!statusOnly&&known!=libraryRevision);
        if(out.has("items")){JSONArray full=out.getJSONArray("items"),small=new JSONArray();for(int i=0;i<full.length();i++){JSONObject item=full.getJSONObject(i),entry=new JSONObject();for(String key:new String[]{"id","source","macPath","localVolume","localPath",DuplicateLinks.FIELD})if(item.has(key))entry.put(key,item.get(key));small.put(entry);}out.put("items",small);}return out;
    }
    private JSONObject snapshotAt(long now,boolean catalog) throws Exception {
        JSONObject n = normalized(now);boolean ready=clockReady(n,now);
        JSONObject out = new JSONObject();
        for (String key : new String[]{"items", "rulesSet", "locked", "daily", "single", "rest", "start", "end", "day", "usedMs", "sessionMs"})
            if (n.has(key)&&(!key.equals("items")||catalog)) out.put(key, n.get(key));
        out.put("bearStatus",bearStatus).put("voice",voicePreset()).put("episodePreviews",episodePreviews()).put("showNumbers",showNumbers()).put("volumeLeveling",volumeLeveling()).put("exitPasswordRequired",exitPasswordRequired()).put("volumeLevelingStatus",volumeLevelingStatus);
        out.put("localOnly",localOnly());
        out.put("playlistLimit",PLAYLIST_LIMIT).put("configured", configured()).put("reason", reason(n, now)).put("revision", revision).put("clockReady",ready);
        if(catalog){ensureItemIndex();out.put("series",series()).put("catalogRevision",libraryRevision).put("foldedCount",folded.size());}
        out.put("libraryRevision",libraryRevision).put("autoplay",data.optBoolean("autoplay",true)).put("autoStart",autoStart()).put("networkRecovery",networkRecoveryEnabled()).put("onlineMetadata",onlineMetadataEnabled()).put("expandedMetadata",expandedMetadataEnabled()).put("metadataNotice",metadataNotice).put("networkNotice",networkNotice);
        JSONObject mac=n.optJSONObject("macLibrary");
        out.put("macLibrary",new JSONObject().put("connected",mac!=null).put("address",mac==null?"":mac.optString("address")).put("label",mac==null?"电脑片库":mac.optString("label")).put("folder",mac==null?"":mac.optString("folder")).put("rootPath",mac==null?"":mac.optString("rootPath")));
        out.put("remainingSeconds", Math.max(0, (FamilySchedule.dailyCap(n)-n.optLong("usedMs"))/1000));
        out.put("sessionRemainingSeconds", Math.max(0, (FamilySchedule.sessionCap(n)-n.optLong("sessionMs"))/1000));
        long until=n.optLong("sessionMs")>=FamilySchedule.sessionCap(n)?n.optLong("lastPlay")+n.optInt("rest",10)*60000L:0;
        String restType=heldRest(n,now);if(restType.equals("daily"))out.put("remainingSeconds",0);
        if(restType.equals("session")){out.put("sessionRemainingSeconds",0);until=n.getJSONObject("gentleRest").optLong("until");}
        // Unknown wall time is not a multi-year rest. Preserve the stored deadline and quotas;
        // once the system clock is corrected the next snapshot resumes the real countdown.
        out.put("restRemainingSeconds",ready?Math.min(n.optInt("rest",10)*60L,Math.max(0,(until-now+999)/1000)):0);
        out.put("display",displaySnapshot(now,ready));
        String kind=hardReason(n,now).isEmpty()?softKind(n,now):"";
        long next=nextWatch(n,now,kind,until);
        out.put("restKind",kind).put("nextWatchAt",next).put("nextWatchLabel",next==0?"":
            (day(next).equals(day(now))?"今天 ":next<FamilySchedule.at(now,0,2)?"明天 ":new SimpleDateFormat("M 月 d 日 ",Locale.CHINA).format(new Date(next)))+new SimpleDateFormat("HH:mm",Locale.CHINA).format(new Date(next)));
        out.put("fitMode",n.optString("fitMode","gentle")).put("flexMinutes",n.optInt("flexMinutes",2))
            .put("schedule",n.has("schedule")?n.getJSONObject("schedule"):JSONObject.NULL).put("bedtimeEnabled",n.optBoolean("bedtimeEnabled"))
            .put("quietFrom",n.optString("quietFrom","19:30")).put("quietTo",n.optString("quietTo","21:00"))
            .put("plannedFinal",n.has("plannedFinishDay")).put("quietActive",FamilySchedule.quiet(n,now)).put("availableMs",reason(n,now).isEmpty()?available(n,now):0)
            .put("extraEpisode",n.optBoolean("extraEpisode"))
            .put("bonusMinutes",n.has("bonus")?n.getJSONObject("bonus").optLong("added")/60000:0);
        FamilySchedule.Slot window=FamilySchedule.current(n,now);
        out.put("windowUntil",window==null?0:window.until);
        if(FamilySchedule.enabled(n))out.put("scheduleDay",FamilySchedule.kind(n.getJSONObject("schedule"),now))
            .put("slotSeconds",window==null?0:window.left(n)/1000);
        out.put("listRevision",listRevision).put("tonightDay",n.optString("tonightDay"));
        boolean parent=n.has("parentFinishAt"),automatic=activeEpisode!=null&&!activeEpisode.optString("ending").isEmpty();
        out.put("finishEpisode",true).put("finishingEpisode",parent||automatic).put("parentFinish",parent);
        out.put("controlId","").put("currentItemId","").put("forcedFinal",false);
        if(activeEpisode!=null)out.put("controlId",activeEpisode.getString("requestId")).put("currentItemId",activeEpisode.getString("id"))
            .put("forcedFinal",activeEpisode.optBoolean("oneMore")||activeEpisode.optBoolean("plannedFinal"));
        if(activeEpisode!=null&&activeEpisode.optBoolean("finite")&&!out.optBoolean("forcedFinal")&&hardReason(n,now).isEmpty()&&(!automatic||parent))
            out.put("finishRequestId",activeEpisode.optString("requestId"));
        else out.put("finishRequestId","");
        for(String key:EXTRA_SETTINGS)out.put(key,n.optBoolean(key));
        JSONObject current=watch.currentPlayback();
        if(current!=null&&activeEpisode!=null&&"playing".equals(current.optString("status"))&&current.optLong("durationMs")>0)
            current.put("expectedEnd",now+Math.max(0,current.optLong("durationMs")-current.optLong("positionMs")));
        out.put("currentPlayback",current==null?JSONObject.NULL:current);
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
        long left=available(n,now);
        int charge = (int)Math.min(requestedMs, Math.max(0, left));
        if (charge == 0) return 0;
        charge(n,now,charge); return charge;
    }
    synchronized boolean mayContinue(String id) throws Exception {
        JSONObject n = normalized(System.currentTimeMillis());
        // Existing reserved seconds remain valid at the exact quota boundary.
        n.put("usedMs", Math.max(0,n.optLong("usedMs")-1)).put("sessionMs",Math.max(0,n.optLong("sessionMs")-1));
        return item(id) != null && reason(n,System.currentTimeMillis()).isEmpty();
    }
    private void ensureItemIndex()throws Exception{
        JSONArray a=data.optJSONArray("items");if(a==indexedItems)return;
        itemIndex.clear();folded.clear();originals.clear();
        if(a!=null)for(int i=0;i<a.length();i++){
            JSONObject item=a.getJSONObject(i);String id=item.optString("id");
            if(item.has(DuplicateLinks.FIELD)){
                String current=item.getString(DuplicateLinks.FIELD);
                folded.put(id,current);originals.put(current,id);
            }else itemIndex.put(id,item);
        }
        indexedItems=a;
    }
    synchronized int foldedCount()throws Exception{ensureItemIndex();return folded.size();}
    synchronized JSONObject point(String id)throws Exception{
        ensureItemIndex();
        JSONObject current=watch.point(id);
        String previous=originals.get(id);
        if(previous==null)return current;
        JSONObject earlier=watch.point(previous);
        return earlier!=null&&(current==null||earlier.optLong("lastSeenAt")>current.optLong("lastSeenAt"))?earlier.put("itemId",id):current;
    }
    private synchronized void requireSeparate(String id)throws Exception{
        ensureItemIndex();
        if(originals.containsKey(id)||folded.containsKey(id))throw new IllegalArgumentException("请先在片库体检中撤销这组折叠");
    }
    synchronized String visibleId(String id)throws Exception{
        ensureItemIndex();
        return folded.getOrDefault(id,id);
    }
    Map<String,String> findLinks(long expected,Set<String> missing,Set<String> healthy)throws Exception{
        JSONArray entries;Set<String> keep;
        synchronized(this){
            if(libraryRevision!=expected)return Collections.emptyMap();
            entries=rawItems();keep=DuplicateLinks.saved(data);
        }
        return DuplicateLinks.suggest(entries,missing,healthy,keep);
    }
    synchronized JSONObject setLinks(long expected,Map<String,String> links,boolean undo)throws Exception{
        if(expected!=libraryRevision||mediaInUse()||links.isEmpty())
            throw new IllegalArgumentException("请先退出播放，刷新并核对片单");
        JSONObject n=stateCopy();JSONArray rows=editableItems(n);int changed=0;
        for(int i=0;i<rows.length();i++){
            JSONObject e=rows.getJSONObject(i);String old=e.getString("id"),target=links.get(old);
            if(target==null)continue;
            if(undo){
                if(!target.equals(e.optString(DuplicateLinks.FIELD)))throw new IllegalArgumentException("折叠关系已变化，请刷新");
                e.remove(DuplicateLinks.FIELD);
            }else{
                requireSeparate(old);requireSeparate(target);
                if(hasOffline(e))throw new IllegalArgumentException("已有离线副本，请重新检查片库");
                e.put(DuplicateLinks.FIELD,target);
            }
            changed++;
        }
        if(changed!=links.size())throw new IllegalArgumentException("片库已更新，请重新检查");
        DuplicateLinks.validate(rows,n);
        commit(n);
        return new JSONObject().put("changed",changed).put("folded",foldedCount()).put("revision",libraryRevision);
    }
    synchronized boolean approved(String id)throws Exception{ensureItemIndex();return itemIndex.containsKey(id);}
    byte[] exportFamily(String pass)throws Exception{
        JSONObject n;Map<String,JSONObject> progress;
        synchronized(this){
            if(mediaInUse())throw new IllegalArgumentException("请先退出播放，再导出备份");
            n=stateCopy();progress=watch.points();
        }
        return FamilyArchive.pack(n,progress,pass);
    }
    void restoreFamily(FamilyArchive.Plan plan,long expected,long clearRevision)throws Exception{
        // Stage a fresh set of checkpoints. The atomic configuration file is the
        // only commit point and always names a fully written generation.
        String slot="progress-"+token();
        PlaybackBookmarks stage=new PlaybackBookmarks(filesDir(),new JSONArray(),slot);
        PlaybackBookmarks previous=null;
        try{
            stage.replaceRanges(Collections.emptySet(),plan.points);
            synchronized(this){
                synchronized(watch){
                    if(revision!=expected||watch.clearRevision()!=clearRevision||mediaInUse())
                        throw new IllegalArgumentException("电视状态已变，请停止播放后重新预览");
                    JSONObject n=normalized(System.currentTimeMillis());
                    for(String key:FamilyArchive.SETTINGS){
                        n.remove(key);if(plan.config.has(key))n.put(key,plan.config.get(key));
                    }
                    for(String key:new String[]{"tonight","tonightDay","finalId","bonus","extraEpisode"})n.remove(key);
                    // Preserve this TV's account, limits already used, clock and lock.
                    n.put("progressSlot",slot).put("items",plan.items).put("seriesMetadata",plan.metadata);
                    commit(n);
                    previous=watch.use(stage);
                }
            }
        }finally{
            if(previous==null)stage.discardGeneration();else previous.discardGeneration();
        }
    }
    synchronized long catalogRevision(){return libraryRevision;}
    synchronized JSONArray rawItems(){JSONArray a=data.optJSONArray("items");return a==null?new JSONArray():a;}
    synchronized void offlineChanged(){listRevision++;revision++;}
    synchronized boolean mediaInUse(){return activeEpisode!=null||watch.isActive();}
    synchronized JSONObject computerSource(String id)throws Exception{
        ensureItemIndex();JSONObject e=itemIndex.get(id);
        if(e==null||!"mac".equals(e.optString("source"))||e.optString("streamPath").isEmpty())
            throw new IllegalArgumentException("请先关联已批准的电脑片源");
        return copy(e).put("base",macConfig().getString("address"));
    }
    File filesDir(){return posterDirectory.getParentFile();}
    boolean hasOffline(JSONObject item){return OfflineCopies.ready(filesDir(),item)!=null;}
    synchronized JSONObject item(String id) throws Exception {
        ensureItemIndex();
        JSONObject found=itemIndex.get(id);if(found==null)return null;JSONObject result=copy(found);
        if("mac".equals(result.optString("source"))){
            File cached=OfflineCopies.ready(filesDir(),result);
            if(cached!=null)result.put("uri",cached.getPath()).put("offline",true).put("available",true);
            else if(!data.has("macLibrary")||result.optString("streamPath").isEmpty())result.put("available",false);
            else result.put("uri",macConfig().getString("address")+result.getString("streamPath"));
        }
        if("phone".equals(result.optString("source"))){
            File f=phoneFile(result);result.put("uri",f.getPath()).put("available",f.isFile()&&f.canRead());
        }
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
        if(items!=cachedItems||meta!=cachedMeta){
            JSONArray visible=items==null?new JSONArray():items;
            if(foldedCount()>0){
                visible=new JSONArray();
                for(int i=0;i<items.length();i++)if(!items.getJSONObject(i).has(DuplicateLinks.FIELD))visible.put(items.getJSONObject(i));
            }
            catalogCache=SeriesCatalog.build(visible,meta==null?new JSONObject():meta);
            cachedItems=items;cachedMeta=meta;
        }
        return catalogCache; // Read-only cache; callers must not modify it.
    }
    synchronized JSONObject seriesByKey(String key)throws Exception{JSONArray list=series();for(int i=0;i<list.length();i++)if(list.getJSONObject(i).getString("key").equals(key))return list.getJSONObject(i);throw new IllegalArgumentException("该系列已不在片单中");}
    synchronized JSONObject seriesForItem(String id)throws Exception{JSONObject item=item(id);return item==null?null:seriesByKey(SeriesCatalog.key(item));}
    synchronized JSONArray list(String key)throws Exception{return FamilyLists.get(data,key,day(System.currentTimeMillis()));}
    synchronized JSONObject lists()throws Exception{
        String today=day(System.currentTimeMillis());
        JSONObject out=new JSONObject().put("day",today).put("revision",listRevision).put("finalId",FamilyLists.last(data,today));
        for(String key:FamilyLists.KEYS)out.put(key,FamilyLists.get(data,key,today));
        return out;
    }
    synchronized JSONObject saveLists(JSONObject input)throws Exception{
        String today=day(System.currentTimeMillis());
        if(input.getLong("revision")!=listRevision||!today.equals(input.optString("day")))throw new IllegalArgumentException("片单或日期已变化，请刷新后重试");
        ensureItemIndex();JSONObject n=stateCopy();
        for(String key:FamilyLists.KEYS)if(input.has(key))n.put(key,FamilyLists.checked(input.getJSONArray(key),itemIndex.keySet()));
        if(input.has("tonight")||input.has("finalId")){
            if(!input.has("tonight"))throw new IllegalArgumentException("请同时提交今晚片单");
            String last=input.optString("finalId");
            JSONArray ids=n.getJSONArray("tonight");
            if(!last.isEmpty()&&!last.equals(ids.optString(ids.length()-1,"")))
                throw new IllegalArgumentException("请把最后一集排在片单末尾");
            n.put("tonightDay",today).put("finalId",last);
        }
        if(n.optBoolean("bedtimeEnabled")&&n.getJSONArray("bedtime").length()==0)
            throw new IllegalArgumentException("请先关闭自动切换睡前故事，再清空此片单");
        boolean designated=activeEpisode!=null&&activeEpisode.optString("id").equals(FamilyLists.last(n,today));
        boolean wasDesignated=activeEpisode!=null&&activeEpisode.optBoolean("plannedFinal");
        boolean alreadyHeld=activeEpisode!=null&&activeEpisode.optBoolean("heldBeforePlan");
        if(designated&&!wasDesignated){
            if(!activeEpisode.optBoolean("finite"))throw new IllegalArgumentException("请为最后一集选择有明确时长的节目");
            alreadyHeld=n.has("parentFinishAt");
            if(!alreadyHeld)n.put("parentFinishAt",System.currentTimeMillis());
            n.put("plannedFinishDay",today);
        }else if(!designated&&wasDesignated){
            n.remove("plannedFinishDay");
            if(!alreadyHeld&&!activeEpisode.optBoolean("oneMore"))n.remove("parentFinishAt");
        }
        commit(n);
        if(activeEpisode!=null)activeEpisode.put("plannedFinal",designated).put("heldBeforePlan",alreadyHeld);
        return lists();
    }
    synchronized boolean toggleSaved(String key,String id)throws Exception{
        if(!"favorites".equals(key)&&!"later".equals(key)||!approved(id))throw new IllegalArgumentException("节目已移除");
        JSONArray old=list(key),next=new JSONArray();boolean add=!FamilyLists.has(old,id);
        if(add)next.put(id);
        for(int i=0;i<old.length();i++)if(!id.equals(old.getString(i)))next.put(old.getString(i));
        if(next.length()>FamilyLists.LIMIT)throw new IllegalArgumentException("片单已满，先移除一个故事吧");
        commit(stateCopy().put(key,next));return add;
    }
    JSONArray shelf(String name)throws Exception{return shelfResult(name).cards;}
    FamilyLists.Shelf shelfResult(String name)throws Exception{
        long now=System.currentTimeMillis();JSONObject n;JSONArray groups;Map<String,JSONObject> items,progress;
        synchronized(this){
            n=normalized(now);
            if(name.equals("picks")){
                String blocked=reason(n,now);
                if(!blocked.isEmpty()){
                    FamilyLists.Shelf result=new FamilyLists.Shelf();result.emptyReason=blocked;return result;
                }
            }
            ensureItemIndex();items=new HashMap<>(itemIndex);groups=series();progress=DuplicateLinks.project(watch.points(),folded);
        }
        return FamilyLists.cards(this,name,n,groups,items,progress,now);
    }
    synchronized String adjacentItem(String id,int step)throws Exception{
        if(Math.abs(step)!=1||!approved(id))return "";
        boolean quiet=FamilySchedule.quiet(data,System.currentTimeMillis());
        JSONArray plan=list(quiet?"bedtime":"tonight");
        String candidate=FamilyLists.adjacent(plan,id,step);
        if(candidate!=null||quiet)return candidate==null?"":candidate;
        JSONObject group=seriesForItem(id);if(group==null)return "";
        JSONArray episodes=group.getJSONArray("episodes");
        for(int i=0;i<episodes.length();i++)if(episodes.getJSONObject(i).getString("id").equals(id)){
            JSONObject next=episodes.optJSONObject(i+step);return next==null?"":next.optString("id");
        }
        return "";
    }
    synchronized String nextItem(String id)throws Exception{
        if(!data.optBoolean("autoplay",true)||id.equals(FamilyLists.last(data,day(System.currentTimeMillis()))))return "";
        return adjacentItem(id,1);
    }
    synchronized JSONArray homePlayback()throws Exception{
        ensureItemIndex();
        String id;
        if(folded.isEmpty())id=watch.homeId(itemIndex.keySet());
        else{
            String last="",unfinished="";
            for(Map.Entry<String,JSONObject> e:DuplicateLinks.project(watch.points(),folded).entrySet()){
                if(!itemIndex.containsKey(e.getKey()))continue;
                last=e.getKey();if(!e.getValue().optBoolean("completed"))unfinished=last;
            }
            id=unfinished.isEmpty()?last:unfinished;
        }
        JSONArray out=new JSONArray();
        if(!id.isEmpty()){
            JSONObject point=playbackPoint(id);if(point!=null)out.put(point);
        }
        return out;
    }
    synchronized JSONArray playbackHistory()throws Exception{
        JSONArray approved=data.optJSONArray("items");if(approved==null)approved=new JSONArray();
        ensureItemIndex();JSONArray points;
        if(folded.isEmpty())points=watch.recent(approved,PLAYLIST_LIMIT);
        else{
            points=new JSONArray();
            List<JSONObject> shown=new ArrayList<>(DuplicateLinks.project(watch.points(),folded).values());
            for(int i=shown.size()-1;i>=0;i--){
                JSONObject p=shown.get(i);if(itemIndex.containsKey(p.optString("itemId")))points.put(copy(p));
            }
        }
        JSONArray groups=series();Map<String,JSONObject> lookup=new HashMap<>();
        for(int i=0;i<groups.length();i++){JSONObject group=groups.getJSONObject(i);JSONArray episodes=group.getJSONArray("episodes");for(int j=0;j<episodes.length();j++){JSONObject e=episodes.getJSONObject(j);lookup.put(e.getString("id"),new JSONObject().put("title",e.optString("title")).put("series",group.optString("title")).put("seriesKey",group.getString("key")));}}
        for(int i=0;i<points.length();i++){JSONObject point=points.getJSONObject(i),meta=lookup.get(point.getString("itemId"));if(meta!=null)for(String key:new String[]{"title","series","seriesKey"})point.put(key,meta.get(key));}
        return points;
    }
    synchronized JSONObject playbackPoint(String id)throws Exception{
        ensureItemIndex();JSONObject e=itemIndex.get(id);if(e==null)return null;
        JSONObject point=point(id);if(point==null)return null;
        JSONObject group=seriesByKey(SeriesCatalog.key(e));
        return point.put("title",e.optString("title")).put("series",group.optString("title")).put("seriesKey",group.optString("key"));
    }
    synchronized boolean onlineMetadataEnabled(){return data.optBoolean("onlineMetadata",false);}
    synchronized boolean expandedMetadataEnabled(){return onlineMetadataEnabled()&&data.optBoolean("expandedMetadata");}
    synchronized long metadataEpoch(){return metadataEpoch;}
    synchronized void onlineMetadataSettings(boolean enabled)throws Exception{onlineMetadataSettings(enabled,false);}
    synchronized void onlineMetadataSettings(boolean enabled,boolean expanded)throws Exception{
        JSONObject n=stateCopy();
        if(enabled&&expanded&&!expandedMetadataEnabled()){
            // Opting in is prospective. Even an unlabelled legacy series stays exactly as it was.
            JSONObject existing=new JSONObject();JSONArray groups=series();
            for(int i=0;i<groups.length();i++)existing.put(groups.getJSONObject(i).getString("key"),true);
            n.put("metadataExisting",existing);
        }
        n.put("onlineMetadata",enabled).put("expandedMetadata",enabled&&expanded);
        commit(n);metadataEpoch++;previews.clear();metadataNotice="";
    }
    synchronized boolean networkRecoveryEnabled(){return data.optBoolean("networkRecovery",true);}
    synchronized void networkRecoverySettings(boolean enabled)throws Exception{JSONObject n=stateCopy();n.put("networkRecovery",enabled);commit(n);}
    synchronized String macAddress(){JSONObject mac=data.optJSONObject("macLibrary");return mac==null?"":mac.optString("address");}
    synchronized boolean autoStart(){return data.optBoolean("autoStart",true);}
    synchronized void startupSettings(boolean enabled)throws Exception{JSONObject n=stateCopy();n.put("autoStart",enabled);commit(n);}
    private static final String[] EXTRA_SETTINGS={"restScreen","fixedNumbers","gentleKeys","bearGreeting","speakCovers","kidsHome"};
    synchronized boolean preference(String name){return data.optBoolean(name);}
    synchronized void childSettings(JSONObject input)throws Exception{
        JSONObject n=stateCopy();
        for(String key:EXTRA_SETTINGS)if(input.has(key)){
            if(!(input.get(key) instanceof Boolean))throw new IllegalArgumentException("选项必须为开或关");
            n.put(key,input.getBoolean(key));
        }
        if(n.optBoolean("fixedNumbers"))n.put("showNumbers",true);
        commit(n);
    }
    synchronized boolean showNumbers(){return data.optBoolean("showNumbers",false);}
    synchronized boolean volumeLeveling(){return data.optBoolean("volumeLeveling",false);}
    synchronized boolean exitPasswordRequired(){return data.optBoolean("exitPasswordRequired",false);}
    synchronized void familySettings(JSONObject body)throws Exception{
        JSONObject n=stateCopy();
        for(String key:new String[]{"showNumbers","volumeLeveling","exitPasswordRequired"})if(body.has(key)){
            Object value=body.get(key);if(!(value instanceof Boolean))throw new IllegalArgumentException("设置必须为开或关");
            if(key.equals("exitPasswordRequired")&&(Boolean)value&&!configured())throw new IllegalArgumentException("请先设置家长密码");n.put(key,value);
        }
        if(!n.optBoolean("showNumbers"))n.put("fixedNumbers",false);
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
        JSONObject n=stateCopy(),meta=editableMetadata(n);if(meta==null)meta=new JSONObject();JSONObject existing=meta.optJSONObject(key);if(existing==null)existing=new JSONObject();
        if(input.has("storyNumber")&&n.optBoolean("fixedNumbers")){
            int number=input.getInt("storyNumber");
            if(input.getDouble("storyNumber")!=number)throw new IllegalArgumentException("请输入整数编号");
            StoryNumbers.validate(meta,key,number);existing.put("storyNumber",number);
        }
        existing.put("title",title).put("summary",summary).put("manual",true);meta.put(key,existing);n.put("seriesMetadata",meta);commit(n);
    }
    synchronized File customPoster(String key){
        JSONObject all=data.optJSONObject("seriesMetadata");
        JSONObject meta=all==null?null:all.optJSONObject(key);
        File photo=SeriesCover.file(posterDirectory,key,meta==null?null:meta.optJSONObject("cover"));
        return photo!=null&&photo.isFile()?photo:null;
    }
    private JSONObject seriesMeta(String key){
        JSONObject all=data.optJSONObject("seriesMetadata");
        return all==null?null:all.optJSONObject(key);
    }
    private File automaticFile(String key,JSONObject info){
        return SeriesCover.file(new File(posterDirectory,"automatic"),key,info);
    }
    private File discovered(String key,boolean wideOnly){
        JSONObject meta=seriesMeta(key),info=meta==null?null:meta.optJSONObject("discovery");
        if(info==null||(wideOnly&&!info.optBoolean("wide")))return null;
        File file=automaticFile(key,info);
        return file!=null&&file.isFile()?file:null;
    }
    synchronized File featuredPoster(String key){
        File custom=customPoster(key);
        return custom!=null?custom:discovered(key,true);
    }
    synchronized File poster(String key){
        if(key==null||!key.matches("[a-f0-9]{24}"))return null;
        File custom=customPoster(key);
        if(custom!=null)return custom;
        File automatic=discovered(key,false);
        if(automatic!=null)return automatic;
        File file=new File(posterDirectory,key+".img");
        return file.isFile()?file:null;
    }
    synchronized JSONObject changePoster(JSONObject input,byte[] bytes)throws Exception{
        String key=input.getString("key");
        if(input.getLong("revision")!=libraryRevision)throw new IllegalArgumentException("片单已变化，请刷新后再换封面");
        seriesByKey(key);
        boolean restore="restore".equals(input.optString("action"));
        if(!restore&&(!"set".equals(input.optString("action"))||bytes==null||bytes.length>SeriesCover.MAX_BYTES))
            throw new IllegalArgumentException("请选择新封面");
        JSONObject n=stateCopy(),all=editableMetadata(n),meta=all.optJSONObject(key);
        if(meta==null)meta=new JSONObject();
        File prior=SeriesCover.file(posterDirectory,key,meta.optJSONObject("cover")),fresh=null;
        if(restore){
            if(prior==null)throw new IllegalArgumentException("已经在使用原封面");
            meta.remove("cover");
        }else{
            JSONObject cover=SeriesCover.metadata(input,bytes);
            fresh=SeriesCover.file(posterDirectory,key,cover);
            if(fresh==null)throw new IllegalArgumentException("系列编号有误");
            if(!fresh.isFile()){
                File[] files=posterDirectory.listFiles();
                long total=bytes.length;
                if(files!=null)for(File f:files)if(f.getName().contains("-"))total+=f.length();
                if(total>SeriesCover.DISK_LIMIT)throw new IOException("封面空间已满，请先恢复几张原封面");
                // Write the complete new image before committing its pointer. Never modify key.img.
                File staging=File.createTempFile("cover-",".tmp",posterDirectory);
                try{
                    try(FileOutputStream stream=new FileOutputStream(staging)){
                        stream.write(bytes);stream.getFD().sync();
                    }
                    if(!staging.renameTo(fresh))throw new IOException("无法保存新封面");
                }finally{if(staging.exists())staging.delete();}
            }
            meta.put("cover",cover);
        }
        try{all.put(key,meta);commit(n);}
        catch(Exception e){if(fresh!=null&&!fresh.equals(prior))fresh.delete();throw e;}
        if(prior!=null&&!prior.equals(fresh))prior.delete();
        return new JSONObject().put("curated",!restore).put("revision",libraryRevision);
    }
    // Snapshot a lookup under the state lock. File I/O on the computer and all network requests
    // run outside it. An intervening manual edit, unpairing, removal or opt-out invalidates the job.
    private static final class ProgrammeJob {
        String key,first,before;
        long epoch,expires;
        JSONObject mac,body;
        ProgrammeMetadata result;
    }
    synchronized boolean needsMetadata(JSONObject group)throws Exception{
        if(!expandedMetadataEnabled()||group.optBoolean("curated")||group.optBoolean("manual"))return false;
        String key=group.getString("key");
        JSONObject existing=data.optJSONObject("metadataExisting");
        if(existing!=null&&existing.has(key))return false;
        if(group.has("matchStatus"))return group.optBoolean("lookupUnavailable");
        if(group.optBoolean("mac"))return !group.optString("samplePath").isEmpty();
        ensureItemIndex();
        JSONObject first=itemIndex.get(group.getJSONArray("episodes").getJSONObject(0).getString("id"));
        return first!=null&&("phone".equals(first.optString("source"))||first.has("localVolume")||first.optString("uri").startsWith("/"));
    }
    private synchronized ProgrammeJob prepareProgramme(String key,String title,boolean automatic)throws Exception{
        if(!expandedMetadataEnabled())throw new IllegalArgumentException("请先开启新动画自动匹配");
        if(title.length()>180||title.matches("(?s).*[/\\\\\\p{Cntrl}].*"))throw new IllegalArgumentException("请只填写节目名和首播年份");
        ProgrammeJob job=new ProgrammeJob();
        job.mac=macConfig();job.key=key;job.epoch=metadataEpoch;
        job.body=new JSONObject().put("expanded",true).put("online",true);
        if(!key.isEmpty()){
            JSONObject group=seriesByKey(key);
            if(group.optBoolean("curated"))throw new IllegalArgumentException("这套封面已锁定，保留现在的图片和简介");
            if(automatic&&(!needsMetadata(group)||mediaInUse()))return null;
            job.first=group.getJSONArray("episodes").getJSONObject(0).getString("id");
            job.before=String.valueOf(seriesMeta(key));
            if(group.optBoolean("mac"))job.body.put("path",group.getString("samplePath"));
            else if(title.isEmpty())title=group.optString("title");
            if(automatic&&group.optBoolean("lookupUnavailable"))job.body.put("refresh",true);
        }
        if(!title.isEmpty())job.body.put("query",title);
        if(!job.body.has("query")&&!job.body.has("path"))throw new IllegalArgumentException("请输入动画片名");
        return job;
    }
    private void runProgramme(ProgrammeJob job)throws Exception{
        job.result=new ProgrammeMetadata(programmeClient.request(job.mac,job.body),posterValidator);
    }
    private synchronized void checkProgramme(ProgrammeJob job)throws Exception{
        if(job.epoch!=metadataEpoch||!expandedMetadataEnabled()||!macConfig().getString("token").equals(job.mac.getString("token")))
            throw new IllegalArgumentException("片库连接或设置已变化，请重新查询");
        if(job.key.isEmpty())return;
        JSONObject group=seriesByKey(job.key);
        if(group.optBoolean("curated")||!job.first.equals(group.getJSONArray("episodes").getJSONObject(0).getString("id"))
                ||!job.before.equals(String.valueOf(seriesMeta(job.key))))
            throw new IllegalArgumentException("系列资料已变化，请重新预览");
    }
    JSONObject previewProgramme(JSONObject input)throws Exception{
        ProgrammeJob job=prepareProgramme(input.optString("key"),input.optString("title").trim(),false);
        job.body.put("refresh",input.optBoolean("refresh"));
        runProgramme(job);
        synchronized(this){
            checkProgramme(job);
            JSONObject preview=job.result.preview();
            if(!job.key.isEmpty()&&preview.optBoolean("matched")&&
                    (job.result.picture!=null||!preview.optString("summary").isEmpty())){
                String ticket=token();
                job.expires=System.nanoTime()+180000000000L;
                while(previews.size()>=3)previews.remove(previews.keySet().iterator().next());
                previews.put(ticket,job);preview.put("ticket",ticket);
            }
            return preview;
        }
    }
    synchronized JSONObject acceptProgramme(JSONObject input)throws Exception{
        ProgrammeJob job=previews.remove(input.optString("ticket"));
        if(job==null||job.expires-System.nanoTime()<=0||!job.key.equals(input.optString("key")))
            throw new IllegalArgumentException("预览已过期，请重新查询");
        return storeProgramme(job,false);
    }
    JSONObject discoverProgramme(String key)throws Exception{
        ProgrammeJob job=prepareProgramme(key,"",true);
        if(job==null)return null;
        runProgramme(job);
        synchronized(this){
            if(mediaInUse()||Thread.currentThread().isInterrupted())return null;
            return storeProgramme(job,true);
        }
    }
    private JSONObject storeProgramme(ProgrammeJob job,boolean automatic)throws Exception{
        checkProgramme(job);
        String key=job.key;
        JSONObject n=stateCopy(),all=editableMetadata(n),meta=all.optJSONObject(key);
        if(meta==null)meta=new JSONObject();
        JSONObject old=meta.optJSONObject("discovery");
        JSONObject info=new JSONObject(job.result.info.toString());
        if(automatic&&old!=null){
            // A failed retry must never downgrade a usable poster or synopsis.
            if((old.optBoolean("matched")&&!info.optBoolean("matched"))||
                    (old.has("digest")&&(!info.has("digest")||"本地视频画面".equals(info.optString("artSource"))))||
                    (!old.optString("summary").isEmpty()&&info.optString("summary").isEmpty()))return old;
            if(old.toString().equals(info.toString()))return old;
        }
        // A parent's explicit selection is pinned, even if a secondary provider timed out.
        if(!automatic)info.put("lookupUnavailable",false);
        File prior=automaticFile(key,old),fresh=automaticFile(key,info);
        job.result.stage(fresh);
        try{
            meta.put("discovery",info);all.put(key,meta);commit(n);
        }catch(Exception e){if(fresh!=null&&!fresh.equals(prior))fresh.delete();throw e;}
        if(prior!=null&&!prior.equals(fresh))prior.delete();
        return info;
    }
    // Opt just one series that predates the switch into the very same background queue.
    synchronized void queueProgramme(JSONObject input)throws Exception{
        if(!expandedMetadataEnabled())throw new IllegalArgumentException("请先开启新动画自动匹配");
        if(input.getLong("revision")!=libraryRevision)throw new IllegalArgumentException("片单已变化，请刷新后再试");
        String key=input.getString("key");JSONObject group=seriesByKey(key);
        if(!group.optBoolean("mac")||group.optString("samplePath").isEmpty()||group.has("matchStatus")
                ||group.optBoolean("manual")||group.optBoolean("curated"))
            throw new IllegalArgumentException("请保留已有资料，或手动预览新的匹配");
        JSONObject existing=data.optJSONObject("metadataExisting");
        if(existing==null||!existing.has(key))return;
        JSONObject n=stateCopy(),remaining=copy(existing);remaining.remove(key);
        n.put("metadataExisting",remaining);commit(n);
        metadataEpoch++;previews.clear();metadataNotice="已加入自动匹配队列";
    }
    synchronized void restoreProgramme(JSONObject input)throws Exception{
        if(input.getLong("revision")!=libraryRevision)throw new IllegalArgumentException("片单已变化，请刷新后再还原");
        String key=input.getString("key");
        if(!seriesByKey(key).has("matchStatus"))throw new IllegalArgumentException("此系列没有可还原的自动资料");
        JSONObject n=stateCopy(),all=editableMetadata(n),meta=all.getJSONObject(key);
        File prior=automaticFile(key,meta.getJSONObject("discovery"));
        meta.remove("discovery");
        if(meta.length()==0)all.remove(key);
        JSONObject existing=data.optJSONObject("metadataExisting");
        existing=existing==null?new JSONObject():copy(existing);
        n.put("metadataExisting",existing.put(key,true));commit(n);
        if(prior!=null)prior.delete();
    }
    JSONObject enrichSeries(String key,boolean force)throws Exception{
        JSONObject series=seriesByKey(key);
        if(series.optBoolean("curated")||series.has("matchStatus")||(series.optBoolean("scraped")&&!force))return series;
        long setting=metadataEpoch();
        if(expandedMetadataEnabled()){
            if(force)throw new IllegalArgumentException("请先预览匹配结果，再应用到这部动画");
            return series;
        }
        if(!series.optBoolean("mac"))throw new IllegalArgumentException("在线资料和本地封面提取目前支持 服务器片库系列；其他来源可以手动编辑名称");
        JSONObject mac=macConfig();JSONObject result=MacLibrary.request(mac.getString("address"),"/v1/metadata",mac.getString("token"),new JSONObject().put("path",series.getString("samplePath")).put("refresh",force).put("online",onlineMetadataEnabled()));
        synchronized(this){
            JSONObject current=seriesByKey(key);
            if(current.optBoolean("curated")||current.has("matchStatus")||setting!=metadataEpoch||expandedMetadataEnabled())return current;
        boolean hasPoster=false;String encoded=result.optString("posterBase64");
        if(!encoded.isEmpty()){
            byte[] bytes=Base64.getDecoder().decode(encoded);if(bytes.length>384000)throw new IOException("海报文件过大");
            if(!(bytes.length>8&&((bytes[0]==(byte)0xff&&bytes[1]==(byte)0xd8)||(bytes[0]==(byte)0x89&&bytes[1]==0x50))))throw new IOException("海报格式不可用");
            AtomicFile file=new AtomicFile(new File(posterDirectory,key+".img"));FileOutputStream out=null;
            try{out=file.startWrite();out.write(bytes);file.finishWrite(out);hasPoster=true;}catch(Exception e){if(out!=null)file.failWrite(out);throw e;}
        }
            JSONObject n=stateCopy(),all=editableMetadata(n);if(all==null)all=new JSONObject();JSONObject meta=all.optJSONObject(key);if(meta==null)meta=new JSONObject();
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
    private ArrayList<JSONObject> partsOf(String source)throws Exception{
        ArrayList<JSONObject> list=new ArrayList<>();
        JSONArray all=data.optJSONArray("items");
        if(all!=null)for(int i=0;i<all.length();i++){
            JSONObject item=all.getJSONObject(i);
            if(VirtualEpisodes.source(item).equals(source))list.add(item);
        }
        return list;
    }
    private long knownLength(JSONObject e)throws Exception{
        if(VirtualEpisodes.split(e))return e.getLong("sourceDurationMs");
        long ms=e.optLong("durationMs");JSONObject last=watch.point(e.getString("id"));
        return last!=null&&last.optLong("durationMs")>0?last.optLong("durationMs"):ms;
    }
    synchronized JSONObject partInfo(String id)throws Exception{
        JSONObject file=item(id);
        if(file==null)throw new IllegalArgumentException("节目已移除，请刷新");
        JSONArray cuts=new JSONArray();
        if(VirtualEpisodes.split(file))for(JSONObject e:partsOf(VirtualEpisodes.source(file)))
            cuts.put(new JSONObject().put("title",e.getString("title")).put("startMs",VirtualEpisodes.start(e)));
        return new JSONObject().put("title",file.optString("originalTitle",file.optString("title")))
            .put("durationMs",knownLength(file)).put("cuts",cuts).put("layoutId",file.optString("layoutId"))
            .put("source",file.optString("source"));
    }
    JSONObject readChapters(String id)throws Exception{
        JSONObject file=item(id);
        if(file==null)throw new IllegalArgumentException("节目已移除，请刷新");
        if("mac".equals(file.optString("source"))){
            JSONObject cfg=macConfig();
            return MacLibrary.request(cfg.getString("address"),"/v1/chapters",cfg.getString("token"),
                new JSONObject().put("path",file.getString("macPath")));
        }
        if(!file.optString("uri").startsWith("/")||!file.optBoolean("available",true))
            throw new IllegalArgumentException("当前片源不支持自动读取，可按时长或手动分集");
        return new JSONObject().put("cuts",ChapterReader.read(new File(file.getString("uri"))));
    }
    synchronized JSONObject changeParts(JSONObject body)throws Exception{
        String id=body.getString("id");requireSeparate(id);JSONObject file=item(id);
        if(file==null||!file.optString("layoutId").equals(body.optString("layoutId")))
            throw new IllegalArgumentException("片单已更新，请重新打开分集编辑器");
        String source=VirtualEpisodes.source(file);
        List<JSONObject> previous=partsOf(source);
        if(activeEpisode!=null)for(JSONObject old:previous)if(old.getString("id").equals(activeEpisode.optString("id")))
            throw new IllegalArgumentException("请先退出这部影片的播放，再修改分集");
        long total=knownLength(file);boolean restore=body.optBoolean("restore");
        if(restore&&!VirtualEpisodes.split(file))throw new IllegalArgumentException("该影片尚未分集");
        if(!restore&&body.getLong("durationMs")!=total)throw new IllegalArgumentException("片长已变化，请重新打开编辑器");
        JSONArray replacement=restore?new JSONArray().put(VirtualEpisodes.original(file)):
            VirtualEpisodes.build(file,previous,body.getJSONArray("cuts"),total);
        JSONObject n=stateCopy();JSONArray all=n.getJSONArray("items"),rebuilt=new JSONArray();
        if(all.length()-previous.size()+replacement.length()>PLAYLIST_LIMIT)
            throw new IllegalArgumentException("分集后超过 10000 集，请减少分集数量");
        boolean inserted=false;
        for(int i=0;i<all.length();i++){
            JSONObject entry=all.getJSONObject(i);
            if(!source.equals(VirtualEpisodes.source(entry))){rebuilt.put(entry);continue;}
            if(!inserted){for(int j=0;j<replacement.length();j++)rebuilt.put(replacement.getJSONObject(j));inserted=true;}
        }
        n.put("items",rebuilt);commit(n);
        boolean progressWarning=false;
        try{watch.repartition(previous,replacement,total);}
        catch(Exception io){progressWarning=true;}
        return new JSONObject().put("count",replacement.length()).put("progressWarning",progressWarning);
    }
    synchronized void remove(String id) throws Exception {
        requireSeparate(id);JSONObject selected=itemIndex.get(id);if(selected==null)return;
        String source=VirtualEpisodes.source(selected);
        Set<String> removed=new HashSet<>();removed.add(source);
        JSONObject n=stateCopy();JSONArray all=n.getJSONArray("items"),b=new JSONArray();
        for(int i=0;i<all.length();i++){
            JSONObject e=all.getJSONObject(i);
            if(source.equals(VirtualEpisodes.source(e)))removed.add(e.getString("id"));else b.put(e);
        }
        n.put("items",b);commit(n);watch.forget(removed);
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
    synchronized boolean mayPreview(String id)throws Exception{
        JSONObject e=item(id);long now=System.currentTimeMillis();
        return episodePreviews()&&e!=null&&!VirtualEpisodes.split(e)&&e.optBoolean("available",true)
            &&(!FamilySchedule.quiet(data,now)||FamilyLists.has(data.optJSONArray("bedtime"),id))
            &&statusSnapshot().optString("reason").isEmpty();
    }
    byte[] macPreview(String id)throws Exception{
        JSONObject item=item(id);if(item==null||!"mac".equals(item.optString("source")))return null;
        JSONObject mac=macConfig();JSONObject response=MacLibrary.request(mac.getString("address"),"/v1/preview",mac.getString("token"),new JSONObject().put("path",item.getString("macPath")));
        byte[] bytes=Base64.getDecoder().decode(response.getString("clip"));
        if(bytes.length<32||bytes.length>700000||bytes[4]!='f'||bytes[5]!='t'||bytes[6]!='y'||bytes[7]!='p')throw new IOException("预览格式无效");return bytes;
    }
    byte[] macThumbnail(String id)throws Exception{JSONObject item=item(id);if(item==null||!"mac".equals(item.optString("source")))return null;JSONObject mac=macConfig();JSONObject query=new JSONObject().put("path",item.getString("macPath"));
        if(VirtualEpisodes.split(item))query.put("offsetMs",VirtualEpisodes.start(item)+item.optLong("durationMs")/2);
        JSONObject response=MacLibrary.request(mac.getString("address"),"/v1/thumbnail",mac.getString("token"),query);byte[] bytes=Base64.getDecoder().decode(response.getString("image"));if(bytes.length>128000)throw new IOException("截图过大");return bytes;}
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
            synchronized(this){ensureItemIndex();JSONObject n=stateCopy();JSONArray items=n.optJSONArray("items");boolean changed=false;
                if(items!=null)for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);if(!"mac".equals(item.optString("source"))||VirtualEpisodes.split(item)||item.has(DuplicateLinks.FIELD)||originals.containsKey(item.optString("id")))continue;JSONObject e=files.get(item.optString("macPath"));if(e!=null){long duration=Math.max(0,e.optLong("durationMs",0));if(duration>0&&item.optLong("durationMs",0)!=duration){if(!changed){items=editableItems(n);item=items.getJSONObject(i);}item.put("durationMs",duration);changed=true;}}}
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
                items.put(new JSONObject().put("id",UUID.randomUUID().toString()).put("title",title).put("durationMs",Math.max(0,file.optLong("durationMs",0))).put("source","mac").put("fileSize",file.optLong("size")).put("macPath",path).put("streamPath",stream).put("uri",mac.getString("address")+stream));added++;
            }
            n.put("items",items);commit(n);
        }
        return new JSONObject().put("added",added).put("skipped",selected.length()-added);
    }
    private static void checkMacPath(JSONObject config,String path)throws Exception{
        String folder=config.optString("folder");
        if(path.isEmpty()||path.startsWith("/")||path.contains("\\")||path.contains("\n")||
                !folder.isEmpty()&&!path.startsWith(folder+"/"))throw new IllegalArgumentException("请选择电脑片库内文件");
        for(String part:path.split("/"))if(part.isEmpty()||part.equals(".")||part.equals(".."))throw new IllegalArgumentException("片源位置无效");
    }
    private static JSONObject resolvedFile(JSONObject mac,JSONObject e)throws Exception{
        String path=e.getString("path"),stream=e.getString("streamPath");checkMacPath(mac,path);
        if(!stream.startsWith("/stream/")||stream.contains("\r")||stream.contains("\n"))throw new IOException("无效片源");
        return new JSONObject().put("source","mac").put("macPath",path).put("streamPath",stream)
            .put("fileSize",e.optLong("size")).put("durationMs",e.optLong("durationMs")).put("uri",mac.getString("address")+stream);
    }
    synchronized JSONObject repairPhone(JSONObject input,JSONObject m)throws Exception{
        String id=input.getString("id");
        JSONObject old=item(id);
        if(old==null||!"phone".equals(old.optString("source"))||input.getLong("revision")!=libraryRevision||mediaInUse())
            throw new IllegalArgumentException("请退出播放，并刷新片单后重试");
        String phoneId=m.getString("id");File f=PhoneTransfers.film(filesDir(),phoneId,m.getString("extension"));
        if(phoneIds().contains(phoneId)||!f.isFile()||f.length()!=m.getLong("size")||
           old.optLong("fileSize")>0&&f.length()!=old.optLong("fileSize")||
           knownLength(old)>0&&Math.abs(knownLength(old)-m.getLong("durationMs"))>1500)
            throw new IllegalArgumentException("文件大小或片长与原片不符，或已在片单中");
        String source=VirtualEpisodes.source(old);List<JSONObject> parts=partsOf(source);
        if(input.optBoolean("confirm")){
            JSONObject n=stateCopy();JSONArray all=editableItems(n);
            for(int i=0;i<all.length();i++){
                JSONObject e=all.getJSONObject(i);if(!source.equals(VirtualEpisodes.source(e)))continue;
                e.put("phoneId",phoneId).put("extension",m.getString("extension")).put("uri",f.getPath()).put("fileSize",f.length());
            }
            commit(n);
        }
        return new JSONObject().put("count",parts.size()).put("size",f.length()).put("knownSize",old.optLong("fileSize")>0)
            .put("title",m.getString("name")).put("durationMs",m.getLong("durationMs"));
    }
    JSONObject repair(JSONObject input,LocalFiles storage)throws Exception{
        String id=input.getString("id"),path=input.getString("path").trim();requireSeparate(id);
        JSONObject old=item(id);
        if(old==null||input.getLong("revision")!=catalogRevision())throw new IllegalArgumentException("节目已变化，请刷新");
        String type=old.optString("source");JSONObject target;
        if(type.equals("mac")){
            JSONObject mac=macConfig();checkMacPath(mac,path);
            JSONObject response=MacLibrary.request(mac.getString("address"),"/v1/resolve",mac.getString("token"),
                new JSONObject().put("paths",new JSONArray().put(path)));
            target=resolvedFile(mac,response.getJSONArray("items").getJSONObject(0));
            if(!path.equals(target.getString("macPath")))throw new IOException("服务器返回了不同的节目");
            if(target.optLong("fileSize")<=0){
                HttpURLConnection c=OfflineCopies.open(target.put("base",mac.getString("address")),true);
                try{if(c.getResponseCode()!=200)throw new IOException("电脑文件暂时不可用");target.put("fileSize",c.getContentLengthLong());}
                finally{c.disconnect();target.remove("base");}
            }
        }else if(type.equals("local")){
            File file=storage.allowed(path);
            if(!file.isFile()||!file.canRead()||!LocalFiles.video(file.getName())||file.length()==0)
                throw new IllegalArgumentException("文件不可用，请检查存储设备");
            target=storage.describe(file).put("fileSize",file.length());
        }else if(type.isEmpty()&&!old.optString("uri").startsWith("/")){
            URI url=new URI(path);
            if(!Arrays.asList("http","https").contains(url.getScheme())||url.getHost()==null||url.getUserInfo()!=null||path.length()>4096)
                throw new IllegalArgumentException("请使用有效的视频直链");
            target=new JSONObject().put("uri",path);
        }else throw new IllegalArgumentException("此片源需重新传输或导入");
        synchronized(this){
            requireSeparate(id);
            if(input.getLong("revision")!=libraryRevision||!approved(id))throw new IllegalArgumentException("片单已变化，请刷新");
            if(mediaInUse())throw new IllegalArgumentException("请退出播放后再关联文件");
            String source=VirtualEpisodes.source(old);
            long size=target.optLong("fileSize"),duration=target.optLong("durationMs");
            if(old.optLong("fileSize")>0&&size>0&&old.getLong("fileSize")!=size)
                throw new IllegalArgumentException("大小与原文件不一致，请作为新节目导入");
            if(duration>0&&knownLength(old)>0&&Math.abs(duration-knownLength(old))>1500)
                throw new IllegalArgumentException("片长与原文件不一致，不能复用进度");
            JSONObject n=stateCopy();JSONArray all=editableItems(n);int count=0;
            for(int i=0;i<all.length();i++){
                JSONObject e=all.getJSONObject(i);
                if(!source.equals(VirtualEpisodes.source(e))){
                    if(e.optString("uri").equals(target.optString("uri"))||
                        type.equals("mac")&&path.equals(e.optString("macPath"))||
                        type.equals("local")&&target.optString("localVolume").equals(e.optString("localVolume"))&&target.optString("localPath").equals(e.optString("localPath")))
                        throw new IllegalArgumentException("目标已在片单中，请先核对两份节目");
                    continue;
                }
                if(!type.isEmpty())e.put("shelfPath",SeriesCatalog.location(e));
                for(String key:new String[]{"localVolume","localPath","macPath","streamPath","uri","fileSize"})
                    if(target.has(key))e.put(key,target.get(key));
                if(!VirtualEpisodes.split(e)&&duration>0)e.put("durationMs",duration);
                count++;
            }
            if(!input.optBoolean("confirm"))return new JSONObject().put("count",count).put("size",size)
                .put("title",old.optString("originalTitle",old.optString("title"))).put("durationMs",duration)
                .put("knownSize",old.optLong("fileSize")>0&&size>0);
            commit(n);return new JSONObject().put("count",count);
        }
    }
    /** Regenerate computer stream tickets after a parent explicitly confirms the target library. */
    JSONObject reconnectRestored(long expected)throws Exception{return reconnectRestored(expected,0);}
    JSONObject reconnectRestored(long expected,int offset)throws Exception{
        JSONObject mac;JSONArray source;
        synchronized(this){
            if(expected!=libraryRevision||mediaInUse())throw new IllegalArgumentException("片库状态已变化，请退出播放并刷新");
            mac=macConfig();source=rawItems();
        }
        Set<String> paths=new LinkedHashSet<>();
        for(int i=0;i<source.length();i++){
            JSONObject e=source.getJSONObject(i);
            if(!e.has(DuplicateLinks.FIELD)&&"mac".equals(e.optString("source"))&&e.optString("streamPath").isEmpty()){
                paths.add(e.getString("macPath"));
            }
        }
        if(paths.isEmpty())throw new IllegalArgumentException("没有待关联的电脑片源");
        if(offset<0||offset>=paths.size())throw new IllegalArgumentException("请刷新片库后重新关联");
        int end=Math.min(offset+100,paths.size());
        List<String> list=new ArrayList<>();
        for(String path:new ArrayList<>(paths).subList(offset,end)){
            try{checkMacPath(mac,path);list.add(path);}catch(IllegalArgumentException unavailable){ /* Outside the paired folder. */ }
        }
        Map<String,JSONObject> linked=new HashMap<>();
        // One bounded batch per request keeps browser timeouts and TV memory predictable.
        for(int start=0;start<list.size();start+=25){
            resolveAvailable(mac,list.subList(start,Math.min(start+25,list.size())),linked);
        }
        synchronized(this){
            if(expected!=libraryRevision||mediaInUse()||!mac.getString("token").equals(macConfig().getString("token")))
                throw new IllegalArgumentException("片库状态已变化，请退出播放并刷新");
            JSONObject n=stateCopy();JSONArray all=editableItems(n);Set<String> found=new HashSet<>();
            for(int i=0;i<all.length();i++){
                JSONObject e=all.getJSONObject(i);String path=e.optString("macPath");JSONObject t=linked.get(path);
                if(t==null||!e.optString("streamPath").isEmpty())continue;
                if(t.optLong("fileSize")>0&&e.optLong("fileSize")>0&&e.optLong("fileSize")!=t.optLong("fileSize"))continue;
                if(t.optLong("durationMs")>0&&knownLength(e)>0&&Math.abs(knownLength(e)-t.optLong("durationMs"))>1500)continue;
                e.put("streamPath",t.getString("streamPath")).put("uri",t.getString("uri"));found.add(path);
            }
            if(!found.isEmpty())commit(n);
            // Successful paths disappear from the next pending list, unresolved paths stay in place.
            return new JSONObject().put("connected",found.size()).put("remaining",paths.size()-found.size())
                .put("nextOffset",end<paths.size()?end-found.size():-1).put("revision",libraryRevision);
        }
    }
    private void resolveAvailable(JSONObject mac,List<String> paths,Map<String,JSONObject> results)throws Exception{
        try{
            JSONArray entries=MacLibrary.request(mac.getString("address"),"/v1/resolve",mac.getString("token"),
                new JSONObject().put("paths",new JSONArray(paths)).put("allowMissing",true)).getJSONArray("items");
            for(int i=0;i<entries.length();i++){
                JSONObject t=resolvedFile(mac,entries.getJSONObject(i));String key=t.getString("macPath");
                if(paths.contains(key))results.put(key,t);
            }
        }catch(IOException failure){
            if(failure.getCause()!=null)throw failure;
            if(paths.size()==1)return;
            int mid=paths.size()/2;resolveAvailable(mac,paths.subList(0,mid),results);resolveAvailable(mac,paths.subList(mid,paths.size()),results);
        }
    }
    static boolean video(String name) { return name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4v|mkv|webm|avi|mov|ts|m3u8)$"); }
    static List<File> roots() throws IOException {List<File> result=new ArrayList<>();for(LocalFiles.Root root:LocalFiles.device().roots)result.add(root.folder);return result;}
    static File allowedFile(String path) throws Exception {return LocalFiles.device().allowed(path);}
    JSONObject files(String path) throws Exception {return LocalFiles.device().list(path,0);}
    private JSONArray localModeItems;private boolean localMode;
    synchronized boolean localOnly(){JSONArray items=data.optJSONArray("items");if(items!=localModeItems){localMode=items!=null&&items.length()>0;if(items!=null)for(int i=0;i<items.length();i++){JSONObject item=items.optJSONObject(i);if(item==null||!item.optString("uri").startsWith("/")||"mac".equals(item.optString("source")))localMode=false;}localModeItems=items;}return localMode;}
    synchronized Set<String> phoneIds(){
        Set<String> ids=new HashSet<>();JSONArray all=data.optJSONArray("items");
        if(all!=null)for(int i=0;i<all.length();i++){
            JSONObject e=all.optJSONObject(i);
            if(e!=null&&"phone".equals(e.optString("source")))ids.add(e.optString("phoneId"));
        }
        return ids;
    }
    File phoneFile(JSONObject e)throws Exception{
        if(!"phone".equals(e.optString("source")))throw new IOException("手机片源无效");
        return PhoneTransfers.film(posterDirectory.getParentFile(),e.getString("phoneId"),e.getString("extension"));
    }
    synchronized JSONObject approvePhone(JSONArray candidates,String album)throws Exception{
        JSONObject n=stateCopy();JSONArray items=editableItems(n);Set<String> known=phoneIds();int added=0;
        for(int i=0;i<candidates.length();i++){
            JSONObject m=candidates.getJSONObject(i);String id=m.getString("id");
            if(!known.add(id))continue;
            if(items.length()>=PLAYLIST_LIMIT)throw new IllegalArgumentException("超过 10000 集，未加入任何影片");
            String name=m.getString("name");String title=name.substring(0,name.lastIndexOf('.')).trim();
            if(title.isEmpty())throw new IllegalArgumentException("文件名不能为空");
            File f=PhoneTransfers.film(posterDirectory.getParentFile(),id,m.getString("extension"));
            if(!f.isFile()||f.length()!=m.getLong("size")||m.getLong("durationMs")<=0)throw new IOException("视频未传完，请刷新后检查");
            items.put(new JSONObject().put("id",UUID.randomUUID().toString()).put("source","phone").put("album",album)
                .put("phoneId",id).put("fileSize",m.optLong("size")).put("extension",m.getString("extension")).put("title",title.substring(0,Math.min(100,title.length())))
                .put("durationMs",m.getLong("durationMs")).put("uri",f.getPath()));
            added++;
        }
        if(added>0)commit(n);
        return new JSONObject().put("added",added).put("skipped",candidates.length()-added);
    }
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
            entry.put("id",UUID.randomUUID().toString()).put("fileSize",file.length()).put("title",title).put("durationMs",Math.max(0,candidate.optLong("durationMs")));items.put(entry);identities.add(identity);paths.add(file.getPath());added++;
        }
        if(added>0){n.put("items",items);commit(n);}return new JSONObject().put("added",added).put("skipped",selected.length()-added);
    }
}
