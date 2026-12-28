package ru.gosha.akvilontv;
public final class BoundedAuQueueTest {
 public static void main(String[] args)throws Exception{
  BoundedAuQueue q=new BoundedAuQueue(3,4096);q.descriptor();int epoch=q.epoch();
  if(q.offer(new byte[100],0,false))throw new AssertionError("predictive before IDR");
  byte[] idr=new byte[1000];if(!q.offer(idr,1,true))throw new AssertionError();q.offer(new byte[1000],2,false);q.offer(new byte[1000],3,false);
  BoundedAuQueue.Entry old=q.poll(1);if(old.data!=idr)throw new AssertionError("copy");
  q.offer(new byte[1000],4,false);if(q.offer(new byte[2000],5,false))throw new AssertionError("overflow predictive allowed");
  if(q.epoch()<=epoch||!q.needsIdr()||q.bytes()!=0||old.epoch==q.epoch())throw new AssertionError("epoch");
  if(q.offer(new byte[100],6,false))throw new AssertionError("gap predictive");
  q.offer(idr,7,true);BoundedAuQueue.Entry next=q.poll(1);if(next.epoch!=q.epoch()||next.data!=idr||q.needsIdr())throw new AssertionError("resync");
  q.close();if(q.offer(idr,8,true))throw new AssertionError("close");
  System.out.println("PASS bounded frames/bytes, no-copy ownership, predictive drop only until new IDR, stale pending epoch invalidation");
 }
}
