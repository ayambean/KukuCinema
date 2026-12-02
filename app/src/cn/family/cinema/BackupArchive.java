package cn.family.cinema;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import java.util.zip.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Sealed export: only the Mac-held private key can read the TV's backup. */
public final class BackupArchive {
    private static final byte[] MAGIC="FCBK1".getBytes(StandardCharsets.US_ASCII);
    private static Cipher rsa(int mode,Key key)throws GeneralSecurityException{
        Cipher cipher=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(mode,key,new OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT));return cipher;
    }
    public static void seal(File files,byte[] publicDer,File destination)throws Exception{
        PublicKey key=KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(publicDer));
        byte[] aes=new byte[32],nonce=new byte[12];SecureRandom random=new SecureRandom();random.nextBytes(aes);random.nextBytes(nonce);
        byte[] wrapped=rsa(Cipher.ENCRYPT_MODE,key).doFinal(aes);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(aes,"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(MAGIC);
        File temporary=new File(destination.getPath()+".partial");
        try{
            try(DataOutputStream header=new DataOutputStream(new FileOutputStream(temporary))){
                header.write(MAGIC);header.writeShort(wrapped.length);header.write(wrapped);header.write(nonce);
                try(ZipOutputStream zip=new ZipOutputStream(new CipherOutputStream(header,cipher))){
                    zip.putNextEntry(new ZipEntry("backup-format.txt"));zip.write("Family Cinema private files, before home activation; format 1\n".getBytes(StandardCharsets.UTF_8));zip.closeEntry();
                    add(files,files,zip);
                }
            }
            if(!temporary.renameTo(destination))throw new IOException("Cannot finalize encrypted backup");
        }finally{Arrays.fill(aes,(byte)0);temporary.delete();}
    }
    private static void add(File root,File directory,ZipOutputStream zip)throws Exception{
        File[] children=directory.listFiles();if(children==null)throw new IOException("Cannot list backup files");
        Arrays.sort(children,Comparator.comparing(File::getName));
        for(File file:children){
            if(file.getName().startsWith("safety-backup-"))continue;
            String canonical=file.getCanonicalPath();if(!canonical.startsWith(root.getCanonicalPath()+File.separator))throw new IOException("Backup path leaves private directory");
            if(file.isDirectory()){add(root,file,zip);continue;}
            zip.putNextEntry(new ZipEntry("files/"+root.toURI().relativize(file.toURI()).getPath()));
            try(InputStream in=new FileInputStream(file)){byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1)zip.write(buffer,0,n);}
            zip.closeEntry();
        }
    }
    public static byte[] unseal(byte[] archive,byte[] privateDer)throws Exception{
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(archive));byte[] magic=new byte[5];in.readFully(magic);
        if(!Arrays.equals(magic,MAGIC))throw new IOException("Unknown backup format");
        int n=in.readUnsignedShort();if(n<128||n>1024)throw new IOException("Invalid key header");byte[] wrapped=new byte[n];in.readFully(wrapped);byte[] nonce=new byte[12];in.readFully(nonce);
        PrivateKey key=KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(privateDer));byte[] aes=rsa(Cipher.DECRYPT_MODE,key).doFinal(wrapped);
        try{
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(aes,"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(MAGIC);
            byte[] encrypted=new byte[in.available()];in.readFully(encrypted);return cipher.doFinal(encrypted);
        }finally{Arrays.fill(aes,(byte)0);}
    }
}
