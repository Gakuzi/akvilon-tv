package ru.gosha.akvilontv;
/** UI policy only; never changes provider authorization. */
final class StreamPresentation {
 static final long STALE_MS=2000L, DEFAULT_OFFLINE_MS=30000L;
 static final int MAX_CONSECUTIVE_FAILURES=3;
 static boolean stale(long gap){return gap>=STALE_MS;}
 static boolean offline(long gap,long limit){return gap>=Math.max(10000L,Math.min(120000L,limit));}
 static boolean mayRetry(int failures,long gap,long limit){return failures<MAX_CONSECUTIVE_FAILURES&&!offline(gap,limit);}
 static long backoff(int failures,long protocolDelay){return Math.max(protocolDelay,Math.min(8000L,1000L<<Math.max(0,Math.min(3,failures))));}
 static String retainedStatus(String ordinary,boolean hasFrame){if(!hasFrame)return ordinary;switch(ordinary){case "reconnect":case "preparing_direct":return "reconnecting_frame";case "recovery_complete":return "recovery_complete_frame";case "error":case "offline":case "direct_finished":return "offline_frame";case "close_unknown":return "close_unknown_frame";default:return ordinary;}}
}
