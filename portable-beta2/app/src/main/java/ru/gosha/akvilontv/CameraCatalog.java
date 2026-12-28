package ru.gosha.akvilontv;
import android.content.Context;import android.content.SharedPreferences;import org.json.JSONArray;import org.json.JSONObject;import java.util.*;
/** Empty by default. Only user-supplied authorized camera IDs; no discovery claims. */
final class CameraCatalog {
 static volatile String HALL="";private static volatile String[][] rows=new String[0][2];
 static String scope(Context c){return c.getSharedPreferences("secure_connection",Context.MODE_PRIVATE).getString("cache_scope","");}
 static synchronized void clear(Context c){c.getSharedPreferences("authorized_catalog_v1",Context.MODE_PRIVATE).edit().clear().commit();c.getSharedPreferences("favorite_cameras",Context.MODE_PRIVATE).edit().clear().commit();c.getSharedPreferences("home_camera_slots",Context.MODE_PRIVATE).edit().clear().commit();c.getSharedPreferences("call_settings",Context.MODE_PRIVATE).edit().remove("post_camera").remove("demo_incoming_camera").commit();install(new String[0][2]);}
 static synchronized void init(Context c){try{String sc=scope(c);SharedPreferences p=c.getSharedPreferences("authorized_catalog_v1",Context.MODE_PRIVATE);if(sc.isEmpty()||!sc.equals(p.getString("scope",""))){install(new String[0][2]);return;}install(parse(p.getString("rows","[]")));}catch(Exception x){install(new String[0][2]);}}
 static String origin(Context c){return c.getSharedPreferences("authorized_catalog_v1",Context.MODE_PRIVATE).getString("origin","none");}
 static String[][] parse(String raw)throws Exception {if(raw==null||raw.length()>65536)throw new IllegalArgumentException();JSONArray a=new JSONArray(raw);if(a.length()>255)throw new IllegalArgumentException();ArrayList<String[]> out=new ArrayList<>();HashSet<String> seen=new HashSet<>();for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);if(o.length()!=2)throw new IllegalArgumentException();String id=o.getString("id"),name=o.getString("name").trim();if(!id.matches("[0-9]{1,10}:[0-9]{1,19}")||!seen.add(id)||name.isEmpty()||name.length()>128||hasControl(name))throw new IllegalArgumentException();String[] k=id.split(":");long flag=Long.parseLong(k[0]),obj=Long.parseLong(k[1]);if(flag>Integer.MAX_VALUE||obj<=0||!id.equals(flag+":"+obj))throw new IllegalArgumentException();out.add(new String[]{id,name});}return out.toArray(new String[0][2]);}
 private static boolean hasControl(String s){for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i)))return true;return false;}
 static synchronized boolean replace(Context c,String raw){try{String[][] parsed=parse(raw);if(scope(c).isEmpty())return false;JSONArray a=new JSONArray();for(String[] row:parsed)a.put(new JSONObject().put("id",row[0]).put("name",row[1]));if(!c.getSharedPreferences("authorized_catalog_v1",Context.MODE_PRIVATE).edit().putString("scope",scope(c)).putString("origin","manual").putString("rows",a.toString()).commit())return false;install(parsed);return true;}catch(Exception x){return false;}}
 static synchronized boolean installNative(Context c,CatalogDiscoveryClient.Snapshot snap,String expectedScope){
  if(snap==null||!snap.fresh||!expectedScope.equals(scope(c))||!expectedScope.equals(snap.scope))return false;
  try{JSONArray a=new JSONArray();int i=0;for(GenericCameraCatalog.Id id:snap.ids){i++;String name=snap.names.get(id);if(name==null)name="Камера "+i+" · название не загружено";a.put(new JSONObject().put("id",id.canonical()).put("name",name));}String raw=a.toString();String[][] parsed=parse(raw);if(!c.getSharedPreferences("authorized_catalog_v1",Context.MODE_PRIVATE).edit().putString("scope",expectedScope).putString("origin","native").putString("rows",raw).commit())return false;install(parsed);return true;}catch(Exception e){return false;}
 }
 private static synchronized void install(String[][] value){rows=value;HALL=value.length==0?"":value[0][0];}
 static boolean contains(String id){return name(id)!=null;}
 static String name(String id){for(String[] row:rows)if(row[0].equals(id))return row[1];return null;}
 static String[][] rows(){String[][] source=rows;String[][] copy=new String[source.length][2];for(int i=0;i<source.length;i++)copy[i]=source[i].clone();return copy;}
}
