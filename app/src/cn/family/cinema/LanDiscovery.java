package cn.family.cinema;

import org.json.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Authenticated discovery; no pairing secrets in packets and no subnet scanning. */
final class LanDiscovery {
    static final int PORT=8767;
    static String proof(String token,String text)throws Exception{
        Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.US_ASCII),"HmacSHA256"));
        return hex(mac.doFinal(("cinema-discovery-v1|"+text).getBytes(StandardCharsets.US_ASCII)));
    }
    private static String hex(byte[] bytes){StringBuilder s=new StringBuilder();for(byte b:bytes)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
    static String discover(String token,String previous,boolean broadcast)throws Exception{
        Set<InetSocketAddress> targets=new LinkedHashSet<>();
        try{targets.add(new InetSocketAddress(new URI(MacLibrary.address(previous)).getHost(),PORT));}catch(Exception ignored){}
        if(broadcast){
            Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();
            while(interfaces!=null&&interfaces.hasMoreElements()){
                NetworkInterface n=interfaces.nextElement();if(!n.isUp()||n.isLoopback())continue;
                for(InterfaceAddress a:n.getInterfaceAddresses())if(a.getAddress() instanceof Inet4Address&&a.getAddress().isSiteLocalAddress()&&a.getBroadcast()!=null)targets.add(new InetSocketAddress(a.getBroadcast(),PORT));
            }
            targets.add(new InetSocketAddress("255.255.255.255",PORT));
        }
        return discover(token,targets,1600);
    }
    static String discover(String token,Collection<InetSocketAddress> targets,int timeoutMs)throws Exception{
        if(!token.matches("[a-f0-9]{64}"))return "";
        byte[] random=new byte[16];new SecureRandom().nextBytes(random);String nonce=hex(random);
        byte[] query=new JSONObject().put("type","find").put("nonce",nonce).put("proof",proof(token,"find|"+nonce)).toString().getBytes(StandardCharsets.UTF_8);
        try(DatagramSocket socket=new DatagramSocket()){
            socket.setBroadcast(true);int sent=0;
            for(InetSocketAddress target:targets){if(sent++>=16)break;try{socket.send(new DatagramPacket(query,query.length,target));}catch(Exception ignored){}}
            long deadline=System.nanoTime()+timeoutMs*1000000L;
            while(System.nanoTime()<deadline){
                socket.setSoTimeout(Math.max(1,(int)((deadline-System.nanoTime())/1000000L)));
                byte[] buffer=new byte[1025];DatagramPacket packet=new DatagramPacket(buffer,buffer.length);
                try{socket.receive(packet);}catch(SocketTimeoutException end){break;}
                if(packet.getLength()>1024||!packet.getAddress().isSiteLocalAddress())continue;
                try{
                    JSONObject v=new JSONObject(new String(buffer,0,packet.getLength(),StandardCharsets.UTF_8));
                    if(!"offer".equals(v.optString("type"))||!nonce.equals(v.optString("nonce")))continue;
                    String address=v.getString("address"),challenge=v.getString("challenge");int port=v.getInt("port");
                    if(!address.equals(packet.getAddress().getHostAddress())||!challenge.matches("[a-f0-9]{32}")||port<1||port>65535)continue;
                    String expected=proof(token,"offer|"+nonce+"|"+challenge+"|"+address+"|"+port);
                    if(!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),v.optString("proof").getBytes(StandardCharsets.US_ASCII)))continue;
                    String result=MacLibrary.address("http://"+address+":"+port);
                    byte[] confirm=new JSONObject().put("type","confirm").put("nonce",nonce).put("proof",proof(token,"confirm|"+nonce+"|"+challenge)).toString().getBytes(StandardCharsets.UTF_8);
                    socket.send(new DatagramPacket(confirm,confirm.length,packet.getSocketAddress()));
                    return result;
                }catch(Exception invalid){/* Ignore unrelated or unauthenticated announcements. */}
            }
        }
        return "";
    }
}
