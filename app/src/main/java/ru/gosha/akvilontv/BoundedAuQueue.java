package ru.gosha.akvilontv;
import java.util.ArrayDeque;
/** Decoder handoff, one fresh owner-transferred AU array per entry. Never copies,
 * waits on producer, or discards a dependent frame without a new IDR epoch. */
final class BoundedAuQueue {
 static final class Entry{final byte[] data;final long pts;final int epoch;Entry(byte[] d,long p,int e){data=d;pts=p;epoch=e;}}
 private final ArrayDeque<Entry> queue=new ArrayDeque<>();private final int maxFrames,maxBytes;
 private int bytes,epoch,dropped,resync;private boolean needIdr=true,closed;
 BoundedAuQueue(int maxFrames,int maxBytes){if(maxFrames<2||maxBytes<1024)throw new IllegalArgumentException();this.maxFrames=maxFrames;this.maxBytes=maxBytes;}
 synchronized int epoch(){return epoch;}synchronized boolean needsIdr(){return needIdr;}synchronized int dropped(){return dropped;}synchronized int resyncs(){return resync;}synchronized int bytes(){return bytes;}
 synchronized void descriptor(){queue.clear();bytes=0;epoch++;needIdr=true;notifyAll();}
 synchronized boolean offer(byte[] data,long pts,boolean idr){
  if(closed||data==null||data.length==0||data.length>maxBytes)return false;
  if(needIdr&&!idr){dropped++;return false;}
  if(queue.size()>=maxFrames||bytes+data.length>maxBytes){dropped+=queue.size();queue.clear();bytes=0;epoch++;resync++;needIdr=true;if(!idr){dropped++;notifyAll();return false;}}
  if(idr)needIdr=false;queue.addLast(new Entry(data,pts,epoch));bytes+=data.length;notifyAll();return true;
 }
 synchronized Entry poll(long wait)throws InterruptedException{if(queue.isEmpty()&&!closed)wait(wait);Entry e=queue.pollFirst();if(e!=null)bytes-=e.data.length;return e;}
 synchronized void close(){closed=true;queue.clear();bytes=0;notifyAll();}
}
