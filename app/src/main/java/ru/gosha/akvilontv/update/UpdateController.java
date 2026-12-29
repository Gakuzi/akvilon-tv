package ru.gosha.akvilontv.update;
import android.content.*;import android.os.*;import java.io.*;import java.util.*;import java.util.concurrent.*;
/** Instantiate once per portable foreground UI; gate must be thread-safe and include actual call/stream worker quiescence. */
public final class UpdateController implements AutoCloseable {
 public interface Listener {void result(String status, GithubUpdates.Candidate candidate);}
 private final Context app;private final AndroidUpdate.IdleGate gate,metadataGate;private final Listener listener;private final AndroidUpdate installer;
 public interface PrivateAccess {ru.gosha.update.AuthorizedFeed forChannel(Channel channel);}
 private final PrivateAccess privateAccess;private final UpdatePrivateAccess pairing;private final SharedPreferences prefs;private final ExecutorService work=Executors.newSingleThreadExecutor();private final Handler ui=new Handler(Looper.getMainLooper());
 private volatile boolean busy,closed;private File verified;private long readyVersion=-1;private GithubUpdates.Candidate candidate;private boolean downloadAttempted;private static final long CHECK_INTERVAL=6*60*60*1000L;
 public UpdateController(Context c,AndroidUpdate.IdleGate g,Listener l){this(c,g,g,l,null);}
 public UpdateController(Context c,AndroidUpdate.IdleGate g,AndroidUpdate.IdleGate metadata,Listener l){this(c,g,metadata,l,null);}
 public UpdateController(Context c,AndroidUpdate.IdleGate g,AndroidUpdate.IdleGate metadata,Listener l,PrivateAccess access){app=c.getApplicationContext();pairing=Build.VERSION.SDK_INT>=28&&access==null?new UpdatePrivateAccess(app):null;privateAccess=access==null?pairing:access;gate=g;metadataGate=metadata;listener=l;installer=new AndroidUpdate(app,g);prefs=app.getSharedPreferences("github_updates",Context.MODE_PRIVATE);}
 public enum Channel { STABLE, BETA, DEV }
 public Channel channel(){try{return Channel.valueOf(prefs.getString("channel","STABLE"));}catch(Exception e){return Channel.STABLE;}}
 public boolean requiresPairing(){return !(UpdatePolicy.PUBLIC_STABLE_FEED&&channel()==Channel.STABLE)&&Build.VERSION.SDK_INT>=28&&pairing!=null&&pairing.available();}
 public boolean pairingPending(){return pairing!=null&&pairing.pending(channel());}
 public synchronized boolean pairByUser(){if(closed||busy||!requiresPairing()||!metadataGate.foregroundAndIdle())return false;final Channel selected=channel();if(pairing.pending(selected)){pairing.cancel();notifyState("pair_cancelled",null);return true;}busy=true;work.execute(()->{try{if(closed||channel()!=selected||!metadataGate.foregroundAndIdle())return;if(feedAvailable()){pairing.disconnect(selected);synchronized(this){candidate=null;downloadAttempted=false;discard();}notifyState("pair_disconnected",null);}else notifyState(pairing.start(selected),null);}catch(Exception e){pairing.cancel();notifyState("pair_failed",null);}finally{busy=false;}});return true;}
 public synchronized void pairTick(){if(closed||busy||pairing==null||!metadataGate.foregroundAndIdle())return;final Channel selected=channel();if(!pairing.due(selected))return;busy=true;work.execute(()->{try{if(closed||channel()!=selected||!metadataGate.foregroundAndIdle())return;String result=pairing.poll(selected);notifyState(result,null);if("pair_ready".equals(result))prefs.edit().putLong("last_attempt",0).putInt("check_failures",0).apply();}catch(ru.gosha.update.PairingClient.PairingException e){if(e.status!=429){pairing.cancel();notifyState(e.status==410?"pair_expired":e.status==403?"pair_denied":"pair_failed",null);}}catch(Exception e){pairing.cancel();notifyState("pair_failed",null);}finally{busy=false;}});}
 public boolean feedAvailable(){return Build.VERSION.SDK_INT>=28&&((UpdatePolicy.PUBLIC_STABLE_FEED&&channel()==Channel.STABLE)||privateFeed(channel())!=null);}
 private ru.gosha.update.AuthorizedFeed privateFeed(Channel c){return privateAccess==null?null:privateAccess.forChannel(c);}
 public boolean beta(){return channel()==Channel.BETA;}public boolean autoDownload(){return prefs.getBoolean("auto_download",false);}
 public boolean isBusy(){return busy;}public synchronized long readyVersion(){return readyVersion;}
 public synchronized String candidateTag(){return candidate==null?"":candidate.tag;}
 public synchronized boolean hasCandidate(){return candidate!=null;}
 public boolean enabled(){return prefs.getBoolean("check",true);}
 public synchronized void settings(boolean check,Channel channel,boolean autoDownload){if(busy)return;if(pairing!=null)pairing.cancel();prefs.edit().putBoolean("check",check).putString("channel",channel.name()).putBoolean("auto_download",autoDownload).putLong("last_attempt",0).putInt("check_failures",0).apply();candidate=null;downloadAttempted=false;discard();}
 private synchronized void discard(){if(verified!=null)verified.delete();verified=null;readyVersion=-1;}
 private void notifyState(String s,GithubUpdates.Candidate c){ui.post(()->{if(!closed)listener.result(s,c);});}
 private boolean checkAllowed(){return !closed&&feedAvailable()&&metadataGate.foregroundAndIdle();}
 private boolean idle(){return !closed&&feedAvailable()&&gate.foregroundAndIdle();}
 // UI calls at foreground/idle transition or periodic idle tick; no wakeup during call.
 public synchronized boolean checkWhenIdle(boolean manual){
  if(closed||busy||!checkAllowed()||(!manual&&!enabled()))return false;
  if(!manual&&autoDownload()&&candidate!=null&&verified==null&&!downloadAttempted&&idle()){downloadByUser();return true;}final Channel channel=channel();long now=SystemClock.elapsedRealtime();long last=prefs.getLong("last_attempt",0);if(last>now||last<0)last=0;int failures=prefs.getInt("check_failures",0);
  if(!ru.gosha.update.CheckPolicy.shouldCheck(manual?ru.gosha.update.CheckPolicy.Trigger.USER:ru.gosha.update.CheckPolicy.Trigger.FOREGROUND,enabled(),true,true,busy,now,last,failures))return false;prefs.edit().putLong("last_attempt",now).apply();busy=true;
  work.execute(()->{try{
   if(!installer.eligible()){notifyState("unsupported_package",null);return;}
   if(!checkAllowed())return;ru.gosha.update.AuthorizedFeed privateChannel=privateFeed(channel);List<GithubUpdates.Candidate> list;if(UpdatePolicy.PUBLIC_STABLE_FEED&&channel==Channel.STABLE)list=GithubUpdates.checkStable(installer::verifyManifest,()->checkAllowed()&&channel==channel());else if(privateChannel!=null){GithubUpdates.Candidate found=installer.checkPrivate(privateChannel,channel!=Channel.STABLE);list=found==null?Collections.emptyList():Collections.singletonList(found);}else return;
   if(!checkAllowed()||channel!=channel())return;prefs.edit().putLong("last_"+channel.name(),now).putInt("check_failures",0).apply();
   synchronized(this){GithubUpdates.Candidate next=list.isEmpty()?null:list.get(0);if(candidate==null||next==null||!candidate.tag.equals(next.tag)||!candidate.digest.equals(next.digest)){discard();downloadAttempted=false;}candidate=next;}
   if(list.isEmpty()){notifyState("no_approved_release",null);return;}
   if(readyVersion()>0){notifyState("verified_update_ready",list.get(0));return;}if(autoDownload()&&idle()&&!downloadAttempted){synchronized(this){downloadAttempted=true;}downloadInternal(list.get(0),channel);}else notifyState("release_available_to_verify",list.get(0));
  }catch(ru.gosha.update.AuthorizedFeed.FeedException e){prefs.edit().putInt("check_failures",Math.min(10,failures+1)).apply();notifyState(e.failure==ru.gosha.update.AuthorizedFeed.Failure.AUTH_EXPIRED?"pair_auth_expired":e.failure==ru.gosha.update.AuthorizedFeed.Failure.NOT_ENTITLED?"pair_denied":"check_failed",null);}catch(Exception e){prefs.edit().putInt("check_failures",Math.min(10,failures+1)).apply();notifyState("check_failed",null);}finally{busy=false;}});return true;
 }
 public synchronized void downloadByUser(){if(busy||!idle()||candidate==null)return;final GithubUpdates.Candidate c=candidate;final Channel channel=channel();downloadAttempted=true;busy=true;work.execute(()->{try{downloadInternal(c,channel);}catch(Exception e){notifyState("download_failed",c);}finally{busy=false;}});}
 private void downloadInternal(GithubUpdates.Candidate c,Channel channel)throws Exception{
  if(!idle()||channel!=channel())return;File f=GithubUpdates.download(c,app.getCacheDir(),()->idle()&&channel==channel());
  boolean keep=false;try{if(idle()&&channel==channel()&&installer.verify(f,c)){synchronized(this){discard();verified=f;readyVersion=installer.archiveVersion(f);candidate=c;keep=true;}notifyState("verified_update_ready",c);}else notifyState("not_new_or_wrong_package",c);}finally{if(!keep)f.delete();}
 }
 // Caller must explicitly route a user pressing Install through this method; no automatic commit.
 public synchronized boolean installByUser(){
  if(busy||!idle()||verified==null||candidate==null)return false;File f=verified;GithubUpdates.Candidate c=candidate;busy=true;
  work.execute(()->{try{installer.stageAndCommit(f,c,true,true,gate.foregroundAndIdle());notifyState("await_system_confirmation",c);}catch(Exception e){notifyState("install_not_started",c);}finally{busy=false;}});return true;
 }
 @Override public synchronized void close(){closed=true;if(pairing!=null)pairing.cancel();work.shutdownNow();discard();}
}
