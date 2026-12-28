package ru.gosha.akvilontv;
import android.content.*;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.view.Display;
/** Owner scope: only an interactive, actually ON default display. No wake,
 * screen-on flag, boot receiver, automatic restart, notification or audio while off. */
final class ScreenInteractiveGate {
 static boolean eligible(boolean interactive,int state){return interactive&&state==Display.STATE_ON;}
 static boolean now(Context c){try{PowerManager p=(PowerManager)c.getSystemService(Context.POWER_SERVICE);DisplayManager m=(DisplayManager)c.getSystemService(Context.DISPLAY_SERVICE);Display d=m==null?null:m.getDisplay(Display.DEFAULT_DISPLAY);return p!=null&&d!=null&&eligible(p.isInteractive(),d.getState());}catch(RuntimeException e){return false;}}
 static final class Watcher implements AutoCloseable {
  private final Context app;private final Runnable stopped;private final Handler main=new Handler(Looper.getMainLooper());
  private volatile boolean active,registered;private volatile long checked;
  private final BroadcastReceiver receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))deny();}};
  Watcher(Context c,Runnable stop){app=c.getApplicationContext();stopped=stop;}
  boolean start(){if(!now(app))return false;active=true;checked=SystemClock.elapsedRealtime();try{app.registerReceiver(receiver,new IntentFilter(Intent.ACTION_SCREEN_OFF));registered=true;if(!now(app)){deny();return false;}return true;}catch(RuntimeException e){active=false;return false;}}
  boolean allowed(){if(!active)return false;long n=SystemClock.elapsedRealtime();if(n-checked>=250L){synchronized(this){if(!active)return false;if(n-checked>=250L){checked=n;if(!now(app)){deny();return false;}}}}return active;}
  private void deny(){boolean notify; synchronized(this){notify=active;active=false;}if(notify&&stopped!=null)main.post(stopped);}
  public void close(){active=false;if(registered){registered=false;try{app.unregisterReceiver(receiver);}catch(RuntimeException ignored){}}}
 }
}
