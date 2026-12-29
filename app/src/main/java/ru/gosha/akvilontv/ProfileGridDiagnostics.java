package ru.gosha.akvilontv;
/** In-memory redacted per-slot diagnostics. UI supplies actual codec render
 * callback separately; an AU or RTP datagram is never a decoded frame. */
public final class ProfileGridDiagnostics {
 private final State[] slots={new State(),new State(),new State(),new State()};
 private static long now(){return System.nanoTime();}
 private static final class State {
  long catalogUpdatedMs=-1,lastDecodedNs=0,lastAuNs=0;
  int catalogCount=-1,decoded=0,aus=0,rtp=0,udp=0,keeps=0;
  boolean openAttempted,openSent,openAck,descriptor,peerVerified,subscribed,closeAttempted,closeAck,localClosed,blocked,reconnecting;
  String stage="not_started",openOutcome="not_attempted",closeOutcome="not_attempted",reason="not_started";
 }
 public static final class Snapshot {
  public final int slot,catalogCount,decodedFrames,accessUnits,validRtpPackets,udpDatagrams,keepalives;
  public final long catalogUpdatedMs,lastDecodedAgeMs,lastAuAgeMs;
  public final boolean openAttempted,openSent,openAck,descriptorVerified,mediaPeerVerified,subscribed,closeAttempted,closeAck,localClosed,guardBlocked,reconnecting;
  public final String stage,openOutcome,closeOutcome,reason;
  Snapshot(int i,State s){
   slot=i;catalogCount=s.catalogCount;catalogUpdatedMs=s.catalogUpdatedMs;decodedFrames=s.decoded;accessUnits=s.aus;validRtpPackets=s.rtp;udpDatagrams=s.udp;keepalives=s.keeps;
   long t=now();lastDecodedAgeMs=s.lastDecodedNs==0?-1:Math.max(0,(t-s.lastDecodedNs)/1000000);lastAuAgeMs=s.lastAuNs==0?-1:Math.max(0,(t-s.lastAuNs)/1000000);
   openAttempted=s.openAttempted;openSent=s.openSent;openAck=s.openAck;descriptorVerified=s.descriptor;mediaPeerVerified=s.peerVerified;subscribed=s.subscribed;
   closeAttempted=s.closeAttempted;closeAck=s.closeAck;localClosed=s.localClosed;guardBlocked=s.blocked;reconnecting=s.reconnecting;
   stage=s.stage;openOutcome=s.openOutcome;closeOutcome=s.closeOutcome;reason=s.reason;
  }
 }
 private State state(int slot){if(slot<1||slot>4)throw new IllegalArgumentException("slot");return slots[slot-1];}
 /** Call only on verified owner catalogue snapshot, not UI placeholders. */
 public synchronized void catalogVerified(int slot,int count,long wallClockMs){
  if(count<0||wallClockMs<=0)throw new IllegalArgumentException("catalogue");
  State s=state(slot);s.catalogCount=count;s.catalogUpdatedMs=wallClockMs;
 }
 /** Call from actual MediaCodec rendering event (not enqueue, AU, decode request). */
 public synchronized void decodedFrame(int slot){State s=state(slot);s.decoded=DirectCameraClient.saturatingAdd(s.decoded,1);s.lastDecodedNs=now();}
 public synchronized Snapshot snapshot(int slot){return new Snapshot(slot,state(slot));}
 private synchronized void update(int slot,DirectCameraClient.ProgressSnapshot p){
  State s=state(slot);
  if("opening".equals(p.stage)&&(!s.stage.equals("opening"))){
   s.decoded=0;s.lastDecodedNs=0;s.lastAuNs=0;s.aus=s.rtp=s.udp=s.keeps=0;
  }
  s.stage=p.stage;s.openOutcome=p.openOutcome;s.closeOutcome=p.closeOutcome;s.reason=p.reason;
  s.openAttempted=p.openAttempted;s.openSent=p.openSent;s.openAck=p.openAck;s.descriptor=p.descriptorVerified;s.peerVerified=p.mediaPeerVerified;s.subscribed=p.subscribed;
  s.closeAttempted=p.closeAttempted;s.closeAck=p.closeAck;s.localClosed=p.localClosed;
  s.udp=p.udpDatagrams;s.rtp=p.validRtpPackets;s.aus=p.accessUnits;s.keeps=p.keepalives;
  if(p.lastAuAgeMs>=0)s.lastAuNs=now()-p.lastAuAgeMs*1000000L;
 }
 public synchronized void slotResult(int slot,DirectCameraClient.Result r,boolean blocked,boolean reconnecting){
  State s=state(slot);s.blocked=blocked;s.reconnecting=reconnecting;
  if(r!=null){
   s.openAttempted=r.openAttempted;s.openSent=r.openSent;s.openAck=r.openAck;s.descriptor=r.matchedDescriptor;s.peerVerified=r.mediaPeerVerified;s.subscribed=r.subscriptionSent;
   s.closeAttempted=r.closeAttempted;s.closeAck=r.closeAck;s.localClosed=r.localClosed;s.rtp=r.validRtpPackets;s.udp=r.packets;s.aus=r.units;s.keeps=r.keepaliveSent;
   s.openOutcome=r.openOutcome;s.closeOutcome=r.closeOutcome;s.reason=r.detail;s.stage=reconnecting?"reconnect_wait":"closed";
  }else if(blocked){s.stage="guard_blocked";s.reason="provider_session_uncertain";}
 }
 public DirectCameraClient.Callback wrap(final int slot,final DirectCameraClient.Callback delegate){
  state(slot);if(delegate==null)throw new IllegalArgumentException("callback");
  return new DirectCameraClient.Callback(){
   public void onDescriptor(byte[] s,byte[] p){delegate.onDescriptor(s,p);}
   public void onAccessUnit(byte[] au,long us,boolean idr){delegate.onAccessUnit(au,us,idr);}
   public void onStatus(String code){delegate.onStatus(code);}
   public void onProgress(DirectCameraClient.ProgressSnapshot p){update(slot,p);delegate.onProgress(p);}
  };
 }
}
