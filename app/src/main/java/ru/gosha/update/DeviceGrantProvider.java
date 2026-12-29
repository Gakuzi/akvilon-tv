package ru.gosha.update;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.LongSupplier;
import javax.net.ssl.HttpsURLConnection;
/** Adapter for owner-authorized device enrollment. CredentialProvider supplies an already enrolled, scoped secret; no enrollment here. */
@android.annotation.TargetApi(28)
public final class DeviceGrantProvider implements AuthorizedFeed.TokenProvider {
 public interface CredentialProvider{String current()throws IOException;}
 private final String origin,pkg,channel;private final CredentialProvider enrollment;private final AuthorizedFeed.Connector connector;private final LongSupplier clock;private AuthorizedFeed.Grant cached;
 public DeviceGrantProvider(String origin,String pkg,String channel,CredentialProvider enrollment){this(origin,pkg,channel,enrollment,url->(HttpsURLConnection)url.openConnection(Proxy.NO_PROXY),System::currentTimeMillis,false);}
 DeviceGrantProvider(String origin,String pkg,String channel,CredentialProvider enrollment,AuthorizedFeed.Connector connector,LongSupplier clock,boolean fixture){
  URI u=URI.create(origin);if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!"".equals(u.getPath())||(!fixture&&u.getPort()!=-1&&u.getPort()!=443)||!origin.equals("https://"+u.getRawAuthority())||pkg==null||!pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")||!Arrays.asList("stable","beta","dev").contains(channel)||enrollment==null)throw new IllegalArgumentException("invalid enrolled feed scope");
  this.origin=origin;this.pkg=pkg;this.channel=channel;this.enrollment=enrollment;this.connector=connector;this.clock=clock;
 }
 public synchronized void invalidate(){cached=null;}
 @Override public synchronized AuthorizedFeed.Grant current()throws IOException{
  long now=clock.getAsLong();if(cached!=null&&cached.expiresAtEpochMs-now>15000&&cached.expiresAtEpochMs-now<=300000)return cached;cached=null;
  String credential=enrollment.current();if(credential==null||!credential.matches("[A-Za-z0-9._~-]{32,512}"))throw new AuthorizedFeed.FeedException(AuthorizedFeed.Failure.AUTH_EXPIRED);
  byte[] request=("gosha-delivery-request-v1\npackage="+pkg+"\nchannel="+channel+"\n").getBytes(StandardCharsets.US_ASCII);
  HttpsURLConnection c=connector.connect(new URL(origin+"/app-updates/v2/device/token"));try{
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setUseCaches(false);c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(request.length);c.setRequestProperty("Authorization","Bearer "+credential);c.setRequestProperty("Cookie","");c.setRequestProperty("Content-Type","application/vnd.gosha.delivery-request");c.setRequestProperty("Accept","application/vnd.gosha.delivery-grant");c.setRequestProperty("Accept-Encoding","identity");c.setRequestProperty("Cache-Control","no-store");try(OutputStream out=c.getOutputStream()){out.write(request);}
   AuthorizedFeed.status(c.getResponseCode());byte[] raw=AuthorizedFeed.read(c,AuthorizedFeed.bounds(c,"application/vnd.gosha.delivery-grant",1024,0));for(byte b:raw)if(b!=10&&(b<32||b>126))throw new AuthorizedFeed.FeedException(AuthorizedFeed.Failure.INVALID_RELEASE);
   String[] fields=new String(raw,StandardCharsets.US_ASCII).split("\n",-1);if(fields.length!=4||!fields[0].equals("gosha-delivery-v1")||!fields[1].startsWith("token=")||!fields[2].startsWith("expiresAtEpochMs=")||!fields[3].isEmpty())throw new AuthorizedFeed.FeedException(AuthorizedFeed.Failure.INVALID_RELEASE);
   String token=fields[1].substring(6),expiry=fields[2].substring(17);if(!token.matches("[A-Za-z0-9._~-]{32,512}")||!expiry.matches("[1-9][0-9]{0,15}"))throw new AuthorizedFeed.FeedException(AuthorizedFeed.Failure.INVALID_RELEASE);long exp=Long.parseLong(expiry);now=clock.getAsLong();if(exp<=now||exp-now>300000)throw new AuthorizedFeed.FeedException(AuthorizedFeed.Failure.AUTH_EXPIRED);cached=new AuthorizedFeed.Grant(token,exp);return cached;
  }finally{c.disconnect();}
 }
}
