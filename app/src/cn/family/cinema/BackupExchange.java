package cn.family.cinema;

import android.os.SystemClock;
import java.util.*;
import org.json.*;

/** Single bounded, expiring transfer. Tokens are scoped to a logged-in parent's session. */
final class BackupExchange {
    static final int BLOCK=42*1024;
    private final State state;
    private String owner="",ticket="",mode="";
    private byte[] file;
    private int offset;
    private long expires,revision,progressRevision;
    private FamilyArchive.Plan preview;
    BackupExchange(State state){this.state=state;}
    synchronized void expire(){
        if(expires>0&&SystemClock.elapsedRealtime()>expires)discard();
    }
    synchronized void discard(){
        owner=ticket=mode="";expires=0;offset=0;preview=null;
        if(file!=null)Arrays.fill(file,(byte)0);file=null;
    }
    private void touch(){expires=SystemClock.elapsedRealtime()+300000;}
    private void require(String expected){
        if(!mode.equals(expected))throw new IllegalArgumentException("操作已过期，请重新开始");
    }
    synchronized JSONObject handle(String session,JSONObject request)throws Exception{
        String action=request.getString("action");
        expire();
        if(action.equals("export")||action.equals("import")){
            state.authenticate(request,false);
            if(state.mediaInUse())throw new IllegalArgumentException("请先退出播放");
            if(!ticket.isEmpty()&&!session.equals(owner))throw new IllegalArgumentException("另一位家长正在备份或恢复，请稍后重试");
            discard();
            if(action.equals("export")){
                String pass=request.getString("phrase");
                if(pass.equals(request.getString("password")))throw new IllegalArgumentException("请另设备份口令，避免使用管理员密码");
                file=state.exportFamily(pass);
            }else{
                int length=FamilySchedule.integer(request,"size",64,FamilyArchive.MAX_BYTES);
                file=new byte[length];
            }
            mode=action;owner=session;ticket=State.token();touch();
            return new JSONObject().put("ticket",ticket).put("size",file.length).put("chunk",BLOCK);
        }
        if(ticket.isEmpty()||!ticket.equals(request.optString("ticket"))||!session.equals(owner))throw new IllegalArgumentException("任务已过期，请重新开始");
        touch();
        switch(action){
            case "read":{
                require("export");int first=FamilySchedule.integer(request,"offset",0,file.length-1);
                int end=Math.min(file.length,first+BLOCK);
                return new JSONObject().put("data",Base64.getEncoder().encodeToString(Arrays.copyOfRange(file,first,end))).put("offset",end);
            }
            case "write":{
                require("import");
                byte[] bytes=Base64.getDecoder().decode(request.getString("data"));
                if(bytes.length==0||bytes.length>BLOCK||offset+bytes.length>file.length||offset!=request.getInt("offset"))
                    throw new IllegalArgumentException("传输中断，请重选原文件");
                System.arraycopy(bytes,0,file,offset,bytes.length);offset+=bytes.length;
                return new JSONObject().put("offset",offset);
            }
            case "preview":{
                require("import");
                if(offset!=file.length)throw new IllegalArgumentException("文件尚未传完");
                if(state.mediaInUse())throw new IllegalArgumentException("请先退出播放");
                revision=state.revision;progressRevision=state.watch.clearRevision();
                try{preview=FamilyArchive.unpack(file,request.getString("phrase"),state.filesDir());}
                catch(Exception error){discard();throw error;}
                Arrays.fill(file,(byte)0);file=null;mode="confirm";
                return preview.report().put("previous",state.rawItems().length());
            }
            case "apply":{
                require("confirm");
                if(!request.optBoolean("confirmed"))throw new IllegalArgumentException("请确认恢复范围");
                state.authenticate(request,false);
                try{state.restoreFamily(preview,revision,progressRevision);return preview.report();}
                finally{discard();}
            }
            case "close":discard();return new JSONObject().put("ok",true);
            default:throw new IllegalArgumentException("操作无效");
        }
    }
}
