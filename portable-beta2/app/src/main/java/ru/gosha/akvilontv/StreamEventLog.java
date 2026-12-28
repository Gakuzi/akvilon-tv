package ru.gosha.akvilontv;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
/** Private device-local append-only bounded ring; no media or profile data. */
final class StreamEventLog {
 private static final int MAX=512, MAX_CHARS=131072;
 private static final Object LOCK=new Object();
 private static final java.util.concurrent.ThreadPoolExecutor WRITER=new java.util.concurrent.ThreadPoolExecutor(0,1,20,java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.ArrayBlockingQueue<Runnable>(64),new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
 private static boolean event(String v){return java.util.Arrays.asList("attempt_start","open_sent","open_result","open_ack_descriptor","first_render","stale","reconnect","offline","session_result","close_unknown","decoder_error","grid_start","grid_result","slot_result","guard_blocked","decoder_resync","decoder_metrics","local_preflight_false_guard_repaired").contains(v);}
 private static String reason(String v){return v!=null&&v.matches("[a-z_]{1,64}")?v:"unknown";}
 static void append(Context c,String id,int attempt,String event,String detail,long a,long b,long d){
  if(!CameraCatalog.contains(id)||!event(event))return;
  final Context app=c.getApplicationContext();final long time=System.currentTimeMillis();final String safeReason=reason(detail);WRITER.execute(()->write(app,"base",attempt,event,safeReason,a,b,d,time));
 }
 static void appendGrid(Context c,int slot,String event,String detail,long a,long b,long d){if(slot<1||slot>4||!event(event))return;Context app=c.getApplicationContext();long time=System.currentTimeMillis();String r=reason(detail);WRITER.execute(()->write(app,"slot"+slot,0,event,r,a,b,d,time));}
 private static void write(Context c,String scope,int attempt,String event,String detail,long a,long b,long d,long time){
  synchronized(LOCK){try{SharedPreferences pref=c.getSharedPreferences("stream_event_log",Context.MODE_PRIVATE);String raw=pref.getString("events","[]");JSONArray old=raw.length()<=MAX_CHARS?new JSONArray(raw):new JSONArray();JSONArray arr=new JSONArray();
   for(int i=Math.max(0,old.length()-(MAX-1));i<old.length();i++){JSONObject obj=old.optJSONObject(i);if(obj!=null){obj.remove("camera");if(!obj.has("scope"))obj.put("scope","base");arr.put(obj);}}
   arr.put(new JSONObject().put("time_ms",time).put("scope",scope).put("attempt",Math.max(0,attempt)).put("event",event).put("reason",detail).put("a",a).put("b",b).put("c",d));
   while(arr.length()>1&&arr.toString().length()>MAX_CHARS)arr.remove(0);pref.edit().putString("events",arr.toString()).apply();
  }catch(Exception ignored){}}
 }
}
