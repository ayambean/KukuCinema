package cn.family.cinema;
import java.net.*;
import java.util.*;
public class LanDiscoveryIntegrationTest {
    public static void main(String[] args)throws Exception {
        java.util.List<InetSocketAddress> targets=Collections.singletonList(new InetSocketAddress(args[0],Integer.parseInt(args[1])));
        String wrong=LanDiscovery.discover(String.join("",Collections.nCopies(64,"c")),targets,250);
        if(!wrong.isEmpty())throw new AssertionError("wrong key accepted");
        String found=LanDiscovery.discover(String.join("",Collections.nCopies(64,"a")),targets,2000);
        if(!found.equals("http://"+args[0]+":8766"))throw new AssertionError("discovery failed: "+found);
        System.out.println("Java/Python paired discovery and invalid-key rejection passed");
    }
}
