package ru.gosha.akvilontv;
public class StreamPresentationTest{
 static void check(boolean yes){if(!yes)throw new AssertionError();}
 public static void main(String[] a){
 check(!StreamPresentation.stale(1999));check(StreamPresentation.stale(2000));
 check(!StreamPresentation.offline(29999,30000));check(StreamPresentation.offline(30000,30000));
 check(StreamPresentation.mayRetry(2,29999,30000));check(!StreamPresentation.mayRetry(3,1,30000));check(!StreamPresentation.mayRetry(0,30000,30000));
 check(StreamPresentation.backoff(0,1)==1000);check(StreamPresentation.backoff(3,1)==8000);check(StreamPresentation.backoff(2,12000)==12000);
 check(StreamPresentation.retainedStatus("reconnect",true).equals("reconnecting_frame"));check(StreamPresentation.retainedStatus("reconnect",false).equals("reconnect"));check(StreamPresentation.retainedStatus("close_unknown",true).equals("close_unknown_frame"));check(StreamPresentation.retainedStatus("error",true).equals("offline_frame"));check(StreamPresentation.retainedStatus("playing_direct",true).equals("playing_direct"));
 System.out.println("PASS retained frame policy, stale2s/offline30s, bounded retries/backoff, close guard label");
 }
}
