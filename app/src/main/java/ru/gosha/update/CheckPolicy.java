package ru.gosha.update;
/** Persist only non-sensitive clock/result; callers run network work off main/UI. */
public final class CheckPolicy {
 public static final long LAUNCH_MS=6L*60*60*1000,PERIODIC_MS=12L*60*60*1000,MAX_BACKOFF_MS=6L*60*60*1000;
 public enum Trigger{FOREGROUND,PERIODIC,USER}
 public static boolean shouldCheck(Trigger trigger,boolean automatic,boolean periodicOptIn,boolean online,boolean inFlight,long now,long lastAttempt,int failureCount){
  if(!online||inFlight||now<0||lastAttempt<0||lastAttempt>now)return false;
  if(trigger==Trigger.USER)return lastAttempt==0||now-lastAttempt>=5000;
  if(!automatic||(trigger==Trigger.PERIODIC&&!periodicOptIn))return false;
  long delay=failureCount>0?Math.min(MAX_BACKOFF_MS,15L*60*1000*(1L<<Math.min(5,failureCount-1))):(trigger==Trigger.PERIODIC?PERIODIC_MS:LAUNCH_MS);
  return lastAttempt==0||now-lastAttempt>=delay;
 }
 /** Busy activity may still check tiny metadata; download/install need actual foreground+idle predicate. */
 public static boolean mayDownload(boolean explicitUserChoice,boolean autoDownloadOptIn,boolean foreground,boolean idle,boolean online,boolean metered,boolean meteredAllowed){return (explicitUserChoice||autoDownloadOptIn)&&foreground&&idle&&online&&(!metered||meteredAllowed);}
}
