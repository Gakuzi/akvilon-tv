package ru.gosha.akvilontv;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
/** Ordinary system notification. No service, overlay permission, forced foreground or real provider calls. */
final class CallNotice {
 static final String EXTRA_TOKEN="noticeToken";
 private static final String CHANNEL="akvilon_demo_call_v1";private static final int NOTICE_ID=81719;
 private static final DemoNoticeState STATE=new DemoNoticeState();private static final Handler MAIN=new Handler(Looper.getMainLooper());private static int generation;private static boolean scheduled;
 private static NotificationManager manager(Context c){return (NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);}
 private static void record(Context c,String code,boolean posted){c.getSharedPreferences("notice_diagnostics",Context.MODE_PRIVATE).edit().putString("status",code).putBoolean("posted",posted).putLong("checked_ms",System.currentTimeMillis()).apply();}
 static boolean pending(){return scheduled||STATE.pending(SystemClock.elapsedRealtime());}
 static void cancel(Context c){scheduled=false;generation++;STATE.clear();NotificationManager m=manager(c);if(m!=null)m.cancel(NOTICE_ID);record(c,"cancelled",false);}
 static DemoNoticeState.Entry consume(Context c,String token){DemoNoticeState.Entry e=STATE.consume(token,SystemClock.elapsedRealtime());if(e!=null){generation++;NotificationManager m=manager(c);if(m!=null)m.cancel(NOTICE_ID);record(c,"opened_by_user",false);}return e;}
 static void scheduleDemo(Context c){Context app=c.getApplicationContext();cancel(app);final int g=++generation;scheduled=true;record(app,"scheduled",false);MAIN.postDelayed(()->{if(g==generation){scheduled=false;postDemo(app,"ringing",true);}},5000L);}
 static boolean postDemo(Context c,String phase,boolean notificationOnly){Context app=c.getApplicationContext();cancel(app);NotificationManager m=manager(app);if(m==null||(Build.VERSION.SDK_INT>=24&&!m.areNotificationsEnabled())){record(app,"notifications_disabled",false);return false;}try{
  if(Build.VERSION.SDK_INT>=26){NotificationChannel ch=new NotificationChannel(CHANNEL,"Домофон · учебные уведомления",NotificationManager.IMPORTANCE_HIGH);ch.setDescription("Обычное уведомление о скрытом учебном вызове");ch.setSound(null,null);ch.enableVibration(false);ch.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);m.createNotificationChannel(ch);NotificationChannel actual=m.getNotificationChannel(CHANNEL);if(actual==null||actual.getImportance()==NotificationManager.IMPORTANCE_NONE){record(app,"channel_disabled",false);return false;}}
  DemoNoticeState.Entry e=STATE.issue(phase,notificationOnly,SystemClock.elapsedRealtime());if(e==null)return false;
  Intent intent=new Intent(app,OverlayActivity.class).putExtra(EXTRA_TOKEN,e.token).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
  PendingIntent open=PendingIntent.getActivity(app,e.token.hashCode(),intent,PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_IMMUTABLE);
  Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(app,CHANNEL):new Notification.Builder(app);
  int icon=app.getResources().getIdentifier("material_notifications","drawable",app.getPackageName());if(icon==0)icon=android.R.drawable.ic_dialog_info;
  b.setSmallIcon(icon).setContentTitle("Домофон · ДЕМО").setContentText("active".equals(phase)?"Учебный вызов скрыт. Открыть":"Учебный входящий вызов. Открыть").setContentIntent(open).setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setAutoCancel(false).setOngoing(false).setPriority(Notification.PRIORITY_HIGH).setSound(null).addAction(new Notification.Action.Builder(icon,"Открыть",open).build());
  if(Build.VERSION.SDK_INT>=26)b.setTimeoutAfter(DemoNoticeState.TTL_MS);m.notify(NOTICE_ID,b.build());boolean accepted=true;if(Build.VERSION.SDK_INT>=23){accepted=false;for(android.service.notification.StatusBarNotification n:m.getActiveNotifications())if(n.getId()==NOTICE_ID){accepted=true;break;}}
  record(app,accepted?"accepted_by_system":"posted_not_confirmed",accepted);MAIN.postDelayed(()->{if(STATE.expire(e.token,SystemClock.elapsedRealtime())){m.cancel(NOTICE_ID);record(app,"expired",false);}},DemoNoticeState.TTL_MS+100);return accepted;
 }catch(RuntimeException ex){STATE.clear();record(app,"post_failed",false);return false;}}
}
