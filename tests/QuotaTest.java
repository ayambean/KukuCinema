package cn.family.cinema;
public class QuotaTest {
    private static void check(boolean condition){if(!condition)throw new AssertionError();}
    public static void main(String[] args){
        check(Quota.inWindow(1020,1020,1200));check(!Quota.inWindow(1200,1020,1200));
        check(Quota.inWindow(30,1380,60));check(Quota.inWindow(1400,1380,60));check(!Quota.inWindow(120,1380,60));
        check(!Quota.inWindow(120,120,120));check(Quota.minute("23:59")==1439);
        for(String s:new String[]{"24:00","12:60","1:00","bad"}){boolean failed=false;try{Quota.minute(s);}catch(IllegalArgumentException e){failed=true;}check(failed);}
        check(Quota.blocked(true,true,false,false,true,0,0,30,15).isEmpty());
        check(!Quota.blocked(false,true,false,false,true,0,0,30,15).isEmpty());
        check(!Quota.blocked(true,false,false,false,true,0,0,30,15).isEmpty());
        check(!Quota.blocked(true,true,true,false,true,0,0,30,15).isEmpty());
        check(!Quota.blocked(true,true,false,true,true,0,0,30,15).isEmpty());
        check(!Quota.blocked(true,true,false,false,false,0,0,30,15).isEmpty());
        check(!Quota.blocked(true,true,false,false,true,1800000,0,30,15).isEmpty());
        check(!Quota.blocked(true,true,false,false,true,0,900000,30,15).isEmpty());
        check(Quota.blocked(true,true,false,false,true,1799999,899999,30,15).isEmpty());
        System.out.println("Quota: boundary, overnight, setup, pause, clock rollback and limits passed");
    }
}
