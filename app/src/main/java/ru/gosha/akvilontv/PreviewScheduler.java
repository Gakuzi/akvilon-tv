package ru.gosha.akvilontv;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
/**
 * Policy only: no timers, network, decoding, background service or file I/O.
 * Caller uses ONE existing owner-authorized base profile, never rotates
 * identities to bypass provider limits. Schedule opportunistically only while
 * camera/call/diagnostics are idle and guard/resources clean.
 */
public final class PreviewScheduler {
 public static final long TARGET_MS=15*60*1000L, BACKOFF_MS=30*60*1000L,
     BETWEEN_OPENS_MS=20000L, BATCH_COOLDOWN_MS=30000L, FIRST_FRAME_LIMIT_MS=8000L, CLOSE_LIMIT_MS=5000L;
 public static final int MAX_CATALOG=128,MAX_BATCH=4;
 public interface CacheMetadata {
  /** Verified previous encrypted thumbnail commit wall timestamp, or -1. */
  long lastVerifiedAtMs(String camera);
 }
 public interface Commit {
  /** Actual caller-owned secure cache commit of one verified thumbnail.
   * No raw bytes pass through this policy; caller wipes temporary frame. */
  boolean commitVerified(String camera,long capturedWallMs);
 }
 public static final class Gate {
  public final boolean ownerAuthorized,baseProfileReady,cameraIdle,callIdle,guardClean,resourcesHealthy,osPermit;
  public Gate(boolean authorized,boolean profile,boolean cameraIdle,boolean callIdle,boolean clean,boolean healthy,boolean osPermit){
   ownerAuthorized=authorized;baseProfileReady=profile;this.cameraIdle=cameraIdle;this.callIdle=callIdle;guardClean=clean;resourcesHealthy=healthy;this.osPermit=osPermit;
  }
  boolean permits(){return ownerAuthorized&&baseProfileReady&&cameraIdle&&callIdle&&guardClean&&resourcesHealthy&&osPermit;}
 }
 public static final class Plan {
  final long generation,startedMono;
  public final String camera; // only exact selected catalogue camera, never logged
  public final long firstFrameDeadlineMono;
  public final AtomicBoolean stop=new AtomicBoolean();
  private boolean preempted;
  Plan(long gen,String camera,long now){generation=gen;this.camera=camera;startedMono=now;firstFrameDeadlineMono=now+FIRST_FRAME_LIMIT_MS;}
  @Override public String toString(){return "PreviewPlan[redacted]";}
 }
 public static final class Outcome {
  public final boolean openAttempted,openAck,descriptorVerified,actualFrameRendered,closeAck,localClosed;
  public final long capturedWallMs;
  public Outcome(boolean attempted,boolean ack,boolean descriptor,boolean rendered,boolean close,boolean local,long captured){
   openAttempted=attempted;openAck=ack;descriptorVerified=descriptor;actualFrameRendered=rendered;closeAck=close;localClosed=local;capturedWallMs=captured;
  }
 }
 private final CacheMetadata cache;
 private final Map<String,Long> failureUntilMono=new HashMap<>();
 private Plan active;private long generation=0,lastOpenMono=Long.MIN_VALUE,lastClock=Long.MIN_VALUE,batchNotBefore=Long.MIN_VALUE;
 private int batchCount;
 private boolean uncertain;
 public PreviewScheduler(CacheMetadata cache){if(cache==null)throw new IllegalArgumentException("cache");this.cache=cache;}
 /** Returns null when busy, not due, backoff, guard blocked, or clock invalid.
  * The caller must retain exact active Plan until complete; cancellation does
  * not release its lease. No acquisition may overlap an active Plan. */
 public synchronized Plan next(long monoMs,long wallMs,List<String> authorizedCatalog,Gate gate){
  return next(monoMs,wallMs,authorizedCatalog,Collections.emptySet(),gate);
 }
 /** All authorized cameras are eligible. One priority opening per 4-item
  * batch at most; other 3 choose oldest due globally to avoid starvation. */
 public synchronized Plan next(long monoMs,long wallMs,List<String> authorizedCatalog,Set<String> priority,Gate gate){
  if(!validClock(monoMs,wallMs)||gate==null)return null;
  if(active!=null){if(!gate.permits()||monoMs>=active.firstFrameDeadlineMono){active.preempted=!gate.permits();active.stop.set(true);}return null;}
  if(uncertain||!gate.permits()||authorizedCatalog==null||authorizedCatalog.isEmpty()||authorizedCatalog.size()>MAX_CATALOG)return null;
  if(lastOpenMono!=Long.MIN_VALUE&&monoMs-lastOpenMono<BETWEEN_OPENS_MS)return null;
  if(batchCount>=MAX_BATCH){if(monoMs<batchNotBefore)return null;batchCount=0;}
  Set<String> seen=new HashSet<>();String chosen=null,preferred=null;long oldest=Long.MAX_VALUE,oldestPreferred=Long.MAX_VALUE;
  for(String camera:authorizedCatalog){
   if(camera==null||!CameraCatalog.contains(camera)||!seen.add(camera))return null;
   Long blocked=failureUntilMono.get(camera);if(blocked!=null&&monoMs<blocked)continue;
   long last;
   try{last=cache.lastVerifiedAtMs(camera);}catch(Exception e){continue;}
   if(last>wallMs||last<-1)continue; // clock/cache invalid; no request
   if(last>=0&&wallMs-last<TARGET_MS)continue;
   if(chosen==null||last<oldest){chosen=camera;oldest=last;}
   if(priority!=null&&priority.contains(camera)&&(preferred==null||last<oldestPreferred)){preferred=camera;oldestPreferred=last;}
  }
  // Priority bonus only first opening of each batch; remaining slots use
  // oldest globally, including never-cached cameras ahead of stale ones.
  if(batchCount==0&&preferred!=null)chosen=preferred;
  if(chosen==null)return null;
  active=new Plan(++generation,chosen,monoMs);lastOpenMono=monoMs;batchCount++;
  return active;
 }
 private boolean validClock(long mono,long wall){
  if(mono<0||wall<=0||mono<lastClock)return false;lastClock=mono;return true;
 }
 /** User opens viewer or call arrives: ask active capture to stop immediately,
  * but wait for exact close before releasing plan or allowing another. */
 public synchronized void preempt(){if(active!=null){active.preempted=true;active.stop.set(true);}}
 public synchronized boolean busy(){return active!=null;}
 public synchronized boolean uncertain(){return uncertain;}
 /** No API to auto-clear uncertainty. Recreate scheduler only after explicit
  * normal owner recovery and durable external guard verified clean. */
 public synchronized String complete(Plan plan,Outcome result,long monoMs,long wallMs,Commit commit){
  if(plan==null||plan!=active||result==null||!validClock(monoMs,wallMs))return "stale_or_invalid_outcome";
  boolean clean=!result.openAttempted||result.openAck&&result.closeAck&&result.localClosed;
  if(!clean){uncertain=true;active=null;return "preview_close_uncertain";}
  if(batchCount>=MAX_BATCH)batchNotBefore=monoMs+BATCH_COOLDOWN_MS;
  boolean frame=result.openAttempted&&result.openAck&&result.descriptorVerified&&result.actualFrameRendered&&result.closeAck&&result.localClosed;
  boolean timely=result.capturedWallMs>0&&result.capturedWallMs<=wallMs&&monoMs-plan.startedMono<=FIRST_FRAME_LIMIT_MS+CLOSE_LIMIT_MS+1000L;
  String status;
  if(frame&&timely&&!plan.preempted&&commit!=null){
   boolean ok=false;try{ok=commit.commitVerified(plan.camera,result.capturedWallMs);}catch(Exception ignored){}
   if(ok){failureUntilMono.remove(plan.camera);status="verified_preview_committed";}
   else{failureUntilMono.put(plan.camera,monoMs+BACKOFF_MS);status="cache_commit_failed";}
  }else if(plan.preempted){status="preview_preempted_clean";}
  else{failureUntilMono.put(plan.camera,monoMs+BACKOFF_MS);status="no_verified_preview";}
  active=null;return status;
 }
}
