package ru.gosha.update;
import java.io.*;
import java.net.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import javax.net.ssl.HttpsURLConnection;
/** Device delivery only: no enrollment, GitHub token, public arbitrary URL, redirects or user records. */
public final class AuthorizedFeed {
 public enum State{NO_RELEASE,NO_NEWER_VERSION,CANDIDATE}
 public enum Failure{AUTH_EXPIRED,NOT_ENTITLED,UNAVAILABLE,INVALID_RELEASE,BUSY}
 public static final class FeedException extends IOException {public final Failure failure;FeedException(Failure f){super(f.name());failure=f;}}
 public interface TokenProvider{Grant current()throws IOException;}
 public static final class Grant{
  final String bearer;final long expiresAtEpochMs;
  public Grant(String token,long expiresAtEpochMs){if(token==null||!token.matches("[A-Za-z0-9._~-]{32,512}"))throw new IllegalArgumentException("invalid delivery grant");this.bearer=token;this.expiresAtEpochMs=expiresAtEpochMs;}
 }
 public static final class Result{
  public final State state;public final ReleaseContract.Manifest manifest;private final AuthorizedFeed issuer;private final String id;private final byte[] raw,sig;
  private Result(AuthorizedFeed f,State s,ReleaseContract.Manifest m,String id,byte[] b,byte[] sig){issuer=f;state=s;manifest=m;this.id=id;raw=b==null?null:b.clone();this.sig=sig==null?null:sig.clone();}
  public byte[] manifestBytes(){return raw==null?null:raw.clone();}public byte[] signatureBytes(){return sig==null?null:sig.clone();}
 }
 // Package-private seam for synthetic HTTPS fixture only; public production constructor uses normal Android TLS trust.
 interface Connector{HttpsURLConnection connect(URL url)throws IOException;}
 private final String origin,repo,pkg,channel,prefix;private final TokenProvider grants;private final Connector connector;private final LongSupplier clock;
 public AuthorizedFeed(String origin,String repo,String packageName,String channel,TokenProvider provider){this(origin,repo,packageName,channel,provider,url->(HttpsURLConnection)url.openConnection(Proxy.NO_PROXY),System::currentTimeMillis,false);}
 AuthorizedFeed(String origin,String repo,String packageName,String channel,TokenProvider provider,Connector connector,LongSupplier clock,boolean fixture){
  URI u=URI.create(origin);if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!"".equals(u.getPath())||(!fixture&&u.getPort()!=-1&&u.getPort()!=443)||!origin.equals("https://"+u.getRawAuthority()))throw new IllegalArgumentException("exact HTTPS origin required");
  if(repo==null||!repo.matches("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9._-]{1,100}")||packageName==null||!packageName.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")||!Arrays.asList("stable","beta","dev").contains(channel)||provider==null)throw new IllegalArgumentException("invalid feed scope");
  this.origin=origin;this.repo=repo;pkg=packageName;this.channel=channel;grants=provider;this.connector=connector;this.clock=clock;prefix="/app-updates/v2/packages/"+pkg+"/channels/"+channel;
 }
 private HttpsURLConnection connect(String path,String type)throws IOException{
  // path is only derived from validated package/channel/release id and fixed suffixes.
  Grant g=grants.current();long now=clock.getAsLong();if(g==null||g.expiresAtEpochMs<=now||g.expiresAtEpochMs-now>5*60*1000)throw new FeedException(Failure.AUTH_EXPIRED);
  HttpsURLConnection c=connector.connect(new URL(origin+path));c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestMethod("GET");c.setUseCaches(false);c.setRequestProperty("Authorization","Bearer "+g.bearer);c.setRequestProperty("Cookie","");c.setRequestProperty("Accept",type);c.setRequestProperty("Accept-Encoding","identity");c.setRequestProperty("Cache-Control","no-store");return c;
 }
 static void status(int code)throws FeedException{if(code==401)throw new FeedException(Failure.AUTH_EXPIRED);if(code==403)throw new FeedException(Failure.NOT_ENTITLED);if(code==429||code>=500||code==404)throw new FeedException(Failure.UNAVAILABLE);if(code!=200)throw new FeedException(Failure.INVALID_RELEASE);}
 private static String releaseId(HttpsURLConnection c)throws FeedException{String id=c.getHeaderField("X-Release-Id");if(id==null||!id.matches("[a-f0-9]{32}"))throw new FeedException(Failure.INVALID_RELEASE);return id;}
 static long bounds(HttpsURLConnection c,String type,long max,long exact)throws FeedException{String encoding=c.getHeaderField("Content-Encoding");long length=c.getContentLengthLong();if(!type.equals(c.getContentType())||(encoding!=null&&!"identity".equals(encoding))||length<=0||length>max||(exact>0&&length!=exact))throw new FeedException(Failure.INVALID_RELEASE);return length;}
 static byte[] read(HttpsURLConnection c,long size)throws IOException{ByteArrayOutputStream o=new ByteArrayOutputStream((int)size);try(InputStream in=c.getInputStream()){byte[] b=new byte[4096];long n=0;for(int z;(z=in.read(b))!=-1;){n+=z;if(n>size)throw new FeedException(Failure.INVALID_RELEASE);o.write(b,0,z);}}if(o.size()!=size)throw new FeedException(Failure.INVALID_RELEASE);return o.toByteArray();}
 private static void ensureMetadataAllowed(BooleanSupplier guard)throws FeedException{if(guard==null||!guard.getAsBoolean())throw new FeedException(Failure.BUSY);}
 public Result lookup(X509Certificate installedCert,long installedCode,boolean optIn,int sdk,Collection<String> supportedAbis)throws IOException{return lookup(installedCert,installedCode,optIn,sdk,supportedAbis,()->true);}
 /** Metadata-only background probe checks actual screen/call/authorization before and after each bounded request. */
 public Result lookup(X509Certificate installedCert,long installedCode,boolean optIn,int sdk,Collection<String> supportedAbis,BooleanSupplier metadataGuard)throws IOException{
  ensureMetadataAllowed(metadataGuard);if(installedCode<1||(!channel.equals("stable")&&!optIn))throw new FeedException(Failure.NOT_ENTITLED);
  byte[] raw,sig;String id;HttpsURLConnection c=connect(prefix+"/manifest","application/vnd.gosha.release-manifest");try{ensureMetadataAllowed(metadataGuard);int code=c.getResponseCode();ensureMetadataAllowed(metadataGuard);if(code==204)return new Result(this,State.NO_RELEASE,null,null,null,null);status(code);id=releaseId(c);raw=read(c,bounds(c,"application/vnd.gosha.release-manifest",4096,0));ensureMetadataAllowed(metadataGuard);}finally{c.disconnect();}
  ensureMetadataAllowed(metadataGuard);c=connect(prefix+"/releases/"+id+"/manifest.sig","application/octet-stream");try{ensureMetadataAllowed(metadataGuard);status(c.getResponseCode());ensureMetadataAllowed(metadataGuard);if(!id.equals(releaseId(c)))throw new FeedException(Failure.INVALID_RELEASE);sig=read(c,bounds(c,"application/octet-stream",1024,0));ensureMetadataAllowed(metadataGuard);}finally{c.disconnect();}
  ensureMetadataAllowed(metadataGuard);try{ReleaseContract.Manifest m=ReleaseContract.verifyIdentity(raw,sig,installedCert,ReleaseContract.certificateFingerprint(installedCert),repo,pkg,channel,optIn,true,sdk,supportedAbis);return new Result(this,m.versionCode>installedCode?State.CANDIDATE:State.NO_NEWER_VERSION,m,id,raw,sig);}catch(Exception invalid){throw new FeedException(Failure.INVALID_RELEASE);}
 }
 public File download(Result candidate,File dedicatedPrivateRoot,BooleanSupplier actualIdle)throws IOException{
  if(candidate==null||candidate.issuer!=this||candidate.state!=State.CANDIDATE||candidate.manifest==null)throw new FeedException(Failure.INVALID_RELEASE);if(actualIdle==null||!actualIdle.getAsBoolean())throw new FeedException(Failure.BUSY);
  File root=dedicatedPrivateRoot.getCanonicalFile();if(!root.isDirectory()||!root.equals(dedicatedPrivateRoot.getAbsoluteFile()))throw new FeedException(Failure.INVALID_RELEASE);
  File out=File.createTempFile("app-update-",".apk",root);boolean complete=false;try{
   HttpsURLConnection c=connect(prefix+"/releases/"+candidate.id+"/apk","application/vnd.android.package-archive");try{status(c.getResponseCode());if(!candidate.id.equals(releaseId(c)))throw new FeedException(Failure.INVALID_RELEASE);long size=bounds(c,"application/vnd.android.package-archive",ReleaseContract.MAX_APK,candidate.manifest.size);
    try(InputStream in=c.getInputStream();FileOutputStream stream=new FileOutputStream(out)){byte[] b=new byte[65536];long n=0;for(int z;(z=in.read(b))!=-1;){if(!actualIdle.getAsBoolean())throw new FeedException(Failure.BUSY);n+=z;if(n>size)throw new FeedException(Failure.INVALID_RELEASE);stream.write(b,0,z);}if(n!=size)throw new FeedException(Failure.INVALID_RELEASE);stream.getFD().sync();}
   }finally{c.disconnect();}
   if(!actualIdle.getAsBoolean())throw new FeedException(Failure.BUSY);try{ReleaseContract.verifyFile(out,candidate.manifest,root);}catch(Exception invalid){throw new FeedException(Failure.INVALID_RELEASE);}complete=true;return out;
  }finally{if(!complete)out.delete();}
 }
}
