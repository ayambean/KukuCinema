package android.util;
import java.io.*;
import java.nio.file.*;
public final class AtomicFile {
    private final File file,temporary;
    public AtomicFile(File file){this.file=file;temporary=new File(file.getPath()+".new");}
    public byte[] readFully()throws IOException {if(!file.exists())throw new FileNotFoundException();return Files.readAllBytes(file.toPath());}
    public FileOutputStream startWrite()throws IOException{return new FileOutputStream(temporary);}
    public void finishWrite(FileOutputStream stream)throws IOException{stream.getFD().sync();stream.close();Files.move(temporary.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
    public void failWrite(FileOutputStream stream)throws IOException{stream.close();Files.deleteIfExists(temporary.toPath());}
}
