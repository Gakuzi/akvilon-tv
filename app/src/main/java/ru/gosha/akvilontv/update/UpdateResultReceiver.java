package ru.gosha.akvilontv.update;
import android.app.Activity;import android.content.*;import android.content.pm.PackageInstaller;
public final class UpdateResultReceiver extends BroadcastReceiver {
 private static Intent confirmation;private static int session=-1;private static int status=Integer.MIN_VALUE;
 static synchronized void start(int id){session=id;status=Integer.MIN_VALUE;confirmation=null;}
 @Override public synchronized void onReceive(Context c,Intent i){
  if(!"ru.gosha.akvilontv.UPDATE_RESULT".equals(i.getAction()))return;
  int id=i.getIntExtra("expected_session",-1);if(id<0||id!=i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-2))return;
  synchronized(UpdateResultReceiver.class){status=i.getIntExtra(PackageInstaller.EXTRA_STATUS,Integer.MIN_VALUE);session=id;if(status!=PackageInstaller.STATUS_PENDING_USER_ACTION)c.getSharedPreferences("github_update_session",Context.MODE_PRIVATE).edit().clear().commit();confirmation=status==PackageInstaller.STATUS_PENDING_USER_ACTION?(Intent)i.getParcelableExtra(Intent.EXTRA_INTENT):null;}
 }
 public static synchronized int lastStatus(){return status;}
 public static synchronized boolean pending(){return confirmation!=null;}
 public static synchronized void abandonRecorded(Context c){int id=c.getSharedPreferences("github_update_session",Context.MODE_PRIVATE).getInt("id",-1);if(id>=0){try{c.getPackageManager().getPackageInstaller().abandonSession(id);}catch(Exception ignored){}c.getSharedPreferences("github_update_session",Context.MODE_PRIVATE).edit().clear().commit();}}
 // Never launch the installer UI in the background. The active TV UI must expose a button.
 public static synchronized boolean confirm(Activity a,AndroidUpdate.IdleGate gate,boolean userPressed){
  if(!userPressed||confirmation==null||!gate.foregroundAndIdle()||a.isFinishing())return false;
  Intent i=confirmation;confirmation=null;a.startActivity(i);return true;
 }
 public static synchronized void abandon(Context c){if(session>=0)try{c.getPackageManager().getPackageInstaller().abandonSession(session);}catch(Exception ignored){}confirmation=null;session=-1;status=Integer.MIN_VALUE;abandonRecorded(c);}
}
