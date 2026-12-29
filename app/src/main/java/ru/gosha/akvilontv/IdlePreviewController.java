package ru.gosha.akvilontv;
import android.content.*;import android.os.*;import android.widget.FrameLayout;import java.util.*;
/** Foreground catalog only. One fixed original profile; never rotates identities. */
final class IdlePreviewController {
 interface Sink{void update(String id,String data,long at);}
 private final Context context;private final FrameLayout root;private final Sink sink;private final Handler main=new Handler(Looper.getMainLooper());private final Map<String,Long> metadata=new HashMap<>();
 private final PreviewScheduler scheduler=new PreviewScheduler(id->metadata.containsKey(id)?metadata.get(id):-1L);
 private final ArrayList<String> catalogue=new ArrayList<>();private final Set<String> priority=new HashSet<>();
 private DirectHallPlayer player;private PreviewScheduler.Plan plan;private boolean eligible,closing,destroyed;private String frame;private long captureAt;
 IdlePreviewController(Context c,FrameLayout r,Sink sink){context=c;root=r;this.sink=sink;for(String[] row:CameraCatalog.rows())catalogue.add(row[0]);ThumbnailCache.load(c,entries->{for(ThumbnailCache.Entry entry:entries)metadata.put(entry.id,entry.at);});main.postDelayed(this::tick,5000);}
 void verifiedCache(String id,long at){if(CameraCatalog.contains(id)&&at>0)metadata.put(id,at);}
 void idle(boolean yes){eligible=yes;if(!yes){scheduler.preempt();if(player!=null&&!closing)finish(false);}}
 boolean busy(){return scheduler.busy();}
 void destroy(){destroyed=true;idle(false);}
 private boolean clean(){android.content.SharedPreferences g=ProfileStore.guardFor(context,"base");return ProfileStore.baseAliasAvailable(context)&&!g.getBoolean("uncertain",false)&&(!g.getBoolean("pending",false)||plan!=null)&&!DirectCameraClient.hasUncertainSession();}
 private void tick(){if(destroyed)return;try{
  long mono=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();priority.clear();priority.addAll(new HomeSlots(context).load());priority.addAll(new Favorites(context).load());
  boolean base=ProfileStore.hasSlot(context,"base");
  int active=DirectCameraClient.activeProductionSessions();boolean idle=eligible&&(active==0||plan!=null&&active==1);
  PreviewScheduler.Gate gate=new PreviewScheduler.Gate(eligible,base,idle,true,clean(),root.getWidth()>0,true);
  PreviewScheduler.Plan next=scheduler.next(mono,wall,catalogue,priority,gate);if(next!=null)start(next);else if(plan!=null&&plan.stop.get()&&!closing)finish(false);
 }finally{main.postDelayed(this::tick,1000);}}
 private void start(PreviewScheduler.Plan p){plan=p;frame=null;captureAt=0;CleverProfile profile=ProfileStore.loadSlot(context,"base");if(profile==null){finish(false);return;}player=new DirectHallPlayer(context,root,v->{if(v.equals("offline")||v.equals("error")||v.startsWith("close_unknown")||v.equals("direct_finished"))finish(false);},(id,data)->{if(plan==p&&!closing&&id.equals(p.camera)){frame=data;captureAt=System.currentTimeMillis();finish(true);}});player.display(profile,p.camera,0,0,160,120,false);}
 private void finish(boolean rendered){if(plan==null||closing)return;closing=true;PreviewScheduler.Plan current=plan;DirectHallPlayer prior=player;player=null;if(prior==null){complete(current,null,false);return;}prior.stopAndThen(clean->complete(current,prior.lastCompleted(),rendered&&clean));}
 private void complete(PreviewScheduler.Plan p,DirectCameraClient.Result r,boolean rendered){if(plan!=p)return;PreviewScheduler.Outcome outcome=new PreviewScheduler.Outcome((r!=null&&r.openAttempted)||(r==null&&ProfileStore.guardFor(context,"base").getBoolean("pending",false)),r!=null&&r.openAck,r!=null&&r.matchedDescriptor,rendered&&frame!=null,r!=null&&r.closeAck,r!=null&&r.localClosed,captureAt);String data=frame;long at=captureAt;String result=scheduler.complete(p,outcome,SystemClock.elapsedRealtime(),System.currentTimeMillis(),(id,ts)->{boolean saved=data!=null&&ThumbnailCache.putVerified(context,id,data,ts);if(saved){metadata.put(id,ts);sink.update(id,data,ts);}return saved;});frame=null;plan=null;closing=false;if("preview_close_uncertain".equals(result))eligible=false;}
}
