package ru.gosha.akvilontv;
/** In-memory one-use demo notice ticket. Never represents a real call. */
final class DemoNoticeState {
 static final long TTL_MS=45000L;
 static final class Entry {final String token,phase;final boolean notificationOnly;final long expires;Entry(String t,String p,boolean only,long e){token=t;phase=p;notificationOnly=only;expires=e;}}
 private Entry current;
 synchronized Entry issue(String phase,boolean only,long now){if(!"ringing".equals(phase)&&!"active".equals(phase))return null;current=new Entry(java.util.UUID.randomUUID().toString(),phase,only,now+TTL_MS);return current;}
 synchronized Entry consume(String token,long now){if(current==null||token==null||!current.token.equals(token))return null;if(now>=current.expires){current=null;return null;}Entry e=current;current=null;return e;}
 synchronized boolean expire(String token,long now){if(current!=null&&current.token.equals(token)&&now>=current.expires){current=null;return true;}return false;}
 synchronized boolean pending(long now){return current!=null&&now<current.expires;}
 synchronized void clear(){current=null;}
}
