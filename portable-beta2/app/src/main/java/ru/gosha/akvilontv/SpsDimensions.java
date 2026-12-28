package ru.gosha.akvilontv;
import java.io.ByteArrayOutputStream;
final class SpsDimensions {
    static int[] parse(byte[] input){
        int start=0;
        if(input.length>=4&&input[0]==0&&input[1]==0&&input[2]==0&&input[3]==1)start=4;
        else if(input.length>=3&&input[0]==0&&input[1]==0&&input[2]==1)start=3;
        if(input.length-start<5||(input[start]&31)!=7)throw new IllegalArgumentException("Invalid SPS");
        ByteArrayOutputStream rbsp=new ByteArrayOutputStream();int zeros=0;
        for(int i=start+1;i<input.length;i++){int b=input[i]&255;if(zeros>=2&&b==3){zeros=0;continue;}rbsp.write(b);zeros=b==0?zeros+1:0;}
        Bits r=new Bits(rbsp.toByteArray());int profile=r.read(8);r.read(8);r.read(8);r.ue();
        int chroma=1;boolean separate=false;
        if(profile==100||profile==110||profile==122||profile==244||profile==44||profile==83||profile==86||profile==118||profile==128||profile==138||profile==139||profile==134||profile==135){
            chroma=r.ue();if(chroma<0||chroma>3)throw new IllegalArgumentException();if(chroma==3)separate=r.read(1)==1;
            r.ue();r.ue();r.read(1);if(r.read(1)==1){int n=chroma==3?12:8;for(int i=0;i<n;i++)if(r.read(1)==1)skipScaling(r,i<6?16:64);}
        }
        r.ue();int poc=r.ue();if(poc==0)r.ue();else if(poc==1){r.read(1);r.se();r.se();int n=r.ue();if(n>256)throw new IllegalArgumentException();for(int i=0;i<n;i++)r.se();}
        r.ue();r.read(1);int mw=r.ue()+1,mh=r.ue()+1;int frame=r.read(1);if(frame==0)r.read(1);r.read(1);
        int cl=0,cr=0,ct=0,cb=0;if(r.read(1)==1){cl=r.ue();cr=r.ue();ct=r.ue();cb=r.ue();}
        int arrayType=separate?0:chroma;int subW=arrayType==1||arrayType==2?2:1,subH=arrayType==1?2:1;
        int unitX=arrayType==0?1:subW,unitY=(arrayType==0?1:subH)*(2-frame);
        long w=(long)mw*16-(long)(cl+cr)*unitX,h=(long)mh*16*(2-frame)-(long)(ct+cb)*unitY;
        if(w<16||h<16||w>4096||h>2160)throw new IllegalArgumentException("Unreasonable SPS dimensions");
        return new int[]{(int)w,(int)h};
    }
    private static void skipScaling(Bits r,int n){int last=8,next=8;for(int i=0;i<n;i++){if(next!=0)next=(last+r.se()+256)%256;last=next==0?last:next;}}
    private static final class Bits {
        final byte[] b;int p;Bits(byte[] x){b=x;}
        int read(int n){if(n<0||n>30||p+n>b.length*8)throw new IllegalArgumentException("Truncated SPS");int v=0;for(int i=0;i<n;i++){v=(v<<1)|((b[p>>3]>>(7-(p&7)))&1);p++;}return v;}
        int ue(){int n=0;while(read(1)==0)if(++n>23)throw new IllegalArgumentException();return n==0?0:(1<<n)-1+read(n);}
        int se(){int k=ue();return (k&1)==0?-(k/2):(k+1)/2;}
    }
}
