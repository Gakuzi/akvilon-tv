package ru.gosha.akvilontv;
import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Manual076SyntheticTest {
 static void check(boolean x,String m){if(!x)throw new AssertionError(m);}
 static long sec(long n){return n*1000000000L;}
 static void budgets()throws Exception{
  DirectCameraClient.WindowBudget b=new DirectCameraClient.WindowBudget();
  for(int i=0;i<95;i++){
   for(int j=0;j<20;j++)b.packet(sec(i),1000);
   for(int j=0;j<15;j++)b.au(sec(i),2000);
   b.keepalive(sec(i));
  }
  DirectCameraClient.WindowBudget w=new DirectCameraClient.WindowBudget();
  w.packet(0,8*1024*1024);
  try{w.packet(sec(29),1);throw new AssertionError("wire cap bypass");}catch(DirectCameraClient.Blocked e){check(e.getMessage().equals("wire_cap"),"wire code");}
  w.packet(sec(30),1);
  DirectCameraClient.WindowBudget k=new DirectCameraClient.WindowBudget();
  for(int i=0;i<36;i++)k.keepalive(0);
  try{k.keepalive(sec(29));throw new AssertionError("keepalive cap bypass");}catch(DirectCameraClient.Blocked e){check(e.getMessage().equals("keepalive_cap"),"keepalive code");}
  k.keepalive(sec(30));
  check(DirectCameraClient.saturatingAdd(Integer.MAX_VALUE-1,10)==Integer.MAX_VALUE,"safe totals");
  System.out.println("SYNTHETIC_ROLLING_BUDGET_95S_PASS");
 }
 static void longManual(Path input,Path output)throws Exception{
  DirectCameraClientSyntheticTest.Fixture f=new DirectCameraClientSyntheticTest.Fixture(Files.readAllBytes(input));
  check(f.frames>=320,"long fixture");
  try(DirectCameraClientSyntheticTest.Peer peer=new DirectCameraClientSyntheticTest.Peer(f,"normal","99:900076")){
   AtomicBoolean stop=new AtomicBoolean();ByteArrayOutputStream out=new ByteArrayOutputStream();
   final int[] frames={0},descriptors={0};final long[] last={-1};
   DirectCameraClient.Callback cb=new DirectCameraClient.Callback(){
    public void onDescriptor(byte[] s,byte[] p){descriptors[0]++;}
    public void onAccessUnit(byte[] au,long us,boolean idr){check(us>=last[0],"manual pts");last[0]=us;out.write(au,0,au.length);frames[0]++;if(frames[0]>=f.frames)stop.set(true);}
    public void onStatus(String code){}
   };
   DirectCameraClient.Result r=DirectCameraClient.runFixture(peer.profile,cb,stop,0L);
   check(r.status.equals("stopped")&&r.closeAck&&r.localClosed&&r.mediaWindowMs>=60000&&r.keepaliveSent>=60,"manual beyond sixty then exact close");
   check(frames[0]==f.frames&&r.units==f.frames&&descriptors[0]==1&&peer.opens==1&&peer.subs==1&&peer.closes==1&&peer.samePort,"single continuous manual lifecycle");
   Files.write(output,out.toByteArray());
   System.out.println("SYNTHETIC_MANUAL_GT60S_PASS units="+r.units+" media_ms="+r.mediaWindowMs+" keepalives="+r.keepaliveSent+" closeAck="+r.closeAck);
  }
 }
 public static void main(String[] args)throws Exception{budgets();if(args.length==2)longManual(Paths.get(args[0]),Paths.get(args[1]));}
}

