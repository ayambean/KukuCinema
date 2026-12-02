package cn.family.cinema;

import android.util.AtomicFile;
import java.io.*;

/** Records a handled boot across process restarts, without using the adjustable wall clock. */
final class BootSession {
    private final AtomicFile file;
    BootSession(File directory){file=new AtomicFile(new File(directory,"handled-boot"));}
    boolean pending(int boot){
        if(boot<0)return true;
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(file.readFully()))){return in.readInt()!=boot;}
        catch(IOException e){return true;}
    }
    void handled(int boot)throws IOException{
        if(boot<0||!pending(boot))return;
        FileOutputStream out=null;
        try{out=file.startWrite();new DataOutputStream(out).writeInt(boot);file.finishWrite(out);}
        catch(IOException e){if(out!=null)file.failWrite(out);throw e;}
    }
}
