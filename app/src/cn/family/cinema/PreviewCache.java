package cn.family.cinema;

import android.content.Context;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import org.json.JSONObject;

/** Disposable TV-local short clips. No original movie is downloaded or played as fallback. */
final class PreviewCache {
    private final File directory;
    PreviewCache(Context context){directory=new File(context.getCacheDir(),"episode-previews-v1");directory.mkdirs();}
    File get(State state,String id)throws Exception{
        JSONObject item=state.item(id);if(item==null||!"mac".equals(item.optString("source")))return null;
        String identity=item.optString("macPath")+"|"+item.optString("streamPath")+"|"+item.optLong("durationMs");
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(identity.getBytes("UTF-8"));StringBuilder key=new StringBuilder();for(byte b:digest)key.append(String.format(Locale.ROOT,"%02x",b&255));
        File target=new File(directory,key+".mp4");
        if(target.isFile()&&target.length()>32&&target.length()<=700000&&System.currentTimeMillis()-target.lastModified()<7*86400000L){return target;}
        byte[] data=state.macPreview(id);if(data==null)return null;
        File temp=File.createTempFile("clip-",".tmp",directory);
        try{try(FileOutputStream out=new FileOutputStream(temp)){out.write(data);out.getFD().sync();}if(!temp.renameTo(target))throw new IOException("保存预览失败");}finally{temp.delete();}
        File[] files=directory.listFiles((d,n)->n.endsWith(".mp4"));
        if(files!=null){Arrays.sort(files,Comparator.comparingLong(File::lastModified));long bytes=0;for(File f:files)bytes+=f.length();int count=files.length;for(File f:files){if(count<=96&&bytes<=48L*1024*1024)break;long length=f.length();if(!f.equals(target)&&f.delete()){bytes-=length;count--;}}}
        return target;
    }
}
