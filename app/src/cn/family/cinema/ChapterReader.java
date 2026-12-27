package cn.family.cinema;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** MP4 Nero chpl metadata only. Skip video payloads by length, never buffer the file. */
final class ChapterReader {
    private int remaining=4096;
    static JSONArray read(File file)throws Exception{
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            JSONArray result=new ChapterReader().boxes(in,in.length(),0);
            if(result.length()<2)throw new IllegalArgumentException("没有找到 MP4 内嵌章节，可按时长拆分或手动填分集点");
            return result;
        }
    }
    private JSONArray boxes(RandomAccessFile in,long end,int depth)throws Exception{
        while(end-in.getFilePointer()>=8&&remaining-->0){
            long base=in.getFilePointer(),size=Integer.toUnsignedLong(in.readInt());int tag=in.readInt();
            if(size==1){if(end-in.getFilePointer()<8)break;size=in.readLong();}
            else if(size==0)size=end-base;
            if(size<in.getFilePointer()-base||size>end-base)break;
            long next=base+size;
            if(tag==0x6368706c&&depth>0&&size<131072){
                if(next-in.getFilePointer()<5)break;
                int version=in.readUnsignedByte();in.skipBytes(3);
                if(version==1){if(next-in.getFilePointer()<5)break;in.skipBytes(4);}
                else if(version!=0)break;
                int count=in.readUnsignedByte();JSONArray parts=new JSONArray();
                if(count>VirtualEpisodes.LIMIT)throw new IllegalArgumentException("内嵌章节多于 200 个，请手动选取分集点");
                long last=-1;
                for(int i=0;i<count;i++){
                    if(next-in.getFilePointer()<9)throw new IOException("章节信息不完整");
                    long value=in.readLong(),at=value/10000;
                    int len=in.readUnsignedByte();
                    if(value<0||at<=last||at>Integer.MAX_VALUE||next-in.getFilePointer()<len)throw new IOException("章节信息无效");
                    byte[] txt=new byte[len];in.readFully(txt);
                    String name=new String(txt,StandardCharsets.UTF_8).replaceAll("[\\p{Cntrl}]"," ").trim();
                    parts.put(new JSONObject().put("startMs",at).put("title",name.substring(0,Math.min(100,name.length()))));last=at;
                }
                return parts;
            }
            if(depth<2&&(tag==0x6d6f6f76||tag==0x75647461)){
                JSONArray nested=boxes(in,next,depth+1);if(nested.length()>0)return nested;
            }
            in.seek(next);
        }
        return new JSONArray();
    }
}
