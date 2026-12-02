package cn.family.cinema;
import static cn.family.cinema.NetworkRecoveryPolicy.Action.*;
public class NetworkRecoveryPolicyTest {
 static void expect(NetworkRecoveryPolicy.Action actual,NetworkRecoveryPolicy.Action expected){if(actual!=expected)throw new AssertionError("expected "+expected+", got "+actual);}
 static NetworkRecoveryPolicy.Action tick(NetworkRecoveryPolicy p,long n){return p.next(n,true,true,false,true,false,false,false,false,true);}
 public static void main(String[] args){
  NetworkRecoveryPolicy p=new NetworkRecoveryPolicy();expect(tick(p,0),NONE);expect(tick(p,4999),NONE);expect(tick(p,5000),RECONNECT);expect(tick(p,6000),NONE);expect(tick(p,20000),RECONNECT);expect(tick(p,35000),RECONNECT);expect(tick(p,60000),RESTART);expect(tick(p,65000),NONE);expect(tick(p,90000),RECONNECT);expect(tick(p,240000),RESTART);
  // Radio cycling remains bounded even when both attempts fail.
  expect(tick(p,420000),NONE);expect(tick(p,540000),RECONNECT);expect(tick(p,900000),RECONNECT);
  expect(p.next(910000,true,true,true,true,false,false,false,false,true),NONE);expect(tick(p,920000),NONE);expect(tick(p,925000),RECONNECT);
  p=new NetworkRecoveryPolicy();for(long n=0;n<200000;n+=5000)expect(p.next(n,true,true,false,false,false,false,false,false,true),NONE);
  p=new NetworkRecoveryPolicy();expect(p.next(0,true,true,false,false,false,false,true,false,true),NONE);expect(p.next(5000,true,true,false,false,false,false,true,false,true),ENABLE);expect(p.next(30000,true,true,false,false,false,false,true,false,true),NONE);
  p.manualRetry();expect(p.next(40000,true,true,false,false,false,false,true,false,true),ENABLE);
  p=new NetworkRecoveryPolicy();p.manualRetry();expect(tick(p,100),RESTART);
  p=new NetworkRecoveryPolicy();p.manualRetry();expect(p.next(100,true,true,false,true,false,false,true,false,false),RECONNECT);
  for(int mode=0;mode<4;mode++){p=new NetworkRecoveryPolicy();for(long n=0;n<200000;n+=5000)expect(p.next(n,mode!=0,mode!=1,false,true,mode==2,mode==3,false,false,true),NONE);}
  p=new NetworkRecoveryPolicy();tick(p,0);tick(p,5000);tick(p,20000);tick(p,35000);expect(p.next(60000,true,true,false,true,false,false,false,true,true),NONE);expect(p.next(61000,true,true,false,true,false,false,false,false,false),NONE);expect(p.next(62000,true,true,false,true,false,false,false,false,true),RESTART);
  System.out.println("Network recovery: immediate manual repair, faster saved-network retry, two-cycle bound, LAN/standby/airplane and cooldown guards passed");
 }
}
