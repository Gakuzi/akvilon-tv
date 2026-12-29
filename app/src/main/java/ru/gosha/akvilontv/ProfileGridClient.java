package ru.gosha.akvilontv;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Independent owner-issued provider identities, one control/media socket per
 * slot, maximum four. No profile derivation, spoofing, global guard clear or
 * background viewing. Caller runs Group.run on its worker, not UI thread.
 */
public final class ProfileGridClient {
 static final int MAX_SLOTS=4;
 
 private static final long STAGGER_MS=800, MAX_RECONNECTS=2;
 static long retryDelayMs(int slot,long elapsedMs){return Math.max(1000L,20000L-elapsedMs)+500L*(slot-1);}
 static boolean retrySafe(DirectCameraClient.Result r){
  return r!=null&&r.openAck&&r.closeAck&&r.localClosed&&
   r.openInvalidSize+r.openBadMagic+r.openBadChecksum+r.openBadIdentity+r.openProviderError+r.openControlOtherError+r.openAckBadShape+r.openDescriptorRejected==0&&
   r.closeControlBadSize+r.closeControlBadMagic+r.closeControlBadChecksum+r.closeControlBadIdentity+r.closeProviderError+r.closeControlOtherError+r.closeAckShapeRejected+r.closeDescriptorRejected==0;
 }
 /** Must use durable per-slot synchronous atomic storage; pending is blocked
  * after process death. Clear only after exact close or provably no OPEN sent.
  * Never replace/clear an uncertain slot as a side effect of editing profile.
  */
 public interface GuardStore {
  boolean isBlocked(int slot);
  boolean markPending(int slot);
  boolean clearClean(int slot);
 }
 public static final class Slot {
  public final int index;
  final CleverProfile profile;
  public final String camera;
  final DirectCameraClient.Callback callback;
  public Slot(int index,CleverProfile profile,String camera,DirectCameraClient.Callback callback){
   this.index=index;this.profile=profile;this.camera=camera;this.callback=callback;
  }
  @Override public String toString(){return "GridSlot["+index+"]";}
 }
 public interface Observer {
  void onSlotResult(int index,DirectCameraClient.Result result,boolean blocked,boolean reconnecting);
 }
 public static final class Result {
  public String status="not_started";
  public int accepted,started,clean,blocked,frames;
  public boolean allClosedClean,globalReleased;
  @Override public String toString(){return "GridResult["+status+",clean="+clean+",blocked="+blocked+"]";}
 }
 static final class Prepared {
  final int slot;final DirectCameraClient.Profile p;final DirectCameraClient.Callback cb;
  Prepared(int slot,DirectCameraClient.Profile p,DirectCameraClient.Callback cb){this.slot=slot;this.p=p;this.cb=cb;}
 }
 /** One group instance; cannot restart. App owns lifecycle and invokes stop on
  * background/screen change. A clean join is required before base fullscreen.
  */
 public enum SlotLifecycle { NEW, ACTIVE, CLOSED_CLEAN, SKIPPED_NO_OPEN, UNCERTAIN, REARM_QUEUED }
 public static final class SlotState {
  public final SlotLifecycle lifecycle;public final long generation,cooldownMs;public final boolean eligible;
  SlotState(SlotLifecycle l,long g,long c,boolean e){lifecycle=l;generation=g;cooldownMs=c;eligible=e;}
 }
 private static final class Rearm {
  final int slot;final DirectCameraClient.Callback callback;final long dueNs;
  Rearm(int s,DirectCameraClient.Callback c,long due){slot=s;callback=c;dueNs=due;}
 }
 private static <K,V> V valueOr(Map<K,V> map,K key,V fallback){V value=map.get(key);return value!=null||map.containsKey(key)?value:fallback;}
 public static final class Group {
  final GuardStore guard;final Observer observer;
  final AtomicBoolean stop=new AtomicBoolean();
  private boolean consumed,running,finished,clean;
  private final Map<Integer,AtomicBoolean> activeStops=new HashMap<>();
  private final Set<Integer> localBlocked=new HashSet<>(),stoppedSlots=new HashSet<>(),rearmUsed=new HashSet<>();
  private final Map<Integer,String> knownCamera=new HashMap<>();
  private final Map<Integer,SlotLifecycle> lifecycle=new HashMap<>();
  private final Map<Integer,Long> revisions=new HashMap<>(),endedNs=new HashMap<>();
  private final Set<Integer> eligible=new HashSet<>();
  private final Map<Integer,Rearm> queued=new HashMap<>();
  private synchronized void transition(int slot,SlotLifecycle next,boolean canRearm){
   lifecycle.put(slot,next);revisions.put(slot,valueOr(revisions,slot,0L)+1L);
   if(canRearm)eligible.add(slot);else eligible.remove(slot);
   if(next==SlotLifecycle.CLOSED_CLEAN||next==SlotLifecycle.SKIPPED_NO_OPEN)endedNs.put(slot,System.nanoTime());
  }
  public synchronized SlotState slotState(int slot){
   if(slot<1||slot>MAX_SLOTS)throw new IllegalArgumentException("slot");
   SlotLifecycle l=valueOr(lifecycle,slot,SlotLifecycle.NEW);
   long end=valueOr(endedNs,slot,0L);
   long wait=end==0?0:Math.max(0,(end+rearmCooldownMs(slot)*1000000L-System.nanoTime())/1000000L);
   return new SlotState(l,valueOr(revisions,slot,0L),wait,running&&!stop.get()&&!rearmUsed.contains(slot)&&eligible.contains(slot)&&!blocked(slot));
  }
  private long fixtureCooldownMs=-1;
  private long rearmCooldownMs(int slot){return fixtureCooldownMs>=0?fixtureCooldownMs:20000L+500L*(slot-1);}
  /** Explicit same-slot same-camera rearm; new callback for new decoder surface.
   * Profile is never supplied by this call, and cannot be changed in the group. */
  public synchronized boolean requestRearm(int slot,String exactCamera,long expectedGeneration,DirectCameraClient.Callback callback,boolean ownerAuthorized){
   if(!ownerAuthorized||callback==null||!running||finished||stop.get()||!knownCamera.containsKey(slot)||!knownCamera.get(slot).equals(exactCamera)||valueOr(revisions,slot,0L)!=expectedGeneration||
       !eligible.contains(slot)||rearmUsed.contains(slot)||activeStops.containsKey(slot)||queued.containsKey(slot)||blocked(slot)||activeStops.isEmpty())return false;
   SlotLifecycle l=lifecycle.get(slot);if(l!=SlotLifecycle.CLOSED_CLEAN&&l!=SlotLifecycle.SKIPPED_NO_OPEN)return false;
   long due=Math.max(System.nanoTime(),valueOr(endedNs,slot,System.nanoTime())+rearmCooldownMs(slot)*1000000L);
   rearmUsed.add(slot);stoppedSlots.remove(slot);queued.put(slot,new Rearm(slot,callback,due));transition(slot,SlotLifecycle.REARM_QUEUED,false);return true;
  }
  private synchronized Rearm pollRearm(){
   if(stop.get())return null;
   long t=System.nanoTime();for(Rearm r:new ArrayList<>(queued.values()))if(t>=r.dueNs){queued.remove(r.slot);return r;}return null;
  }
  private synchronized boolean hasQueued(){return !queued.isEmpty();}

