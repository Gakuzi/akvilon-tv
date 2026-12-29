package ru.gosha.akvilontv.update;
import java.io.*;import java.net.*;import java.security.*;import java.util.*;import org.json.*;
public final class GithubUpdates {
 public interface Idle { boolean allowed(); }
 public static final String API="https://api.github.com/repos/Gakuzi/akvilon-tv/releases";
 public static final class Candidate {
  public final String tag,name,url,digest; public final long size;
  Candidate(String t,String n,String u,String d,long z){tag=t;name=n;url=u;digest=d;size=z;}
 }
 static HttpURLConnection connect(URL url,boolean json) throws IOException {
  HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestProperty("User-Agent","Akvilon-TV-updater");c.setRequestProperty("Accept",json?"application/vnd.github+json":"application/octet-stream");if(json)c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");return c;
 }
 static byte[] readLimit(InputStream in,int max)throws IOException {ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(o.size()+n>max)throw new IOException("response limit");o.write(b,0,n);}return o.toByteArray();}
 public static List<Candidate> check(boolean beta)throws Exception {
  // Stable uses the GitHub-published stable selection; beta sees only strict approved release tags.
  HttpURLConnection c=connect(new URL(API+(beta?"?per_page=30":"/latest")),true);
  try{int status=c.getResponseCode();if(status==404)return Collections.emptyList();if(status!=200)throw new IOException("GitHub status "+status);
   String json;try(InputStream in=c.getInputStream()){json=new String(readLimit(in,2*1024*1024),"UTF-8");}
   JSONArray releases=beta?new JSONArray(json):new JSONArray().put(new JSONObject(json));return select(releases,beta);
  }finally{c.disconnect();}
 }
 public static List<Candidate> select(JSONArray releases,boolean beta)throws JSONException {
  List<Candidate> out=new ArrayList<>();
  for(int i=0;i<releases.length();i++){JSONObject r=releases.getJSONObject(i);String tag=r.optString("tag_name","");if(!r.has("draft")||!r.has("prerelease")||!UpdatePolicy.approved(beta,r.getBoolean("draft"),r.getBoolean("prerelease"),tag))continue;
   JSONArray assets=r.optJSONArray("assets");if(assets==null)continue; Candidate found=null;boolean ambiguous=false;
   for(int a=0;a<assets.length();a++){JSONObject j=assets.getJSONObject(a);String name=j.optString("name",""),url=j.optString("browser_download_url",""),digest=j.optString("digest","");long size=j.optLong("size",-1);
    if(!"uploaded".equals(j.optString("state"))||!UpdatePolicy.asset(tag,name,url,digest,size))continue;
    if(found!=null){ambiguous=true;break;}found=new Candidate(tag,name,url,digest,size);}
   if(found!=null&&!ambiguous)out.add(found);
  }return Collections.unmodifiableList(out);
 }
 public static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
 public static String hash(File f)throws Exception {MessageDigest d=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}return hex(d.digest());}
 public static File download(Candidate a,File privateCache,Idle idle)throws Exception {
  if(!UpdatePolicy.asset(a.tag,a.name,a.url,a.digest,a.size))throw new SecurityException("asset policy");
  File f=File.createTempFile("akvilon-update-",".apk",privateCache);boolean ok=false;URL url=new URL(a.url);
  try{for(int hops=0;hops<=3;hops++){HttpURLConnection c=connect(url,false);
    try{int code=c.getResponseCode();if(code==301||code==302||code==303||code==307||code==308){String loc=c.getHeaderField("Location");if(loc==null)throw new IOException("redirect");URI next=url.toURI().resolve(loc);if(!UpdatePolicy.redirect(next))throw new SecurityException("redirect blocked");url=next.toURL();continue;}
     if(code!=200)throw new IOException("download status "+code);long total=0;try(InputStream in=c.getInputStream();FileOutputStream o=new FileOutputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){if(!idle.allowed())throw new IOException("TV busy");total+=n;if(total>a.size||total>UpdatePolicy.MAX_APK)throw new IOException("length");o.write(b,0,n);}o.getFD().sync();}
     if(!idle.allowed()||total!=a.size||!a.digest.equals("sha256:"+hash(f)))throw new SecurityException("asset digest");ok=true;return f;
    }finally{c.disconnect();}
   }throw new IOException("redirect limit");}finally{if(!ok)f.delete();}
 }
}
