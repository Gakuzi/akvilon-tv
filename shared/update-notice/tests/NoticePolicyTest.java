package ru.gosha.update;
public final class NoticePolicyTest {
 private static int n;
 private static void ok(boolean b){n++;if(!b)throw new AssertionError("case "+n);}
 public static void main(String[] args){
  ok(NoticePolicy.allowed(true,true,true,true,true,true,false));
  for(int fail=0;fail<7;fail++){boolean[] a={true,true,true,true,true,true,false};a[fail]=!a[fail];ok(!NoticePolicy.allowed(a[0],a[1],a[2],a[3],a[4],a[5],a[6]));}
  ok(NoticePolicy.channel("stable"));ok(NoticePolicy.channel("beta"));ok(NoticePolicy.channel("dev"));ok(!NoticePolicy.channel("other"));ok(!NoticePolicy.channel(null));
  long t=1000;ok(NoticePolicy.due(NoticePolicy.Trigger.ENTRY,t,0,false));ok(!NoticePolicy.due(NoticePolicy.Trigger.ENTRY,t+NoticePolicy.FOREGROUND_DEBOUNCE_MS-1,t,false));ok(NoticePolicy.due(NoticePolicy.Trigger.ENTRY,t+NoticePolicy.FOREGROUND_DEBOUNCE_MS,t,false));
  ok(!NoticePolicy.due(NoticePolicy.Trigger.PERIODIC,t+NoticePolicy.PERIODIC_MS-1,t,false));ok(NoticePolicy.due(NoticePolicy.Trigger.PERIODIC,t+NoticePolicy.PERIODIC_MS,t,false));ok(!NoticePolicy.due(NoticePolicy.Trigger.USER,t+4999,t,false));ok(NoticePolicy.due(NoticePolicy.Trigger.USER,t+5000,t,true));
  ok(!NoticePolicy.due(NoticePolicy.Trigger.ENTRY,t+NoticePolicy.FAILURE_DEBOUNCE_MS-1,t,true));ok(NoticePolicy.due(NoticePolicy.Trigger.ENTRY,t+NoticePolicy.FAILURE_DEBOUNCE_MS,t,true));ok(NoticePolicy.due(NoticePolicy.Trigger.ENTRY,t,t+100,false));ok(!NoticePolicy.due(null,t,0,false));ok(!NoticePolicy.due(NoticePolicy.Trigger.ENTRY,-1,0,false));
  ok(NoticePolicy.visible("stable","stable",43,44,t+1,t));ok(!NoticePolicy.visible("beta","stable",43,44,t+1,t));ok(!NoticePolicy.visible("stable","stable",44,44,t+1,t));ok(!NoticePolicy.visible("stable","stable",45,44,t+1,t));ok(!NoticePolicy.visible("stable","stable",0,44,t+1,t));ok(!NoticePolicy.visible("stable","stable",43,44,t-1,t));ok(!NoticePolicy.visible("stable","stable",43,44,t+NoticePolicy.BADGE_TTL_MS+1,t));ok(NoticePolicy.visible("stable","stable",43,44,t+NoticePolicy.BADGE_TTL_MS,t));
  ok(NoticePolicy.shouldNotify(44,0,true,true));ok(!NoticePolicy.shouldNotify(44,44,true,true));ok(!NoticePolicy.shouldNotify(43,44,true,true));ok(NoticePolicy.shouldNotify(45,44,true,true));ok(!NoticePolicy.shouldNotify(45,44,false,true));ok(!NoticePolicy.shouldNotify(45,44,true,false));
  String a=String.format("%064d",0),b=String.format("%064d",1);ok(NoticePolicy.consistent(44,a,0,""));ok(NoticePolicy.consistent(44,a,44,a));ok(!NoticePolicy.consistent(44,b,44,a));ok(!NoticePolicy.consistent(43,a,44,a));ok(NoticePolicy.consistent(45,b,44,a));ok(!NoticePolicy.consistent(45,"bad",44,a));
  ok(NoticePolicy.key("beta",44,a).equals("beta:44:"+a));try{NoticePolicy.key("unknown",44,a);throw new AssertionError("invalid accepted");}catch(IllegalArgumentException expected){n++;}try{NoticePolicy.key("stable",-1,a);throw new AssertionError("invalid accepted");}catch(IllegalArgumentException expected){n++;}try{NoticePolicy.key("stable",44,"bad");throw new AssertionError("invalid accepted");}catch(IllegalArgumentException expected){n++;}
  System.out.println("PASS "+n+" notice policy cases");
 }
}
