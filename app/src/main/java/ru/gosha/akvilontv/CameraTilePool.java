package ru.gosha.akvilontv;
import android.content.Context;
import android.widget.FrameLayout;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
final class CameraTilePool {
    interface Status{void status(String camera,String value);}
    static final class Tile{final String id;final int x,y,w,h;Tile(String id,int x,int y,int w,int h){this.id=id;this.x=x;this.y=y;this.w=w;this.h=h;}}
    private final Context context;private final FrameLayout root;private final Status status;private final DirectHallPlayer.Thumbnail thumb;
    private final Map<String,String> states=new HashMap<>();
    private DirectHallPlayer active;private String activeId,selectedId;
    private CleverProfile desiredProfile;private Tile desired;private boolean closing,locked;
    CameraTilePool(Context c,FrameLayout r,Status s,DirectHallPlayer.Thumbnail t){context=c;root=r;status=s;thumb=t;}
    static boolean approved(String id){return CameraCatalog.contains(id);}
    private boolean uncertain(){return locked||DirectCameraClient.hasUncertainSession()||context.getSharedPreferences("direct_guard",Context.MODE_PRIVATE).getBoolean("uncertain",false);}
    void grid(CleverProfile profile,List<Tile> tiles){
        Tile chosen=null;
        for(Tile t:tiles)if(approved(t.id)&&t.id.equals(selectedId)){chosen=t;break;}
        if(chosen==null)for(Tile t:tiles)if(approved(t.id)){chosen=t;break;}
        for(Tile t:tiles)if(chosen==null||!t.id.equals(chosen.id))status.status(t.id,approved(t.id)?"inactive":"unverified_camera");
        desiredProfile=profile;desired=chosen;applyDesired();
    }
    void expand(CleverProfile profile,Tile t){
        selectedId=t.id;desiredProfile=profile;desired=approved(t.id)?t:null;
        if(!approved(t.id))status.status(t.id,"unverified_camera");
        if(active!=null&&t.id.equals(activeId)&&active.finished()&&!uncertain()){DirectHallPlayer previous=active;active=null;activeId=null;closing=true;previous.stopAndThen(clean->{closing=false;if(!clean){locked=true;android.content.SharedPreferences g=context.getSharedPreferences("direct_guard",Context.MODE_PRIVATE);if(!g.getBoolean("uncertain",false))g.edit().putBoolean("uncertain",true).putString("uncertain_reason","unknown").putLong("uncertain_since_ms",System.currentTimeMillis()).apply();}applyDesired();});return;}
        applyDesired();
    }
    private void applyDesired(){
        if(closing)return;
        if(active!=null&&(desired==null||!activeId.equals(desired.id))){
            String old=activeId;DirectHallPlayer previous=active;active=null;activeId=null;closing=true;
            status.status(old,"inactive");previous.stopAndThen(clean->{closing=false;if(!clean){locked=true;android.content.SharedPreferences g=context.getSharedPreferences("direct_guard",Context.MODE_PRIVATE);if(!g.getBoolean("uncertain",false))g.edit().putBoolean("uncertain",true).putString("uncertain_reason","unknown").putLong("uncertain_since_ms",System.currentTimeMillis()).apply();}applyDesired();});
            return;
        }
        if(desired==null)return;
        Tile t=desired;
        if(uncertain()){status.status(t.id,"close_unknown");return;}
        if(desiredProfile==null){status.status(t.id,"profile_missing");return;}
        if(active!=null){active.layout(t.x,t.y,t.w,t.h);active.visible(true);String state=states.get(t.id);if(state!=null)status.status(t.id,state);return;}
        activeId=t.id;selectedId=t.id;
        active=new DirectHallPlayer(context,root,v->{if(!v.startsWith("direct_dimensions_"))states.put(t.id,v);status.status(t.id,v);},thumb);
        active.display(desiredProfile,t.id,t.x,t.y,t.w,t.h,true);
    }
    void recover(CleverProfile profile,Tile t){
        if(active!=null||closing||profile==null||!CameraCatalog.HALL.equals(t.id)||!DirectCameraClient.recoveryPermitted(t.id)){DirectCameraClient.cancelRecoveryPermit();status.status(t.id,"close_unknown");return;}
        desired=null;desiredProfile=null;activeId=t.id;selectedId=t.id;
        active=new DirectHallPlayer(context,root,v->{if(!v.startsWith("direct_dimensions_"))states.put(t.id,v);if("direct_finished".equals(v)&&!DirectCameraClient.hasUncertainSession()&&!context.getSharedPreferences("direct_guard",Context.MODE_PRIVATE).getBoolean("uncertain",false))locked=false;status.status(t.id,v);},thumb);
        active.display(profile,t.id,t.x,t.y,t.w,t.h,false,true);
    }
    void stopAll(){desired=null;desiredProfile=null;applyDesired();}
}
