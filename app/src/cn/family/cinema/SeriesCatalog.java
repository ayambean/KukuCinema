package cn.family.cinema;

import org.json.*;
import java.util.*;
import java.util.regex.*;
import java.security.MessageDigest;

final class SeriesCatalog {
    private static final Pattern SE = Pattern.compile("(?i)S(\\d{1,3})[ ._-]*E(\\d{1,4})");
    private static final Pattern EP = Pattern.compile("(?i)(?:^\\s*(\\d{1,4})(?=[ ._、-]|$)|第\\s*(\\d{1,4})\\s*[集话]|\\bE(?:P)?[ ._-]*(\\d{1,4}))");
    static int episode(String name) {
        Matcher se=SE.matcher(name);if(se.find())return Integer.parseInt(se.group(2));
        Matcher m=EP.matcher(name);if(m.find())for(int i=1;i<=3;i++)if(m.group(i)!=null)return Integer.parseInt(m.group(i));return 0;
    }
    static int seasonNumber(String value){
        if(value.matches("\\d+"))return Integer.parseInt(value);
        int total=0,current=0;String digits="零一二三四五六七八九";
        for(char c:value.toCharArray()){if(c=='十'||c=='百'){total+=(current==0?1:current)*(c=='十'?10:100);current=0;}else current=c=='两'?2:Math.max(0,digits.indexOf(c));}return Math.max(1,total+current);
    }
    static int season(String name){Matcher m=Pattern.compile("(?i)(?:season[ ._-]*|\\bS)(\\d{1,3})|第\\s*([零〇一二两三四五六七八九十百\\d]{1,5})\\s*季").matcher(name);return m.find()?seasonNumber(m.group(1)!=null?m.group(1):m.group(2)):1;}
    static String location(JSONObject item){if(item.has("shelfPath"))return item.optString("shelfPath");if("phone".equals(item.optString("source")))return "/phone/video";return item.has("localVolume")?"/"+item.optString("localVolume")+"/"+item.optString("localPath"):item.optString("macPath",item.optString("uri",item.optString("title")));}
    static String folder(JSONObject item){String path=location(item);int slash=path.lastIndexOf('/');return slash>=0?path.substring(0,slash):"";}
    static String previousFolder(JSONObject item){
        String parent=folder(item);int slash=parent.lastIndexOf('/');String leaf=parent.substring(slash+1);
        String clean=leaf.replaceAll("(?i)[ ._-]*(?:season[ ._-]*\\d{1,3}|S\\d{1,3}|第\\s*\\d{1,3}\\s*季)(?:[ ._ -]*|【[^】]*】|\\[[^]]*\\])*$", "").trim();
        return clean.equals(leaf)?parent:clean.isEmpty()?(slash>=0?parent.substring(0,slash):""):parent.substring(0,slash+1)+clean;
    }
    static String seriesFolder(JSONObject item){
        String parent=folder(item);int slash=parent.lastIndexOf('/');String leaf=parent.substring(slash+1);
        String clean=leaf.replaceAll("(?i)[ ._-]*(?:season[ ._-]*\\d{1,3}|S\\d{1,3}|第\\s*[零〇一二两三四五六七八九十百\\d]{1,5}\\s*季)(?:[ ._ -]*|【[^】]*】|\\[[^]]*\\]|[（(][^）)]*[）)])*$", "").trim();
        if(clean.equals(leaf))return parent;
        if(clean.isEmpty())return slash>=0?parent.substring(0,slash):"";
        clean=clean.replaceFirst("^\\d{1,3}[ ._、-]+","").replaceAll("[ ._]+",".").replaceAll("^\\.|\\.$","");return parent.substring(0,slash+1)+clean;
    }
    static String previousKey(JSONObject item)throws Exception{return key(item,2);}
    static String key(JSONObject item)throws Exception{return key(item,0);}
    static String legacyKey(JSONObject item)throws Exception{return key(item,1);}
    private static String key(JSONObject item,int legacy)throws Exception{
        String location=location(item);String group;
        if("phone".equals(item.optString("source")))group="phone:"+item.optString("album","手机传片");
        else if(item.optString("source").equals("mac")||location.startsWith("/"))group=(item.optString("source").equals("mac")?"mac:":"usb:")+(legacy==1?folder(item):legacy==2?previousFolder(item):seriesFolder(item));
        else group="single:"+VirtualEpisodes.source(item);
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(group.getBytes("UTF-8"));StringBuilder out=new StringBuilder();for(int i=0;i<12;i++)out.append(String.format(Locale.US,"%02x",hash[i]&255));return out.toString();
    }
    static String defaultTitle(JSONObject item){
        if("phone".equals(item.optString("source")))return item.optString("album","手机传片");
        String path=location(item);
        if(item.optString("source").equals("mac")||path.startsWith("/")){String parent=seriesFolder(item);if(parent.isEmpty())return "未分类视频";return parent.substring(parent.lastIndexOf('/')+1).replaceAll("【[^】]*】|\\[[^]]*]","").replaceAll("[._]+"," ").trim();}
        return item.optString("originalTitle",item.optString("title","未命名系列"));
    }
    static JSONObject stats(JSONArray episodes)throws Exception{
        long ms=0;int unknown=0;for(int i=0;i<episodes.length();i++){long duration=episodes.getJSONObject(i).optLong("durationMs",0);if(duration>0)ms+=duration;else unknown++;}
        return new JSONObject().put("count",episodes.length()).put("durationMs",ms).put("unknownDurationCount",unknown);
    }
    static int natural(String a,String b){
        Matcher x=Pattern.compile("\\d+|\\D+").matcher(a),y=Pattern.compile("\\d+|\\D+").matcher(b);
        while(x.find()&&y.find()){String ax=x.group(),by=y.group();int cmp;
            if(Character.isDigit(ax.charAt(0))&&Character.isDigit(by.charAt(0))){ax=ax.replaceFirst("^0+(?!$)","");by=by.replaceFirst("^0+(?!$)","");cmp=Integer.compare(ax.length(),by.length());if(cmp==0)cmp=ax.compareTo(by);}
            else cmp=ax.compareToIgnoreCase(by);if(cmp!=0)return cmp;}
        return a.compareToIgnoreCase(b);
    }
    static JSONArray build(JSONArray items,JSONObject metadata) throws Exception{
        LinkedHashMap<String,List<JSONObject>> groups=new LinkedHashMap<>();
        for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);String key=key(item);if(!groups.containsKey(key))groups.put(key,new ArrayList<>());groups.get(key).add(item);}
        JSONArray out=new JSONArray();
        for(Map.Entry<String,List<JSONObject>> entry:groups.entrySet()){
            List<JSONObject> members=entry.getValue();members.sort((a,b)->{int sa=season(location(a)),sb=season(location(b));if(sa!=sb)return Integer.compare(sa,sb);String left=a.optString("originalTitle",a.optString("title")),right=b.optString("originalTitle",b.optString("title"));
                int ea=episode(left),eb=episode(right);if(ea>0&&eb>0&&ea!=eb)return Integer.compare(ea,eb);
                int order=natural(left,right);if(order!=0)return order;
                if(VirtualEpisodes.split(a)||VirtualEpisodes.split(b)){
                    order=VirtualEpisodes.source(a).compareTo(VirtualEpisodes.source(b));if(order!=0)return order;
                    return Integer.compare(a.optInt("part"),b.optInt("part"));
                }
                return 0;});
            JSONObject first=members.get(0), meta=metadata.optJSONObject(entry.getKey());if(meta==null)meta=new JSONObject();
            JSONArray episodes=new JSONArray();TreeMap<Integer,JSONArray> bySeason=new TreeMap<>();
            for(JSONObject item:members){int number=season(location(item));JSONObject e=new JSONObject().put("id",item.getString("id")).put("title",item.optString("title")).put("number",item.optInt("part",episode(item.optString("title")))).put("season",number).put("durationMs",item.optLong("durationMs",0));for(String key:VirtualEpisodes.PUBLIC)if(item.has(key))e.put(key,item.get(key));if(item.optInt("storyNumber")>0)e.put("storyNumber",item.getInt("storyNumber"));episodes.put(e);if(!bySeason.containsKey(number))bySeason.put(number,new JSONArray());bySeason.get(number).put(e);}
            JSONArray seasons=new JSONArray();for(Map.Entry<Integer,JSONArray> seasonEntry:bySeason.entrySet())seasons.put(stats(seasonEntry.getValue()).put("number",seasonEntry.getKey()).put("episodes",seasonEntry.getValue()));JSONObject totals=stats(episodes);
            JSONObject group=new JSONObject().put("key",entry.getKey()).put("storyNumber",meta.optInt("storyNumber",out.length()+1)).put("title",meta.optString("title",defaultTitle(first))).put("summary",meta.optString("summary","")).put("poster",meta.optBoolean("poster")).put("source",meta.optString("source","文件夹与文件名")).put("sourceUrl",meta.optString("sourceUrl","")).put("artSource",meta.optString("artSource","")).put("scraped",meta.optBoolean("scraped")).put("manual",meta.optBoolean("manual")).put("count",members.size()).put("seasonCount",seasons.length()).put("seasons",seasons).put("durationMs",totals.getLong("durationMs")).put("unknownDurationCount",totals.getInt("unknownDurationCount")).put("season",season(location(first))).put("mac",first.optString("source").equals("mac")).put("samplePath",first.optString("macPath","")).put("episodes",episodes);
            SeriesCover.display(group,meta);
            out.put(group);
        }
        return out;
    }
}
