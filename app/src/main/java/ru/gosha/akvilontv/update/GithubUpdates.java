package ru.gosha.akvilontv.update;
import java.io.*;import java.net.*;import java.security.*;import java.util.*;import org.json.*;import ru.gosha.update.ReleaseContract;import ru.gosha.update.AssetSelection;
public final class GithubUpdates {
 public interface Idle { boolean allowed(); }
 public static final String API="https://api.github.com/repos/Gakuzi/akvilon-tv/releases";
 public static final class Candidate {
  public final String tag,name,url,digest; public final long size;public final ReleaseContract.Manifest manifest;private final byte[] raw,signature; final ru.gosha.update.AuthorizedFeed privateFeed;final ru.gosha.update.AuthorizedFeed.Result privateResult;
  Candidate(ReleaseContract.Manifest m,AssetSelection.Asset a,byte[] b,byte[] s){manifest=m;tag=m.tag;name=a.name;url=a.url;digest=a.digest;size=a.size;raw=b.clone();signature=s.clone();privateFeed=null;privateResult=null;}
  Candidate(ru.gosha.update.AuthorizedFeed f,ru.gosha.update.AuthorizedFeed.Result r){manifest=r.manifest;tag=manifest.tag;name=manifest.asset;url="";digest="sha256:"+manifest.sha256;size=manifest.size;raw=r.manifestBytes();signature=r.signatureBytes();privateFeed=f;privateResult=r;}
  byte[] raw(){return raw.clone();}byte[] signature(){return signature.clone();}
 }
 static HttpURLConnection connect(URL url,boolean json) throws IOException {
  HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestProperty("User-Agent","Akvilon-TV-updater");c.setRequestProperty("Accept",json?"application/vnd.github+json":"application/octet-stream");if(json)c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");return c;
 }
 static byte[] readLimit(InputStream in,int max)throws IOException {return readLimit(in,max,()->true);}
 static byte[] readLimit(InputStream in,int max,Idle allowed)throws IOException {ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(!allowed.allowed())throw new IOException("inactive");if(o.size()+n>max)throw new IOException("response limit");o.write(b,0,n);}return o.toByteArray();}
 public interface ManifestVerifier {ReleaseContract.Manifest verify(byte[] bytes,byte[] signature)throws Exception;}
 // Only signed v2 stable releases are visible to unauthenticated public transport.
 public static List<Candidate> checkStable(ManifestVerifier verifier,Idle allowed)throws Exception{
  if(!allowed.allowed())return Collections.emptyList();HttpURLConnection c=connect(new URL(API+"?per_page=30"),true);JSONArray releases;
  try{int status=c.getResponseCode();if(status==404)return Collections.emptyList();if(status!=200)throw new IOException("GitHub status "+status);try(InputStream in=c.getInputStream()){releases=new JSONArray(new String(readLimit(in,2*1024*1024,allowed),"UTF-8"));}}finally{c.disconnect();}
  if(releases.length()>30)throw new SecurityException("release window");List<Candidate> out=new ArrayList<>();Set<Long> codes=new HashSet<>();
  for(int i=0;i<releases.length();i++){if(!allowed.allowed())return Collections.emptyList();JSONObject r=releases.getJSONObject(i);String tag=r.optString("tag_name","");if(!r.has("draft")||!r.has("prerelease")||!UpdatePolicy.approved(false,r.getBoolean("draft"),r.getBoolean("prerelease"),tag)||r.isNull("published_at")||r.optString("published_at","").isEmpty())continue;JSONArray assets=r.optJSONArray("assets");if(assets==null||assets.length()>100)continue;List<AssetSelection.Asset> all=new ArrayList<>();for(int j=0;j<assets.length();j++){JSONObject a=assets.getJSONObject(j);all.add(new AssetSelection.Asset(a.optString("name",""),a.optString("browser_download_url",""),a.optString("digest",""),a.optString("state",""),a.optLong("size",-1)));}
   try{AssetSelection.Asset raw=metadataAsset(tag,all,"release.manifest",4096),sig=metadataAsset(tag,all,"release.manifest.sig",1024);byte[] bytes=smallAsset(raw,allowed),signature=smallAsset(sig,allowed);ReleaseContract.Manifest m=verifier.verify(bytes,signature);if(!ReleaseContract.approvedRelease(m,tag,false,false,true,false)||m.size>UpdatePolicy.MAX_APK)continue;AssetSelection.requireAsset(m,all,"release.manifest");AssetSelection.requireAsset(m,all,"release.manifest.sig");AssetSelection.Asset apk=AssetSelection.requireAsset(m,all,m.asset);if(!codes.add(m.versionCode))throw new IOException("duplicate signed version code");out.add(new Candidate(m,apk,bytes,signature));}catch(SecurityException invalid){/* unsigned, wrong identity or stale: not eligible */}
  }Collections.sort(out,(a,b)->Long.compare(b.manifest.versionCode,a.manifest.versionCode));return Collections.unmodifiableList(out);
 }
 static AssetSelection.Asset metadataAsset(String tag,List<AssetSelection.Asset> all,String name,int max){AssetSelection.Asset a=null;for(AssetSelection.Asset x:all)if(name.equals(x.name)){if(a!=null)throw new SecurityException("duplicate metadata");a=x;}if(a==null||!"uploaded".equals(a.state)||a.size<=0||a.size>max||!a.digest.matches("sha256:[a-f0-9]{64}")||!("https://github.com/Gakuzi/akvilon-tv/releases/download/"+tag+"/"+name).equals(a.url))throw new SecurityException("metadata asset policy");return a;}
 static byte[] smallAsset(AssetSelection.Asset a,Idle allowed)throws Exception{URL url=new URL(a.url);for(int hops=0;hops<=3;hops++){if(!allowed.allowed())throw new IOException("inactive");HttpURLConnection c=connect(url,false);try{int code=c.getResponseCode();if(code==301||code==302||code==303||code==307||code==308){String loc=c.getHeaderField("Location");if(loc==null)throw new IOException("redirect");URI next=url.toURI().resolve(loc);if(!UpdatePolicy.redirect(next))throw new SecurityException("redirect blocked");url=next.toURL();continue;}if(code!=200)throw new IOException("metadata status "+code);byte[] b;try(InputStream in=c.getInputStream()){b=readLimit(in,(int)a.size,allowed);}AssetSelection.verifyMetadataAsset(a,b);return b;}finally{c.disconnect();}}throw new IOException("redirect limit");}
 public static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
 public static String hash(File f)throws Exception {MessageDigest d=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}return hex(d.digest());}
 public static File download(Candidate a,File privateCache,Idle idle)throws Exception {
  if(a.privateFeed!=null){if(a.size>UpdatePolicy.MAX_APK)throw new SecurityException("APK bound");File root=new File(privateCache,"verified-updates").getCanonicalFile();if(!root.isDirectory()&&!root.mkdirs())throw new IOException("private cache");return a.privateFeed.download(a.privateResult,root,idle::allowed);}
  if(!UpdatePolicy.asset(a.tag,a.name,a.url,a.digest,a.size))throw new SecurityException("asset policy");
  File root=new File(privateCache,"verified-updates");if(!root.isDirectory()&&!root.mkdirs())throw new IOException("private cache");File f=File.createTempFile("akvilon-update-",".apk",root.getCanonicalFile());boolean ok=false;URL url=new URL(a.url);
  try{for(int hops=0;hops<=3;hops++){HttpURLConnection c=connect(url,false);
    try{int code=c.getResponseCode();if(code==301||code==302||code==303||code==307||code==308){String loc=c.getHeaderField("Location");if(loc==null)throw new IOException("redirect");URI next=url.toURI().resolve(loc);if(!UpdatePolicy.redirect(next))throw new SecurityException("redirect blocked");url=next.toURL();continue;}
     if(code!=200)throw new IOException("download status "+code);long total=0;try(InputStream in=c.getInputStream();FileOutputStream o=new FileOutputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(!idle.allowed())throw new IOException("TV busy");total+=n;if(total>a.size||total>UpdatePolicy.MAX_APK)throw new IOException("length");o.write(b,0,n);}o.getFD().sync();}
     if(!idle.allowed()||total!=a.size||!a.digest.equals("sha256:"+hash(f)))throw new SecurityException("asset digest");ok=true;return f;
    }finally{c.disconnect();}
   }throw new IOException("redirect limit");}finally{if(!ok)f.delete();}
 }
}
