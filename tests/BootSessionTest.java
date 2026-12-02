package cn.family.cinema;
import java.io.File;
import java.nio.file.Files;

public class BootSessionTest {
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        File directory=Files.createTempDirectory("cinema-boot-test").toFile();
        try{
            BootSession early=new BootSession(directory);
            check(early.pending(708),"New boot should open");
            // A failed early launch must leave the later standard broadcast available.
            check(new BootSession(directory).pending(708),"No successful launch: retain fallback");
            early.handled(708);
            // User exits and Android destroys the process before the delayed standard broadcast.
            check(!new BootSession(directory).pending(708),"Late broadcast must not reopen after exit/process death");
            check(new BootSession(directory).pending(709),"Next actual boot should open again");
            new BootSession(directory).handled(709); // Also used when the user opens manually before boot broadcast.
            check(!new BootSession(directory).pending(709),"Manual opening consumes this boot");
            new BootSession(directory).handled(-1);
            check(!new BootSession(directory).pending(709),"Unavailable boot count must not overwrite valid marker");
            Files.write(new File(directory,"handled-boot").toPath(),new byte[]{1});
            check(new BootSession(directory).pending(710),"Truncated marker must not prevent future boot");
            System.out.println("BootSession: early failure fallback, late duplicate, process restart, manual entry and next reboot passed");
        }finally{for(File f:directory.listFiles())Files.deleteIfExists(f.toPath());Files.delete(directory.toPath());}
    }
}
