package ru.gosha.akvilontv;
import android.content.Context;import android.content.SharedPreferences;
/** Durable local maintenance latch. No network action, no credentials or guard mutation. */
final class UpgradeHold {
 private static SharedPreferences prefs(Context c){return c.getSharedPreferences("upgrade_hold_v1",Context.MODE_PRIVATE);}
 private static int version(Context c){try{return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionCode;}catch(Exception e){return -1;}}
 static boolean held(Context c){SharedPreferences p=prefs(c);if(!p.getBoolean("held",false))return false;
  int now=version(c),from=p.getInt("from_version",-1);if(now==p.getInt("target_version",-1)&&now>from&&from>0&&p.getBoolean("ready",false)){return !p.edit().clear().commit();}return true;}
 static boolean begin(Context c){int v=version(c);return beginTarget(c,v+1);}
 static boolean beginTarget(Context c,int target){int v=version(c);return v>0&&target>v&&prefs(c).edit().clear().putBoolean("held",true).putBoolean("ready",false).putInt("from_version",v).putInt("target_version",target).putLong("started_ms",System.currentTimeMillis()).commit();}
 static boolean isReady(Context c){return prefs(c).getBoolean("held",false)&&prefs(c).getBoolean("ready",false);}
 static boolean ready(Context c){SharedPreferences p=prefs(c);if(!p.getBoolean("held",false))return false;SharedPreferences.Editor e=p.edit().putBoolean("ready",true).putLong("ready_ms",System.currentTimeMillis());for(String slot:new String[]{"base","camera1","camera2","camera3","camera4"}){SharedPreferences g=ProfileStore.guardFor(c,slot);e.putBoolean(slot+"_pending",g.getBoolean("pending",false)).putLong(slot+"_pending_since_ms",g.getLong("pending_since_ms",0));}return e.commit();}
 static void cancel(Context c){prefs(c).edit().clear().commit();}
}
