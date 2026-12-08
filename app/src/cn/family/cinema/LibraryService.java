package cn.family.cinema;

import android.app.*;
import android.content.*;
import android.os.*;
import android.util.Log;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public class LibraryService extends Service {
    public static final int PORT = 8765;
    private State state;
    private LocalImports localImports;
    private NetworkRecovery network;
    private Announcement voicePreview;
    static void retryNetwork(){LibraryService s=current;if(s!=null&&s.network!=null)s.network.retry();}
    private static volatile LibraryService current;
    private final Handler startupHandler=new Handler(Looper.getMainLooper());
    private boolean screenReceiverRegistered;
    private final Runnable autoOpen=()->{
        if(state==null||!state.autoStart())return;
        PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
        if(power==null||!power.isInteractive())return;
        try{startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("automaticStart",true));Startup.handled(this);Log.w("FamilyStartup","Opened cinema after boot/wake at uptime "+SystemClock.elapsedRealtime());}
        catch(Exception e){Log.e("FamilyStartup","Automatic launch failed",e);}
    };
    private final BroadcastReceiver screenReceiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent intent){
        if(Intent.ACTION_SCREEN_ON.equals(intent.getAction()))scheduleAutoOpen();
        else if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction()))startupHandler.removeCallbacks(autoOpen);
    }};
    static void cancelAutoOpen(){LibraryService service=current;if(service!=null)service.startupHandler.removeCallbacks(service.autoOpen);}
    private void scheduleAutoOpen(){startupHandler.removeCallbacks(autoOpen);if(state!=null&&state.autoStart())startupHandler.post(autoOpen);}

    private ServerSocket server;
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 4, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(12));
    private final Map<String, JSONObject> passkeyChallenges=new ConcurrentHashMap<>();
    private final Map<String, Long> sessions = new ConcurrentHashMap<>();
    private volatile boolean running;
    @Override public void onCreate() {
        super.onCreate(); state=State.get(this);localImports=new LocalImports(state);
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("family", "手机家长管理", NotificationManager.IMPORTANCE_LOW));
        current=this;IntentFilter screenFilter=new IntentFilter(Intent.ACTION_SCREEN_ON);screenFilter.addAction(Intent.ACTION_SCREEN_OFF);registerReceiver(screenReceiver,screenFilter);screenReceiverRegistered=true;
        network=new NetworkRecovery(this,state);
        running=true;
        new Thread(()->{
            try {
                server=new ServerSocket(); server.setReuseAddress(true); server.bind(new InetSocketAddress(PORT));
                while(running) { Socket s=server.accept();
                    try { pool.execute(()->handle(s)); } catch(RejectedExecutionException e) { s.close(); }
                }
            } catch(Exception e) { if(running)state.serverError="管理服务未启动，请退出后重新打开应用"; }
        },"family-http").start();
    }
    @Override public int onStartCommand(Intent i,int flags,int id) {
        // Retry promotion on every visible activity start, not only service creation.
        startForeground(1,new Notification.Builder(this,"family").setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("酷酷影院 · 家长管理已启动").setContentText("仅在同一局域网管理片单和时间").build());
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onDestroy() { if(localImports!=null)localImports.close(); if(voicePreview!=null)voicePreview.stop();if(network!=null)network.close();startupHandler.removeCallbacks(autoOpen);if(screenReceiverRegistered)unregisterReceiver(screenReceiver);if(current==this)current=null;running=false; try { if(server!=null)server.close(); }catch(Exception ignored){} pool.shutdownNow(); super.onDestroy(); }
    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        for(int i=0;i<8192;i++) { int c=in.read(); if(c<0)throw new EOFException(); if(c=='\n')return bytes.toString("ISO-8859-1").replace("\r",""); bytes.write(c); }
        throw new IOException("Header too long");
    }
    private void handle(Socket socket) {
        try(Socket s=socket) {
            if(!HttpSafety.localPeer(s.getInetAddress()))return;
            s.setSoTimeout(5000); InputStream in=new HttpSafety.DeadlineInput(s,10000); OutputStream out=s.getOutputStream();
            String[] request=line(in).split(" "); if(request.length!=3)throw new IOException();
            String method=request[0],path=request[1]; Map<String,String> headers=new HashMap<>();
            for(int i=0;i<64;i++) { String l=line(in); if(l.isEmpty())break; int sep=l.indexOf(':'); if(sep<=0)throw new IOException();
                String key=l.substring(0,sep).toLowerCase(Locale.ROOT); if(headers.containsKey(key))throw new IOException(); headers.put(key,l.substring(sep+1).trim()); if(i==63)throw new IOException(); }
            String local=s.getLocalAddress().getHostAddress(); if(local.contains(":"))local="["+local+"]";
            String host=headers.getOrDefault("host", "");
            if(!host.equals(local+":"+PORT)) { json(out,403,new JSONObject().put("error","请直接使用电视显示的局域网地址"),null); return; }
            String origin=headers.get("origin");
            if(origin!=null&&!origin.equals("http://"+host)) { json(out,403,new JSONObject().put("error","请求来源不允许"),null); return; }
            // A versioned root URL lets a phone explicitly open the updated page.
            if(method.equals("GET")&&(path.equals("/")||path.startsWith("/?")||path.equals("/privacy"))) {
                try(InputStream asset=getAssets().open(path.equals("/privacy")?"privacy.html":"admin.html")) { ByteArrayOutputStream b=new ByteArrayOutputStream(); byte[] buf=new byte[8192]; int n; while((n=asset.read(buf))>0)b.write(buf,0,n); respond(out,200,"text/html; charset=utf-8",b.toByteArray(),null); } return;
            }
            if(method.equals("GET")&&(path.equals("/app-icon.png")||path.equals("/apple-touch-icon.png"))) {
                try(InputStream asset=getAssets().open(path.substring(1))){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;while((n=asset.read(buf))>0)b.write(buf,0,n);respond(out,200,"image/png",b.toByteArray(),null);}return;
            }
            if(method.equals("GET")&&path.equals("/api/public")) { json(out,200,new JSONObject().put("configured",state.configured()),null);return; }
            if(method.equals("GET")&&path.startsWith("/api/poster/")) {
                String cookie=headers.getOrDefault("cookie","");String auth="";for(String part:cookie.split(";"))if(part.trim().startsWith("family="))auth=part.trim().substring(7);
                Long expiry=sessions.get(auth);if(expiry==null||expiry<android.os.SystemClock.elapsedRealtime()){json(out,401,new JSONObject().put("error","请先登录"),null);return;}
                String key=path.substring("/api/poster/".length()).split("\\?",2)[0];File file=state.poster(key);
                if(file==null){json(out,404,new JSONObject().put("error","暂无封面"),null);return;}
                byte[] bytes=java.nio.file.Files.readAllBytes(file.toPath());respond(out,200,bytes[0]==(byte)0x89?"image/png":"image/jpeg",bytes,null);return;
            }
            if(!method.equals("POST")||!path.startsWith("/api/")) {json(out,404,new JSONObject().put("error","未找到"),null);return;}
            if(headers.containsKey("transfer-encoding")||!headers.getOrDefault("content-type","").toLowerCase(Locale.ROOT).startsWith("application/json")) {
                json(out,400,new JSONObject().put("error","需要 JSON 请求"),null);return;
            }
            int limit=65536;
            if(path.equals("/api/local/import")){for(String cookie:headers.getOrDefault("cookie","").split(";"))if(cookie.trim().startsWith("family=")){Long until=sessions.get(cookie.trim().substring(7));if(until!=null&&until>SystemClock.elapsedRealtime())limit=2*1024*1024;}}
            int length=Integer.parseInt(headers.getOrDefault("content-length","0")); if(length<2||length>limit){json(out,400,new JSONObject().put("error","选择内容过多，请改为选择上级文件夹或分批添加"),null);return;}
            byte[] bytes=new byte[length]; int pos=0; while(pos<length){int n=in.read(bytes,pos,length-pos);if(n<0)throw new EOFException();pos+=n;}
            JSONObject body=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
            if(path.equals("/api/passkey/challenge")){
                long now=SystemClock.elapsedRealtime();passkeyChallenges.entrySet().removeIf(e->e.getValue().optLong("expiry")<now);
                String id=body.optString("id");if(!state.hasParentGrant(id)||passkeyChallenges.size()>=64){json(out,403,new JSONObject().put("error","通行密钥授权不可用，请用密码登录后重新添加"),null);return;}
                String challenge=State.token();passkeyChallenges.put(challenge,new JSONObject().put("id",id).put("expiry",now+60000));json(out,200,new JSONObject().put("challenge",challenge),null);return;
            }
            if(path.equals("/api/passkey/login")){
                String challenge=body.optString("challenge"),id=body.optString("id");JSONObject challengeRequest=passkeyChallenges.remove(challenge);
                if(challengeRequest==null||challengeRequest.optLong("expiry")<SystemClock.elapsedRealtime()||!id.equals(challengeRequest.optString("id"))||!state.verifyParentGrant(id,challenge,body.optString("proof"))){json(out,403,new JSONObject().put("error","通行密钥验证失败，请重新登录"),null);return;}
                json(out,200,new JSONObject().put("ok",true),newSessionCookie());return;
            }
            if(path.equals("/api/login")||path.equals("/api/setup")) {
                try {
                    state.authenticate(body,path.equals("/api/setup"));
                    json(out,200,new JSONObject().put("ok",true),newSessionCookie());
                } catch(Exception e) { json(out,403,new JSONObject().put("error",e.getMessage()),null); }
                return;
            }
            String token="";
            for(String part:headers.getOrDefault("cookie","").split(";"))if(part.trim().startsWith("family="))token=part.trim().substring(7);
            Long expiry=sessions.get(token);
            if(expiry==null||expiry<android.os.SystemClock.elapsedRealtime()) {json(out,401,new JSONObject().put("error","请先登录家长账户"),null);return;}
            try {
                JSONObject result=new JSONObject().put("ok",true);
                switch(path) {
                    case "/api/passkey/grant":result=state.createParentGrant(body.optString("label","家长通行密钥"));break;
                    case "/api/passkey/revoke":state.revokeParentGrant(body.getString("id"));break;
                    case "/api/state": result=state.clientSnapshot(body.optLong("catalogRevision",-1),body.optBoolean("statusOnly"));break;
                    case "/api/display/open-settings":result=DisplayControl.get(this).openSettings();break;
                    case "/api/display":result=DisplayControl.get(this).report();break;
                    case "/api/display/brightness":result=DisplayControl.get(this).set(body.optInt("value",-1),body.optBoolean("restore"));break;
                    case "/api/display/settings":state.displaySettings(body);result=state.snapshot().getJSONObject("display");break;
                    case "/api/metadata/settings":state.onlineMetadataSettings(body.getBoolean("enabled"));break;
                    case "/api/network":result=network.report();break;
                    case "/api/network/retry":network.retry();break;
                    case "/api/network/settings":state.networkRecoverySettings(body.getBoolean("enabled"));network.kick();break;
                    case "/api/history/clear":state.authenticate(body,false);state.watch.clear();break;
                    case "/api/history":result=state.watch.report(Math.max(0,body.optLong("from",0)),body.optLong("until",Long.MAX_VALUE),Math.max(0,body.optInt("offset",0)),Math.max(1,Math.min(100,body.optInt("limit",50))));break;
                    case "/api/startup/settings":state.startupSettings(body.getBoolean("autoStart"));if(!state.autoStart())cancelAutoOpen();break;
                    case "/api/family/settings":state.familySettings(body);break;
                    case "/api/comfort/settings":state.comfortSettings(body);break;
                    case "/api/voice/preview":{
                        if(NetworkRecovery.playing)throw new IllegalArgumentException("请先停止电视播放，再试听提示音");
                        String preset=body.optString("voice",state.voicePreset());if(!preset.equals("gentle")&&!preset.equals("sweet")&&!preset.equals("male"))throw new IllegalArgumentException("未知声音");
                        String kind=body.optString("kind","last");if(!kind.equals("last")&&!kind.equals("rest"))throw new IllegalArgumentException("未知提醒类型");String name=kind.equals("rest")?"rest-now.wav":"last-episode.wav";String asset=preset.equals("gentle")?name:preset+"/"+name;
                        startupHandler.post(()->{if(voicePreview==null)voicePreview=new Announcement(this);voicePreview.play(asset,completed->{});});break;
                    }
                    case "/api/playback/settings":state.playbackSettings(body.getBoolean("autoplay"));break;
                    case "/api/series/edit":state.editSeries(body);break;
                    case "/api/series/enrich":result=state.enrichSeries(body.getString("key"),true);break;
                    case "/api/files": result=LocalFiles.device().list(body.optString("path"),body.optInt("offset"));break;
                    case "/api/local/import":result=localImports.start(body.getJSONArray("paths"));break;
                    case "/api/local/status":result=localImports.status();break;
                    case "/api/local/cancel":result=localImports.cancel();break;
                    case "/api/mac/connect":state.connectMac(body);break;
                    case "/api/mac/address":state.updateMacAddress(body.getString("address"));break;
                    case "/api/mac/folder":state.updateMacFolder(body.optString("folder"));break;
                    case "/api/mac/catalog":result=state.macCatalog(body.optBoolean("refresh"),body.optInt("offset"));break;
                    case "/api/mac/files":result=state.macFiles(body.optString("path"),body.optInt("offset"));break;
                    case "/api/mac/add":result=state.addMac(body.getJSONArray("paths"));break;
                    case "/api/rules":state.rules(body);break;
                    case "/api/lock":state.lock(body.getBoolean("locked"));break;
                    case "/api/add":state.add(body);break;
                    case "/api/remove":state.remove(body.getString("id"));break;
                    case "/api/logout":sessions.remove(token);json(out,200,result,"family=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0");return;
                    default:json(out,404,new JSONObject().put("error","未找到"),null);return;
                }
                json(out,200,result,null);
            } catch(Exception e) {json(out,400,new JSONObject().put("error",e.getMessage()==null?"操作未完成":e.getMessage()),null);}
        } catch(Exception ignored) { /* No credentials or media URLs in logs. */ }
    }
    private String newSessionCookie(){long now=SystemClock.elapsedRealtime();sessions.entrySet().removeIf(e->e.getValue()<now);if(sessions.size()>=32){String oldest=sessions.entrySet().stream().min(java.util.Map.Entry.comparingByValue()).get().getKey();sessions.remove(oldest);}String token=State.token();sessions.put(token,now+7200000);return "family="+token+"; HttpOnly; SameSite=Strict; Path=/; Max-Age=7200";}
    private static void json(OutputStream out,int status,JSONObject value,String cookie)throws IOException {
        respond(out,status,"application/json; charset=utf-8",value.toString().getBytes(StandardCharsets.UTF_8),cookie);
    }
    // Old TV WebViews can serialize same-origin POST Origin as null under no-referrer.
    // Preserve origin for our own page, while suppressing referrers to other sites.
    private static void respond(OutputStream out,int status,String type,byte[] bytes,String cookie)throws IOException {
        String h="HTTP/1.1 "+status+" "+(status==200?"OK":"Error")+"\r\nContent-Type: "+type+"\r\nContent-Length: "+bytes.length+
            "\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: same-origin\r\nContent-Security-Policy: default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; form-action 'self'; base-uri 'none'\r\n";
        if(cookie!=null)h+="Set-Cookie: "+cookie+"\r\n";
        out.write((h+"\r\n").getBytes(StandardCharsets.ISO_8859_1));out.write(bytes);out.flush();
    }
}