  public Group(GuardStore guard,Observer observer){this.guard=guard;this.observer=observer;}
  private synchronized boolean consume(){if(consumed||guard==null)return false;consumed=true;running=true;return true;}
  public synchronized void stop(){stop.set(true);queued.clear();for(AtomicBoolean a:activeStops.values())a.set(true);}
  /** Stop this slot only, including if detached before its worker starts.
   * Other independent profile sessions remain live. No implicit restart. */
  public synchronized boolean stopSlot(int slot){
   if(slot<1||slot>MAX_SLOTS||finished)return false;
   stoppedSlots.add(slot);if(queued.remove(slot)!=null)transition(slot,SlotLifecycle.SKIPPED_NO_OPEN,false);AtomicBoolean token=activeStops.get(slot);if(token!=null)token.set(true);return true;
  }
  public synchronized boolean canSwitchToBase(){return finished&&clean&&!running;}
  public synchronized boolean isRunning(){return running;}
  private synchronized void finish(boolean value){running=false;finished=true;clean=value;}
  private synchronized boolean blocked(int slot){return localBlocked.contains(slot)||guard.isBlocked(slot);}
  private synchronized boolean pending(int slot){
   if(blocked(slot))return false;
   // If persistence fails, do NOT open a socket.
   if(!guard.markPending(slot)){localBlocked.add(slot);return false;}
   localBlocked.add(slot);return true;
  }
  private synchronized boolean clear(int slot){if(!localBlocked.contains(slot)||!guard.clearClean(slot))return false;localBlocked.remove(slot);return true;}
  private synchronized void addStop(int slot,AtomicBoolean token){activeStops.put(slot,token);if(stop.get()||stoppedSlots.contains(slot))token.set(true);}
  private synchronized void removeStop(int slot){activeStops.remove(slot);}
  private void report(int slot,DirectCameraClient.Result result,boolean blocked,boolean reconnecting){
   if(observer!=null)try{observer.onSlotResult(slot,result,blocked,reconnecting);}catch(Exception ignored){}
  }
  private static String identity(DirectCameraClient.Profile p){return p.device;}// in-memory comparison only; never logged
  public Result run(Slot[] slots,CleverProfile baseProfile){
   Result r=new Result();if(!consume()){r.status="group_already_used";return r;}
   List<Prepared> prepared=new ArrayList<>();
   try{
    if(slots==null||slots.length<1||slots.length>MAX_SLOTS){r.status="slot_count_invalid";return r;}
    for(Slot s:slots){
     DirectCameraClient.need(s!=null&&s.index>=1&&s.index<=MAX_SLOTS&&s.profile!=null&&s.callback!=null&&CameraCatalog.contains(s.camera),"slot_invalid");
     byte[] pw=s.profile.pass.getBytes(StandardCharsets.US_ASCII);
     try{
      for(int i=0;i<s.profile.pass.length();i++)DirectCameraClient.need(s.profile.pass.charAt(i)>=32&&s.profile.pass.charAt(i)<=126,"profile_invalid");
      DirectCameraClient.Profile p=new DirectCameraClient.Profile(s.profile.host,s.profile.port,s.profile.device,s.profile.server,pw,false,s.camera);
      prepared.add(new Prepared(s.index,p,s.callback));
     }finally{Arrays.fill(pw,(byte)0);}
    }
    return execute(prepared,baseProfile==null?null:baseProfile.device,false,0);
   }catch(Exception e){r.status="profile_or_slot_invalid";return r;}
   finally{for(Prepared p:prepared)p.p.destroy();if(isRunning())finish(false);}
  }
  Result runFixture(List<Prepared> slots,long durationMs){return runFixtureRearm(slots,durationMs,-1);}
  Result runFixtureRearm(List<Prepared> slots,long durationMs,long cooldownMs){
   fixtureCooldownMs=cooldownMs;
   if(!consume()){Result r=new Result();r.status="group_already_used";return r;}
   try{return execute(slots,null,true,durationMs);}finally{if(isRunning())finish(false);}
  }
  private Result execute(List<Prepared> slots,String baseDevice,boolean fixture,long durationMs){
   Result r=new Result();boolean global=false;AtomicBoolean globalStop=new AtomicBoolean();List<Thread> threads=new ArrayList<>();
   final DirectCameraClient.Result[] results=new DirectCameraClient.Result[MAX_SLOTS];
   final boolean[] finalBlocked=new boolean[MAX_SLOTS],everOpened=new boolean[MAX_SLOTS],started=new boolean[MAX_SLOTS];
   final int[] units=new int[MAX_SLOTS];
   try{
    Set<Integer> indexes=new HashSet<>();Set<String> identities=new HashSet<>();
    if(slots==null||slots.size()<1||slots.size()>MAX_SLOTS){r.status="slot_count_invalid";return r;}
    for(Prepared s:slots){
     if(s==null||s.slot<1||s.slot>MAX_SLOTS||s.p==null||s.cb==null||!indexes.add(s.slot)||!identities.add(identity(s.p))){
      r.status="duplicate_or_invalid_slot_profile";return r;
     }
    }
    // Gate any legacy single viewer / ring/list command in the existing registry.
    // Hold through all workers' close and socket destruction.
    if(!fixture){
     global=DirectCameraClient.acquireIndependentGrid(globalStop);
     if(!global){r.status="base_or_diagnostic_busy";return r;}
    }
    r.accepted=slots.size();
    final Map<Integer,Prepared> original=new HashMap<>();
    for(Prepared s:slots){original.put(s.slot,s);synchronized(this){knownCamera.put(s.slot,s.p.camera);transition(s.slot,SlotLifecycle.NEW,false);}}
    final class Launcher {
     void launch(Prepared s){
      final int i=s.slot-1;
      if(stop.get()||globalStop.get())return;
      if((!fixture&&DirectCameraClient.hasUncertainSession()&&(baseDevice==null||identity(s.p).equals(baseDevice)))||blocked(s.slot)){
       finalBlocked[i]=true;transition(s.slot,SlotLifecycle.UNCERTAIN,false);report(s.slot,null,true,false);return;
      }
     results[i]=null;finalBlocked[i]=false;transition(s.slot,SlotLifecycle.ACTIVE,false);
     AtomicBoolean token=new AtomicBoolean();addStop(s.slot,token);
     Thread t=new Thread(()->{
      DirectCameraClient.LeaseRegistry registry=new DirectCameraClient.LeaseRegistry(1);
      try{
       int staleCredits=1,sinkCredits=1;
       for(int attempt=0;attempt<=MAX_RECONNECTS&&!token.get();attempt++){
        if(!pending(s.slot)){finalBlocked[i]=true;break;}
        if(!registry.acquire(s.p.camera,token,DirectCameraClient.now())){finalBlocked[i]=!clear(s.slot);break;}
        started[i]=true;
        DirectCameraClient.Result value;
        try{value=DirectCameraClient.runIndependentProfile(s.p,s.cb,token,fixture,durationMs,registry);}
        finally{registry.release(s.p.camera);}
        results[i]=value;everOpened[i]|=value.openAttempted;units[i]=DirectCameraClient.saturatingAdd(units[i],value.units);
        boolean exactClean=value.localClosed&&value.closeAck&&value.openAck;
        boolean noOpen=!value.openAttempted;
        if(!(exactClean||noOpen)||!clear(s.slot)){
         finalBlocked[i]=true;report(s.slot,value,true,false);break;
        }
        boolean stale="stale_access_units".equals(value.detail)||"insufficient_access_units".equals(value.detail);
        boolean sink="sink_backpressure".equals(value.detail)&&value.mediaWindowMs>=30000L&&value.units>0;
        boolean retry=!fixture&&!token.get()&&attempt<MAX_RECONNECTS&&retrySafe(value)&&((stale&&staleCredits>0)||(sink&&sinkCredits>0));
        if(retry){if(stale)staleCredits--;else sinkCredits--;}
        report(s.slot,value,false,retry);
        if(!retry)break;
        long wait=retryDelayMs(s.slot,value.elapsedMs);
        long until=System.nanoTime()+wait*1000000L;
        while(!token.get()&&System.nanoTime()<until){try{Thread.sleep(100);}catch(InterruptedException e){token.set(true);}}
       }
      }catch(Throwable e){finalBlocked[i]=true;report(s.slot,results[i],true,false);}
      finally{
       DirectCameraClient.Result last=results[i];
       synchronized(Group.this){
        removeStop(s.slot);
        if(finalBlocked[i]||blocked(s.slot))transition(s.slot,SlotLifecycle.UNCERTAIN,false);
        else if(last==null||!last.openAttempted)transition(s.slot,SlotLifecycle.SKIPPED_NO_OPEN,!rearmUsed.contains(s.slot));
        else if(last.openAck&&last.closeAck&&last.localClosed)transition(s.slot,SlotLifecycle.CLOSED_CLEAN,retrySafe(last)&&!rearmUsed.contains(s.slot));
        else transition(s.slot,SlotLifecycle.UNCERTAIN,false);
       }
       if(last==null&&!finalBlocked[i])report(s.slot,null,false,false);
      }
     },"grid-slot-"+s.slot);
     threads.add(t);t.start();

     }
    }
    Launcher launcher=new Launcher();
    for(Prepared s:slots){
     if(stop.get()||globalStop.get())break;
     launcher.launch(s);
     if(!fixture)try{Thread.sleep(STAGGER_MS);}catch(InterruptedException e){stop();}
    }
    // Only the coordinator creates new jobs; queue is atomically consumed.
    while(true){
     if(stop.get()||globalStop.get())stop();
     Rearm job=pollRearm();
     if(job!=null){
      Prepared old=original.get(job.slot);
      if(old!=null)launcher.launch(new Prepared(old.slot,old.p,job.callback));
     }
     boolean live=false;for(Thread t:threads)if(t.isAlive())live=true;
     if(!live&&!hasQueued())break;
     try{Thread.sleep(50);}catch(InterruptedException e){stop();}
    }
    for(Prepared s:slots){int i=s.slot-1;if(started[i])r.started++;if(finalBlocked[i])r.blocked++;else if(started[i])r.clean++;r.frames=DirectCameraClient.saturatingAdd(r.frames,units[i]);}
    r.allClosedClean=r.blocked==0;
    r.status=r.blocked>0?"grid_closed_with_isolated_uncertainty":"grid_closed_clean";
    return r;
   }catch(Exception e){r.status="grid_scope_failed";return r;}
   finally{
    stop();for(Thread t:threads)while(t.isAlive()){try{t.join(100);}catch(InterruptedException ignored){}}
    if(global)DirectCameraClient.releaseIndependentGrid(globalStop);r.globalReleased=global;
    finish(r.allClosedClean);
   }
  }
 }
}
