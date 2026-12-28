package ru.gosha.akvilontv;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;
final class CleverProfile {
    final String host,device,server,pass,suid;final int port;
    private CleverProfile(String h,int p,String d,String s,String pw,String id){host=h;port=p;device=d;server=s;pass=pw;suid=id;}
    static CleverProfile parse(String supplied){
        try{
            String raw=supplied.trim();
            if(raw.length()>8192)throw new IllegalArgumentException();
            if(!raw.contains(";")&&raw.toUpperCase().contains("%3B"))raw=URLDecoder.decode(raw,"UTF-8");
            if((raw.startsWith("\"")&&raw.endsWith("\""))||(raw.startsWith("'")&&raw.endsWith("'")))raw=raw.substring(1,raw.length()-1);
            if(raw.startsWith("SB;"))throw new IllegalArgumentException("SB2 пока не поддерживается");
            if(!raw.startsWith("CLEVERB;"))throw new IllegalArgumentException("Только CLEVERB");
            String[] parts=raw.split(";",-1);
            if(parts.length<2)throw new IllegalArgumentException();
            Map<String,String> f=new HashMap<>();
            for(int i=0;i<parts.length;i++){
                String t=parts[i].trim();int eq=t.indexOf('=');
                if(eq>0){put(f,t.substring(0,eq).trim().toUpperCase(java.util.Locale.ROOT),t.substring(eq+1).trim());continue;}
                String k=t.toUpperCase(java.util.Locale.ROOT);
                // CLEVERB/CLEVERH format header is a standalone marker.
                if("CLEVERB".equals(k)||"CLEVERH".equals(k))continue;
                if(!k.matches("CODE|VERSION|DEVICEID|DEVICE_ID|DEVICE|SERVERID|SERVERUID|SERVER_ID|PASS|PASSWORD|SUID|UDP|DEF_UDP|HOST|PORT|JOOAPORT|JOOAPIN|USEJOOA|SPACE|USERDATA|USER"))continue;
                if(i+1>=parts.length){if("DEF_UDP".equals(k)&&f.containsKey("UDP"))break;throw new IllegalArgumentException();}String v=parts[++i].trim();put(f,k,v);
                if(("UDP".equals(k)||"DEF_UDP".equals(k)||"HOST".equals(k))&&!v.contains(":")&&i+1<parts.length&&parts[i+1].trim().matches("[0-9]{1,5}"))put(f,"PORT",parts[++i].trim());
            }
            String host=first(f,"HOST","UDP","DEF_UDP");String port=first(f,"PORT");
            if(host!=null&&host.matches("[A-Za-z0-9.-]+:[0-9]{1,5}")){int x=host.lastIndexOf(':');if(port==null)port=host.substring(x+1);host=host.substring(0,x);}
            if(port==null)throw new IllegalArgumentException();int p=Integer.parseInt(port);
            String device=first(f,"DEVICE_ID","DEVICEID","DEVICE"),server=first(f,"SERVER_ID","SERVERID","SERVERUID");
            String pass=first(f,"PASS","PASSWORD"),suid=first(f,"SUID");
            if(host==null||!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")||p<1||p>65535||
               device==null||!device.matches("[0-9]{1,10}:[0-9]{1,19}")||
               server==null||!server.matches("[0-9]{1,4}:[0-9]{1,20}")||
               pass==null||pass.length()<1||pass.length()>256||(suid!=null&&(suid.length()<2||suid.length()>256||!suid.matches("(?:[0-9A-Fa-f]{2})+"))))throw new IllegalArgumentException();
            DirectCameraClient.ipv4(host);for(int i=0;i<pass.length();i++)if(pass.charAt(i)<32||pass.charAt(i)>126)throw new IllegalArgumentException();
            return new CleverProfile(host,p,device,server,pass,suid==null?"":suid);
        }catch(Exception e){throw new IllegalArgumentException("Неверный формат подключения; поддерживается CLEVERB, SB2 пока не поддерживается.");}
    }
    private static void put(Map<String,String> f,String k,String v){if(f.containsKey(k)&&!f.get(k).equals(v))throw new IllegalArgumentException();f.put(k,v);}
    private static String first(Map<String,String> f,String... ks){String value=null;for(String k:ks){String v=f.get(k);if(v!=null&&!v.isEmpty()){if(value!=null&&!value.equals(v))throw new IllegalArgumentException();value=v;}}return value;}
    String canonical(){return "CLEVERB;HOST="+host+";PORT="+port+";DEVICE_ID="+device+";SERVER_ID="+server+";PASS="+pass+";SUID="+suid;}
}
