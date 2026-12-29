package ru.gosha.update;
import android.app.*;import android.app.job.*;import android.content.*;import android.content.pm.*;import android.hardware.display.DisplayManager;import android.net.*;import android.os.*;import android.view.Display;import java.util.concurrent.*;
/** Metadata-only notices. No wake lock, alarm, download, install, automatic launch, or credential storage. */
@android.annotation.TargetApi(28)
public final class UpdateNoticeCoordinator {
 public static final String ACTION_OPEN_UPDATES="ru.gosha.update.action.OPEN_UPDATES";
 private static final String PREF="update_notice_v1",CHANNEL="app_update_notices_v1";
 private static final int NOTICE_ID=0x47555031, JOB_ID=0x47555032;
 private static final ExecutorService EXEC=Executors.newSingleThreadExecutor();private static boolean inFlight;
 public interface Guard{boolean allowed();}
 public interface Probe{
  /** Persisted settings, safe in app-created JobService without Activity. */
  String channel();boolean automatic();boolean entitled(String channel);boolean metadataAllowed();
  /** Implementations may fetch metadata ONLY; check guard before/after each bounded network operation. null=verified no newer release. */
  Offer lookup(String channel,Guard guard)throws Exception;
 }
 public interface Finished{void done();}
 public static final class Offer {
  private final byte[] raw,signature;private final String tag;private final boolean privateFeed,draft,prerelease,published;
  private Offer(byte[] b,byte[] s,String t,boolean p,boolean d,boolean pre,boolean pub){if(b==null||b.length>4096||s==null||s.length>1024)throw new IllegalArgumentException("manifest bound");raw=b.clone();signature=s.clone();tag=t;privateFeed=p;draft=d;prerelease=pre;published=pub;}
  /** Caller passes exact GitHub release flags from already fetched, verified metadata, not defaults. */
  public static Offer publicStable(byte[] raw,byte[] sig,String tag,boolean draft,boolean prerelease,boolean published){return new Offer(raw,sig,tag,false,draft,prerelease,published);}
  /** AuthorizedFeed is scoped to the current device and requested channel; do not construct from arbitrary bytes. */
  public static Offer privateCandidate(AuthorizedFeed.Result r){if(r==null||r.state!=AuthorizedFeed.State.CANDIDATE||r.manifest==null)throw new IllegalArgumentException("not an authorized candidate");return new Offer(r.manifestBytes(),r.signatureBytes(),r.manifest.tag,true,false,!"stable".equals(r.manifest.channel),true);}
 }
 public static final class Config {
  final Context app;final String repo;final Class<? extends Activity> activity;final Class<? extends JobService> service;final int smallIcon;final Probe probe;final long maxApk;
  public Config(Context c,String repo,Class<? extends Activity> a,Class<? extends JobService> j,int icon,long maxApk,Probe p){if(c==null||repo==null||a==null||j==null||icon==0||p==null||maxApk<=0||maxApk>ReleaseContract.MAX_APK)throw new IllegalArgumentException("notice config");app=c.getApplicationContext();this.repo=repo;activity=a;service=j;smallIcon=icon;probe=p;this.maxApk=maxApk;}
 }
 public static final class Cancel{private volatile boolean cancelled;public void cancel(){cancelled=true;}boolean active(){return !cancelled;}}
 private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
 public static boolean screenOn(Context c){try{PowerManager p=(PowerManager)c.getSystemService(Context.POWER_SERVICE);DisplayManager dm=(DisplayManager)c.getSystemService(Context.DISPLAY_SERVICE);Display d=dm==null?null:dm.getDisplay(Display.DEFAULT_DISPLAY);return p!=null&&p.isInteractive()&&d!=null&&d.getState()==Display.STATE_ON;}catch(Exception e){return false;}}
 private static boolean online(Context c){try{ConnectivityManager m=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);Network n=m==null?null:m.getActiveNetwork();NetworkCapabilities x=n==null?null:m.getNetworkCapabilities(n);return x!=null&&x.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&x.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);}catch(Exception e){return false;}}
 private static long installed(Context c){try{PackageInfo p=c.getPackageManager().getPackageInfo(c.getPackageName(),0);return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}catch(Exception e){return -1;}}
 /** Register after actual app opening; never persistent through reboot; Android may delay or skip jobs. */
 public static void onEntry(Config c){schedule(c);refreshBadge(c);start(c,NoticePolicy.Trigger.ENTRY,new Cancel(),()->{});}
 public static void schedule(Config c){JobScheduler s=(JobScheduler)c.app.getSystemService(Context.JOB_SCHEDULER_SERVICE);if(s==null)return;boolean automatic;try{automatic=c.probe.automatic();}catch(Exception e){return;}if(!automatic){s.cancel(JOB_ID);clearActive(c.app);return;}if(!screenOn(c.app)||Build.VERSION.SDK_INT<28)return;try{for(JobInfo j:s.getAllPendingJobs())if(j.getId()==JOB_ID&&j.getService().equals(new ComponentName(c.app,c.service)))return;s.schedule(new JobInfo.Builder(JOB_ID,new ComponentName(c.app,c.service)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(NoticePolicy.PERIODIC_MS).setPersisted(false).build());}catch(Exception ignored){/* no claim scheduling succeeded */}}
 /** Explicit channel change/reset. Do not retain actionable stale candidate or re-notify the same release. */
 public static synchronized boolean busy(){return inFlight;}
 public static void channelChanged(Config c){clearActive(c.app);schedule(c);}
 public static void refreshBadge(Config c){if(!hasBadge(c))clearActive(c.app);}
 public static boolean hasBadge(Config c){try{SharedPreferences p=prefs(c.app);String ch=c.probe.channel();return c.probe.automatic()&&c.probe.entitled(ch)&&NoticePolicy.visible(ch,p.getString("active_channel",""),installed(c.app),p.getLong("active_code",0),System.currentTimeMillis(),p.getLong("active_verified",0));}catch(Exception e){return false;}}
 public static String badgeVersion(Config c){return hasBadge(c)?prefs(c.app).getString("active_name",""):"";}
 static void clearActive(Context app){prefs(app).edit().remove("active_channel").remove("active_code").remove("active_name").remove("active_verified").apply();NotificationManager n=(NotificationManager)app.getSystemService(Context.NOTIFICATION_SERVICE);if(n!=null)n.cancel(NOTICE_ID);}
 private static boolean guard(Config c,String selected,Cancel cancel,NoticePolicy.Trigger trigger){try{return Build.VERSION.SDK_INT>=28&&cancel.active()&&screenOn(c.app)&&online(c.app)&&selected!=null&&selected.equals(c.probe.channel())&&(trigger==NoticePolicy.Trigger.USER||c.probe.automatic())&&c.probe.entitled(selected)&&c.probe.metadataAllowed();}catch(Exception e){return false;}}
 public static boolean start(Config c,NoticePolicy.Trigger trigger,Cancel cancel,Finished done){if(c==null||cancel==null||done==null||trigger==null)return false;String selected;try{selected=c.probe.channel();}catch(Exception bad){return false;}if(!NoticePolicy.channel(selected)||!guard(c,selected,cancel,trigger))return false;SharedPreferences p=prefs(c.app);long now=SystemClock.elapsedRealtime();synchronized(UpdateNoticeCoordinator.class){if(inFlight||!NoticePolicy.due(trigger,now,p.getLong("attempt_"+selected,0),p.getBoolean("failure_"+selected,false)))return false;inFlight=true;p.edit().putLong("attempt_"+selected,now).apply();}
  EXEC.execute(()->{try{if(!guard(c,selected,cancel,trigger))return;Offer offer=c.probe.lookup(selected,()->guard(c,selected,cancel,trigger));if(!guard(c,selected,cancel,trigger))return;if(offer==null){clearActive(c.app);p.edit().putBoolean("failure_"+selected,false).apply();return;}
   ReleaseContract.Manifest m=new AndroidReleaseVerifier(c.app,c.repo).verifyManifest(offer.raw,offer.signature,selected,!"stable".equals(selected),offer.privateFeed);if(!ReleaseContract.approvedRelease(m,offer.tag,offer.draft,offer.prerelease,offer.published,offer.privateFeed)||m.size>c.maxApk)throw new SecurityException("unapproved release");if(!guard(c,selected,cancel,trigger))return;
   if(!NoticePolicy.consistent(m.versionCode,m.sha256,p.getLong("seen_code_"+selected,0),p.getString("seen_digest_"+selected,"")))throw new SecurityException("release rollback/equivocation");p.edit().putLong("seen_code_"+selected,m.versionCode).putString("seen_digest_"+selected,m.sha256).putString("active_channel",m.channel).putLong("active_code",m.versionCode).putString("active_name",m.versionName).putLong("active_verified",System.currentTimeMillis()).putBoolean("failure_"+selected,false).apply();
   if(guard(c,selected,cancel,trigger)&&NoticePolicy.shouldNotify(m.versionCode,p.getLong("notified_code_"+selected,0),hasBadge(c),notificationsAllowed(c.app))){if(post(c,m))p.edit().putLong("notified_code_"+selected,m.versionCode).apply();}
  }catch(Exception e){if(selected.equals(c.probe.channel())){clearActive(c.app);p.edit().putBoolean("failure_"+selected,true).apply();}}finally{synchronized(UpdateNoticeCoordinator.class){inFlight=false;}done.done();}});return true;
 }
 private static boolean notificationsAllowed(Context c){NotificationManager n=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);if(n==null||!n.areNotificationsEnabled())return false;if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED)return false;if(Build.VERSION.SDK_INT>=26){NotificationChannel channel=n.getNotificationChannel(CHANNEL);if(channel!=null&&channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;}return true;}
 private static boolean post(Config c,ReleaseContract.Manifest m){try{if(!screenOn(c.app)||!m.channel.equals(c.probe.channel())||!c.probe.entitled(m.channel)||!notificationsAllowed(c.app))return false;NotificationManager n=(NotificationManager)c.app.getSystemService(Context.NOTIFICATION_SERVICE);if(n==null)return false;if(Build.VERSION.SDK_INT>=26){NotificationChannel ch=new NotificationChannel(CHANNEL,"Обновления приложения",NotificationManager.IMPORTANCE_LOW);ch.setDescription("Доступна проверенная новая версия");ch.setSound(null,null);ch.enableVibration(false);ch.enableLights(false);ch.setShowBadge(true);n.createNotificationChannel(ch);if(!notificationsAllowed(c.app))return false;}
  Intent intent=new Intent(c.app,c.activity).setAction(ACTION_OPEN_UPDATES).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);PendingIntent open=PendingIntent.getActivity(c.app,NOTICE_ID,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(c.app,CHANNEL):new Notification.Builder(c.app);b.setSmallIcon(c.smallIcon).setContentTitle("Доступно обновление").setContentText("Версия "+m.versionName+" · открыть обновления").setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).setPriority(Notification.PRIORITY_LOW).setDefaults(0).setSound(null).setVibrate(null).setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_STATUS);if(Build.VERSION.SDK_INT>=26)b.setBadgeIconType(Notification.BADGE_ICON_SMALL);n.notify(NOTICE_ID,b.build());return true;}catch(Exception denied){return false;}}
 private UpdateNoticeCoordinator(){}
}
