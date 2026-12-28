package ru.gosha.akvilontv;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.graphics.Color;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONObject;
/** Local, offline UI preview. There is deliberately no profile entry or provider bridge. */
public class MainActivity extends Activity {
    private WebView ui;
    protected boolean overlay(){return false;}
    @Override public void onCreate(Bundle b){super.onCreate(b);
        getWindow().setBackgroundDrawableResource(overlay()?android.R.color.transparent:android.R.color.black);
        ui=new WebView(this);ui.setBackgroundColor(Color.TRANSPARENT);
        ui.getSettings().setJavaScriptEnabled(true);ui.getSettings().setBlockNetworkLoads(true);
        ui.getSettings().setAllowFileAccessFromFileURLs(false);ui.getSettings().setAllowUniversalAccessFromFileURLs(false);ui.getSettings().setAllowContentAccess(false);
        ui.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,android.webkit.WebResourceRequest r){return onNavigation(r.getUrl().toString());}
            @Override public boolean shouldOverrideUrlLoading(WebView w,String url){return onNavigation(url);}
            @Override public void onPageFinished(WebView w,String url){if(overlay()){js("window.setHallTimeout && window.setHallTimeout("+hallSeconds()+");window.setPostCallName && window.setPostCallName("+JSONObject.quote(CameraCatalog.name(postCallCamera()))+")");}else publishCatalog();}
        });
        setContentView(ui);String phase=getIntent().getStringExtra("demoPhase");String hash="ringing".equals(phase)||"active".equals(phase)?"native-"+phase:"native";
        ui.loadUrl(overlay()?"file:///android_asset/index.html#"+hash:"file:///android_asset/home.html");ui.requestFocus();
    }
    private void js(String code){if(ui!=null)ui.evaluateJavascript(code,null);}
    private int hallSeconds(){return getSharedPreferences("demo_settings",MODE_PRIVATE).getInt("hall_seconds",15);}
    private String postCallCamera(){String id=getSharedPreferences("demo_settings",MODE_PRIVATE).getString("post_camera",CameraCatalog.HALL);return CameraCatalog.contains(id)?id:CameraCatalog.HALL;}
    private void publishCatalog(){JSONArray list=new JSONArray();try{for(String[] row:CameraCatalog.rows())list.put(new JSONObject().put("id",row[0]).put("name",row[1]));}catch(Exception ignored){}
        JSONArray fav=new JSONArray(new Favorites(this).load());js("window.loadCatalog && window.loadCatalog("+list+","+fav+")");}
    private void status(){js("window.mediaStatus && window.mediaStatus('demo_offline')");}
    private void allTilesOffline(){for(String[] r:CameraCatalog.rows())js("window.tileStatus && window.tileStatus("+JSONObject.quote(r[0])+",'demo_offline')");}
    private void pickTimeout(){int[] values={5,10,15,30,60};String[] labels={"5 секунд","10 секунд","15 секунд","30 секунд","60 секунд"};int selected=2;for(int i=0;i<values.length;i++)if(values[i]==hallSeconds())selected=i;
        new AlertDialog.Builder(this).setTitle("Камера после звонка").setSingleChoiceItems(labels,selected,(d,w)->{getSharedPreferences("demo_settings",MODE_PRIVATE).edit().putInt("hall_seconds",values[w]).apply();js("window.setHallTimeout && window.setHallTimeout("+values[w]+")");d.dismiss();}).setNegativeButton("Отмена",null).show();}
    private void pickPostCamera(){String[][] rows=CameraCatalog.rows();String[] labels=new String[rows.length];int selected=0;for(int i=0;i<rows.length;i++){labels[i]=rows[i][1];if(rows[i][0].equals(postCallCamera()))selected=i;}
        new AlertDialog.Builder(this).setTitle("Камера после звонка · демо").setSingleChoiceItems(labels,selected,(d,w)->{getSharedPreferences("demo_settings",MODE_PRIVATE).edit().putString("post_camera",rows[w][0]).apply();js("window.setPostCallName && window.setPostCallName("+JSONObject.quote(rows[w][1])+")");d.dismiss();}).setNegativeButton("Отмена",null).show();}
    private void settings(){new AlertDialog.Builder(this).setTitle("Демонстрационная сборка").setItems(new String[]{"Подключение пока недоступно","Время после звонка: "+hallSeconds()+" с","Камера после звонка: "+CameraCatalog.name(postCallCamera())},(d,w)->{if(w==1)pickTimeout();else if(w==2)pickPostCamera();else new AlertDialog.Builder(this).setMessage("Этот макет работает без сети. Реальное подключение и QR будут добавлены после проверки поставщиком.").setPositiveButton("OK",null).show();}).setNegativeButton("Закрыть",null).show();}
    private boolean onNavigation(String url){
        if(!url.startsWith("akvilondemo://"))return true; // no external WebView navigation
        String cmd=url.substring("akvilondemo://".length());
        if(cmd.equals("demo-overlay")&&!overlay()){startActivity(new Intent(this,OverlayActivity.class).putExtra("demoPhase","ringing"));return true;}
        if(cmd.startsWith("favorite/")&&!overlay()){String id=cmd.substring("favorite/".length());if(new Favorites(this).toggle(id))publishCatalog();else js("window.favoriteLimit && window.favoriteLimit()");return true;}
        if(cmd.startsWith("grid-layout/")&&!overlay()){allTilesOffline();return true;}
        if(cmd.startsWith("open-camera/")&&!overlay()){status();return true;}
        if(cmd.equals("media-settings")){settings();return true;}
        if(cmd.equals("open-profile-hall")){js("window.startLiveHall && window.startLiveHall()");return true;}
        if(cmd.startsWith("media-hall/")&&overlay()){status();return true;}
        if(cmd.equals("close")||cmd.startsWith("hide/")){finish();return true;}
        return true;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){if(ui!=null){String k=null;switch(e.getKeyCode()){
        case KeyEvent.KEYCODE_DPAD_LEFT:k="ArrowLeft";break;case KeyEvent.KEYCODE_DPAD_RIGHT:k="ArrowRight";break;case KeyEvent.KEYCODE_DPAD_UP:k="ArrowUp";break;case KeyEvent.KEYCODE_DPAD_DOWN:k="ArrowDown";break;case KeyEvent.KEYCODE_DPAD_CENTER:case KeyEvent.KEYCODE_ENTER:k="Enter";break;case KeyEvent.KEYCODE_BACK:k="Escape";break;default:break;}
        if(k!=null){if(e.getAction()==KeyEvent.ACTION_DOWN&&(e.getRepeatCount()==0||k.startsWith("Arrow")))js("window.tvKey && window.tvKey('"+k+"')");return true;}}
        return super.dispatchKeyEvent(e);}
    @Override protected void onResume(){super.onResume();if(!overlay()&&ui!=null)ui.postDelayed(()->js("window.refreshGrid && window.refreshGrid()"),300);}
    @Override protected void onDestroy(){if(ui!=null){ui.destroy();ui=null;}super.onDestroy();}
}
