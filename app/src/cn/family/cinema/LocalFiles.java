package cn.family.cinema;

import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Read-only shared-storage catalog. No app-private paths, traversal or symlink escape. */
final class LocalFiles {
    static final class Root {
        final String id,label; final File folder;
        Root(String id,String label,File folder)throws IOException{this.id=id;this.label=label;this.folder=folder.getCanonicalFile();}
    }
    final List<Root> roots;
    LocalFiles(List<Root> roots){this.roots=roots;}
    static LocalFiles device()throws IOException{
        List<Root> roots=new ArrayList<>();File internal=new File("/storage/emulated/0");
        if(internal.isDirectory())roots.add(new Root("internal","电视本机存储",internal));
        File[] mounts=new File("/storage").listFiles();
        if(mounts!=null)for(File f:mounts)if(!f.getName().equals("self")&&!f.getName().equals("emulated")&&!f.getName().startsWith(".")&&f.isDirectory())roots.add(new Root(f.getName(),"U 盘 / 移动存储 · "+f.getName(),f));
        return new LocalFiles(roots);
    }
    static boolean video(String name){return name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4v|mkv|webm|avi|mov|ts)$");}
    Root root(File f){for(Root r:roots)if(f.equals(r.folder)||f.getPath().startsWith(r.folder.getPath()+File.separator))return r;return null;}
    File allowed(String path)throws IOException{
        if(!new File(path).isAbsolute())throw new IOException("请选择存储设备里的文件");
        File f=new File(path).getCanonicalFile();Root r=root(f);
        if(r==null)throw new IOException("存储设备未连接，或文件不在允许的存储范围");
        String relative=r.folder.toPath().relativize(f.toPath()).toString();
        for(String part:relative.split("/"))if(part.startsWith(".")||part.equalsIgnoreCase("Android"))throw new IOException("不能访问隐藏目录或应用数据目录");
        return f;
    }
    JSONObject describe(File input)throws Exception{
        File f=allowed(input.getPath());Root r=root(f);
        return new JSONObject().put("source","local").put("localVolume",r.id).put("localPath",r.folder.toPath().relativize(f.toPath()).toString()).put("uri",f.getPath());
    }
    File resolve(JSONObject item)throws Exception{
        for(Root r:roots)if(r.id.equals(item.optString("localVolume"))){String relative=item.getString("localPath");if(new File(relative).isAbsolute())throw new IOException("无效的本地片源路径");File f=allowed(new File(r.folder,relative).getPath());if(root(f)!=r)throw new IOException("片源不能跨越存储设备");return f;}
        throw new IOException("请重新插入原来的存储设备");
    }
    JSONObject list(String path,int offset)throws Exception{
        List<File> files=new ArrayList<>();String parent="",actual="";
        if(path.isEmpty()){for(Root r:roots)files.add(r.folder);}else{
            File folder=allowed(path);if(!folder.isDirectory())throw new IOException("文件夹不存在，请刷新存储设备");
            actual=folder.getPath();Root r=root(folder);if(!folder.equals(r.folder))parent=folder.getParent();
            File[] children=folder.listFiles();if(children==null)throw new IOException("目录无法读取，请在电视允许存储访问");
            for(File f:children){try{File safe=allowed(f.getPath());if(!safe.equals(f.getAbsoluteFile()))continue;if(safe.isDirectory()||video(safe.getName()))files.add(safe);}catch(IOException ignored){}}
            files.sort((a,b)->a.isDirectory()!=b.isDirectory()?(a.isDirectory()?-1:1):SeriesCatalog.natural(a.getName(),b.getName()));
        }
        int start=Math.max(0,Math.min(offset,files.size())),end=Math.min(start+100,files.size());JSONArray entries=new JSONArray();
        for(int i=start;i<end;i++){File f=files.get(i);Root r=root(f);entries.put(new JSONObject().put("name",f.equals(r.folder)?r.label:f.getName()).put("path",f.getPath()).put("directory",f.isDirectory()));}
        return new JSONObject().put("path",actual).put("parent",parent).put("total",files.size()).put("offset",start).put("nextOffset",end<files.size()?end:JSONObject.NULL).put("entries",entries);
    }
    List<File> collect(JSONArray paths,BooleanSupplier cancelled)throws Exception{
        if(paths.length()==0||paths.length()>10000)throw new IOException("请选择 1–10000 个文件或文件夹");
        LinkedHashSet<File> videos=new LinkedHashSet<>();Set<File> visited=new HashSet<>();
        for(int i=0;i<paths.length();i++)walk(allowed(paths.getString(i)),0,visited,videos,cancelled);
        return new ArrayList<>(videos);
    }
    private void walk(File f,int depth,Set<File> visited,Set<File> videos,BooleanSupplier cancelled)throws Exception{
        if(cancelled.getAsBoolean())throw new InterruptedIOException("已取消，片单未更改");
        if(depth>32)throw new IOException("文件夹层级过深，请选择更具体的目录");
        f=allowed(f.getPath());if(!visited.add(f))return;if(visited.size()>50000)throw new IOException("目录过大，请分文件夹选择");
        if(!f.exists()||!f.canRead())throw new IOException("文件已移除或不可读取，请刷新后重试");
        if(f.isFile()){if(video(f.getName()))videos.add(f);if(videos.size()>10000)throw new IOException("一次最多添加 10000 集，请缩小选择范围");return;}
        File[] children=f.listFiles();if(children==null)throw new IOException("文件夹不可读取");Arrays.sort(children,(a,b)->SeriesCatalog.natural(a.getName(),b.getName()));
        for(File child:children){File safe;try{safe=allowed(child.getPath());}catch(IOException e){continue;}if(!safe.equals(child.getAbsoluteFile()))continue;walk(safe,depth+1,visited,videos,cancelled);}
    }
}
