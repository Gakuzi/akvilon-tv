package ru.gosha.akvilontv;
/** Fit-center transform: preserve source sample geometry, never stretch. */
final class VideoFit {
 static float[] scale(int viewW,int viewH,int videoW,int videoH){if(viewW<=0||viewH<=0||videoW<=0||videoH<=0)return new float[]{1f,1f};double target=(double)viewW/viewH,source=(double)videoW/videoH;return target>source?new float[]{(float)(source/target),1f}:new float[]{1f,(float)(target/source)};}
 static int[] rect(int w,int h,int vw,int vh){if(w<=0||h<=0)return new int[]{0,0,0,0};if(vw<=0||vh<=0)return new int[]{0,0,w,h};double scale=Math.min((double)w/vw,(double)h/vh);int fw=Math.max(1,Math.min(w,(int)Math.floor(vw*scale+0.000001))),fh=Math.max(1,Math.min(h,(int)Math.floor(vh*scale+0.000001)));return new int[]{(w-fw)/2,(h-fh)/2,fw,fh};}
 static int boundedHeight(int width,int videoW,int videoH){if(width<=0||videoW<=0||videoH<=0)return Math.max(1,width*2/3);return Math.max(1,(int)Math.round((double)width*videoH/videoW));}
}
