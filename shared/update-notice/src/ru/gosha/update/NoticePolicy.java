package ru.gosha.update;
/** Pure state policy; all time values are elapsedRealtime milliseconds except verifiedAt wall clock. */
public final class NoticePolicy {
 public static final long FOREGROUND_DEBOUNCE_MS=10*60*1000L, PERIODIC_MS=4*60*60*1000L, FAILURE_DEBOUNCE_MS=15*60*1000L, MANUAL_DEBOUNCE_MS=5000L, BADGE_TTL_MS=6*60*60*1000L;
 public enum Trigger{ENTRY,PERIODIC,USER}
 public static boolean channel(String c){return "stable".equals(c)||"beta".equals(c)||"dev".equals(c);}
 public static boolean allowed(boolean enabled,boolean on,boolean interactive,boolean online,boolean entitled,boolean metadataIdle,boolean inFlight){return enabled&&on&&interactive&&online&&entitled&&metadataIdle&&!inFlight;}
 public static boolean due(Trigger trigger,long elapsed,long lastAttempt,boolean failed){if(trigger==null||elapsed<0)return false;if(lastAttempt<=0||lastAttempt>elapsed)return true;long delay=trigger==Trigger.USER?MANUAL_DEBOUNCE_MS:failed?FAILURE_DEBOUNCE_MS:trigger==Trigger.PERIODIC?PERIODIC_MS:FOREGROUND_DEBOUNCE_MS;return elapsed-lastAttempt>=delay;}
 public static String key(String channel,long versionCode,String sha256){if(!channel(channel)||versionCode<=0||versionCode>2100000000||sha256==null||!sha256.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("release identity");return channel+":"+versionCode+":"+sha256;}
 public static boolean visible(String currentChannel,String releaseChannel,long installed,long offered,long now,long verifiedAt){return channel(currentChannel)&&currentChannel.equals(releaseChannel)&&installed>0&&offered>installed&&verifiedAt>0&&now>=verifiedAt&&now-verifiedAt<=BADGE_TTL_MS;}
 public static boolean shouldNotify(long offered,long lastNotifiedCode,boolean visible,boolean osAllowed){return visible&&osAllowed&&offered>0&&offered>lastNotifiedCode;}
 public static boolean consistent(long offered,String digest,long lastSeenCode,String lastSeenDigest){return offered>0&&digest!=null&&digest.matches("[0-9a-f]{64}")&&(offered>lastSeenCode||(offered==lastSeenCode&&digest.equals(lastSeenDigest)));}
 private NoticePolicy(){}
}
