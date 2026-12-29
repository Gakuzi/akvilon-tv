package ru.gosha.update;
import java.io.*;import java.net.*;import java.nio.charset.StandardCharsets;import java.util.Arrays;import javax.net.ssl.HttpsURLConnection;
/** Explicit owner-issued, one-time code only. Caller must securely store new opaque device credential. */
@android.annotation.TargetApi(28)
public final class DeviceEnrollment {
 public static final class Enrolled {public final String credential,deviceId;private Enrolled(String credential,String id){this.credential=credential;deviceId=id;}}
 private final String origin,pkg,channel;private final AuthorizedFeed.Connector connector;
 public DeviceEnrollment(String origin,String pkg,String channel){this(origin,pkg,channel,url->(HttpsURLConnection)url.openConnection(Proxy.NO_PROXY),false);}
 DeviceEnrollment(String origin,String pkg,String channel,AuthorizedFeed.Connector connector,boolean fixture){
  URI u=URI.create(origin);if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!"".equals(u.getPath())||(!fixture&&u.getPort()!=-1&&u.getPort()!=443)||!origin.equals("https://"+u.getRawAuthority())||pkg==null||!pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")||!Arrays.asList("stable","beta","dev").contains(channel))throw new IllegalArgumentException("invalid enrollment scope");this.origin=origin;this.pkg=pkg;this.channel=channel;this.connector=connector;
 }
 public Enrolled enroll(String ownerCode,boolean explicitUserAction)throws IOException{
  if(!explicitUserAction||ownerCode==null||!ownerCode.matches("[A-Za-z0-9._~-]{32,512}"))throw new AuthorizedFeed.FeedException(AuthorizedFeed.Failure.NOT_ENTITLED);
  byte[] request=("gosha-device-enroll-v1\npackage="+pkg+"\nchannel="+channel+"\n").getBytes(StandardCharsets.US_ASCII);HttpsURLConnection c=connector.connect(new URL(origin+"/app-updates/v2/device/enroll"));try{
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setUseCaches(false);c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(request.length);c.setRequestProperty("Authorization","Bearer "+ownerCode);c.setRequestProperty("Cookie","");c.setRequestProperty("Content-Type","application/vnd.gosha.enroll-request");c.setRequestProperty("Accept","application/vnd.gosha.device-credential");c.setRequestProperty("Accept-Encoding","identity");c.setRequestProperty("Cache-Control","no-store");try(OutputStream out=c.getOutputStream()){out.write(request);}
   AuthorizedFeed.status(c.getResponseCode());byte[] raw=AuthorizedFeed.read(c,AuthorizedFeed.bounds(c,"application/vnd.gosha.device-credential",1024,0));for(byte b:raw)if(b!=10&&(b<32||b>126))throw new AuthorizedFeed.FeedException(AuthorizedFeed.Failure.INVALID_RELEASE);String[] fields=new String(raw,StandardCharsets.US_ASCII).split("\n",-1);if(fields.length!=4||!fields[0].equals("gosha-device-credential-v1")||!fields[1].startsWith("credential=")||!fields[2].startsWith("deviceId=")||!fields[3].isEmpty())throw new AuthorizedFeed.FeedException(AuthorizedFeed.Failure.INVALID_RELEASE);
   String cred=fields[1].substring(11),id=fields[2].substring(9);if(!cred.matches("[A-Za-z0-9._~-]{32,512}")||!id.matches("[a-f0-9]{32}"))throw new AuthorizedFeed.FeedException(AuthorizedFeed.Failure.INVALID_RELEASE);return new Enrolled(cred,id);
  }finally{c.disconnect();}
 }
}
