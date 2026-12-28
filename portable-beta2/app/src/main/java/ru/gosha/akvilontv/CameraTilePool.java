package ru.gosha.akvilontv;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.widget.FrameLayout;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
final class CameraTilePool {
    interface Status{void status(String camera,String value);}
    static final class Tile{final String id;final int x,y,w,h;final boolean fill;Tile(String id,int x,int y,int w,int h){this(id,x,y,w,h,false);}Tile(String id,int x,int y,int w,int h,boolean fill){this.id=id;this.x=x;this.y=y;this.w=w;this.h=h;this.fill=fill;}}
    private final Context context;private final FrameLayout root;private final Status status;private final DirectHallPlayer.Thumbnail thumb;
    private final Map<String,String> states=new HashMap<>();
    private DirectHallPlayer active;private String activeId,selectedId;
    private CleverProfile desiredProfile;private Tile desired;private boolean closing,locked,manualViewing,foreground=true;private int recoveryEpoch;private DirectCameraClient.RecoveryOnce pendingRecovery;private Tile waitingExternal;private long externalWaitStart;private java.util.List<Tile> homeTiles=new java.util.ArrayList<>();private FirstFramePass previewPass;private CleverProfile previewProfile;private boolean activePreview,initialPreviewStarted;private int previewEpoch;private final Handler main=new Handler(Looper.getMainLooper());
    CameraTilePool(Context c,FrameLayout r,Status s,DirectHallPlayer.Thumbnail t){context=c;root=r;status=s;thumb=t;}
    static boolean approved(String id){return CameraCatalog.contains(id);}
    private boolean uncertain(){return locked||DirectCameraClient.hasUncertainSession()||ProfileStore.guard(context).getBoolean("uncertain",false);}
    void grid(CleverProfile profile,List<Tile> tiles){
        manualViewing=false;cancelPendingRecovery();homeTiles=new java.util.ArrayList<>(tiles);Tile chosen=null;
        for(Tile t:tiles)if(approved(t.id)&&t.id.equals(selectedId)){chosen=t;break;}
        if(chosen==null)for(Tile t:tiles)if(approved(t.id)){chosen=t;break;}
        desiredProfile=profile;desired=chosen;
        if(previewPass!=null){if(previewPass.matches(homeIds())){if(activePreview&&active!=null){Tile current=homeTile(activeId);if(current!=null)active.reposition(current.x,current.y,current.w,current.h,false);}return;}cancelPreview();}
        for(Tile t:tiles)if(chosen==null||!t.id.equals(chosen.id))status.status(t.id,approved(t.id)?"inactive":"unverified_camera");
        applyDesired();
    }
    private java.util.List<String> homeIds(){java.util.List<String> ids=new java.util.ArrayList<>();for(Tile t:homeTiles)if(CameraCatalog.contains(t.id)&&!ids.contains(t.id)&&ids.size()<4)ids.add(t.id);return ids;}
    private Tile homeTile(String id){for(Tile t:homeTiles)if(t.id.equals(id))return t;return null;}
    void refreshPreviews(){/* Legacy immediate preview pass disabled; idle scheduler owns cadence. */}
    private void beginPreviewPass(){if(previewPass!=null||!foreground||manualViewing||uncertain()||desiredProfile==null||homeTiles.isEmpty())return;final FirstFramePass pass=new FirstFramePass(homeIds());previewPass=pass;previewProfile=desiredProfile;final int epoch=++previewEpoch;for(Tile t:homeTiles)status.status(t.id,"preview_waiting");if(active!=null){DirectHallPlayer prior=active;active=null;activeId=null;activePreview=false;closing=true;prior.hideUntilLayout();prior.stopAndThen(clean->{closing=false;if(!clean){lockUncertain();if(previewPass==pass)abortPreview(pass);else applyDesired();}else if(previewPass==pass&&epoch==previewEpoch)nextPreview(pass,epoch);else applyDesired();});}else awaitPreviewStart(pass,epoch,android.os.SystemClock.elapsedRealtime()+10000L);}
    private void awaitPreviewStart(FirstFramePass pass,int epoch,long deadline){if(previewPass!=pass||epoch!=previewEpoch)return;if(!foreground||manualViewing||uncertain()){abortPreview(pass);return;}if(!closing&&active==null&&DirectCameraClient.activeProductionSessions()==0){nextPreview(pass,epoch);return;}if(android.os.SystemClock.elapsedRealtime()>=deadline){abortPreview(pass);return;}main.postDelayed(()->awaitPreviewStart(pass,epoch,deadline),100);}
    private void nextPreview(FirstFramePass pass,int epoch){if(previewPass!=pass||epoch!=previewEpoch||!foreground||manualViewing||uncertain()||closing||active!=null){if(previewPass==pass)abortPreview(pass);return;}if(DirectCameraClient.activeProductionSessions()!=0){abortPreview(pass);return;}String id=pass.takeNext();if(id==null){previewPass=null;previewProfile=null;applyDesired();return;}Tile t=homeTile(id);if(t==null){abortPreview(pass);return;}CleverProfile profile=previewProfile;if(profile==null){abortPreview(pass);return;}activeId=id;activePreview=true;status.status(id,"preview_capturing");active=new DirectHallPlayer(context,root,v->{if(previewPass!=pass||epoch!=previewEpoch||!activePreview||!id.equals(activeId))return;if(v.startsWith("direct_dimensions_")){status.status(id,v);return;}if(v.startsWith("close_unknown")||v.equals("offline")||v.equals("error")||v.equals("direct_finished"))finishPreview(pass,epoch,id,false);},(camera,data)->{if(previewPass!=pass||epoch!=previewEpoch||!activePreview||!id.equals(camera)||!id.equals(activeId))return;if(thumb!=null)thumb.ready(camera,data);finishPreview(pass,epoch,id,true);});active.display(profile,id,t.x,t.y,t.w,t.h,false);main.postDelayed(()->{if(previewPass==pass&&epoch==previewEpoch&&activePreview&&id.equals(activeId))finishPreview(pass,epoch,id,false);},FirstFramePass.FRAME_DEADLINE_MS);}
    private void finishPreview(FirstFramePass pass,int epoch,String id,boolean captured){if(previewPass!=pass||epoch!=previewEpoch||!activePreview||active==null||!id.equals(activeId))return;DirectHallPlayer prior=active;active=null;activeId=null;activePreview=false;closing=true;prior.hideUntilLayout();prior.stopAndThen(clean->{closing=false;if(previewPass!=pass||epoch!=previewEpoch){if(!clean)lockUncertain();applyDesired();return;}if(!pass.finish(id,clean)){lockUncertain();status.status(id,"close_unknown");abortPreview(pass);return;}status.status(id,captured?"preview_ready":"preview_unavailable");if(pass.running())nextPreview(pass,epoch);else{previewPass=null;previewProfile=null;applyDesired();}});}
    private void lockUncertain(){locked=true;android.content.SharedPreferences g=guardPrefs();if(!g.getBoolean("uncertain",false))g.edit().putBoolean("uncertain",true).putString("uncertain_reason","unknown").putLong("uncertain_since_ms",System.currentTimeMillis()).apply();}
    private void abortPreview(FirstFramePass pass){if(previewPass!=pass)return;for(String id:pass.remaining())status.status(id,"inactive");pass.cancel();previewPass=null;previewProfile=null;previewEpoch++;if(desired!=null&&uncertain())status.status(desired.id,"close_unknown");else applyDesired();}
    private void cancelPreview(){FirstFramePass pass=previewPass;if(pass==null)return;for(String id:pass.remaining())status.status(id,"inactive");pass.cancel();previewPass=null;previewProfile=null;previewEpoch++;if(activePreview&&active!=null){String id=activeId;DirectHallPlayer old=active;active=null;activeId=null;activePreview=false;closing=true;status.status(id,"inactive");old.hideUntilLayout();old.stopAndThen(clean->{closing=false;if(!clean)lockUncertain();applyDesired();});}}
    void expand(CleverProfile profile,Tile t){
        manualViewing=true;cancelPendingRecovery();cancelPreview();if(!uncertain())ProfileStore.guard(context).edit().remove("auto_recovery_consumed").apply();selectedId=t.id;desiredProfile=profile;desired=approved(t.id)?t:null;
        if(!approved(t.id))status.status(t.id,"unverified_camera");
        if(active!=null&&t.id.equals(activeId)&&active.finished()&&!uncertain()){DirectHallPlayer previous=active;active=null;activeId=null;closing=true;previous.stopAndThen(clean->{closing=false;if(!clean){locked=true;android.content.SharedPreferences g=ProfileStore.guard(context);if(!g.getBoolean("uncertain",false))g.edit().putBoolean("uncertain",true).putString("uncertain_reason","unknown").putLong("uncertain_since_ms",System.currentTimeMillis()).apply();}applyDesired();});return;}
        applyDesired();
    }
    private void applyDesired(){
        if(closing)return;
        if(previewPass!=null)return;
        if(!foreground&&desired!=null)return;
        if(active!=null&&(desired==null||!activeId.equals(desired.id))){
            String old=activeId;DirectHallPlayer previous=active;active=null;activeId=null;closing=true;
            status.status(old,"inactive");previous.stopAndThen(clean->{closing=false;if(!clean){locked=true;android.content.SharedPreferences g=ProfileStore.guard(context);if(!g.getBoolean("uncertain",false))g.edit().putBoolean("uncertain",true).putString("uncertain_reason","unknown").putLong("uncertain_since_ms",System.currentTimeMillis()).apply();}applyDesired();});
            return;
        }
        if(desired==null)return;
        Tile t=desired;
        if(uncertain()){status.status(t.id,"close_unknown");return;}
        if(desiredProfile==null){status.status(t.id,"profile_missing");return;}
        if(active!=null){active.reposition(t.x,t.y,t.w,t.h,t.fill);String state=states.get(t.id);if(state!=null)status.status(t.id,state);return;}
        if(DirectCameraClient.activeProductionSessions()>0){if(waitingExternal!=t){waitingExternal=t;externalWaitStart=android.os.SystemClock.elapsedRealtime();}if(android.os.SystemClock.elapsedRealtime()-externalWaitStart<10000L){status.status(t.id,"preparing_direct");main.postDelayed(()->{if(desired==t&&active==null)applyDesired();},150);}else status.status(t.id,"offline");return;}waitingExternal=null;
        activeId=t.id;selectedId=t.id;
        startNormal(t,desiredProfile,null);
    }
    private void cancelPendingRecovery(){recoveryEpoch++;if(pendingRecovery!=null){pendingRecovery.cancel();pendingRecovery=null;}}
    private boolean autoRecoveryEnabled(){return context.getSharedPreferences("call_settings",Context.MODE_PRIVATE).getBoolean("auto_recovery_enabled",false);}
    private android.content.SharedPreferences guardPrefs(){return ProfileStore.guard(context);}
    private void startNormal(Tile t,CleverProfile profile,Bitmap retained){activeId=t.id;selectedId=t.id;active=new DirectHallPlayer(context,root,v->{if(!v.startsWith("direct_dimensions_"))states.put(t.id,v);status.status(t.id,v);if(v.startsWith("close_unknown"))scheduleAutoRecovery(t);},thumb);active.display(profile,t.id,t.x,t.y,t.w,t.h,true,false,retained,t.fill);}
    private void scheduleAutoRecovery(Tile tile){android.content.SharedPreferences g=guardPrefs();if(!autoRecoveryEnabled()||!foreground||!manualViewing||desired==null||!tile.id.equals(desired.id)||!tile.id.equals(activeId)||active==null||g.getBoolean("auto_recovery_consumed",false)||!g.getBoolean("uncertain",false))return;long since=g.getLong("uncertain_since_ms",0L);if(since<=0)return;cancelPendingRecovery();final int epoch=recoveryEpoch;final DirectCameraClient.RecoveryOnce token=active.recoveryToken(epoch);if(token==null)return;pendingRecovery=token;long delay=Math.max(60000L,60000L-Math.max(0,System.currentTimeMillis()-since));main.postDelayed(()->{if(pendingRecovery!=token||epoch!=recoveryEpoch||!foreground||!manualViewing||closing||desired==null||!tile.id.equals(desired.id)||!tile.id.equals(activeId)||active==null||!active.locallyFinished()||!g.getBoolean("uncertain",false)||g.getBoolean("auto_recovery_consumed",false)||g.getLong("uncertain_since_ms",0L)!=since||!autoRecoveryEnabled())return;pendingRecovery=null;if(!token.tryAuthorize(tile.id,epoch,foreground,true))return;g.edit().putBoolean("auto_recovery_consumed",true).commit();CleverProfile profile=desiredProfile;Tile target=desired;if(profile==null){DirectCameraClient.cancelRecoveryPermit();return;}Bitmap retained=active.detachRetainedFrame();active.stop();active=null;activeId=null;startAutoRecovery(target,profile,retained,epoch);},delay+250L);}
    private void startAutoRecovery(Tile t,CleverProfile profile,Bitmap retained,int epoch){activeId=t.id;active=new DirectHallPlayer(context,root,v->{if(!v.startsWith("direct_dimensions_"))states.put(t.id,v);status.status(t.id,v);if(v.startsWith("recovery_complete")&&!guardPrefs().getBoolean("uncertain",false)&&!DirectCameraClient.hasUncertainSession()){locked=false;main.postDelayed(()->{if(epoch!=recoveryEpoch||!foreground||!manualViewing||desired==null||!t.id.equals(desired.id)||active==null||!active.finished())return;DirectHallPlayer prior=active;Bitmap frame=prior.detachRetainedFrame();active=null;activeId=null;closing=true;prior.stopAndThen(clean->{closing=false;if(clean&&epoch==recoveryEpoch&&foreground&&manualViewing&&desired!=null&&t.id.equals(desired.id)&&!uncertain())startNormal(desired,profile,frame);else if(frame!=null)frame.recycle();});},150);}},thumb);active.display(profile,t.id,t.x,t.y,t.w,t.h,true,true,retained,t.fill);}
    void foreground(boolean yes){foreground=yes;if(!yes){cancelPendingRecovery();cancelPreview();}}
    boolean locallyIdleForReset(){return !closing&&active==null&&previewPass==null;}
    String currentManualId(){return manualViewing?selectedId:null;}
    void repositionCurrent(Tile t){if(t==null||!manualViewing||desired==null||!t.id.equals(selectedId)||!t.id.equals(desired.id))return;desired=t;if(active!=null&&t.id.equals(activeId)&&!activePreview)active.reposition(t.x,t.y,t.w,t.h,t.fill);}
    void recover(CleverProfile profile,Tile t){
        cancelPreview();if(active!=null||closing||profile==null||!CameraCatalog.contains(t.id)||!DirectCameraClient.recoveryPermitted(t.id)){DirectCameraClient.cancelRecoveryPermit();status.status(t.id,"close_unknown");return;}
        desired=null;desiredProfile=null;activeId=t.id;selectedId=t.id;
        active=new DirectHallPlayer(context,root,v->{if(!v.startsWith("direct_dimensions_"))states.put(t.id,v);if("direct_finished".equals(v)&&!DirectCameraClient.hasUncertainSession()&&!ProfileStore.guard(context).getBoolean("uncertain",false))locked=false;status.status(t.id,v);},thumb);
        active.display(profile,t.id,t.x,t.y,t.w,t.h,false,true);
    }
    void stopForOverlay(java.util.function.Consumer<Boolean> done){stopAll();awaitIdle(android.os.SystemClock.elapsedRealtime()+10000L,done);}
    private void awaitIdle(long deadline,java.util.function.Consumer<Boolean> done){if(!closing&&active==null&&DirectCameraClient.activeProductionSessions()==0){done.accept(!uncertain());return;}if(android.os.SystemClock.elapsedRealtime()>=deadline){done.accept(false);return;}main.postDelayed(()->awaitIdle(deadline,done),100);}
    void hideForGrid(){manualViewing=false;cancelPendingRecovery();if(active!=null)active.hideUntilLayout();}
    void stopAll(){manualViewing=false;cancelPendingRecovery();cancelPreview();if(active!=null)active.hideUntilLayout();desired=null;desiredProfile=null;applyDesired();}
}
