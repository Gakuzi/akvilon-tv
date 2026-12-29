package ru.gosha.akvilontv.update;
import android.app.*;import android.content.*;import android.content.pm.*;import android.os.Build;import java.io.*;import java.security.*;
public final class AndroidUpdate {
 public interface IdleGate { boolean foregroundAndIdle(); }
 private final Context app;private final IdleGate gate;
 public AndroidUpdate(Context c,IdleGate g){app=c.getApplicationContext();gate=g;}
 static int signatureFlags(){return Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;}
 static String signer(PackageInfo p)throws Exception {
  if(p==null)return "";android.content.pm.Signature[] sig=Build.VERSION.SDK_INT>=28?(p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()):p.signatures;
  return sig==null||sig.length!=1?"":GithubUpdates.hex(MessageDigest.getInstance("SHA-256").digest(sig[0].toByteArray()));
 }
 static long code(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}
 public boolean eligible()throws Exception {PackageInfo p=app.getPackageManager().getPackageInfo(app.getPackageName(),signatureFlags());return UpdatePolicy.installed(p.packageName,signer(p));}
 public long archiveVersion(File apk){PackageInfo p=app.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(),0);return p==null?-1:code(p);}
 public boolean verify(File apk,GithubUpdates.Candidate a)throws Exception {
  PackageManager pm=app.getPackageManager();PackageInfo installed=pm.getPackageInfo(app.getPackageName(),signatureFlags());PackageInfo next=pm.getPackageArchiveInfo(apk.getAbsolutePath(),signatureFlags());
  return UpdatePolicy.installed(installed.packageName,signer(installed))&&next!=null&&UpdatePolicy.archive(next.packageName,signer(next),code(installed),code(next),a.digest,GithubUpdates.hash(apk));
 }
 // Explicit user action only; caller must use real activity/stream/call maintenance gate.
 public int stageAndCommit(File apk,GithubUpdates.Candidate a,boolean enabled,boolean userPressed,boolean foreground)throws Exception {
  if(!UpdatePolicy.install(enabled,userPressed,foreground,gate.foregroundAndIdle())||!verify(apk,a))throw new SecurityException("not eligible / busy");
  if(Build.VERSION.SDK_INT>=26&&!app.getPackageManager().canRequestPackageInstalls())throw new SecurityException("installation permission must be granted by user");
  PackageInstaller installer=app.getPackageManager().getPackageInstaller();PackageInstaller.SessionParams p=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);p.setAppPackageName(UpdatePolicy.PACKAGE);p.setSize(apk.length());
  if(Build.VERSION.SDK_INT>=31)p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
  int id=installer.createSession(p);boolean committed=false;
  if(!app.getSharedPreferences("github_update_session",Context.MODE_PRIVATE).edit().putInt("id",id).commit()){installer.abandonSession(id);throw new IOException("session journal");}
  UpdateResultReceiver.start(id);
  try(PackageInstaller.Session s=installer.openSession(id);InputStream in=new FileInputStream(apk);OutputStream out=s.openWrite("base.apk",0,apk.length())){
   byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);s.fsync(out);out.close();
   if(!gate.foregroundAndIdle()||!verify(apk,a))throw new SecurityException("busy or changed");
   Intent callback=new Intent(app,UpdateResultReceiver.class).setAction("ru.gosha.akvilontv.UPDATE_RESULT").putExtra("expected_session",id);
   int flags=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0);
   s.commit(PendingIntent.getBroadcast(app,id,callback,flags).getIntentSender());committed=true;return id;
  }finally{if(!committed){try{installer.abandonSession(id);}catch(Exception ignored){}app.getSharedPreferences("github_update_session",Context.MODE_PRIVATE).edit().clear().commit();}}
 }
}
