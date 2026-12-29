package ru.gosha.akvilontv;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
final class HomeSlots {
 private final SharedPreferences prefs;
 HomeSlots(Context c){prefs=c.getSharedPreferences("home_camera_slots",Context.MODE_PRIVATE);if(!prefs.contains("ids")){List<String> old=new Favorites(c).load();prefs.edit().putString("ids",new JSONArray(CameraSelection.clean(old,CameraSelection.HOME_LIMIT)).toString()).commit();}}
 List<String> load(){List<String> result=new ArrayList<>();try{JSONArray a=new JSONArray(prefs.getString("ids","[]"));for(int i=0;i<a.length()&&i<CameraSelection.HOME_LIMIT;i++)result.add(a.getString(i));}catch(Exception ignored){}return CameraSelection.clean(result,CameraSelection.HOME_LIMIT);}
 boolean place(String id,int pos){return prefs.edit().putString("ids",new JSONArray(CameraSelection.placeHome(load(),id,pos)).toString()).commit();}
 boolean remove(String id){return prefs.edit().putString("ids",new JSONArray(CameraSelection.removeHome(load(),id)).toString()).commit();}
}
