package cn.family.cinema;

import java.nio.charset.StandardCharsets;

/** Local, fixed-size QR Model 2 version 3-M for an IPv4 management URL only. */
final class AddressQr {
    static final int SIDE=29,QUIET=4;
    private static final int DATA=44,PARITY=26;
    private final boolean[][] reserved=new boolean[SIDE][SIDE];
    private final boolean[][] dots=new boolean[SIDE][SIDE];

    static boolean valid(String address){
        if(address==null||!address.matches("http://[0-9]{1,3}(\\.[0-9]{1,3}){3}:8765/?"))return false;
        String[] parts=address.substring(7,address.lastIndexOf(':')).split("\\.");
        int a=Integer.parseInt(parts[0]),b=Integer.parseInt(parts[1]);
        for(String part:parts)if(Integer.parseInt(part)>255||part.length()>1&&part.startsWith("0"))return false;
        return a==10||a==172&&b>=16&&b<=31||a==192&&b==168;
    }
    static boolean[][] encode(String address){
        if(!valid(address))
            throw new IllegalArgumentException("仅支持本地管理地址");
        return new AddressQr().build(address);
    }

    private void mark(int x,int y,boolean black){
        if(y<0||x<0||y>=SIDE||x>=SIDE)return;
        reserved[y][x]=true;dots[y][x]=black;
    }
    private void finder(int x,int y){
        for(int dy=-4;dy<=4;dy++)for(int dx=-4;dx<=4;dx++){
            int d=Math.max(Math.abs(dx),Math.abs(dy));
            mark(x+dx,y+dy,d<=1||d==3);
        }
    }
    private void format(int mask){
        // M uses the two zero flag bits.
        int code=mask<<10;
        for(int bit=12;bit>=10;bit--)if((code&(1<<bit))!=0)code^=0x537<<(bit-10);
        int value=((mask<<10)|code)^0x5412;
        for(int i=0;i<15;i++){
            boolean black=((value>>>i)&1)!=0;
            if(i<=7)mark(8,i<6?i:i+1,black);
            else mark(i==8?7:14-i,8,black);
            if(i<8)mark(SIDE-1-i,8,black);
            else mark(8,SIDE-15+i,black);
        }
        mark(8,SIDE-8,true);
    }
    private static int times(int a,int b){
        int n=0;
        for(;b!=0;b>>>=1){
            if((b&1)!=0)n^=a;
            a<<=1;if(a>=256)a^=0x11d;
        }
        return n;
    }
    private static int[] codewords(String url){
        byte[] s=url.getBytes(StandardCharsets.US_ASCII);
        if(s.length>42)throw new IllegalArgumentException("管理地址过长");
        int[] block=new int[DATA+PARITY];
        block[0]=0x40|(s.length>>4);block[1]=s.length<<4&255;
        for(int i=0;i<s.length;i++){
            block[i+1]|=(s[i]&255)>>4;block[i+2]=s[i]<<4&255;
        }
        for(int i=s.length+2;i<DATA;i++)block[i]=((i-s.length)%2==0)?0xec:0x11;
        int[] generator={1};int root=1;
        for(int i=0;i<PARITY;i++){
            int[] next=new int[generator.length+1];
            for(int j=0;j<generator.length;j++){
                next[j]^=generator[j];next[j+1]^=times(generator[j],root);
            }
            generator=next;root=times(root,2);
        }
        int[] buffer=block.clone();
        for(int i=0;i<DATA;i++){
            int lead=buffer[i];
            for(int j=0;j<=PARITY;j++)buffer[i+j]^=times(generator[j],lead);
        }
        System.arraycopy(buffer,DATA,block,DATA,PARITY);return block;
    }
    private static boolean mask(int index,int x,int y){
        switch(index){
            case 0:return (x+y)%2==0;
            case 1:return y%2==0;
            case 2:return x%3==0;
            case 3:return (x+y)%3==0;
            case 4:return (y/2+x/3)%2==0;
            case 5:return (x*y)%2+(x*y)%3==0;
            case 6:return ((x*y)%2+(x*y)%3)%2==0;
            default:return ((x+y)%2+(x*y)%3)%2==0;
        }
    }
    private int score(){
        int points=0,dark=0;
        for(int i=0;i<SIDE;i++){
            for(int axis=0;axis<2;axis++){
                int pattern=0,run=0;boolean last=false;
                for(int j=0;j<SIDE;j++){
                    boolean black=axis==0?dots[i][j]:dots[j][i];
                    run=last==black?run+1:1;last=black;
                    if(run>=5)points+=run==5?3:1;
                    pattern=((pattern<<1)|(black?1:0))&2047;
                    if(j>=10&&(pattern==0x5d0||pattern==0x05d))points+=40;
                    if(axis==0){
                        if(black)dark++;
                        if(i>0&&j>0&&dots[i-1][j]==black&&dots[i][j-1]==black&&dots[i-1][j-1]==black)points+=3;
                    }
                }
            }
        }
        return points+Math.abs(dark*20-SIDE*SIDE*10)/(SIDE*SIDE)*10;
    }
    private boolean[][] build(String url){
        int[] block=codewords(url);
        for(int i=0;i<SIDE;i++){mark(6,i,i%2==0);mark(i,6,i%2==0);}
        finder(3,3);finder(SIDE-4,3);finder(3,SIDE-4);
        for(int y=-2;y<=2;y++)for(int x=-2;x<=2;x++)
            mark(22+x,22+y,Math.max(Math.abs(x),Math.abs(y))!=1);
        boolean[][] best=new boolean[SIDE][];int penalty=Integer.MAX_VALUE;
        for(int m=0;m<8;m++){
            format(m);
            int bit=0;boolean up=true;
            for(int right=SIDE-1;right>0;right-=2){
                if(right==6)right--;
                for(int i=0;i<SIDE;i++){
                    int y=up?SIDE-1-i:i;
                    for(int x=right;x>=right-1;x--){
                        if(reserved[y][x])continue;
                        boolean set=bit<block.length*8&&((block[bit/8]>>(7-bit%8))&1)!=0;
                        dots[y][x]=set^mask(m,x,y);bit++;
                    }
                }
                up=!up;
            }
            int p=score();
            if(p<penalty){for(int y=0;y<SIDE;y++)best[y]=dots[y].clone();penalty=p;}
        }
        return best;
    }
}
