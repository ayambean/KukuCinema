package cn.family.cinema;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import java.io.*;
public final class BackupArchiveTest {
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("cinema-backup");
        try{
            Path files=Files.createDirectory(root.resolve("files"));byte[] original="{\"fake-test-only\":\"private-config\"}".getBytes("UTF-8");Files.write(files.resolve("family.json"),original);Files.write(files.resolve("watch-history.json"),"[]".getBytes("UTF-8"));
            Files.createDirectory(files.resolve("posters"));Files.write(files.resolve("posters/test.img"),new byte[]{1,2,3});
            KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");generator.initialize(2048);KeyPair keys=generator.generateKeyPair();
            Path target=root.resolve("archive.fcbk");BackupArchive.seal(files.toFile(),keys.getPublic().getEncoded(),target.toFile());byte[] encrypted=Files.readAllBytes(target);
            if(new String(encrypted,"ISO-8859-1").contains("private-config"))throw new AssertionError("Plaintext exposed");
            byte[] plain=BackupArchive.unseal(encrypted,keys.getPrivate().getEncoded());Map<String,byte[]> entries=new HashMap<>();
            try(ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(plain))){ZipEntry entry;while((entry=in.getNextEntry())!=null){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buffer=new byte[1024];int n;while((n=in.read(buffer))!=-1)b.write(buffer,0,n);entries.put(entry.getName(),b.toByteArray());}}
            if(!Arrays.equals(original,entries.get("files/family.json"))||!entries.containsKey("files/watch-history.json")||!entries.containsKey("files/posters/test.img"))throw new AssertionError("Backup contents lost");
            encrypted[encrypted.length-1]^=1;boolean rejected=false;try{BackupArchive.unseal(encrypted,keys.getPrivate().getEncoded());}catch(GeneralSecurityException e){rejected=true;}if(!rejected)throw new AssertionError("Tampered backup accepted");
            System.out.println("BackupArchive: encrypted config/history/posters round-trip and tamper rejection passed");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root)){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.delete(p);}catch(IOException e){throw new RuntimeException(e);}});}}
    }
}
