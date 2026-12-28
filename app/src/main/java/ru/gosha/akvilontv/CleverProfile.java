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
            String[] parts=raw.split(";",-1);
            if(parts.length<2)throw new IllegalArgumentException();
            Map<String,String> f=new HashMap<>();
            for(int i=0;i<parts.length;i++){
                String t=parts[i].trim();int eq=t.indexOf('=');
                if(eq>0){f.put(t.substring(0,eq).trim().toUpperCase(java.util.Locale.ROOT),t.substring(eq+1).trim());continue;}
                String k=t.toUpperCase(java.util.Locale.ROOT);
                // CLEVERB/CLEVERH format header is a standalone marker.
                if("CLEVERB".equals(k)||"CLEVERH".equals(k))continue;
                if(!k.matches("CODE|VERSION|DEVICEID|DEVICE_ID|DEVICE|SERVERID|SERVERUID|SERVER_ID|PASS|PASSWORD|SUID|UDP|DEF_UDP|HOST|PORT|JOOAPORT|JOOAPIN|USEJOOA|SPACE|USERDATA|USER"))continue;
                if(i+1>=parts.length)throw new IllegalArgumentException();String v=parts[++i].trim();f.put(k,v);
                if(("UDP".equals(k)||"DEF_UDP".equals(k)||"HOST".equals(k))&&!v.contains(":")&&i+1<parts.length&&parts[i+1].trim().matches("[0-9]{1,5}"))f.put("PORT",parts[++i].trim());
            }
            String host=first(f,"HOST","UDP","DEF_UDP");String port=first(f,"PORT");
            if(host!=null&&host.matches("[A-Za-z0-9.-]+:[0-9]{1,5}")){int x=host.lastIndexOf(':');if(port==null)port=host.substring(x+1);host=host.substring(0,x);}
            int p=port==null?19090:Integer.parseInt(port);
            String device=first(f,"DEVICE_ID","DEVICEID","DEVICE"),server=first(f,"SERVER_ID","SERVERID","SERVERUID");
            String pass=first(f,"PASS","PASSWORD"),suid=first(f,"SUID");
            if(host==null||!host.matches("[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?")||p<1||p>65535||
               device==null||!device.matches("[0-9]{1,4}:[0-9]{1,20}|[0-9]{1,20}")||
               server==null||!server.matches("[0-9]{1,4}:[0-9]{1,20}")||
               pass==null||pass.length()<1||pass.length()>256||(suid!=null&&(suid.length()<2||suid.length()>256||!suid.matches("(?:[0-9A-Fa-f]{2})+"))))throw new IllegalArgumentException();
            return new CleverProfile(host,p,device,server,pass,suid==null?"":suid);
        }catch(Exception e){throw new IllegalArgumentException("Неверный формат подключения");}
    }
    private static String first(Map<String,String> f,String... ks){for(String k:ks){String v=f.get(k);if(v!=null&&!v.isEmpty())return v;}return null;}
    String canonical(){return "CLEVERB;HOST="+host+";PORT="+port+";DEVICE_ID="+device+";SERVER_ID="+server+";PASS="+pass+";SUID="+suid;}
}
