package ru.gosha.akvilontv;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.KeyEvent;
import android.view.View;
import android.graphics.Color;
import android.widget.FrameLayout;
import android.widget.EditText;
public class MainActivity extends Activity {
    private WebView ui; private FrameLayout root;
    private DirectHallPlayer directPlayer;private CleverProfile directRequested;private CameraTilePool pool;private MultiGridPlayer multi;private IdlePreviewController previews;private String pairingSelectedSlot;private int multiLayoutEpoch;private String cacheLoadedScope;private boolean holdAutoGrid;private int gridHandoffEpoch;private boolean awaitingGridLayout;private static int handoffGeneration,handoffState;private int postCallGeneration;private boolean profileSwitchPending,resetInProgress,upgradeHold;private volatile boolean activityForeground;private boolean noticeOnly,leavingByHide,validOverlay;private PortableCatalogueSession catalogueSession;private ScreenInteractiveGate.Watcher interactiveWatcher;private static java.lang.ref.WeakReference<MainActivity> activeMain=new java.lang.ref.WeakReference<>(null);
    private ru.gosha.akvilontv.update.UpdateController updater;
    private boolean updaterHold,updatePreparation,updatePriorHold;private int updatePrepareEpoch;private AlertDialog updateDialog;private android.widget.TextView updateStatusView;private android.widget.Button updatePairButton,updateCheckButton,updateDownloadButton,updateInstallButton,updateChannelButton,updateAutoButton,updateAutoDownloadButton; private String updateState="Готов к проверке";
    private final android.os.Handler updateUi=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable updateTick=new Runnable(){public void run(){if(!activityForeground||updater==null)return;checkUpdateResult();refreshUpdatePanel();if(!updaterHold){updater.pairTick();updater.checkWhenIdle(false);}updateUi.postDelayed(this,15000L);}};
    private boolean updateIdleMain(){return ru.gosha.akvilontv.update.UpdateIdleState.allowed(!overlay(),activityForeground,!isFinishing(),ScreenInteractiveGate.now(this),
      !profileSwitchPending,!resetInProgress,!upgradeHold||updaterHold,!awaitingGridLayout,!CallNotice.pending(),
      DirectCameraClient.activeProductionSessions()==0,LocalResetGate.reason(this)==null,
      catalogueSession==null||!catalogueSession.busy(),previews==null||!previews.busy(),
      multi==null||!multi.active(),pool==null||pool.locallyIdleForReset(),directPlayer==null||directPlayer.idleForUpdate());}
    private boolean updateMetadataMain(){return ru.gosha.akvilontv.update.UpdateIdleState.metadata(!overlay(),activityForeground,!isFinishing(),ScreenInteractiveGate.now(this),!profileSwitchPending,!resetInProgress,!upgradeHold,!CallNotice.pending());}
    private boolean updateMetadata(){return onUiGate(this::updateMetadataMain);}
    private boolean updateIdle(){return onUiGate(this::updateIdleMain);}
    private boolean onUiGate(java.util.concurrent.Callable<Boolean> gate){if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper()){try{return gate.call();}catch(Exception e){return false;}}
      java.util.concurrent.FutureTask<Boolean> f=new java.util.concurrent.FutureTask<>(gate);if(!updateUi.post(f))return false;
      try{return f.get(1200L,java.util.concurrent.TimeUnit.MILLISECONDS);}catch(Exception e){f.cancel(false);return false;}}
    private void updateResult(String status,ru.gosha.akvilontv.update.GithubUpdates.Candidate c){
      switch(status){case "release_available_to_verify":updateState="Опубликованный выпуск: "+(c==null?"—":c.tag)+" · требуется проверка совместимости";break;case "verified_update_ready":updateState="Обновление проверено";break;
      case "no_approved_release":updateState="Нет подписанного совместимого выпуска";break;case "not_new_or_wrong_package":updateState="Нет более новой совместимой версии";break;
      case "await_system_confirmation":updateState="Ожидаем подтверждения установки";break;case "install_not_started":updateState="Установка не начата";releaseUpdaterHold();break;
      case "pair_pending":updateState="Запрос отправлен. Ожидается разрешение владельца";break;case "pair_ready":updateState="Канал подключён";break;case "pair_denied":updateState="Доступ к каналу не разрешён";break;case "pair_expired":updateState="Срок запроса истёк. Подключи канал снова";break;case "pair_cancelled":updateState="Запрос отменён на устройстве";break;case "pair_disconnected":updateState="Канал отключён на устройстве";break;case "pair_auth_expired":updateState="Доступ истёк. Отключи и подключи канал снова";break;case "pair_failed":updateState="Подключение пока недоступно";break;case "unsupported_package":updateState="Этот пакет не поддерживает публичное обновление";break;default:updateState="Проверка или загрузка не завершена";}refreshUpdatePanel();updateUi.postDelayed(this::refreshUpdatePanel,250L);
    }
    private void checkUpdateResult(){if(!updaterHold)return;int status=ru.gosha.akvilontv.update.UpdateResultReceiver.lastStatus();
      if(status!=Integer.MIN_VALUE&&status!=android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION){
        updateState=status==android.content.pm.PackageInstaller.STATUS_SUCCESS?"Установка подтверждена":"Установка отменена или не завершена";
        if(status!=android.content.pm.PackageInstaller.STATUS_SUCCESS)releaseUpdaterHold();}}
    private void releaseUpdaterHold(){if(!updaterHold)return;ru.gosha.akvilontv.update.UpdateResultReceiver.abandon(this);DirectCameraClient.cancelUpgradeMaintenance();UpgradeHold.cancel(this);
      getSharedPreferences("github_update_maintenance",MODE_PRIVATE).edit().clear().commit();updaterHold=false;upgradeHold=false;holdAutoGrid=false;if(pool!=null)pool.foreground(activityForeground);if(ui!=null&&activityForeground)ui.evaluateJavascript("window.refreshGrid && window.refreshGrid()",null);}
    private void startUpdaterInstall(){if(updater==null||updater.isBusy()||updater.readyVersion()<1||updater.readyVersion()>Integer.MAX_VALUE||!updateIdleMain()){updateState="Дождись завершения просмотра, вызова и сетевых сеансов";showUpdateSettings();return;}
      if(android.os.Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){
        try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}catch(Exception e){updateState="Открой системные разрешения установки";}return;}
      if(!DirectCameraClient.beginUpgradeMaintenance()){updateState="Сеансы ещё не завершены";showUpdateSettings();return;}
      if(!UpgradeHold.beginTarget(this,(int)updater.readyVersion())||!UpgradeHold.ready(this)||!getSharedPreferences("github_update_maintenance",MODE_PRIVATE).edit().putBoolean("own",true).commit()){UpgradeHold.cancel(this);DirectCameraClient.cancelUpgradeMaintenance();return;}
      updaterHold=true;updatePreparation=false;updatePrepareEpoch++;upgradeHold=true;holdAutoGrid=true;multiLayoutEpoch++;gridHandoffEpoch++;postCallGeneration++;awaitingGridLayout=false;
      if(previews!=null)previews.idle(false);if(pool!=null)pool.foreground(false);
      if(!updater.installByUser()){releaseUpdaterHold();updateState="Установка не начата";}else updateState="Подготовка системы установки";
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private String installedVersionLabel(){try{android.content.pm.PackageInfo p=getPackageManager().getPackageInfo(getPackageName(),0);long code=android.os.Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;return p.versionName+" ("+code+")";}catch(Exception e){return "—";}}
    private String updateChannelLabel(){return updater.channel()==ru.gosha.akvilontv.update.UpdateController.Channel.STABLE?"Стабильный":updater.channel()==ru.gosha.akvilontv.update.UpdateController.Channel.BETA?"Бета (по приглашению)":"Внутренний";}
    private void releaseUpdatePreparation(){if(!updatePreparation)return;updatePreparation=false;updatePrepareEpoch++;if(updaterHold||upgradeHold)return;holdAutoGrid=updatePriorHold;if(pool!=null)pool.foreground(activityForeground&&ScreenInteractiveGate.now(this)&&!holdAutoGrid);if(ui!=null&&activityForeground&&ScreenInteractiveGate.now(this)&&!holdAutoGrid)ui.evaluateJavascript("window.refreshGrid && window.refreshGrid()",null);}
    private void requestUpdateAction(boolean install){if(updater==null||updater.isBusy())return;if(updateIdleMain()){if(install)startUpdaterInstall();else{updateState="Загружаем и проверяем APK…";updater.downloadByUser();}refreshUpdatePanel();return;}
      if(!updateMetadataMain()||upgradeHold){updateState="Сейчас обновление недоступно";refreshUpdatePanel();return;}
      new AlertDialog.Builder(this).setTitle("Приостановить просмотр?").setMessage("Для загрузки и установки необходимо завершить активные видеосеансы. После отмены просмотр восстановится.").setNegativeButton("Отмена",null).setPositiveButton("Продолжить",(d,w)->{if(!updateMetadataMain()||updater.isBusy())return;updatePriorHold=holdAutoGrid;updatePreparation=true;holdAutoGrid=true;awaitingGridLayout=false;multiLayoutEpoch++;gridHandoffEpoch++;postCallGeneration++;if(previews!=null)previews.idle(false);if(pool!=null){pool.foreground(false);pool.stopAll();}if(multi!=null)multi.stop();if(directPlayer!=null)directPlayer.stop();updateState="Завершаем видеосеансы…";refreshUpdatePanel();waitUpdatePreparation(++updatePrepareEpoch,android.os.SystemClock.elapsedRealtime()+30000L,install);}).show();}
    private void waitUpdatePreparation(int epoch,long deadline,boolean install){if(!updatePreparation||epoch!=updatePrepareEpoch)return;if(!updateMetadataMain()||updateDialog==null||!updateDialog.isShowing()){releaseUpdatePreparation();updateState="Подготовка отменена";refreshUpdatePanel();return;}if(updateIdleMain()){if(install)startUpdaterInstall();else{updateState="Загружаем и проверяем APK…";updater.downloadByUser();}refreshUpdatePanel();return;}if(android.os.SystemClock.elapsedRealtime()>=deadline){releaseUpdatePreparation();updateState="Сеансы не завершены. Повтори позже.";refreshUpdatePanel();return;}updateUi.postDelayed(()->waitUpdatePreparation(epoch,deadline,install),150L);}
    private android.widget.Button updateButton(android.widget.LinearLayout box,String label,View.OnClickListener action){android.widget.Button b=new android.widget.Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(16);b.setMinHeight(dp(48));b.setFocusable(true);b.setOnClickListener(action);box.addView(b,new android.widget.LinearLayout.LayoutParams(-1,-2));return b;}
    private void refreshUpdatePanel(){if(updateDialog==null||!updateDialog.isShowing()||updater==null)return;boolean busy=updater.isBusy();updateStatusView.setText("Установлено: "+installedVersionLabel()+"\nКанал: "+updateChannelLabel()+"\n"+updateState+(updatePreparation?"\nПросмотр приостановлен":""));updateChannelButton.setText("Канал: "+updateChannelLabel());updateAutoButton.setText("Автопроверка: "+(updater.enabled()?"вкл":"выкл"));updateAutoDownloadButton.setText("Автозагрузка: "+(updater.autoDownload()?"вкл":"выкл"));boolean publicFeed=updater.feedAvailable();if(!publicFeed&&!updaterHold&&!updater.pairingPending())updateStatusView.append(updater.requiresPairing()?"\nНужен доступ к выбранному каналу.":"\nЭтот канал не настроен для данной сборки.");updatePairButton.setVisibility(updater.requiresPairing()?View.VISIBLE:View.GONE);updatePairButton.setText(updater.pairingPending()?"Отменить запрос":publicFeed?"Отключить канал":"Подключить канал");updatePairButton.setEnabled(!busy&&!updaterHold&&!updatePreparation&&updateMetadataMain());updateCheckButton.setEnabled(!busy&&!updaterHold&&publicFeed&&updateMetadataMain());updateDownloadButton.setEnabled(!busy&&!updaterHold&&publicFeed&&updater.hasCandidate()&&updater.readyVersion()<1);updateInstallButton.setEnabled(!busy&&!updaterHold&&publicFeed&&updater.readyVersion()>0);updateChannelButton.setEnabled(!busy&&!updaterHold&&!updatePreparation);updateAutoButton.setEnabled(!busy&&!updaterHold&&!updatePreparation);updateAutoDownloadButton.setEnabled(!busy&&!updaterHold&&!updatePreparation);if(updaterHold){updateInstallButton.setText("Подтвердить установку");updateInstallButton.setEnabled(ru.gosha.akvilontv.update.UpdateResultReceiver.pending());}else updateInstallButton.setText("Установить проверенное обновление");}
    private void showUpdateSettings(){if(updater==null)return;if(updateDialog!=null&&updateDialog.isShowing()){refreshUpdatePanel();return;}android.widget.LinearLayout box=new android.widget.LinearLayout(this);box.setOrientation(android.widget.LinearLayout.VERTICAL);box.setPadding(dp(20),dp(10),dp(20),dp(8));updateStatusView=new android.widget.TextView(this);updateStatusView.setTextSize(17);updateStatusView.setPadding(0,0,0,dp(8));box.addView(updateStatusView);updatePairButton=updateButton(box,"Подключить канал",v->{if(updater!=null&&updater.pairByUser()){updateState="Обработка запроса…";refreshUpdatePanel();}});updateCheckButton=updateButton(box,"Проверить сейчас",v->{if(updater==null||updater.isBusy()||!updateMetadataMain())return;updateState=updater.checkWhenIdle(true)?"Проверяем GitHub…":"Проверка уже выполнена недавно или пока недоступна";refreshUpdatePanel();});updateDownloadButton=updateButton(box,"Скачать и проверить",v->requestUpdateAction(false));updateInstallButton=updateButton(box,"Установить проверенное обновление",v->{if(updaterHold){ru.gosha.akvilontv.update.UpdateResultReceiver.confirm(this,this::updateIdle,true);return;}requestUpdateAction(true);});updateChannelButton=updateButton(box,"Канал",v->new AlertDialog.Builder(this).setTitle("Канал обновлений · без понижения версии").setSingleChoiceItems(new String[]{"Стабильный","Бета (по приглашению)","Внутренний (закрытый)"},updater.channel().ordinal(),(d,w)->{updater.settings(updater.enabled(),ru.gosha.akvilontv.update.UpdateController.Channel.values()[w],updater.autoDownload());updateState="Канал изменён";d.dismiss();refreshUpdatePanel();}).setNegativeButton("Отмена",null).show());updateAutoButton=updateButton(box,"Автопроверка",v->{updater.settings(!updater.enabled(),updater.channel(),updater.autoDownload());refreshUpdatePanel();});updateAutoDownloadButton=updateButton(box,"Автозагрузка",v->{updater.settings(updater.enabled(),updater.channel(),!updater.autoDownload());refreshUpdatePanel();});android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.setFillViewport(true);scroll.addView(box);updateDialog=new AlertDialog.Builder(this).setTitle("Обновления").setView(scroll).setNegativeButton("Закрыть",null).setNeutralButton("Отменить",(d,w)->{if(updaterHold){releaseUpdaterHold();updateState="Отменено";}else releaseUpdatePreparation();}).create();updateDialog.setOnDismissListener(d->{releaseUpdatePreparation();updateDialog=null;});updateDialog.show();refreshUpdatePanel();if(updateCheckButton.isEnabled())updateCheckButton.requestFocus();else if(updatePairButton.isShown()&&updatePairButton.isEnabled())updatePairButton.requestFocus();else updateDialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();}
    protected boolean overlay(){return false;}
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);CameraCatalog.init(this);if(!overlay()){catalogueSession=new PortableCatalogueSession(this);
          if(getSharedPreferences("github_update_maintenance",MODE_PRIVATE).getBoolean("own",false)){ru.gosha.akvilontv.update.UpdateResultReceiver.abandonRecorded(this);DirectCameraClient.cancelUpgradeMaintenance();UpgradeHold.cancel(this);getSharedPreferences("github_update_maintenance",MODE_PRIVATE).edit().clear().commit();}
          updater=new ru.gosha.akvilontv.update.UpdateController(this,this::updateIdle,this::updateMetadata,this::updateResult);}
        upgradeHold=UpgradeHold.held(this);if(upgradeHold){holdAutoGrid=true;if(overlay()){finish();return;}if(UpgradeHold.isReady(this))DirectCameraClient.beginUpgradeMaintenance();}
        String phase=getIntent().getStringExtra("demoPhase");if(overlay()){String token=getIntent().getStringExtra(CallNotice.EXTRA_TOKEN);if(token!=null){DemoNoticeState.Entry entry=CallNotice.consume(this,token);if(entry==null){finish();return;}phase=entry.phase;noticeOnly=entry.notificationOnly;MainActivity previous=activeMain.get();int handoff=previous==null?beginNoMainHandoff():previous.beginHandoff();getIntent().putExtra("handoff",handoff);}validOverlay=true;}else{activeMain=new java.lang.ref.WeakReference<>(this);if(getIntent().getBooleanExtra("ringDiagnosticOnly",false))holdAutoGrid=true;}
        getWindow().setBackgroundDrawableResource(overlay()?android.R.color.transparent:android.R.color.black);
        root=new FrameLayout(this);
        ui=new WebView(this);ui.setBackgroundColor(Color.TRANSPARENT);
        ui.getSettings().setJavaScriptEnabled(true);
        ui.getSettings().setAllowFileAccessFromFileURLs(false);
        ui.getSettings().setAllowUniversalAccessFromFileURLs(false);
        ui.getSettings().setAllowContentAccess(false);
        ui.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w, android.webkit.WebResourceRequest r){return handleLocalNavigation(r.getUrl().toString());}
            @Override public boolean shouldOverrideUrlLoading(WebView w,String url){return handleLocalNavigation(url);}
            @Override public void onPageFinished(WebView w,String url){
                if(overlay()){ui.evaluateJavascript("window.setHallTimeout && window.setHallTimeout("+hallSeconds()+");window.setPostCallName && window.setPostCallName("+org.json.JSONObject.quote((CameraCatalog.name(postCallCamera())==null?"Камера после звонка":CameraCatalog.name(postCallCamera())))+");window.setDemoIncomingName && window.setDemoIncomingName("+org.json.JSONObject.quote((demoIncomingCamera()==null?"Не выбрана":CameraCatalog.name(demoIncomingCamera())))+");"+(!noticeOnly&&demoIncomingCamera()!=null?"window.startDemoIncoming && window.startDemoIncoming()":""),null);}
                else publishCatalog();
            }
        });
        root.addView(ui,new FrameLayout.LayoutParams(-1,-1));setContentView(root);
        String hash="native";
        if("ringing".equals(phase)||"active".equals(phase)){hash="native-"+phase;}
        ui.loadUrl(overlay()?"file:///android_asset/index.html#"+hash:"file:///android_asset/home.html");
        ui.requestFocus();
        restoreCloseGuard();if(!overlay()){}
        directPlayer=new DirectHallPlayer(this,root,this::sendMediaStatus,this::sendThumb);
        if(!overlay()){new HomeSlots(this);pool=new CameraTilePool(this,root,this::sendTileStatus,this::sendThumb);multi=new MultiGridPlayer(this,root,this::sendTileStatus,this::sendThumb);previews=new IdlePreviewController(this,root,this::showThumb);}
        ProfileStore stored=new ProfileStore(this);
        if(!upgradeHold&&!overlay()&&!stored.hasProfile()){holdAutoGrid=true;ui.postDelayed(()->{if(activityForeground&&!isFinishing())startPhonePairing();},600);
        }else ui.postDelayed(()->sendMediaStatus("profile_saved"),1200);
        if(overlay())overridePendingTransition(anim("fade_in_short"),anim("stay_short"));
    }
    private void restoreCloseGuard(){
        android.content.SharedPreferences guard=ProfileStore.guard(this);
        if(guard.getBoolean("pending",false)){guard.edit().putBoolean("uncertain",true).putString("uncertain_reason","open").putLong("uncertain_since_ms",guard.getLong("pending_since_ms",System.currentTimeMillis())).commit();}
        boolean uncertain=guard.getBoolean("uncertain",false);long since=guard.getLong("uncertain_since_ms",0L);
        if(!guard.getBoolean("portable_guard_schema_checked",false)){
            for(String[] row:CameraCatalog.rows()){String id=row[0].replace(':','_');
                android.content.SharedPreferences prior=getSharedPreferences("direct_diagnostics_"+id,MODE_PRIVATE);
                if(prior.getBoolean("open_ack",false)&&prior.contains("close_ack")&&!prior.getBoolean("close_ack",false)){uncertain=true;since=Math.max(since,prior.getLong("started_ms",0L)+prior.getLong("elapsed_ms",0L));}
            }
            guard.edit().putBoolean("uncertain",uncertain).putLong("uncertain_since_ms",since>0?since:System.currentTimeMillis()).putBoolean("portable_guard_schema_checked",true).apply();
        }
        if(uncertain)DirectCameraClient.markUncertainSession();
    }
    private void publishCatalog(){
        CameraCatalog.init(this);
        if(ui==null||overlay())return;
        org.json.JSONArray list=new org.json.JSONArray();
        try{for(String[] row:CameraCatalog.rows())list.put(new org.json.JSONObject().put("id",row[0]).put("name",row[1]));}
        catch(org.json.JSONException ignored){}
        org.json.JSONArray favorites=new org.json.JSONArray(new Favorites(this).load());
        org.json.JSONArray home=new org.json.JSONArray(new HomeSlots(this).load());
        ui.evaluateJavascript("window.loadCatalog && window.loadCatalog("+list.toString()+","+favorites.toString()+","+home.toString()+")",null);String scope=ThumbnailCache.scope(this);if(!scope.equals(cacheLoadedScope)){cacheLoadedScope=scope;ThumbnailCache.load(this,entries->{if(ui!=null&&!isFinishing()&&scope.equals(cacheLoadedScope))for(ThumbnailCache.Entry e:entries)showThumb(e.id,e.data,e.at);});}
    }
    private void sendTileStatus(String id,String value){
        if(value.startsWith("close_unknown")&&(multi==null||!multi.active()))publishGuardState();
        if(ui!=null&&!overlay())ui.evaluateJavascript("window.tileStatus && window.tileStatus("+org.json.JSONObject.quote(id)+","+org.json.JSONObject.quote(value)+")",null);
    }
    private CameraTilePool.Tile tile(String id,String[] parts,int o,double vw,double vh){return tile(id,parts,o,vw,vh,false);}
    private CameraTilePool.Tile tile(String id,String[] parts,int o,double vw,double vh,boolean fill){
        int x=(int)Math.round(Double.parseDouble(parts[o])*root.getWidth()/vw),y=(int)Math.round(Double.parseDouble(parts[o+1])*root.getHeight()/vh);
        int w=(int)Math.round(Double.parseDouble(parts[o+2])*root.getWidth()/vw),h=(int)Math.round(Double.parseDouble(parts[o+3])*root.getHeight()/vh);
        if(x<0||y<0||w<32||h<32||x+w>root.getWidth()+2||y+h>root.getHeight()+2)throw new IllegalArgumentException();
        return new CameraTilePool.Tile(id,x,y,w,h,fill);
    }
    private void loadGrid(String url){
        if(pool==null)return;
        if(previews!=null)previews.idle(false);
        try{
            String[] p=Uri.parse(url).getPath().substring(1).split("/");
            if(p.length<2||p.length>22||(p.length-2)%5!=0)throw new IllegalArgumentException();
            double vw=Double.parseDouble(p[0]),vh=Double.parseDouble(p[1]);if(vw<=0||vh<=0)throw new IllegalArgumentException();
            java.util.List<String> fav=new HomeSlots(this).load();java.util.List<CameraTilePool.Tile> tiles=new java.util.ArrayList<>();
            for(int i=2;i<p.length;i+=5){if(!fav.contains(p[i])||!CameraCatalog.contains(p[i]))throw new IllegalArgumentException();tiles.add(tile(p[i],p,i+1,vw,vh,true));}
            awaitingGridLayout=false;gridHandoffEpoch++;if(upgradeHold||holdAutoGrid||profileSwitchPending){if(multi!=null)multi.stop();pool.stopAll();for(CameraTilePool.Tile t:tiles)sendTileStatus(t.id,"inactive");return;}
            if(multi!=null&&multi.ready(tiles.size())){if(multi.active()){multi.layout(tiles);return;}final int epoch=++multiLayoutEpoch;pool.stopAll();awaitGridIdle(tiles,epoch,android.os.SystemClock.elapsedRealtime()+16000L);return;}
            if(multi!=null&&multi.active()){multi.stopThen(clean->{if(clean&&activityForeground&&!holdAutoGrid)pool.grid(ProfileStore.primary(this),tiles);});return;}pool.grid(ProfileStore.primary(this),tiles);
        }catch(Exception e){if(awaitingGridLayout){awaitingGridLayout=false;gridHandoffEpoch++;pool.stopAll();}sendMediaStatus("error");}
    }
    private void awaitGridIdle(java.util.List<CameraTilePool.Tile> tiles,int epoch,long deadline){if(epoch!=multiLayoutEpoch||!activityForeground||isFinishing()||holdAutoGrid||upgradeHold)return;if(DirectCameraClient.activeProductionSessions()==0){multi.layout(tiles);return;}if(android.os.SystemClock.elapsedRealtime()>=deadline){for(CameraTilePool.Tile t:tiles)sendTileStatus(t.id,"offline");return;}ui.postDelayed(()->awaitGridIdle(tiles,epoch,deadline),100);}
    private void sendThumb(String id,String data){
        if(!CameraCatalog.contains(id))return;long at=System.currentTimeMillis();ThumbnailCache.put(this,id,data,at);if(previews!=null)previews.verifiedCache(id,at);showThumb(id,data,at);
    }
    private void showThumb(String id,String data,long at){if(ui==null||overlay())return;ui.evaluateJavascript("window.setThumb && window.setThumb("+org.json.JSONObject.quote(id)+","+org.json.JSONObject.quote(data)+","+at+")",null);
    }
    private int hallSeconds(){return getSharedPreferences("call_settings",MODE_PRIVATE).getInt("hall_seconds",15);}
    private String postCallCamera(){
        String id=getSharedPreferences("call_settings",MODE_PRIVATE).getString("post_camera",CameraCatalog.HALL);
        return CameraCatalog.contains(id)?id:CameraCatalog.HALL;
    }
    private String demoIncomingCamera(){String id=getSharedPreferences("call_settings",MODE_PRIVATE).getString("demo_incoming_camera","");return CameraCatalog.contains(id)?id:null;}
    private void chooseDemoIncoming(){String[][] rows=CameraCatalog.rows();String[] names=new String[rows.length];int chosen=-1;
        for(int i=0;i<rows.length;i++){names[i]=rows[i][1];if(rows[i][0].equals(demoIncomingCamera()))chosen=i;}
        new AlertDialog.Builder(this).setTitle("Камера во время демо-звонка").setSingleChoiceItems(names,chosen,(d,w)->{getSharedPreferences("call_settings",MODE_PRIVATE).edit().putString("demo_incoming_camera",rows[w][0]).apply();d.dismiss();}).setNegativeButton("Отмена",null).show();}
    private void choosePostCall(){
        String[][] rows=CameraCatalog.rows();String[] names=new String[rows.length];int chosen=0;
        for(int i=0;i<rows.length;i++){names[i]=rows[i][1];if(rows[i][0].equals(postCallCamera()))chosen=i;}
        new AlertDialog.Builder(this).setTitle("Камера после звонка").setSingleChoiceItems(names,chosen,(d,w)->{
            getSharedPreferences("call_settings",MODE_PRIVATE).edit().putString("post_camera",rows[w][0]).apply();d.dismiss();
        }).setNegativeButton("Отмена",null).show();
    }
    private void chooseHallSeconds(){
        final String[] choices={"5 секунд","10 секунд","15 секунд","30 секунд","60 секунд"};
        final int[] values={5,10,15,30,60};int chosen=2;for(int i=0;i<values.length;i++)if(values[i]==hallSeconds())chosen=i;
        new AlertDialog.Builder(this).setTitle("Камера после звонка").setSingleChoiceItems(choices,chosen,(d,w)->{
            getSharedPreferences("call_settings",MODE_PRIVATE).edit().putInt("hall_seconds",values[w]).apply();d.dismiss();
        }).setNegativeButton("Отмена",null).show();
    }
    private void openCamera(String id,String[] parts,int offset,boolean manual){
        if(profileSwitchPending){sendMediaStatus("profile_saved");return;}if(overlay()&&noticeOnly){sendMediaStatus("notice_only");return;}
        if(overlay()){int request=++postCallGeneration;sendMediaStatus("preparing_direct");directPlayer.stopAndThen(clean->{if(request!=postCallGeneration||!activityForeground||isFinishing())return;if(!clean){sendMediaStatus("close_unknown");return;}waitPostCall(id,parts,offset,manual,request,android.os.SystemClock.elapsedRealtime()+10000L);});return;}openCameraReady(id,parts,offset,manual);
    }
    private void waitPostCall(String id,String[] parts,int offset,boolean manual,int request,long deadline){if(ui==null||isFinishing()||!activityForeground||request!=postCallGeneration)return;int token=getIntent().getIntExtra("handoff",0);boolean guard=ProfileStore.guard(this).getBoolean("uncertain",false)||DirectCameraClient.hasUncertainSession();if(guard||(token!=0&&(token!=handoffGeneration||handoffState<0))){sendMediaStatus("close_unknown");return;}if((token==0||handoffState==1)&&DirectCameraClient.activeProductionSessions()==0){openCameraReady(id,parts,offset,manual);return;}if(android.os.SystemClock.elapsedRealtime()>=deadline){sendMediaStatus("offline");return;}ui.postDelayed(()->waitPostCall(id,parts,offset,manual,request,deadline),100);}
    private void openCameraReady(String id,String[] parts,int offset,boolean manual){
        if(!ScreenInteractiveGate.now(this)){sendMediaStatus("offline");return;}
        if(!CameraCatalog.contains(id)||(manual&&!isSelectable(id))){sendMediaStatus("error");return;}
        // Candidate 0.7 has one actual-provider verified camera; others remain selectable favorites until approved.
        if(!CameraTilePool.approved(id)){sendMediaStatus("unverified_camera");return;}
        CleverProfile p=ProfileStore.primary(this);if(p==null){sendMediaStatus("profile_missing");connectionSettings();return;}
        try{
            double vw=Double.parseDouble(parts[offset+4]),vh=Double.parseDouble(parts[offset+5]);
            if(vw<=0||vh<=0)throw new NumberFormatException();
            int x=(int)Math.round(Double.parseDouble(parts[offset])*root.getWidth()/vw),y=(int)Math.round(Double.parseDouble(parts[offset+1])*root.getHeight()/vh);
            int w=(int)Math.round(Double.parseDouble(parts[offset+2])*root.getWidth()/vw),h=(int)Math.round(Double.parseDouble(parts[offset+3])*root.getHeight()/vh);
            directPlayer.display(p,id,x,y,w,h,manual);
        }catch(RuntimeException e){sendMediaStatus("error");}
    }
    private int anim(String n){return getResources().getIdentifier(n,"anim",getPackageName());}
    private void sendMediaStatus(String value){
        if(ui!=null)ui.evaluateJavascript("window.mediaStatus && window.mediaStatus('"+value+"')",null);
    }
    private static int beginNoMainHandoff(){int token=++handoffGeneration;handoffState=DirectCameraClient.activeProductionSessions()==0&&!DirectCameraClient.hasUncertainSession()?1:-1;return token;}
    private int beginHandoff(){if(previews!=null)previews.idle(false);final int token=++handoffGeneration;handoffState=0;if(multi!=null&&multi.active())multi.stopThen(clean->{if(handoffGeneration==token)handoffState=clean?1:-1;});else if(pool!=null)pool.stopForOverlay(clean->{if(handoffGeneration==token)handoffState=clean?1:-1;});else handoffState=DirectCameraClient.activeProductionSessions()==0&&!DirectCameraClient.hasUncertainSession()?1:-1;return token;}
    private boolean handleLocalNavigation(String url){
        if((profileSwitchPending||resetInProgress||upgradeHold)&&!url.equals("akvilondemo://close")&&!url.equals("akvilondemo://settings-menu"))return true;
        // No JavaScript bridge, no arbitrary external navigation, no provider/door actions.
        if("akvilondemo://settings-menu".equals(url)&&!overlay()){showSettingsMenu();return true;}
        if("akvilondemo://demo-overlay".equals(url)&&!overlay()){startDemoOverlay();return true;}
        if("akvilondemo://close-camera".equals(url)&&!overlay()){if(pool!=null){pool.hideForGrid();if(holdAutoGrid||profileSwitchPending){pool.stopAll();}else{awaitingGridLayout=true;final int epoch=++gridHandoffEpoch;ui.postDelayed(()->{if(awaitingGridLayout&&gridHandoffEpoch==epoch){awaitingGridLayout=false;pool.stopAll();}},1200);}}return true;}
        if("akvilondemo://refresh-previews".equals(url)&&!overlay()){if(holdAutoGrid){holdAutoGrid=false;if(ui!=null)ui.evaluateJavascript("window.refreshGrid && window.refreshGrid()",null);}else if(pool!=null)pool.refreshPreviews();return true;}
        if("akvilondemo://pause-grid".equals(url)&&!overlay()){if(previews!=null)previews.idle(true);awaitingGridLayout=false;gridHandoffEpoch++;multiLayoutEpoch++;if(multi!=null)multi.stop();if(pool!=null)pool.stopAll();return true;}
        if(url.startsWith("akvilondemo://grid-layout/")&&!overlay()){loadGrid(url);return true;}
        if("akvilondemo://extend-view".equals(url)&&overlay()){directPlayer.extend();return true;}
        if(url.startsWith("akvilondemo://recover-grid-slot/")&&!overlay()){String[] args=Uri.parse(url).getPath().substring(1).split("/");try{int index=Integer.parseInt(args[0]);java.util.List<String> slots=new HomeSlots(this).load();if(args.length!=2||index<1||index>slots.size()||!slots.get(index-1).equals(args[1]))throw new IllegalArgumentException();showGridSlotRecovery(index,args[1]);}catch(Exception ignored){}return true;}
        if(url.startsWith("akvilondemo://home-slot/")&&!overlay()){String id=Uri.parse(url).getPath().substring(1);if(CameraCatalog.contains(id))chooseHomeSlot(id);return true;}
        if(url.startsWith("akvilondemo://favorite/")&&!overlay()){
            String id=Uri.parse(url).getPath().substring(1);if(new Favorites(this).toggle(id))publishCatalog();else ui.evaluateJavascript("window.favoriteLimit && window.favoriteLimit()",null);return true;
        }
        if(url.startsWith("akvilondemo://recover-camera/")&&!overlay()){
            String[] p=Uri.parse(url).getPath().substring(1).split("/");
            try{if(p.length!=7||!CameraCatalog.contains(p[0])||!DirectCameraClient.recoveryPermitted(p[0]))throw new IllegalArgumentException();double vw=Double.parseDouble(p[5]),vh=Double.parseDouble(p[6]);if(vw<=0||vh<=0)throw new IllegalArgumentException();
                pool.recover(ProfileStore.primary(this),tile(p[0],p,1,vw,vh));
            }catch(Exception e){DirectCameraClient.cancelRecoveryPermit();sendMediaStatus("error");}return true;
        }
        if(url.startsWith("akvilondemo://drawer-layout/")&&!overlay()){String[] p=Uri.parse(url).getPath().substring(1).split("/");try{if(p.length!=7||pool==null||!p[0].equals(pool.currentManualId()))throw new IllegalArgumentException();double vw=Double.parseDouble(p[5]),vh=Double.parseDouble(p[6]);if(vw<=0||vh<=0)throw new IllegalArgumentException();pool.repositionCurrent(tile(p[0],p,1,vw,vh));}catch(Exception ignored){}return true;}
        if((url.startsWith("akvilondemo://open-camera/")||url.startsWith("akvilondemo://catalog-open-camera/"))&&!overlay()){
            boolean catalogChoice=url.startsWith("akvilondemo://catalog-open-camera/");if(previews!=null)previews.idle(false);
            holdAutoGrid=false;awaitingGridLayout=false;gridHandoffEpoch++;
            String[] p=Uri.parse(url).getPath().substring(1).split("/");
            try{if(p.length!=7||!(catalogChoice?CameraCatalog.contains(p[0]):isSelectable(p[0])))throw new IllegalArgumentException();double vw=Double.parseDouble(p[5]),vh=Double.parseDouble(p[6]);if(vw<=0||vh<=0)throw new IllegalArgumentException();
                CameraTilePool.Tile target=tile(p[0],p,1,vw,vh);final int switchEpoch=++multiLayoutEpoch;if(multi!=null&&multi.active())multi.stopThen(clean->{if(switchEpoch!=multiLayoutEpoch||!activityForeground)return;if(clean)pool.expand(ProfileStore.primary(this),target);else sendTileStatus(target.id,"close_unknown");});else pool.expand(ProfileStore.primary(this),target);
            }catch(Exception e){sendMediaStatus("error");}return true;
        }
        if("akvilondemo://hide/ringing".equals(url)){hide("ringing");return true;}
        if("akvilondemo://hide/active".equals(url)){hide("active");return true;}
        if("akvilondemo://close".equals(url)){finish();return true;}
        if("akvilondemo://media-preload".equals(url)){return true;} // demo does not open a camera
        if("akvilondemo://media-stop".equals(url)){postCallGeneration++;directPlayer.stop();return true;}
        if("akvilondemo://media-settings".equals(url)){connectionSettings();return true;}
        if("akvilondemo://recover-connection".equals(url)&&!overlay()){String selected=pool==null?null:pool.currentManualId();recoverConnection(selected);return true;}
        if("akvilondemo://open-profile-hall".equals(url)){openProfileHall();return true;}
        if(url.startsWith("akvilondemo://media-layout/")&&overlay()){String[] parts=Uri.parse(url).getPath().substring(1).split("/");try{if(parts.length!=6)throw new IllegalArgumentException();double vw=Double.parseDouble(parts[4]),vh=Double.parseDouble(parts[5]);if(vw<=0||vh<=0)throw new IllegalArgumentException();CameraTilePool.Tile t=tile(postCallCamera(),parts,0,vw,vh);directPlayer.reposition(t.x,t.y,t.w,t.h,false);}catch(Exception ignored){}return true;}
        if(url.startsWith("akvilondemo://media-incoming/")&&overlay()){String[] parts=Uri.parse(url).getPath().substring(1).split("/");String id=demoIncomingCamera();if(parts.length==6&&id!=null)openCamera(id,parts,0,false);else sendMediaStatus("unverified_camera");return true;}
        if(url.startsWith("akvilondemo://media-hall/")&&overlay()){CallNotice.cancel(this);
            String[] parts=Uri.parse(url).getPath().substring(1).split("/");
            if(parts.length==6)openCamera(postCallCamera(),parts,0,false);else sendMediaStatus("error");
        }
        return true;
    }
    private boolean isSelectable(String id){return CameraCatalog.contains(id)&&(new Favorites(this).load().contains(id)||new HomeSlots(this).load().contains(id));}
    private void chooseHomeSlot(String id){HomeSlots store=new HomeSlots(this);java.util.List<String> slots=store.load();java.util.List<String> options=new java.util.ArrayList<>();int max=Math.min(4,slots.size()+1);for(int i=0;i<max;i++){String existing=i<slots.size()?CameraCatalog.name(slots.get(i)):"Свободно";options.add("Позиция "+(i+1)+" · "+existing);}boolean selected=slots.contains(id);if(selected)options.add("Убрать с главной");new AlertDialog.Builder(this).setTitle(CameraCatalog.name(id)+" · главная").setItems(options.toArray(new String[0]),(d,pos)->{if(selected&&pos==max)store.remove(id);else store.place(id,pos);publishCatalog();}).setNegativeButton("Отмена",null).show();}
    private void openProfileHall(){
        CleverProfile profile=ProfileStore.primary(this);
        if(profile==null){connectionSettings();return;}
        directRequested=profile;
        sendMediaStatus("preparing_direct");
        ui.evaluateJavascript("window.startLiveHall && window.startLiveHall()",null);
    }
    private String guardReason(android.content.SharedPreferences g){String r=g.getString("uncertain_reason","");if("open".equals(r)||"close".equals(r))return r;
        long since=g.getLong("uncertain_since_ms",0L),best=0L;String found="unknown";
        for(String[] row:CameraCatalog.rows()){String legacyId=row[0];android.content.SharedPreferences d=getSharedPreferences("direct_diagnostics_"+legacyId.replace(':','_'),MODE_PRIVATE);long st=d.getLong("started_ms",0L),finish=st+d.getLong("elapsed_ms",0L);if(st>0&&finish<=since+5000L&&finish>=since-5000L&&st>best&&!d.getBoolean("close_ack",false)){best=st;found=d.getBoolean("open_ack",false)?"close":"open";}}
        return found;
    }
    private String guardMessage(android.content.SharedPreferences g){String r=guardReason(g);return "open".equals(r)?"Сервер не подтвердил открытие камеры.":"close".equals(r)?"Сервер не подтвердил закрытие камеры.":"Сервер не подтвердил состояние камеры.";}
    private long guardRemaining(android.content.SharedPreferences g){return Math.max(0,60000L-Math.max(0,System.currentTimeMillis()-g.getLong("uncertain_since_ms",System.currentTimeMillis())));}
    private void publishGuardState(){if(ui==null||overlay())return;android.content.SharedPreferences g=ProfileStore.guard(this);ui.evaluateJavascript("window.guardState && window.guardState("+org.json.JSONObject.quote(guardMessage(g))+","+((guardRemaining(g)+999)/1000)+")",null);}
    private void recoverConnection(){recoverConnection(null);}
    private void recoverConnection(String wanted){
        if(overlay()||pool==null){return;}final String camera=CameraCatalog.contains(wanted)?wanted:CameraCatalog.HALL;
        android.content.SharedPreferences guard=ProfileStore.guard(this);
        if(!guard.getBoolean("uncertain",false)&&!DirectCameraClient.hasUncertainSession()){
            new AlertDialog.Builder(this).setMessage("Подключение не заблокировано. Выбери камеру.").setPositiveButton("OK",null).show();return;
        }
        long remaining=guardRemaining(guard);
        if(remaining>0L){new AlertDialog.Builder(this).setMessage(guardMessage(guard)+" Повтори через "+((remaining+999)/1000)+" с.").setPositiveButton("OK",null).show();return;}
        if(ProfileStore.primary(this)==null){connectionSettings();return;}
        new AlertDialog.Builder(this).setTitle("Восстановить подключение?")
            .setMessage("Одна ограниченная попытка открыть «"+CameraCatalog.name(camera)+"» и закрыть точный сеанс. Без удаления профиля, без открывания дверей и без повторов при ошибке.")
            .setNegativeButton("Отмена",null).setPositiveButton("Восстановить",(d,w)->{
                whenLocallyIdle(()->{if(DirectCameraClient.authorizeManualRecovery(camera)){holdAutoGrid=true;ui.evaluateJavascript("window.startRecoveryCamera && window.startRecoveryCamera("+org.json.JSONObject.quote(camera)+")",null);}else sendMediaStatus("close_unknown");});
            }).show();
    }
    private void showSettingsMenu(){if(updaterHold){showUpdateSettings();return;}if(upgradeHold){showUpgradeDialog();return;}String[] entries={"Главный экран · "+new HomeSlots(this).load().size()+"/4","Избранное · "+new Favorites(this).load().size(),"Каталог камер","Подключения и пользователи","Домофон","Диагностика","О приложении","Обновления","Полный сброс"};android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<String>(this,android.R.layout.select_dialog_item,entries){@Override public android.view.View getView(int pos,android.view.View old,android.view.ViewGroup parent){android.widget.TextView row=(android.widget.TextView)super.getView(pos,old,parent);if(pos==entries.length-1)row.setTextColor(android.graphics.Color.rgb(230,80,80));return row;}};new AlertDialog.Builder(this).setTitle("Настройки").setAdapter(adapter,(d,pos)->{if(pos==0||pos==1){ui.evaluateJavascript("window.openConfig && window.openConfig('"+(pos==1?"favorites":"home")+"')",null);}if(pos==2)catalogueSettings();if(pos==3)connectionSettings();if(pos==4)intercomSettings();if(pos==5)diagnosticSettings();if(pos==6)showAbout();if(pos==7)showUpdateSettings();if(pos==8)confirmLocalReset();}).setNegativeButton("Закрыть",null).show();}
    private void beginUpgradeHold(){if(upgradeHold||overlay()||resetInProgress)return;if(!UpgradeHold.begin(this)){return;}upgradeHold=true;holdAutoGrid=true;multiLayoutEpoch++;gridHandoffEpoch++;postCallGeneration++;handoffGeneration++;awaitingGridLayout=false;if(previews!=null)previews.idle(false);if(pool!=null){pool.foreground(false);pool.stopAll();}if(multi!=null)multi.stop();if(directPlayer!=null)directPlayer.stop();waitUpgradeIdle(android.os.SystemClock.elapsedRealtime()+30000L);}
    private void waitUpgradeIdle(long deadline){if(!upgradeHold)return;boolean idle=DirectCameraClient.activeProductionSessions()==0&&(previews==null||!previews.busy())&&(multi==null||!multi.active())&&(pool==null||pool.locallyIdleForReset())&&(directPlayer==null||directPlayer.idleForUpdate());if(idle){if(DirectCameraClient.beginUpgradeMaintenance()){if(!UpgradeHold.ready(this))DirectCameraClient.cancelUpgradeMaintenance();showUpgradeDialog();return;}}if(android.os.SystemClock.elapsedRealtime()>=deadline){showUpgradeDialog();return;}ui.postDelayed(()->waitUpgradeIdle(deadline),100);}
    private void showUpgradeDialog(){boolean ready=UpgradeHold.isReady(this);AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Подготовка обновления").setMessage(ready?"Активные сеансы остановлены. Автозапуск приостановлен до установки новой версии. Неподтверждённые сеансы сохранены.":"Ожидаем завершения сеансов. Обновление пока запрещено.").setPositiveButton("Закрыть",null);if(ready)b.setNegativeButton("Отменить подготовку",(d,w)->{DirectCameraClient.cancelUpgradeMaintenance();UpgradeHold.cancel(this);upgradeHold=false;holdAutoGrid=false;if(pool!=null)pool.foreground(activityForeground);if(ui!=null)ui.evaluateJavascript("window.refreshGrid && window.refreshGrid()",null);});b.show();}
    private void showAbout(){android.widget.LinearLayout box=new android.widget.LinearLayout(this);box.setOrientation(android.widget.LinearLayout.VERTICAL);box.setGravity(android.view.Gravity.CENTER);box.setPadding(dp(24),dp(12),dp(24),dp(12));android.widget.TextView text=new android.widget.TextView(this);text.setText("Аквилон InHome · независимый клиент\nВерсия: "+installedVersionLabel()+"\nАвтор: Евгений Климов\n"+(updater==null?"":"Канал: "+updateChannelLabel()+"\n")+"e-klimov.ru");text.setTextSize(18);text.setGravity(android.view.Gravity.CENTER);box.addView(text);try{int size=dp(132);com.google.zxing.common.BitMatrix m=AuthorQr.encode(size);android.graphics.Bitmap bm=android.graphics.Bitmap.createBitmap(size,size,android.graphics.Bitmap.Config.ARGB_8888);for(int y=0;y<size;y++)for(int x=0;x<size;x++)bm.setPixel(x,y,m.get(x,y)?android.graphics.Color.BLACK:android.graphics.Color.WHITE);android.widget.ImageView image=new android.widget.ImageView(this);image.setContentDescription("QR-код сайта автора");image.setImageBitmap(bm);box.addView(image,new android.widget.LinearLayout.LayoutParams(size,size));}catch(Exception ignored){}android.widget.Button repo=new android.widget.Button(this);repo.setAllCaps(false);repo.setText("Репозиторий GitHub");repo.setOnClickListener(v->openAboutLink("https://github.com/Gakuzi/akvilon-tv"));box.addView(repo,new android.widget.LinearLayout.LayoutParams(-2,-2));AlertDialog d=new AlertDialog.Builder(this).setTitle("О приложении").setView(box).setNeutralButton("Сайт автора",(a,w)->openAboutLink("https://e-klimov.ru")).setNegativeButton("Закрыть",null).setPositiveButton("Обновления",(a,w)->showUpdateSettings()).create();d.show();d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();}
    private void openAboutLink(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){new AlertDialog.Builder(this).setMessage(url).setPositiveButton("Закрыть",null).show();}}
    private void confirmLocalReset(){AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Вы действительно хотите сбросить?").setMessage("Удалит все пять локальных подключений, настройки, избранное, кадры, журналы и разрешения приложения. Пользователи и данные на сервере останутся. После сброса снова открой приложение.").setNegativeButton("Отмена",null).setPositiveButton("Сбросить",(d,w)->beginLocalReset()).create();dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(android.graphics.Color.rgb(230,80,80));dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();}
    private void beginLocalReset(){if(resetInProgress)return;String reason=LocalResetGate.reason(this,DirectCameraClient.activeProductionSessions()==0);if(reason!=null){resetDenied(reason);return;}resetInProgress=true;holdAutoGrid=true;multiLayoutEpoch++;gridHandoffEpoch++;postCallGeneration++;if(previews!=null)previews.idle(false);if(pool!=null)pool.stopAll();if(multi!=null)multi.stop();if(directPlayer!=null)directPlayer.stop();waitResetIdle(android.os.SystemClock.elapsedRealtime()+20000L);}
    private void waitResetIdle(long deadline){if(!resetInProgress)return;boolean idle=DirectCameraClient.activeProductionSessions()==0&&(previews==null||!previews.busy())&&(multi==null||!multi.active())&&(pool==null||pool.locallyIdleForReset());if(!idle){if(android.os.SystemClock.elapsedRealtime()>=deadline){resetDenied("Не подтверждено завершение всех сеансов. Сброс отменён.");return;}ui.postDelayed(()->waitResetIdle(deadline),100);return;}String reason=LocalResetGate.reason(this);if(reason!=null){resetDenied(reason);return;}if(!DirectCameraClient.beginLocalReset()){resetDenied("Сеанс ещё занят. Сброс отменён.");return;}reason=LocalResetGate.reason(this);if(reason!=null){DirectCameraClient.cancelLocalReset();resetDenied(reason);return;}try{android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);if(am!=null&&am.clearApplicationUserData())return;}catch(RuntimeException ignored){}DirectCameraClient.cancelLocalReset();resetDenied("Система не приняла сброс. Данные сохранены.");}
    private void resetDenied(String reason){resetInProgress=false;new AlertDialog.Builder(this).setTitle("Сброс не выполнен").setMessage(reason).setPositiveButton("Закрыть",null).show();}
    private void connectionSettings(){ProfileStore store=new ProfileStore(this);new AlertDialog.Builder(this).setTitle("Подключения и пользователи").setItems(new String[]{"Основное подключение · "+(store.hasProfile()?"сохранено":"не настроено"),"Подключения для 4 камер","Пользователи","Удалить основное подключение"},(d,pos)->{if(pos==0&&!overlay())startPhonePairing();if(pos==1&&!overlay())chooseProfiles();if(pos==2&&!overlay())new AlertDialog.Builder(this).setMessage("Управление пользователями не подтверждено в тестовой версии.").setPositiveButton("Закрыть",null).show();if(pos==3)new AlertDialog.Builder(this).setTitle("Удалить основное подключение?").setMessage("Четыре отдельных профиля не изменятся.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(a,b)->{if(ProfileStore.guardFor(this,"base").getBoolean("uncertain",false)||ProfileStore.guardFor(this,"base").getBoolean("pending",false)){new AlertDialog.Builder(this).setMessage("Сначала требуется подтверждённое завершение основного сеанса.").setPositiveButton("Закрыть",null).show();return;}store.remove();cacheLoadedScope=null;ui.evaluateJavascript("window.clearThumbs && window.clearThumbs()",null);sendMediaStatus("unconfigured");}).show();}).setNegativeButton("Закрыть",null).show();}
    private void intercomSettings(){new AlertDialog.Builder(this).setTitle("Домофон").setItems(new String[]{"Камера после звонка: "+(CameraCatalog.name(postCallCamera())==null?"Камера после звонка":CameraCatalog.name(postCallCamera())),"Время после звонка: "+hallSeconds()+" с","Камера во время демо-звонка: "+(demoIncomingCamera()==null?"Не выбрана":CameraCatalog.name(demoIncomingCamera())),"Проверить домофон","Проверить уведомление"},(d,p)->{if(p==0)choosePostCall();if(p==1)chooseHallSeconds();if(p==2)chooseDemoIncoming();if(p==3&&!overlay())startDemoOverlay();if(p==4&&!overlay())confirmNotificationTest();}).setNegativeButton("Закрыть",null).show();}
    private void showDiagnostics(){StringBuilder b=new StringBuilder();b.append("Активно: ").append(ProfileStore.activeLabel(this)).append("\nОсновной профиль: ").append(ProfileStore.hasSlot(this,"base")?"сохранён":"нет").append(" · ").append(ProfileStore.guardFor(this,"base").getBoolean("uncertain",false)?"восстановление":"готов").append("\nКаталог сохранён: ").append(CameraCatalog.rows().length).append(" камер; для обновления используй настройки каталога.\n");for(int i=1;i<=4;i++){String slot="camera"+i;android.content.SharedPreferences g=ProfileStore.guardFor(this,slot);android.content.SharedPreferences d=getSharedPreferences("grid_diag_"+i,MODE_PRIVATE);ProfileGridDiagnostics.Snapshot snap=multi==null?null:multi.snapshot(i);b.append("\n").append(ProfileStore.label(slot)).append(": ").append(ProfileStore.hasSlot(this,slot)?"сохранено":"нет профиля").append(" · ").append(g.getBoolean("uncertain",false)?"восстановление":g.getBoolean("pending",false)?"сеанс":"готово").append("\n");if(snap!=null&&(snap.openAttempted||snap.decodedFrames>0)){b.append("OPEN ").append(snap.openAck?"ACK":"—").append(" · descriptor ").append(snap.descriptorVerified?"да":"—").append(" · RTP ").append(snap.validRtpPackets).append(" · кадры ").append(snap.decodedFrames).append(" · возраст ").append(snap.lastDecodedAgeMs<0?"—":(snap.lastDecodedAgeMs/1000)+"с").append(" · CLOSE ").append(snap.closeAck?"ACK":"—").append(" · ").append(snap.reason).append("\n");}else if(d.contains("status"))b.append("Последнее: ").append(d.getString("status","—")).append(" · кадры ").append(d.getInt("decoded_frames",0)).append("\n");}new AlertDialog.Builder(this).setTitle("Диагностика подключения").setMessage(b.toString()).setPositiveButton("Закрыть",null).show();}
    private void diagnosticSettings(){new AlertDialog.Builder(this).setTitle("Диагностика").setItems(new String[]{"Состояние подключений","Восстановить основное подключение","Автовосстановление: "+(getSharedPreferences("call_settings",MODE_PRIVATE).getBoolean("auto_recovery_enabled",false)?"вкл":"выкл"),"Дополнительно: состояние домофона","Подготовить обновление"},(d,p)->{if(p==0)showDiagnostics();if(p==1)recoverConnection();if(p==2)toggleAutoRecovery();if(p==3&&!overlay())new AlertDialog.Builder(this).setMessage("Приём настоящих вызовов пока не подтверждён. Используй официальное приложение.").setPositiveButton("Закрыть",null).show();if(p==4)beginUpgradeHold();}).setNegativeButton("Закрыть",null).show();}
    private void showGridSlotRecovery(int slot,String camera){if(multi==null)return;android.content.SharedPreferences g=ProfileStore.guardFor(this,"camera"+slot);ProfileGridClient.SlotState state=multi.slotState(slot);boolean eligible=state!=null&&state.eligible&&!g.getBoolean("uncertain",false)&&!g.getBoolean("pending",false);String msg=eligible?"Можно заново открыть только эту камеру. Остальные продолжат работу.":g.getBoolean("uncertain",false)||g.getBoolean("pending",false)?"Предыдущее завершение сеанса не подтверждено. Повтор приостановлен; остальные камеры продолжают работу.":"Пока нет проверенного кадра. Остальные камеры продолжают работу.";AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Камера "+slot).setMessage(msg).setNegativeButton("Закрыть",null);if(eligible)dialog.setPositiveButton("Восстановить",(d,w)->{if(!multi.rearm(slot,camera))new AlertDialog.Builder(this).setMessage("Состояние изменилось. Повтор не выполнен.").setPositiveButton("Закрыть",null).show();});dialog.show();}
    private void whenLocallyIdle(Runnable action){if(pool==null||upgradeHold||!ScreenInteractiveGate.now(this))return;if(previews!=null)previews.idle(false);holdAutoGrid=true;multiLayoutEpoch++;if(multi!=null&&multi.active())multi.stop();pool.stopAll();long deadline=android.os.SystemClock.elapsedRealtime()+10000L;waitLocalIdle(action,deadline);}
    private void waitLocalIdle(Runnable action,long deadline){if(upgradeHold||!activityForeground||isFinishing())return;if(DirectCameraClient.activeProductionSessions()==0){action.run();return;}if(android.os.SystemClock.elapsedRealtime()>=deadline){new AlertDialog.Builder(this).setMessage("Сеанс ещё не завершён. Переключение не выполнено.").setPositiveButton("OK",null).show();return;}ui.postDelayed(()->waitLocalIdle(action,deadline),100);}
    private void chooseProfiles(){String[] options=new String[4];for(int i=0;i<4;i++)options[i]=ProfileStore.label("camera"+(i+1))+" · "+(ProfileStore.hasSlot(this,"camera"+(i+1))?"сохранено":"не настроено");new AlertDialog.Builder(this).setTitle("Отдельные подключения").setItems(options,(d,w)->chooseProfileInput("camera"+(w+1))).setNegativeButton("Закрыть",null).show();}
    private void startPhonePairing(){chooseProfileInput("base");}
    private void chooseProfileInput(String slot){new AlertDialog.Builder(this).setTitle(ProfileStore.label(slot)).setItems(new String[]{"QR с телефона · свой HTTPS-сервис","Ввести локально"},(d,w)->{if(w==0)configureRelay(slot);else editSlotManual(slot);}).setNegativeButton("Закрыть",null).show();}
    private void configureRelay(String slot){EditText field=new EditText(this);field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);field.setHint("https://ваш-сервис.example/tv-pair/");field.setText(getSharedPreferences("portable_relay",MODE_PRIVATE).getString("base",""));new AlertDialog.Builder(this).setTitle("Собственный HTTPS-сервис передачи").setMessage("Укажи только свой доверенный совместимый relay. У приложения нет встроенного частного или общего сервера.").setView(field).setNegativeButton("Отмена",null).setPositiveButton("Продолжить",(d,w)->{try{String base=RelayPairingSession.validateBase(field.getText().toString().trim());getSharedPreferences("portable_relay",MODE_PRIVATE).edit().putString("base",base).commit();pairingSelectedSlot=slot;whenLocallyIdle(()->startActivityForResult(new Intent(this,RelayPairingTvActivity.class).putExtra("relayBase",base).putExtra("profileSlot",slot),2305));}catch(Exception x){new AlertDialog.Builder(this).setMessage("Нужен корректный доверенный HTTPS адрес совместимого relay.").setPositiveButton("Закрыть",null).show();}}).show();}

    private void editSlotManual(String slot){if(!ProfileStore.validSlot(slot))return;whenLocallyIdle(()->{EditText field=new EditText(this);field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);field.setHint("CLEVERB — собственная строка подключения");AlertDialog dialog=new AlertDialog.Builder(this).setTitle(ProfileStore.label(slot)).setMessage("Передай строку своего разрешённого подключения локально. Телефонная QR-передача в этой тестовой сборке не настроена.").setView(field).setNegativeButton("Отмена",(d,w)->field.setText("")).setPositiveButton("Сохранить",(d,w)->{boolean ok=false;try{ok=ProfileStore.saveConfirmed(this,slot,CleverProfile.parse(field.getText().toString()));}catch(Exception ignored){}field.setText("");holdAutoGrid=false;publishCatalog();AlertDialog.Builder saved=new AlertDialog.Builder(this).setMessage(ok?"Подключение сохранено":"Подключение не принято. Используй собственный CLEVERB; SB2 пока не поддерживается.").setNegativeButton("Закрыть",null);if(ok&&"base".equals(slot))saved.setPositiveButton("Получить каталог",(a,b)->confirmCatalogue(true));saved.show();}).create();dialog.getWindow();dialog.show();});}
    private void catalogueSettings(){new AlertDialog.Builder(this).setTitle("Каталог камер").setItems(new String[]{"Получить список с сервера","Загрузить ещё названия (до 8)","Импортировать разрешённый список вручную"},(d,p)->{if(p==0)confirmCatalogue(true);if(p==1)confirmCatalogue(false);if(p==2)importCatalog();}).setNegativeButton("Закрыть",null).show();}
    private void confirmCatalogue(boolean refresh){
        new AlertDialog.Builder(this).setTitle(refresh?"Получить список камер?":"Загрузить следующую партию?").setMessage("Только читаем список твоего собственного CLEVERB-подключения. Закрой другие приложения inHome. Видео не открывается; неизвестные камеры не запрашиваются. До восьми названий за раз, без автоматических повторов.").setNegativeButton("Отмена",null).setPositiveButton("Получить",(d,w)->whenLocallyIdle(()->{
            if(catalogueSession==null||!catalogueSession.start(refresh,(message,changed)->{if(isFinishing()||!activityForeground)return;if(changed){if(previews!=null)previews.destroy();previews=new IdlePreviewController(this,root,this::showThumb);publishCatalog();}holdAutoGrid=false;new AlertDialog.Builder(this).setTitle("Каталог").setMessage(message).setPositiveButton("Закрыть",null).show();})){
                new AlertDialog.Builder(this).setMessage("Сначала настрой основное подключение и заверши предыдущие сеансы.").setPositiveButton("Закрыть",null).show();
            }
        })).show();
    }
    private void importCatalog(){whenLocallyIdle(()->{EditText field=new EditText(this);field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);field.setHint("[{\"id\":\"версия:номер\",\"name\":\"Моя камера\"}]");new AlertDialog.Builder(this).setTitle("Импорт собственного каталога").setMessage("Только точные ID и названия камер, разрешённых твоим подключением. Ручной список используется только для текущего собственного подключения.").setView(field).setNegativeButton("Отмена",null).setPositiveButton("Импорт",(d,w)->{boolean ok=CameraCatalog.replace(this,field.getText().toString());field.setText("");if(ok){if(previews!=null)previews.destroy();previews=new IdlePreviewController(this,root,this::showThumb);holdAutoGrid=false;publishCatalog();}new AlertDialog.Builder(this).setMessage(ok?"Каталог сохранён":"Некорректный каталог").setPositiveButton("Закрыть",null).show();}).show();});}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==2305){if(result==RESULT_FIRST_USER&&ProfileStore.validSlot(pairingSelectedSlot)){editSlotManual(pairingSelectedSlot);return;}holdAutoGrid=false;publishCatalog();}}
    private void confirmUsersCount(){new AlertDialog.Builder(this).setTitle("Пользователи Аквилона").setMessage("Закрой другие приложения inHome. Один запрос количества, без имён, ключей, приглашений и изменений.").setNegativeButton("Отмена",null).setPositiveButton("Проверить",(d,w)->{if(pool!=null){holdAutoGrid=true;pool.stopForOverlay(clean->{if(clean&&activityForeground&&!isFinishing()&&!DirectCameraClient.hasUncertainSession()&&DirectCameraClient.activeProductionSessions()==0)startActivity(new Intent(this,UsersDiagnosticActivity.class));else if(activityForeground)new AlertDialog.Builder(this).setMessage("Предыдущий сеанс не подтверждён. Проверка не запущена.").setPositiveButton("OK",null).show();});}}).show();}
    private void confirmRingQuery(){new AlertDialog.Builder(this).setTitle("Проверить состояние домофона?").setMessage("Закрой другие приложения inHome. Один запрос состояния, без вызова, камеры, открывания и повторов.").setNegativeButton("Отмена",null).setPositiveButton("Проверить",(d,w)->{if(pool!=null){holdAutoGrid=true;pool.stopForOverlay(clean->{if(clean&&activityForeground&&!isFinishing()&&!DirectCameraClient.hasUncertainSession()&&DirectCameraClient.activeProductionSessions()==0)startActivity(new Intent(this,RingDiagnosticActivity.class));else if(activityForeground)new AlertDialog.Builder(this).setMessage("Предыдущий сеанс не подтверждён. Проверка не запущена.").setPositiveButton("OK",null).show();});}}).show();}
    private void startDemoOverlay(){if(upgradeHold||!ScreenInteractiveGate.now(this))return;if(demoIncomingCamera()==null){chooseDemoIncoming();return;}CallNotice.cancel(this);int token=beginHandoff();startActivity(new Intent(this,OverlayActivity.class).putExtra("demoPhase","ringing").putExtra("handoff",token));}
    private void confirmNotificationTest(){new AlertDialog.Builder(this).setTitle("Проверить уведомление?").setMessage("Через 5 секунд появится обычное учебное системное уведомление. Никаких звонков, звука или видео. Перейди на главный экран телевизора.").setNegativeButton("Отмена",null).setPositiveButton("Начать",(d,w)->CallNotice.scheduleDemo(this)).show();}
    private void toggleAutoRecovery(){android.content.SharedPreferences p=getSharedPreferences("call_settings",MODE_PRIVATE);if(p.getBoolean("auto_recovery_enabled",false)){p.edit().putBoolean("auto_recovery_enabled",false).apply();return;}new AlertDialog.Builder(this).setTitle("Автовосстановление").setMessage("Включай только если другие приложения сейчас не используют этот аккаунт Аквилона. Одна попытка через 60 секунд, только открытая на ТВ камера. При ошибке — ручное восстановление.").setNegativeButton("Отмена",null).setPositiveButton("Включить",(d,w)->p.edit().putBoolean("auto_recovery_enabled",true).apply()).show();}
    private void editProfile(ProfileStore store){
        EditText link=new EditText(this);link.setSingleLine(false);link.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);link.setHint("Текст из QR / CLEVERB");
        new AlertDialog.Builder(this).setTitle("Одноразовая настройка").setMessage("Вставь только свою ссылку подключения. Никому она не отправляется на этапе сохранения.")
            .setView(link).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{
                boolean ok=false;
                try{ok=store.save(CleverProfile.parse(link.getText().toString()));}catch(IllegalArgumentException ignored){}
                link.setText("");
                sendMediaStatus(ok?"profile_saved":"invalid");
                new AlertDialog.Builder(this).setMessage(ok?"Профиль зашифрован и сохранён. Открой камеру для проверки прямого видео.":"Не удалось сохранить: проверь формат подключения или доступ к Android Keystore.").setPositiveButton("OK",null).show();
            }).show();
    }
    private void hide(String phase){
        // Local hide only: actionable ordinary notification, no reject/door or focusable overlay.
        if(directPlayer!=null)directPlayer.stop();leavingByHide=true;CallNotice.postDemo(this,phase,noticeOnly);finish();
    }
    @Override public void finish(){if(overlay()&&validOverlay&&!leavingByHide)CallNotice.cancel(this);super.finish();if(overlay())overridePendingTransition(anim("stay_short"),anim("fade_out_short"));}
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(ui!=null){
            String key=null;
            switch(e.getKeyCode()){
                case KeyEvent.KEYCODE_DPAD_LEFT:key="ArrowLeft";break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:key="ArrowRight";break;
                case KeyEvent.KEYCODE_DPAD_UP:key="ArrowUp";break;
                case KeyEvent.KEYCODE_DPAD_DOWN:key="ArrowDown";break;
                case KeyEvent.KEYCODE_DPAD_CENTER:case KeyEvent.KEYCODE_ENTER:key="Enter";break;
                case KeyEvent.KEYCODE_BACK:key="Escape";break;
                default:break;
            }
            if(key!=null){
                if(e.getAction()==KeyEvent.ACTION_DOWN&&(e.getRepeatCount()==0||key.startsWith("Arrow")))ui.evaluateJavascript("window.tvKey && window.tvKey('"+key+"')",null);
                return true;
            }
            if(e.getAction()==KeyEvent.ACTION_DOWN)ui.evaluateJavascript("window.tvKey && window.tvKey('Other')",null);
        }
        return super.dispatchKeyEvent(e);
    }
    @Override protected void onStop(){activityForeground=false;postCallGeneration++;multiLayoutEpoch++;if(previews!=null)previews.idle(false);if(multi!=null)multi.stop();if(pool!=null)pool.stopAll();if(directPlayer!=null)directPlayer.stop();super.onStop();}
    @Override protected void onPause(){activityForeground=false;releaseUpdatePreparation();updateUi.removeCallbacks(updateTick);if(catalogueSession!=null)catalogueSession.cancel();if(interactiveWatcher!=null){interactiveWatcher.close();interactiveWatcher=null;}postCallGeneration++;multiLayoutEpoch++;if(previews!=null)previews.idle(false);if(multi!=null)multi.stop();if(pool!=null)pool.foreground(false);super.onPause();}
    @Override protected void onResume(){super.onResume();activityForeground=true;updateUi.removeCallbacks(updateTick);if(updater!=null)updateUi.postDelayed(updateTick,1000L);if(interactiveWatcher!=null)interactiveWatcher.close();interactiveWatcher=new ScreenInteractiveGate.Watcher(this,()->{releaseUpdatePreparation();holdAutoGrid=true;if(catalogueSession!=null)catalogueSession.cancel();if(previews!=null)previews.idle(false);if(multi!=null)multi.stop();if(pool!=null)pool.stopAll();if(directPlayer!=null)directPlayer.stop();});if(!interactiveWatcher.start()){holdAutoGrid=true;return;}if(pool!=null)pool.foreground(!upgradeHold);if(!upgradeHold&&!resetInProgress&&!overlay()&&ui!=null)ui.postDelayed(()->ui.evaluateJavascript("window.refreshGrid && window.refreshGrid()",null),300);}
    @Override protected void onDestroy(){updateUi.removeCallbacks(updateTick);if(updater!=null)updater.close();if(catalogueSession!=null)catalogueSession.close();if(interactiveWatcher!=null)interactiveWatcher.close();if(!overlay()&&activeMain.get()==this)activeMain.clear();if(previews!=null)previews.destroy();if(multi!=null)multi.stop();if(pool!=null)pool.stopAll();if(directPlayer!=null)directPlayer.stop();if(ui!=null){ui.destroy();ui=null;}super.onDestroy();}
}
