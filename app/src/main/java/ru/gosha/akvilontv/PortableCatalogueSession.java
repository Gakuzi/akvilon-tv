package ru.gosha.akvilontv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Per-Activity, per-own-profile catalog discovery: no service or background polling. */
final class PortableCatalogueSession implements AutoCloseable {
    interface Completion { void done(String message,boolean changed); }
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicBoolean cancelled=new AtomicBoolean(true);
    private CatalogDiscoveryClient client;
    private String clientScope;
    private boolean running,closed;
    private static final String LEASE="__portable_catalogue_local__"; // local registry only
    PortableCatalogueSession(Context c){app=c.getApplicationContext();}
    synchronized boolean busy(){return running;}
    synchronized void cancel(){cancelled.set(true);}
    synchronized boolean start(boolean refresh,Completion completion){
        if(closed||running||completion==null||!ScreenInteractiveGate.now(app))return false;
        String scope=CameraCatalog.scope(app);
        if(scope.isEmpty()||!ProfileStore.baseHandoffAllowed(app)||DirectCameraClient.hasUncertainSession()||DirectCameraClient.activeProductionSessions()!=0)return false;
        AtomicBoolean token=new AtomicBoolean(false);
        if(!DirectCameraClient.acquireCamera(LEASE,token))return false;
        running=true;cancelled.set(false);
        new Thread(()->{
            String message="Каталог не получен. Предыдущий список сохранён.";boolean changed=false;
            try{
                if(!scope.equals(CameraCatalog.scope(app))||cancelled.get())return;
                if(client==null||!scope.equals(clientScope)){
                    if(client!=null)client.close();client=null;clientScope=null;
                    if(!refresh){message="Сначала запусти получение списка камер.";return;}
                    CleverProfile p=ProfileStore.primary(app);
                    if(p==null){message="Сначала настрой своё CLEVERB-подключение.";return;}
                    byte[] pw=p.pass.getBytes(StandardCharsets.US_ASCII);
                    try{
                        CatalogDiscoveryClient.Credential cred=new CatalogDiscoveryClient.Credential(scope,p.host,p.port,p.device,p.server,pw,false);
                        client=CatalogDiscoveryClient.create(cred,true,s->scope.equals(s)&&scope.equals(CameraCatalog.scope(app))&&!cancelled.get()&&ScreenInteractiveGate.now(app));
                        clientScope=scope;
                    }finally{Arrays.fill(pw,(byte)0);}
                }
                CatalogDiscoveryClient.Snapshot snap=refresh?client.refreshIndex():client.snapshot();
                if(!snap.fresh||cancelled.get()||!scope.equals(CameraCatalog.scope(app)))return;
                // Publish atomic authenticated ID set before lazy detail, no invented IDs.
                changed=CameraCatalog.installNative(app,snap,scope);
                List<GenericCameraCatalog.Id> priorities=new ArrayList<>();
                for(GenericCameraCatalog.Id id:snap.ids){
                    if(!snap.verifiedNames.contains(id)){priorities.add(id);if(priorities.size()==CatalogDiscoveryClient.MAX_BATCH)break;}
                }
                if(!priorities.isEmpty()&&!cancelled.get())snap=client.loadDetails(priorities);
                if(cancelled.get()||!scope.equals(CameraCatalog.scope(app)))return;
                if(snap.fresh)changed=CameraCatalog.installNative(app,snap,scope)||changed;
                message="Камер в подтверждённом списке: "+snap.ids.size()+". Названий проверено: "+snap.verifiedNames.size()+".";
                if(snap.status!=CatalogDiscoveryClient.Status.READY)message+=" Названия загружены не полностью. Без автоматических повторов.";
                else if(snap.verifiedNames.size()<snap.ids.size())message+=" Остальные названия можно загрузить следующей партией.";
            }catch(Exception e){message="Каталог недоступен. Проверь своё подключение; автоматических повторов нет.";}
            finally{
                token.set(true);DirectCameraClient.releaseCamera(LEASE);
                synchronized(this){running=false;if(closed||!scope.equals(CameraCatalog.scope(app))){if(client!=null)client.close();client=null;clientScope=null;}}
                final String m=message;final boolean c=changed;
                main.post(()->{if(!closed)completion.done(m,c);});
            }
        },"portable-catalogue-readonly").start();
        return true;
    }
    @Override public synchronized void close(){
        closed=true;cancelled.set(true);
        if(!running&&client!=null){client.close();client=null;clientScope=null;}
    }
}
