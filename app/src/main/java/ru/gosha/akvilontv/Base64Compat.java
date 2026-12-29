package ru.gosha.akvilontv;
/** Basic RFC4648 decoding, no MIME whitespace, optional terminal padding, API23+ JVM-safe. */
final class Base64Compat {
 private static int digit(char c){if(c>='A'&&c<='Z')return c-'A';if(c>='a'&&c<='z')return c-'a'+26;if(c>='0'&&c<='9')return c-'0'+52;if(c=='+')return 62;if(c=='/')return 63;return -1;}
 static byte[] decode(String text){
  int total=text.length(),len=total;while(len>0&&text.charAt(len-1)=='=')len--;
  int pad=total-len, rem=len%4;
  if(rem==1||pad>2||(pad>0&&(total%4!=0||(rem==2&&pad!=2)||(rem==3&&pad!=1)||rem==0)))throw new IllegalArgumentException("base64 length");
  byte[] out=new byte[len/4*3+(rem==0?0:rem-1)];int bits=0,acc=0,off=0;
  for(int i=0;i<len;i++){int v=digit(text.charAt(i));if(v<0)throw new IllegalArgumentException("base64 alphabet");acc=(acc<<6)|v;bits+=6;if(bits>=8){bits-=8;out[off++]=(byte)(acc>>bits);}}
  return out;
 }
}
