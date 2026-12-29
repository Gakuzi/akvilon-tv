package ru.gosha.update;
import java.util.*;
/** Adapter receives strictly parsed GitHub release metadata; all signature checks happen before offer. */
public final class AssetSelection {
 public static final class Asset {public final String name,url,digest,state;public final long size;public Asset(String n,String u,String d,String s,long z){name=n;url=u;digest=d;state=s;size=z;}}
 public static Asset requireAsset(ReleaseContract.Manifest m,List<Asset> all,String name){
  if(all==null||all.size()>100)throw new SecurityException("asset list bound");Asset result=null;
  for(Asset a:all){if(a==null||!name.equals(a.name))continue;if(result!=null)throw new SecurityException("duplicate asset");result=a;}
  long max=name.equals(m.asset)?ReleaseContract.MAX_APK:name.equals("release.manifest")?4096:1024;
  if(result==null||!"uploaded".equals(result.state)||result.size<=0||result.size>max||!ReleaseContract.assetUrl(m,name).equals(result.url)||result.digest==null||!result.digest.matches("sha256:[a-f0-9]{64}"))throw new SecurityException("invalid release asset");
  if(name.equals(m.asset)&&(!result.digest.equals("sha256:"+m.sha256)||result.size!=m.size))throw new SecurityException("GitHub digest contradicts signed manifest");return result;
 }
 public static void verifyMetadataAsset(Asset a,byte[] body)throws Exception{if(body==null||body.length!=a.size||!a.digest.equals("sha256:"+ReleaseContract.sha(body)))throw new SecurityException("metadata download mismatch");}
 public static ReleaseContract.Manifest highest(List<ReleaseContract.Manifest> verified){
  if(verified==null||verified.size()>100)throw new SecurityException("release window bound");Set<Long> codes=new HashSet<>();ReleaseContract.Manifest best=null;for(ReleaseContract.Manifest m:verified){if(!codes.add(m.versionCode))throw new SecurityException("duplicate version code");if(best==null||m.versionCode>best.versionCode)best=m;}return best;
 }
}
