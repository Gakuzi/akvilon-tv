package ru.gosha.akvilontv.update;
import android.content.*;import android.os.*;import java.io.*;import java.util.*;import java.util.concurrent.*;
/** Instantiate once per portable foreground UI; gate must be thread-safe and include actual call/stream worker quiescence. */
public final class UpdateController implements AutoCloseable {
 public interface Listener {void result(String status, GithubUpdates.Candidate candidate);}
 private final Context app;private final AndroidUpdate.IdleGate gate;private final Listener listener;private final AndroidUpdate installer;
 private final SharedPreferences prefs;private final ExecutorService work=Executors.newSingleThreadExecutor();private final Handler ui=new Handler(Looper.getMainLooper());
 private volatile boolean busy,closed;private File verified;private long readyVersion=-1;private GithubUpdates.Candidate candidate;private static final long CHECK_INTERVAL=6*60*60*1000L;
 public UpdateController(Context c,AndroidUpdate.IdleGate g,Listener l){app=c.getApplicationContext();gate=g;listener=l;installer=new AndroidUpdate(app,g);prefs=app.getSharedPreferences("github_updates",Context.MODE_PRIVATE);}
 public enum Channel { STABLE, BETA, DEV }
 public Channel channel(){try{return Channel.valueOf(prefs.getString("channel","STABLE"));}catch(Exception e){return Channel.STABLE;}}
 public boolean beta(){return channel()==Channel.BETA;}public boolean autoDownload(){return prefs.getBoolean("auto_download",false);}
 public boolean isBusy(){return busy;}public synchronized long readyVersion(){return readyVersion;}
 public boolean enabled(){return prefs.getBoolean("check",true);}
 public synchronized void settings(boolean check,Channel channel,boolean autoDownload){if(busy)return;prefs.edit().putBoolean("check",check).putString("channel",channel.name()).putBoolean("auto_download",autoDownload).apply();candidate=null;discard();}
 private synchronized void discard(){if(verified!=null)verified.delete();verified=null;readyVersion=-1;}
 private void notifyState(String s,GithubUpdates.Candidate c){ui.post(()->{if(!closed)listener.result(s,c);});}
 private boolean idle(){return !closed&&channel()!=Channel.DEV&&gate.foregroundAndIdle();}
 // UI calls at foreground/idle transition or periodic idle tick; no wakeup during call.
 public synchronized void checkWhenIdle(boolean manual){
  if(closed||busy||!idle()||(!manual&&!enabled()))return;final boolean channel=beta();long now=SystemClock.elapsedRealtime();long last=prefs.getLong(channel?"last_beta":"last_stable",-1);
  if(!manual&&last>=0&&now>=last&&now-last<CHECK_INTERVAL)return;busy=true;
  work.execute(()->{try{
   if(!installer.eligible()){notifyState("unsupported_package",null);return;}
   if(!idle())return;List<GithubUpdates.Candidate> list=GithubUpdates.check(channel);
   if(!idle()||channel!=beta())return;prefs.edit().putLong(channel?"last_beta":"last_stable",now).apply();
   synchronized(this){candidate=list.isEmpty()?null:list.get(0);discard();}
   if(list.isEmpty()){notifyState("no_approved_release",null);return;}
   if(autoDownload())downloadInternal(list.get(0),channel);else notifyState("release_available_to_verify",list.get(0));
  }catch(Exception e){notifyState("check_failed",null);}finally{busy=false;}});
 }
 public synchronized void downloadByUser(){if(busy||!idle()||candidate==null)return;final GithubUpdates.Candidate c=candidate;final boolean channel=beta();busy=true;work.execute(()->{try{downloadInternal(c,channel);}catch(Exception e){notifyState("download_failed",c);}finally{busy=false;}});}
 private void downloadInternal(GithubUpdates.Candidate c,boolean channel)throws Exception{
  if(!idle()||channel!=beta())return;File f=GithubUpdates.download(c,app.getCacheDir(),()->idle()&&channel==beta());
  boolean keep=false;try{if(idle()&&channel==beta()&&installer.verify(f,c)){synchronized(this){discard();verified=f;readyVersion=installer.archiveVersion(f);candidate=c;keep=true;}notifyState("verified_update_ready",c);}else notifyState("not_new_or_wrong_package",c);}finally{if(!keep)f.delete();}
 }
 // Caller must explicitly route a user pressing Install through this method; no automatic commit.
 public synchronized boolean installByUser(){
  if(busy||!idle()||verified==null||candidate==null)return false;File f=verified;GithubUpdates.Candidate c=candidate;busy=true;
  work.execute(()->{try{installer.stageAndCommit(f,c,channel()!=Channel.DEV,true,gate.foregroundAndIdle());notifyState("await_system_confirmation",c);}catch(Exception e){notifyState("install_not_started",c);}finally{busy=false;}});return true;
 }
 @Override public synchronized void close(){closed=true;work.shutdownNow();discard();}
}
