package ru.gosha.update;
import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import java.security.cert.*;
import java.util.*;
/** Android 11+ adapter; existing application-specific idle/installer controller remains in charge. */
@android.annotation.TargetApi(28)
public final class AndroidReleaseVerifier {
 private final Context app;private final String repo;
 public AndroidReleaseVerifier(Context context,String expectedRepo){app=context.getApplicationContext();repo=expectedRepo;}
 private static X509Certificate exactOneSigner(PackageInfo p)throws Exception{
  if(p==null||p.signingInfo==null)throw new SecurityException("missing signature");android.content.pm.Signature[] signatures=p.signingInfo.getApkContentsSigners();
  if(signatures==null||signatures.length!=1)throw new SecurityException("ambiguous signers");return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(signatures[0].toByteArray()));
 }
 public ReleaseContract.Manifest verifyManifest(byte[] bytes,byte[] signature,String channel,boolean optIn,boolean verifiedPrivateFeed)throws Exception{
  PackageInfo current=app.getPackageManager().getPackageInfo(app.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);X509Certificate c=exactOneSigner(current);
  return ReleaseContract.verify(bytes,signature,c,ReleaseContract.certificateFingerprint(c),repo,app.getPackageName(),current.getLongVersionCode(),channel,optIn,verifiedPrivateFeed,Build.VERSION.SDK_INT,Arrays.asList(Build.SUPPORTED_ABIS));
 }
 public void verifyStaged(File apk,File dedicatedPrivateRoot,byte[] bytes,byte[] signature,String channel,boolean optIn,boolean verifiedPrivateFeed)throws Exception {
  File root=dedicatedPrivateRoot.getCanonicalFile();File files=app.getFilesDir().getCanonicalFile(),cache=app.getCacheDir().getCanonicalFile();
  if(!(root.getCanonicalPath().startsWith(files.getCanonicalPath()+File.separator)||root.getCanonicalPath().startsWith(cache.getCanonicalPath()+File.separator)))throw new SecurityException("dedicated app-private root required");
  // Re-run manifest binding at install time, in case package/channel/device state changed.
  ReleaseContract.Manifest m=verifyManifest(bytes,signature,channel,optIn,verifiedPrivateFeed);ReleaseContract.verifyFile(apk,m,root);
  PackageManager pm=app.getPackageManager();PackageInfo current=pm.getPackageInfo(app.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES),next=pm.getPackageArchiveInfo(apk.getCanonicalPath(),PackageManager.GET_SIGNING_CERTIFICATES);
  if(next==null||next.applicationInfo==null)throw new SecurityException("invalid APK");
  ReleaseContract.verifyArchiveIdentity(m,next.packageName,next.getLongVersionCode(),next.versionName,next.applicationInfo.minSdkVersion,ReleaseContract.certificateFingerprint(exactOneSigner(current)),ReleaseContract.certificateFingerprint(exactOneSigner(next)));
 }
}
