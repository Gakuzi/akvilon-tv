package ru.gosha.akvilontv;
import java.util.*;
public class Base64CompatTest {
 public static void main(String[] args){int n=0;Random random=new Random(7);
  for(int len=0;len<=256;len++){byte[] data=new byte[len];random.nextBytes(data);String text=Base64.getEncoder().encodeToString(data);for(String t:new String[]{text,text.replace("=","")}){if(!Arrays.equals(data,Base64Compat.decode(t)))throw new AssertionError("decode "+len);n++;}}
  for(String x:new String[]{"A","A===","A=","AA=","AAAA=","A A","AA\n","AA-AA","a@","=AAA","AA==AA","===","AA==="}){boolean expected=true,actual=true;try{Base64.getDecoder().decode(x);}catch(IllegalArgumentException ex){expected=false;}try{Base64Compat.decode(x);}catch(IllegalArgumentException ex){actual=false;}if(expected!=actual)throw new AssertionError("acceptance mismatch");n++;}
  System.out.println("PASS "+n+" Base64 API23 compatibility cases");
 }
}
