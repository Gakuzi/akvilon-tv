package ru.gosha.update;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.*;
import java.net.URI;
/** Common pure-Java contract. No network credentials, no Android side effects. */
public final class ReleaseContract {
 public static final long MAX_APK=128L*1024*1024,MAX_CODE=2100000000L;
 static final String[] KEYS={"repo","package","versionCode","channel","versionName","minSdk","abi","signer","size","sha256","tag","asset"};
 static final Set<String> ABIS=new TreeSet<>(Arrays.asList("arm64-v8a","armeabi-v7a","x86","x86_64","riscv64"));
 static void require(boolean valid,String error){if(!valid)throw new SecurityException(error);}
 public static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();}
 public static String sha(byte[] b)throws Exception{return hex(MessageDigest.getInstance("SHA-256").digest(b));}
 public static String certificateFingerprint(X509Certificate c)throws Exception{return sha(c.getEncoded());}
 static long number(String s,long max){require(s.matches("[1-9][0-9]{0,9}"),"numeric field");long x=Long.parseLong(s);require(x<=max,"numeric bound");return x;}
 public static String sigAlgorithm(X509Certificate c){String alg=c.getPublicKey().getAlgorithm();require("RSA".equals(alg)||"EC".equals(alg),"unsupported signer");return "RSA".equals(alg)?"SHA256withRSA":"SHA256withECDSA";}
 static String tagPattern(String channel){String base="v(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})";require(Arrays.asList("stable","beta","dev").contains(channel),"channel");return "stable".equals(channel)?base:base+"-"+channel+"\\.[1-9][0-9]{0,5}";}
 public static final class Manifest {
  public final String repo,pkg,channel,versionName,abi,signer,sha256,tag,asset;
  public final long versionCode,size;public final int minSdk;
  private Manifest(String[] a){repo=a[0];pkg=a[1];versionCode=number(a[2],MAX_CODE);channel=a[3];versionName=a[4];minSdk=(int)number(a[5],1000);abi=a[6];signer=a[7];size=number(a[8],MAX_APK);sha256=a[9];tag=a[10];asset=a[11];}
 }
 public static Manifest parse(byte[] raw){
  require(raw!=null&&raw.length>0&&raw.length<=4096,"manifest bound");for(byte b:raw)require(b==10||(b>=32&&b<=126),"non canonical byte");
  String[] lines=new String(raw,StandardCharsets.US_ASCII).split("\n",-1);require(lines.length==KEYS.length+2&&lines[0].equals("gosha-release-v2")&&lines[lines.length-1].isEmpty(),"manifest format");
  String[] fields=new String[KEYS.length];for(int i=0;i<KEYS.length;i++){String p=KEYS[i]+"=";require(lines[i+1].startsWith(p),"field order");fields[i]=lines[i+1].substring(p.length());}
  Manifest m=new Manifest(fields);require(m.repo.matches("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9._-]{1,100}")&&m.pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")&&m.pkg.length()<=200,"identity");
  require(m.tag.matches(tagPattern(m.channel))&&m.versionName.equals(m.tag.substring(1)),"tag/version");
  require(m.signer.matches("[a-f0-9]{64}")&&m.sha256.matches("[a-f0-9]{64}")&&m.asset.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,119}\\.apk"),"asset fields");
  if(!"any".equals(m.abi)){String[] values=m.abi.split(",",-1);TreeSet<String> set=new TreeSet<>(Arrays.asList(values));require(set.size()==values.length&&ABIS.containsAll(set)&&String.join(",",set).equals(m.abi),"ABI canonical");}
  return m;
 }
 public static Manifest verifyIdentity(byte[] raw,byte[] signature,X509Certificate cert,String installedSigner,String expectedRepo,String expectedPkg,String selectedChannel,boolean optedIn,boolean authorizedPrivateFeed,int sdk,Collection<String> supportedAbis)throws Exception {
  require(raw!=null&&raw.length>0&&raw.length<=4096,"manifest bound");
  require(cert!=null&&signature!=null&&signature.length>0&&signature.length<=1024&&installedSigner!=null&&installedSigner.matches("[a-f0-9]{64}"),"missing signer");
  require(certificateFingerprint(cert).equals(installedSigner),"certificate not installed signer");
  Signature v=Signature.getInstance(sigAlgorithm(cert));v.initVerify(cert);v.update(raw);try{require(v.verify(signature),"invalid signature");}catch(SignatureException malformed){throw new SecurityException("invalid signature");}
  Manifest m=parse(raw);require(m.signer.equals(installedSigner)&&m.repo.equals(expectedRepo)&&m.pkg.equals(expectedPkg),"app identity");
  require(m.channel.equals(selectedChannel)&&("stable".equals(selectedChannel)||optedIn)&&("stable".equals(selectedChannel)||authorizedPrivateFeed),"channel denied");
  require(m.minSdk<=sdk&&supportedAbis!=null&&("any".equals(m.abi)||!Collections.disjoint(Arrays.asList(m.abi.split(",")),supportedAbis)),"incompatible device");return m;
 }
 public static Manifest verify(byte[] raw,byte[] signature,X509Certificate cert,String installedSigner,String expectedRepo,String expectedPkg,long installedCode,String selectedChannel,boolean optedIn,boolean authorizedPrivateFeed,int sdk,Collection<String> supportedAbis)throws Exception {Manifest m=verifyIdentity(raw,signature,cert,installedSigner,expectedRepo,expectedPkg,selectedChannel,optedIn,authorizedPrivateFeed,sdk,supportedAbis);require(installedCode>0&&m.versionCode>installedCode,"no update/downgrade");return m;}
 public static boolean approvedRelease(Manifest m,String tag,boolean draft,boolean prerelease,boolean published,boolean privateFeed){return !draft&&published&&m.tag.equals(tag)&&prerelease!=m.channel.equals("stable")&&(m.channel.equals("stable")||privateFeed);}
 public static String assetUrl(Manifest m,String name){require(name.equals(m.asset)||name.equals("release.manifest")||name.equals("release.manifest.sig"),"asset denied");return "https://github.com/"+m.repo+"/releases/download/"+m.tag+"/"+name;}
 public static boolean safeAssetRedirect(URI uri){return uri!=null&&"https".equals(uri.getScheme())&&uri.getUserInfo()==null&&(uri.getPort()==-1||uri.getPort()==443)&&uri.getFragment()==null&&(uri.getHost()!=null&&(uri.getHost().equals("release-assets.githubusercontent.com")||uri.getHost().equals("objects.githubusercontent.com")));}
 public static void verifyFile(File apk,Manifest m,File privateRoot)throws Exception {
  require(apk!=null&&privateRoot!=null&&apk.isFile()&&apk.getAbsoluteFile().equals(apk.getCanonicalFile())&&apk.getCanonicalPath().startsWith(privateRoot.getCanonicalPath()+File.separator),"not private file");
  require(apk.length()==m.size,"size mismatch");MessageDigest d=MessageDigest.getInstance("SHA-256");long n=0;try(InputStream in=new FileInputStream(apk)){byte[] b=new byte[32768];for(int read;(read=in.read(b))!=-1;){n+=read;require(n<=m.size,"size mismatch");d.update(b,0,read);}}require(n==m.size&&MessageDigest.isEqual(d.digest(),unhex(m.sha256)),"digest mismatch");
  require(actualAbi(apk).equals(m.abi),"ABI mismatch");
 }
 static byte[] unhex(String s){byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16);return b;}
 public static String actualAbi(File apk)throws Exception{
  TreeSet<String> nativeAbis=new TreeSet<>();HashSet<String> names=new HashSet<>();try(ZipFile zip=new ZipFile(apk)){require(zip.size()<=100000,"ZIP entry limit");Enumeration<? extends ZipEntry> es=zip.entries();while(es.hasMoreElements()){ZipEntry e=es.nextElement();String name=e.getName();require(names.add(name),"duplicate ZIP name");if(e.isDirectory()||!name.startsWith("lib/"))continue;String[] parts=name.split("/",-1);require(parts.length==3&&ABIS.contains(parts[1])&&parts[2].matches("[A-Za-z0-9._+-]+\\.so"),"unexpected native entry");nativeAbis.add(parts[1]);}}return nativeAbis.isEmpty()?"any":String.join(",",nativeAbis);
 }
 public static boolean canInstall(boolean explicitUserAction,boolean foreground,boolean idle,boolean unknownSourcesAuthorized,boolean verified){return explicitUserAction&&foreground&&idle&&unknownSourcesAuthorized&&verified;}
 /** Platform adapter must supply exact archive metadata, not client/network guesses. */
 public static void verifyArchiveIdentity(Manifest m,String pkg,long versionCode,String versionName,int minSdk,String currentSigner,String archiveSigner){require(m.pkg.equals(pkg)&&m.versionCode==versionCode&&m.versionName.equals(versionName)&&m.minSdk==minSdk&&m.signer.equals(currentSigner)&&m.signer.equals(archiveSigner),"APK metadata mismatch");}
}
