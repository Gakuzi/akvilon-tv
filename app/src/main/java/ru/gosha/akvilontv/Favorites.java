package ru.gosha.akvilontv;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
final class Favorites {
    private final SharedPreferences prefs;
    Favorites(Context c){prefs=c.getSharedPreferences("favorite_cameras",Context.MODE_PRIVATE);}
    List<String> load(){
        List<String> result=new ArrayList<>();
        if(!prefs.contains("ids")){result.add(CameraCatalog.HALL);return result;}
        try{JSONArray a=new JSONArray(prefs.getString("ids","[]"));for(int i=0;i<a.length()&&result.size()<4;i++){String id=a.getString(i);if(CameraCatalog.contains(id)&&!result.contains(id))result.add(id);}}catch(Exception ignored){}
        return result;
    }
    boolean toggle(String id){if(!CameraCatalog.contains(id))return false;List<String> list=load();if(list.contains(id))list.remove(id);else{if(list.size()>=4)return false;list.add(id);}return prefs.edit().putString("ids",new JSONArray(list).toString()).commit();}
}
