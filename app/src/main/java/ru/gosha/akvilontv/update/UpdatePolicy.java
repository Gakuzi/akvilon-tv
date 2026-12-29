package ru.gosha.akvilontv.update;
import java.net.URI;
import java.util.Objects;
import java.util.regex.Pattern;
public final class UpdatePolicy {
 public static final boolean PUBLIC_STABLE_FEED=true;
 public static final String PACKAGE="ru.gosha.akvilontv.test";
 public static final String SIGNER="c219254eb24ad36de9ecabd38e8be226ad698e6195156b8103c88d60cf59356b";
 public static final long MAX_APK=64L*1024*1024;
 static final Pattern STABLE=Pattern.compile("v[0-9]+\\.[0-9]+\\.[0-9]+"), BETA=Pattern.compile("v[0-9]+\\.[0-9]+\\.[0-9]+-beta\\.[1-9][0-9]*");
 public static boolean approved(boolean beta, boolean draft, boolean pre, String tag) {
  return !draft && tag!=null && (beta?pre&&BETA.matcher(tag).matches():!pre&&STABLE.matcher(tag).matches());
 }
 public static boolean asset(String tag, String name, String url, String digest,long length) {
  return tag!=null && name!=null && name.matches("[A-Za-z0-9._-]+\\.apk") && digest!=null && digest.matches("sha256:[0-9a-f]{64}") && length>0 && length<=MAX_APK && ("https://github.com/Gakuzi/akvilon-tv/releases/download/"+tag+"/"+name).equals(url);
 }
 public static boolean redirect(URI uri) {
  if(uri==null||!"https".equals(uri.getScheme())||uri.getUserInfo()!=null||(uri.getPort()!=-1&&uri.getPort()!=443)||uri.getFragment()!=null)return false;
  String host=uri.getHost();
  return "release-assets.githubusercontent.com".equals(host)||"objects.githubusercontent.com".equals(host);
 }
 public static boolean installed(String pkg,String signer){return PACKAGE.equals(pkg)&&SIGNER.equals(signer);}
 public static boolean archive(String pkg,String signer,long current,long next,String expectedDigest,String calculatedDigest) {
  return installed(pkg,signer)&&current>=0&&next>current&&expectedDigest!=null&&expectedDigest.matches("sha256:[a-f0-9]{64}")&&Objects.equals(expectedDigest,"sha256:"+calculatedDigest);
 }
 public static boolean install(boolean enabled,boolean userAction,boolean foreground,boolean idle){return enabled&&userAction&&foreground&&idle;}
}
