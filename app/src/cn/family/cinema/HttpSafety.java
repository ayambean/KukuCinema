package cn.family.cinema;
import java.net.*;
import java.io.*;
/** LAN-only requests and a total parsing deadline, including slow trickled headers. */
final class HttpSafety {
 static boolean localPeer(InetAddress a){return a.isLoopbackAddress()||(a instanceof Inet4Address&&a.isSiteLocalAddress());}
 static final class DeadlineInput extends FilterInputStream {
  private final Socket socket;private final long deadline;
  DeadlineInput(Socket s,int timeoutMs)throws IOException{super(s.getInputStream());socket=s;deadline=System.nanoTime()+timeoutMs*1000000L;}
  private void check()throws IOException{long ms=(deadline-System.nanoTime())/1000000;if(ms<=0)throw new SocketTimeoutException("Request deadline");socket.setSoTimeout((int)Math.min(5000,Math.max(1,ms)));}
  @Override public int read()throws IOException{check();return in.read();}
  @Override public int read(byte[] b,int off,int len)throws IOException{check();return in.read(b,off,len);}
 }
}
