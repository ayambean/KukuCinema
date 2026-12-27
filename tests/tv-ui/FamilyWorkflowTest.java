package cn.family.cinema;

import android.content.*;
import android.content.res.AssetManager;
import java.net.*;
import java.io.*;
import java.nio.file.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import org.robolectric.*;
import org.robolectric.annotation.*;

/** Real APK HTML, real cookie-authenticated HTTP handler, temp files and an isolated browser. */
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=28)
public class FamilyWorkflowTest {
    private static void set(Object target,String field,Object value)throws Exception{
        Field f=target.getClass().getDeclaredField(field);f.setAccessible(true);f.set(target,value);
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void stillQuality()throws Exception{
        android.graphics.Bitmap picture=android.graphics.Bitmap.createBitmap(160,90,android.graphics.Bitmap.Config.ARGB_8888);
        picture.eraseColor(0xff000000);assertFalse(EpisodeArt.useful(picture));
        picture.eraseColor(0xffffffff);assertFalse(EpisodeArt.useful(picture));
        android.graphics.Paint pen=new android.graphics.Paint();pen.setColor(0xff326753);
        new android.graphics.Canvas(picture).drawRect(15,10,114,78,pen);
        assertTrue(EpisodeArt.useful(picture));picture.recycle();
    }
    @Test public void chromiumToTelevision()throws Exception{browserToTelevision("chromium");}
    @Test public void webkitToTelevision()throws Exception{browserToTelevision("webkit");}
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void familyConsoleChromium()throws Exception{browserToTelevision("chromium",true);}
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void familyConsoleWebkit()throws Exception{browserToTelevision("webkit",true);}
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void programmesChromium()throws Exception{programmes("chromium");}
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void programmesWebkit()throws Exception{programmes("webkit");}
    private void programmes(String engine)throws Exception{
        Context app=RuntimeEnvironment.getApplication();File dir=Files.createTempDirectory("kuku-programme-web").toFile();
        Context isolated=new ContextWrapper(app){public File getFilesDir(){return dir;}};
        Constructor<State> constructor=State.class.getDeclaredConstructor(Context.class);constructor.setAccessible(true);
        State state=constructor.newInstance(isolated);
        state.authenticate(new JSONObject().put("password","workflow-fixture-only").put("code",state.pairing()).put("privacyAccepted",true),true);
        state.add(new JSONObject().put("title","小熊安全屋").put("uri","https://example.test/1.mp4"));
        String items=state.rawItems().toString();
        Field data=State.class.getDeclaredField("data");data.setAccessible(true);
        ((JSONObject)data.get(state)).put("macLibrary",new JSONObject().put("address","http://127.0.0.1:8766").put("token","fixture-only").put("label","fixture"));
        state.posterValidator=LibraryService::validatePoster;
        byte[] png=Files.readAllBytes(Paths.get("app/assets/app-icon.png"));
        state.programmeClient=(m,q)->{
            String name=q.optString("query");
            if(!q.getBoolean("expanded")||!q.getBoolean("online"))throw new IllegalArgumentException("permission missing");
            JSONObject r=new JSONObject().put("metadataVersion",2);
            if(name.equals("小熊"))return r.put("matchStatus","review").put("years",new JSONArray("[\"1997\",\"2015\",\"2022\"]"));
            if(name.equals("无效"))return r.put("matchStatus","none");
            if(name.equals("超时"))Thread.sleep(600);
            return r.put("matchStatus","matched").put("title",name).put("summary","每一次探险，都是一次新发现。")
                .put("source","节目介绍 · 中文整理").put("sourceUrl","https://www.bluey.tv/")
                .put("artSource","节目官网横图").put("artUrl","https://www.bluey.tv/").put("wide",true)
                .put("posterBase64",Base64.getEncoder().encodeToString(name.equals("错误封面")?new byte[20]:png));
        };
        LibraryService service=Robolectric.buildService(LibraryService.class).get();
        set(service,"state",state);NetworkRecovery network=new NetworkRecovery(isolated,state);set(service,"network",network);
        AssetManager.class.getMethod("addAssetPath",String.class).invoke(service.getAssets(),new File(System.getProperty("kuku.test.apk","dist/family-cinema.apk")).getAbsolutePath());
        try{
            driveBrowser(service,"scripts/test_programmes.cjs",engine);
            assertEquals(items,state.rawItems().toString());assertFalse(state.expandedMetadataEnabled());
            assertFalse(state.series().getJSONObject(0).has("matchStatus"));assertNull(state.poster(state.series().getJSONObject(0).getString("key")));
        }finally{network.close();}
    }
    private void driveBrowser(LibraryService service,String path,String engine)throws Exception{
        Method handle=LibraryService.class.getDeclaredMethod("handle",Socket.class);handle.setAccessible(true);
        ExecutorService clients=Executors.newFixedThreadPool(4);
        try(ServerSocket local=new ServerSocket(0,10,InetAddress.getByName("127.0.0.1"))){
            Thread accept=new Thread(()->{
                while(!local.isClosed())try{
                    Socket socket=local.accept();
                    clients.submit(()->{try{handle.invoke(service,socket);}catch(Exception e){throw new RuntimeException(e);}});
                }catch(IOException done){break;}
            });
            accept.setDaemon(true);accept.start();
            ProcessBuilder browser=new ProcessBuilder("node",path,engine).inheritIO();
            browser.environment().put("KUKU_TEST_LOOPBACK",String.valueOf(local.getLocalPort()));
            Process test=browser.start();
            try{
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(115);
                while(test.isAlive()&&System.nanoTime()<deadline){
                    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                    test.waitFor(20,TimeUnit.MILLISECONDS);
                }
                assertFalse("browser test completed",test.isAlive());
                assertEquals(0,test.exitValue());
            }
            finally{if(test.isAlive())test.destroyForcibly();}
        }finally{clients.shutdownNow();}
    }
    @Test public void chromiumControlsMockVideo()throws Exception{remote("chromium");}
    @Test public void webkitControlsMockVideo()throws Exception{remote("webkit");}
    private void remote(String engine)throws Exception{
        RemoteActionsTest fixture=new RemoteActionsTest();
        fixture.setUp();
        LibraryService service=Robolectric.buildService(LibraryService.class).get();
        set(service,"state",fixture.s);
        NetworkRecovery network=new NetworkRecovery(fixture.a,fixture.s);set(service,"network",network);
        AssetManager.class.getMethod("addAssetPath",String.class).invoke(service.getAssets(),new File(System.getProperty("kuku.test.apk","dist/family-cinema.apk")).getAbsolutePath());
        try{
            driveBrowser(service,"scripts/test_remote_browser.cjs",engine);
            assertEquals(24000,fixture.player.position);
            assertEquals(1,fixture.player.starts);
            assertEquals(2,fixture.player.pauses);
            assertFalse(fixture.player.playing);
            assertEquals(fixture.episode,fixture.s.statusSnapshot().getString("currentItemId"));
        }finally{fixture.close();network.close();}
    }
    @Test public void displayLinksChromium()throws Exception{displayLinks("chromium");}
    @Test public void displayLinksWebKit()throws Exception{displayLinks("webkit");}
    private void displayLinks(String engine)throws Exception{
        Context app=RuntimeEnvironment.getApplication();File dir=Files.createTempDirectory("kuku-web-links-").toFile();
        Context isolated=new ContextWrapper(app){public File getFilesDir(){return dir;}};
        Constructor<State> constructor=State.class.getDeclaredConstructor(Context.class);constructor.setAccessible(true);
        State state=constructor.newInstance(isolated);
        state.authenticate(new JSONObject().put("password","workflow-fixture-only").put("code",state.pairing()).put("privacyAccepted",true),true);
        JSONArray items=new JSONArray();
        Map<String,String> pairs=new LinkedHashMap<>();
        for(int n=1;n<=125;n++){
            String title="第 "+n+" 集 小熊去海边";
            String old=UUID.randomUUID().toString(),current=UUID.randomUUID().toString();
            String path="森林故事/第二季/"+title;
            JSONObject entry=new JSONObject().put("title",title).put("macPath",path+".mp4").put("source","mac")
                .put("durationMs",300000).put("id",current).put("uri","");
            items.put(new JSONObject(entry.toString()).put("title",title+"【旧】").put("id",old)
                .put("macPath",path+"【<img alt=旧地址>长文件名用于测试移动端换行】.mp4"));
            items.put(entry);pairs.put(old,current);
        }
        Field data=State.class.getDeclaredField("data");data.setAccessible(true);
        ((JSONObject)data.get(state)).put("items",items);
        state.watch.begin(items.getJSONObject(0),"森林故事",81680,300000);state.watch.finish("back",81680);
        LibraryAudit audit=new LibraryAudit(state,e->"");
        set(audit,"revision",state.catalogRevision());set(audit,"candidates",pairs);set(audit,"batch","test-batch");
        set(audit,"phase","体检完成");set(audit,"scanned",250);set(audit,"total",250);
        LibraryService service=Robolectric.buildService(LibraryService.class).get();
        set(service,"state",state);set(service,"audit",audit);
        NetworkRecovery network=new NetworkRecovery(isolated,state);set(service,"network",network);
        AssetManager.class.getMethod("addAssetPath",String.class).invoke(service.getAssets(),new File(System.getProperty("kuku.test.apk","dist/family-cinema.apk")).getAbsolutePath());
        try{
            driveBrowser(service,"scripts/test_links.cjs",engine);
            assertEquals(250,state.rawItems().length());assertEquals(0,state.foldedCount());
            assertEquals(81680,state.watch.point(items.getJSONObject(0).getString("id")).getInt("positionMs"));
            assertEquals(1,state.watch.report(0,Long.MAX_VALUE,0,10).getInt("total"));
        }finally{audit.close();network.close();}
    }
    private void browserToTelevision(String engine)throws Exception{browserToTelevision(engine,false);}
    private void browserToTelevision(String engine,boolean modern)throws Exception{
        Context app=RuntimeEnvironment.getApplication();File dir=Files.createTempDirectory("kuku-web-").toFile();
        Context isolated=new ContextWrapper(app){public File getFilesDir(){return dir;}};
        Constructor<State> constructor=State.class.getDeclaredConstructor(Context.class);constructor.setAccessible(true);
        State state=constructor.newInstance(isolated);
        state.authenticate(new JSONObject().put("password","workflow-fixture-only").put("code",state.pairing()).put("privacyAccepted",true),true);
        Calendar clock=Calendar.getInstance();int now=clock.get(11)*60+clock.get(12);
        int start=(now+1430)%1440,end=(now+90)%1440;
        state.rules(new JSONObject().put("start",String.format(Locale.US,"%02d:%02d",start/60,start%60))
            .put("end",String.format(Locale.US,"%02d:%02d",end/60,end%60)).put("daily",30).put("single",15).put("rest",10));
        state.add(new JSONObject().put("title","小熊找朋友").put("uri","https://example.test/episode.mp4"));
        JSONObject item=state.snapshot().getJSONArray("items").getJSONObject(0);
        JSONObject permit=modern?null:state.beginEpisode(item.getString("id"),300000);
        state.watch.begin(item,"森林故事",72000,300000);
        if(modern){
            state.watch.finish("back",72000);
            state.add(new JSONObject().put("title","小狐狸过河").put("uri","https://example.test/2.mp4"));
            state.add(new JSONObject().put("title","萤火虫晚安").put("uri","https://example.test/3.mp4"));
        }
        LibraryService service=Robolectric.buildService(LibraryService.class).get();
        set(service,"state",state);
        NetworkRecovery network=new NetworkRecovery(isolated,state);set(service,"network",network);
        AssetManager.class.getMethod("addAssetPath",String.class).invoke(service.getAssets(),new File(System.getProperty("kuku.test.apk","dist/family-cinema.apk")).getAbsolutePath());
        byte[] original=Files.readAllBytes(Paths.get("build/chapters.mp4"));
        set(service,"inbox",new PhoneTransfers(dir,state,file->{
            if(!Arrays.equals(original,Files.readAllBytes(file.toPath())))throw new IOException("Test video mismatch");
            // Android native decoder is unavailable on host. Require the actual embedded chapter table.
            if(ChapterReader.read(file).length()!=3)throw new IOException("Test chapters missing");
            return 9000;
        }));
        try{
            driveBrowser(service,modern?"scripts/test_console.cjs":"scripts/test_new_family.cjs",engine);
            if(modern){
                assertTrue(state.preference("kidsHome"));
                assertFalse(state.series().getJSONObject(0).optBoolean("curated"));
                assertNull(state.poster(state.series().getJSONObject(0).getString("key")));
                assertEquals("flex",state.statusSnapshot().getString("fitMode"));
                assertEquals(1,state.list("bedtime").length());
                assertEquals(0,state.list("tonight").length());
                assertEquals(72000,state.watch.point(item.getString("id")).optInt("positionMs"));
                return;
            }
            assertTrue(state.preference("fixedNumbers"));
            assertTrue(state.phoneIds().isEmpty());
            assertTrue(state.statusSnapshot().getBoolean("parentFinish"));
            assertEquals("session",state.endEpisode(permit.getString("token"),true));
        }finally{
            network.close();
            for(String key:new String[]{"audit","offline"}){
                Field f=LibraryService.class.getDeclaredField(key);f.setAccessible(true);Object v=f.get(service);
                if(v instanceof LibraryAudit)((LibraryAudit)v).close();if(v instanceof OfflineCopies)((OfflineCopies)v).close();
            }
        }
    }
}
