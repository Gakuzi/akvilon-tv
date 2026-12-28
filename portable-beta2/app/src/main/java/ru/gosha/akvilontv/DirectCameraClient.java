package ru.gosha.akvilontv;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Narrow direct A7/RTP client translated from the proven v008 receiver.
 * No registration, catalogue, intercom action, recording, logging, DNS or retry.
 * One fixed camera, one socket/open/subscription/close, exact authenticated replies.
 */
public final class DirectCameraClient {
    private static final long MAGIC=0x0005000200011004L;
    private static final int EV=0x30401, SETTINGS=0x2030401, EVENT=3, DATA=2, ACK=2;
    private static final String SELECTED="1:1", PSEUDO="0:1";
    private static final int MAX_CONTROL=65535, MAX_CONTROL_READS=32, MAX_CLOSE_READS=4096, MAX_CLOSE_WIRE=8*1024*1024;
    private static final int MAX_WIRE=8*1024*1024, MAX_PACKETS=20000, MAX_OUTPUT=8*1024*1024, MAX_UNITS=2500;
    private static final int MAX_NAL=2*1024*1024, MAX_AU=4*1024*1024;
    private static final byte[] START={0,0,0,1};
    // Native model has one active camera; HACS historical ceiling is two.
    // Keep production at one until exact close and separate two-camera validation.
    private static final int PRODUCTION_ACTIVE_CAP=2; // ordinary mode still one; exact one-shot trial gate below
    private static final long STALE_AU_NS=5000000000L, INITIAL_AU_NS=5000000000L, CLOSE_WAIT_NS=5000000000L, OPEN_WAIT_NS=6000000000L, MIN_OPEN_INTERVAL_MS=20000L, KEEPALIVE_NS=1000000000L;
    private static final int MAX_KEEPALIVES=36;
    static final long DUAL_STAGGER_NS=2000000000L, DUAL_START_TTL_NS=60000000000L;
    static final class LeaseRegistry {
        final int cap;final boolean trialOnly;
        final Set<String> active=new HashSet<>(),dualStarted=new HashSet<>();
        final Map<String,AtomicBoolean> stops=new HashMap<>();
        final Map<String,Long> readyAt=new HashMap<>();
        final Map<String,InetSocketAddress> mediaPeers=new HashMap<>();
        boolean uncertain;private boolean resetLease;private AtomicBoolean gridOwner;String recoveryPermit,recoveryActive,dualFirst,dualSecond;long dualDeadline;
        LeaseRegistry(int cap){this(cap,false);}
        LeaseRegistry(int cap,boolean trialOnly){this.cap=cap;this.trialOnly=trialOnly;}
        private void clearDual(){dualFirst=dualSecond=null;dualDeadline=0;dualStarted.clear();}
        synchronized boolean authorizeDual(String first,String second,long t){
            if(resetLease||gridOwner!=null||!trialOnly||cap<2||uncertain||!active.isEmpty()||recoveryPermit!=null||recoveryActive!=null||first==null||second==null||first.equals(second))return false;
            if(dualFirst!=null&&t<dualDeadline)return false;
            clearDual();dualFirst=first;dualSecond=second;dualDeadline=t+DUAL_START_TTL_NS;return true;
        }
        synchronized boolean secondReady(String id,long t){
            if(resetLease||gridOwner!=null||uncertain||dualSecond==null||!dualSecond.equals(id)||t>=dualDeadline||active.size()!=1||!active.contains(dualFirst)||dualStarted.contains(id))return false;
            Long first=readyAt.get(dualFirst);return first!=null&&t-first>=DUAL_STAGGER_NS;
        }
        synchronized boolean acquire(String id){return acquire(id,new AtomicBoolean(),now());}
        synchronized boolean acquire(String id,AtomicBoolean stop,long t){
            if(resetLease||gridOwner!=null||id==null||stop==null||stop.get()||active.contains(id)||active.size()>=cap)return false;
            if(uncertain){
                if(!id.equals(recoveryPermit)||!active.isEmpty()||recoveryActive!=null)return false;
                recoveryPermit=null;recoveryActive=id;clearDual();
            }else if(trialOnly){
                if(dualFirst!=null&&t>=dualDeadline&&active.isEmpty())clearDual();
                if(dualFirst!=null){
                    boolean first=id.equals(dualFirst)&&active.isEmpty()&&dualStarted.isEmpty()&&t<dualDeadline;
                    if(!first&&!secondReady(id,t))return false;
                    dualStarted.add(id);
                }else if(!active.isEmpty())return false; // ordinary cap1
            }
            active.add(id);stops.put(id,stop);return true;
        }
        synchronized boolean bindMedia(String id,InetSocketAddress peer){
            if(!active.contains(id)||peer==null)return false;
            for(Map.Entry<String,InetSocketAddress> e:mediaPeers.entrySet())if(!id.equals(e.getKey())&&peer.equals(e.getValue()))return false;
            mediaPeers.put(id,peer);return true;
        }
        synchronized void ready(String id,long t){if(active.contains(id)&&!readyAt.containsKey(id))readyAt.put(id,t);}
        synchronized boolean isDualActive(String id){return active.contains(id)&&dualStarted.contains(id);}
        synchronized boolean authorizeRecovery(String id){if(resetLease||gridOwner!=null||!uncertain||!active.isEmpty()||recoveryPermit!=null||recoveryActive!=null)return false;recoveryPermit=id;return true;}
        synchronized boolean permitted(String id){return !resetLease&&gridOwner==null&&id.equals(recoveryPermit)&&uncertain&&active.isEmpty();}
        synchronized boolean isRecoveryActive(String id){return id.equals(recoveryActive);}
        synchronized void finishRecovery(String id,boolean exactClose){if(!id.equals(recoveryActive))return;recoveryActive=null;if(exactClose)uncertain=false;}
        synchronized void cancelPermit(){recoveryPermit=null;}
        synchronized void cancelDual(){for(String id:dualStarted){AtomicBoolean stop=stops.get(id);if(stop!=null)stop.set(true);}if(active.isEmpty())clearDual();}
        synchronized void release(String id){active.remove(id);stops.remove(id);readyAt.remove(id);mediaPeers.remove(id);if(active.isEmpty()&&(!dualStarted.isEmpty()||uncertain))clearDual();}
        // Distinct owner-issued profile grid owns an exclusive process lease.
        // Base uncertainty is intentionally retained, never cleared or bypassed
        // for the same provider identity.
        synchronized boolean acquireGrid(AtomicBoolean owner){
            if(resetLease||!trialOnly||owner==null||owner.get()||gridOwner!=null||!active.isEmpty()||recoveryPermit!=null||recoveryActive!=null||dualFirst!=null)return false;
            gridOwner=owner;return true;
        }
        synchronized void releaseGrid(AtomicBoolean owner){if(gridOwner==owner)gridOwner=null;}
        synchronized boolean beginReset(){if(resetLease||uncertain||gridOwner!=null||!active.isEmpty()||recoveryPermit!=null||recoveryActive!=null||dualFirst!=null)return false;resetLease=true;return true;}
        synchronized boolean beginMaintenance(){if(resetLease||gridOwner!=null||!active.isEmpty()||recoveryPermit!=null||recoveryActive!=null||dualFirst!=null)return false;resetLease=true;return true;}
        synchronized void endReset(){resetLease=false;}
        synchronized int count(){return active.size()+(gridOwner==null?0:1);}
        synchronized void mark(){uncertain=true;for(AtomicBoolean stop:stops.values())stop.set(true);if(active.isEmpty())clearDual();}
        synchronized boolean uncertain(){return uncertain;}
    }
    private static final LeaseRegistry PRODUCTION=new LeaseRegistry(PRODUCTION_ACTIVE_CAP,true);
    private static final LeaseRegistry FIXTURE=new LeaseRegistry(2);
    static boolean acquireCamera(String id,AtomicBoolean stop){return PRODUCTION.acquire(id,stop,now());}
    static void releaseCamera(String id){PRODUCTION.release(id);}
    static boolean acquireIndependentGrid(AtomicBoolean owner){return PRODUCTION.acquireGrid(owner);}
    static void releaseIndependentGrid(AtomicBoolean owner){PRODUCTION.releaseGrid(owner);}
    static boolean beginLocalReset(){return PRODUCTION.beginReset();}
    static void cancelLocalReset(){PRODUCTION.endReset();}
    static boolean beginUpgradeMaintenance(){return PRODUCTION.beginMaintenance();}
    static void cancelUpgradeMaintenance(){PRODUCTION.endReset();}
    static int activeCount(){return FIXTURE.count();}
    public static boolean hasUncertainSession(){return PRODUCTION.uncertain();}
    /** Persisted nonsecret uncertainty marker may restore this on Activity startup. Never auto-clear. */
    public static void markUncertainSession(){PRODUCTION.mark();}
    public static boolean authorizeManualRecovery(String id){return id!=null&&CameraCatalog.contains(id)&&PRODUCTION.authorizeRecovery(id);}
    public static boolean authorizeHallRecovery(){return authorizeManualRecovery(CameraCatalog.HALL);}
    public static boolean recoveryPermitted(String id){return PRODUCTION.permitted(id);}
    public static void cancelRecoveryPermit(){PRODUCTION.cancelPermit();}
    /** Only current foreground selection may request one delayed recovery; no background work. */
    public static final class RecoveryOnce {
        private final String camera;private final long generation,incidentNs;
        private boolean consumed,cancelled;
        RecoveryOnce(String id,long generation,long t){camera=id;this.generation=generation;incidentNs=t;}
        public synchronized void cancel(){cancelled=true;}
        public synchronized boolean tryAuthorize(String current,long currentGeneration,boolean foreground,boolean noOtherOwnerSession){
            return tryAuthorizeAt(current,currentGeneration,foreground,noOtherOwnerSession,now(),PRODUCTION);
        }
        synchronized boolean tryAuthorizeAt(String current,long currentGeneration,boolean foreground,boolean noOtherOwnerSession,long t,LeaseRegistry registry){
            if(consumed||cancelled)return false;
            if(!foreground||!camera.equals(current)||generation!=currentGeneration){cancelled=true;return false;}
            if(t<incidentNs||t-incidentNs<60000000000L)return false;
            // Once due, a failed gate consumes the single opportunity: no repeated loop.
            consumed=true;
            return noOtherOwnerSession&&registry.count()==0&&registry.uncertain()&&registry.authorizeRecovery(camera);
        }
    }
    static boolean eligibleRecovery(Result r){
        if(r==null||r.dualTrial||!r.openSent||r.closeAck||!r.localClosed)return false;
        if(r.openInvalidSize+r.openBadMagic+r.openBadChecksum+r.openBadIdentity+r.openProviderError+r.openControlOtherError+r.openAckBadShape+r.openDescriptorRejected!=0)return false;
        if(r.closeControlBadSize+r.closeControlBadMagic+r.closeControlBadChecksum+r.closeControlBadIdentity+r.closeProviderError+r.closeControlOtherError+r.closeAckShapeRejected+r.closeDescriptorRejected!=0)return false;
        if(!r.openAck)return "timeout_no_exact_ack".equals(r.openOutcome);
        return r.closeAttempted&&("timeout_no_datagrams".equals(r.closeOutcome)||"timeout_media_no_control".equals(r.closeOutcome)||"timeout_control_no_exact_ack".equals(r.closeOutcome)||"timeout_foreign_only".equals(r.closeOutcome));
    }
    public static RecoveryOnce recoveryAfter(Result r,String selected,long generation){
        return selected!=null&&CameraCatalog.contains(selected)&&eligibleRecovery(r)?new RecoveryOnce(selected,generation,now()):null;
    }
    public static int activeProductionSessions(){return PRODUCTION.count();}

    /** Explicit one-shot controlled two-stream trial, never default grid/background behavior. */
    public static boolean authorizeDualTrial(String first,String second){
        return first!=null&&second!=null&&CameraCatalog.contains(first)&&CameraCatalog.contains(second)&&PRODUCTION.authorizeDual(first,second,now());
    }
    public static boolean dualSecondReady(String id){return PRODUCTION.secondReady(id,now());}
    public static void cancelDualTrial(){PRODUCTION.cancelDual();}
    private DirectCameraClient() {}

    public interface Callback {
        void onDescriptor(byte[] sps, byte[] pps);
        void onAccessUnit(byte[] annexB,long presentationUs,boolean idr);
        void onStatus(String code);
        /** Constant-time redacted diagnostics; no UI blocking. */
        default void onProgress(ProgressSnapshot snapshot){}
    }
    public static final class ProgressSnapshot {
        public final String stage,openOutcome,closeOutcome,reason;
        public final boolean openAttempted,openSent,openAck,descriptorVerified,mediaPeerVerified,subscribed,closeAttempted,closeAck,localClosed;
        public final int udpDatagrams,validRtpPackets,accessUnits,keepalives;
        public final long lastAuAgeMs;
        ProgressSnapshot(Result r,String stage,long lastAu){
            this.stage=stage;openOutcome=r.openOutcome;closeOutcome=r.closeOutcome;reason=r.detail;
            openAttempted=r.openAttempted;openSent=r.openSent;openAck=r.openAck;descriptorVerified=r.matchedDescriptor;mediaPeerVerified=r.mediaPeerVerified;subscribed=r.subscriptionSent;
            closeAttempted=r.closeAttempted;closeAck=r.closeAck;localClosed=r.localClosed;
            udpDatagrams=r.packets;validRtpPackets=r.validRtpPackets;accessUnits=r.units;keepalives=r.keepaliveSent;
            lastAuAgeMs=lastAu==0?-1:Math.max(0,ms(now()-lastAu));
        }
    }
    static void progress(Callback c,Result r,String stage,long lastAu){
        try{c.onProgress(new ProgressSnapshot(r,stage,lastAu));}catch(Exception ignored){}
    }
    public static final class Result {
        public boolean openAttempted,openSent,openAck,matchedDescriptor,mediaPeerVerified,subscriptionSent,closeAttempted,closeAck,localClosed,dualTrial;
        public int slowSinkCallbacks,sinkConsecutiveSlow;
        public long maxSinkCallbackMs;
        public int packets,validRtpPackets,wireBytes,foreignPackets,rejectedPackets,units,idrUnits,predictiveUnits,outputBytes,keepaliveSent;
        public int closeRtpIgnored,closeAsyncIgnored,closeInvalidIgnored,closeUnboundAck;
        public int closeWireBytes,closeTotalDatagrams,closeControlDatagrams,closeMediaDatagrams,closeForeignDatagrams,closeTimeoutPolls,closeControlValid;
        public int closeMediaInvalid,closeOpenAckDuplicates,closeAsyncDescriptors,closeAsyncEvents;
        public int closeAckBadSeq,closeAckBadState,closeAckBadBoth,closeAckShapeRejected,closeDescriptorRejected;
        public int closeControlOther,closeControlBadSize,closeControlBadMagic,closeControlBadChecksum,closeControlBadIdentity,closeProviderError,closeControlOtherError;
        public int openTotalDatagrams,openControlDatagrams,openTimeoutPolls,openForeign,openInvalidSize,openBadMagic,openBadChecksum,openBadIdentity,openProviderError,openControlOtherError;
        public int openIgnoredForeign,openIgnoredStaleAck,openIgnoredBeforeAckDescriptor,openIgnoredOtherDescriptor,openIgnoredAsync;
        public int openAckBadShape,openAckBadSeq,openAckBadState,openAckBadBoth,openDescriptorRejected,openBufferedPreAck,openConflictingPreAck;
        public long elapsedMs,mediaWindowMs,firstAuMs=-1,closeWaitMs,closeAckLatencyMs=-1,openWaitMs=-1,openAckLatencyMs=-1,descriptorLatencyMs=-1;
        public String openOutcome="not_attempted";
        public String closeOutcome="not_attempted";
        public String status="blocked";
        public String detail="not_started";
        @Override public String toString(){return "DirectCameraResult[status="+status+",closeAck="+closeAck+",units="+units+"]";}
    }
    static final class Blocked extends Exception {
        Blocked(String code){super(code);}
    }
    static void need(boolean ok,String code)throws Blocked{if(!ok)throw new Blocked(code);}
    static final class Profile {
        final String host,device,server,camera; final int port; final byte[] password; final InetSocketAddress peer;
        Profile(String h,int p,String d,String s,byte[] pw,boolean fixture)throws Exception{this(h,p,d,s,pw,fixture,SELECTED);}
        Profile(String h,int p,String d,String s,byte[] pw,boolean fixture,String selected)throws Exception{
            need(selected!=null&&selected.matches("[0-9]+:[0-9]+")&&(fixture||CameraCatalog.contains(selected)),"camera_not_allowed");
            byte[] ip=ipv4(h);
            need(fixture?isLoopback(ip):isGlobal(ip),"route_not_approved");
            need(p>=1&&p<=65535,"peer_invalid");
            pair(d);pair(s);
            need(pw!=null&&pw.length>=1&&pw.length<=1024,"profile_invalid");
            for(byte b:pw)need((b&255)>=32&&(b&255)<=126,"profile_invalid");
            host=h;port=p;device=d;server=s;camera=selected;password=pw.clone();
            peer=new InetSocketAddress(InetAddress.getByAddress(ip),port);
        }
        void destroy(){Arrays.fill(password,(byte)0);}
        @Override public String toString(){return "Profile[redacted]";}
    }
    static byte[] ipv4(String h)throws Blocked{
        need(h!=null&&h.matches("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]{0,2})){3}"),"peer_invalid");
        String[] p=h.split("\\.");byte[] a=new byte[4];
        for(int i=0;i<4;i++){int v=Integer.parseInt(p[i]);need(v<=255,"peer_invalid");a[i]=(byte)v;}
        return a;
    }
    static boolean isLoopback(byte[] ip){return (ip[0]&255)==127;}
    static boolean isGlobal(byte[] ip){
        int a=ip[0]&255,b=ip[1]&255,c=ip[2]&255;
        if(a==0||a==10||a==127||a>=224)return false;
        if(a==100&&b>=64&&b<=127||a==169&&b==254||a==172&&b>=16&&b<=31||a==192&&b==168)return false;
        if(a==192&&b==0&&(c==0||c==2)||a==192&&b==88&&c==99||a==198&&(b==18||b==19)||a==198&&b==51&&c==100||a==203&&b==0&&c==113)return false;
        return true;
    }
    static long[] pair(String s)throws Blocked{
        try {
            need(s!=null&&s.matches("[0-9]+:[0-9]+"),"identity_invalid");
            String[] p=s.split(":",-1);long f=Long.parseLong(p[0]),o=Long.parseLong(p[1]);
            need(f>=0&&f<=Integer.MAX_VALUE&&o>=0,"identity_invalid");return new long[]{f,o};
        }catch(Blocked e){throw e;}catch(Exception e){throw new Blocked("identity_invalid");}
    }
    static byte[] a7(String id,int version)throws Blocked{
        long[] p=pair(id);return ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putLong(p[1]).putInt((int)p[0]).putInt(version).array();
    }
    static byte[] tag(byte[] h,byte[] p,byte[] secret)throws Exception{
        MessageDigest m=MessageDigest.getInstance("MD5");m.update(h,46,18);m.update(p);m.update(secret);return m.digest();
    }
    static byte[] join(byte[]... a){
        int n=0;for(byte[] x:a)n+=x.length;byte[] r=new byte[n];int o=0;
        for(byte[] x:a){System.arraycopy(x,0,r,o,x.length);o+=x.length;}return r;
    }
    static byte[] build(Profile profile,String name,int seq,int state)throws Exception{
        need("openCamera".equals(name)||"closeCamera".equals(name),"operation_denied");
        ByteBuffer h=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        h.putLong(MAGIC).putShort((short)0x10).putInt(seq).put(a7(profile.device,1)).put(a7(PSEUDO,0));
        h.putLong("openCamera".equals(name)?System.currentTimeMillis():0).put((byte)EVENT).put((byte)0).putInt(EV).putInt(state);
        byte[] payload=("{\"id\":\""+profile.camera+"\",\"name\":\""+name+"\"}").getBytes(StandardCharsets.US_ASCII);
        return join(h.array(),payload,tag(h.array(),payload,profile.password));
    }
    static final class Decoded {
        byte[] h,p; int cmd,flag,ch; long seq,state,ts;
    }
    static Decoded reverse(Profile profile,byte[] raw,InetSocketAddress peer)throws Exception{
        need(profile.peer.equals(peer),"wrong_control_peer");
        need(raw!=null&&raw.length>=80&&raw.length<=MAX_CONTROL,"invalid_control_size");
        byte[] h=Arrays.copyOfRange(raw,0,64),p=Arrays.copyOfRange(raw,64,raw.length-16),sig=Arrays.copyOfRange(raw,raw.length-16,raw.length);
        ByteBuffer b=ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        need(b.getLong(0)==MAGIC&&(b.getShort(8)&65535)==0x10,"invalid_magic");
        need(MessageDigest.isEqual(sig,tag(h,p,profile.password)),"bad_checksum");
        need(MessageDigest.isEqual(Arrays.copyOfRange(h,14,30),a7(PSEUDO,0))&&MessageDigest.isEqual(Arrays.copyOfRange(h,30,46),a7(profile.device,1)),"header_identity_unverified");
        Decoded d=new Decoded();d.h=h;d.p=p;d.seq=Integer.toUnsignedLong(b.getInt(10));d.ts=b.getLong(46);d.cmd=h[54]&255;d.flag=h[55]&255;d.ch=b.getInt(56);d.state=Integer.toUnsignedLong(b.getInt(60));
        need((d.flag&128)==0,"provider_error");return d;
    }
    static void exactAck(Decoded d,int seq,int state)throws Blocked{
        need(d.ch==EV&&d.cmd==EVENT&&d.flag==ACK&&d.seq==seq&&d.state==state&&d.p.length==0,"ack_unverified");
    }
    /** Signed exact-shape ACKs with stale/unbound seq/state are ignored, never accepted. */
    static boolean matchingOpenAck(Result r,Decoded d)throws Blocked{
        if(d.ch!=EV||d.cmd!=EVENT||d.flag!=ACK||d.p.length!=0){
            r.openAckBadShape++;r.openOutcome="ack_rejected";throw new Blocked("ack_unverified");
        }
        if(d.seq==2&&d.state==1)return true;
        if(d.seq!=2&&d.state!=1)r.openAckBadBoth++;
        else if(d.seq!=2)r.openAckBadSeq++;
        else r.openAckBadState++;
        r.openIgnoredStaleAck++;return false;
    }
    static boolean authenticatedAsync(Decoded d){
        return d.ch!=SETTINGS&&d.cmd==EVENT&&(d.flag==0||d.flag==1)&&d.seq==0&&d.state!=0&&d.ts!=0;
    }
    static boolean selectedDescriptorOnly(Result r,Decoded d,Profile p)throws Exception{
        try{descriptorObject(d.p,p.camera);return true;}
        catch(Blocked e){
            if("descriptor_object_unbound".equals(e.getMessage())){r.openIgnoredOtherDescriptor++;return false;}
            r.openDescriptorRejected++;r.openOutcome="descriptor_rejected";throw e;
        }
    }
    static Decoded checkedOpenReverse(Result r,Profile p,Incoming in)throws Exception{
        r.openControlDatagrams++;
        try{return reverse(p,in.raw,in.peer);}
        catch(Blocked e){
            String c=e.getMessage();
            if("wrong_control_peer".equals(c))r.openForeign++;
            else if("invalid_control_size".equals(c))r.openInvalidSize++;
            else if("invalid_magic".equals(c))r.openBadMagic++;
            else if("bad_checksum".equals(c))r.openBadChecksum++;
            else if("header_identity_unverified".equals(c))r.openBadIdentity++;
            else if("provider_error".equals(c))r.openProviderError++;
            else r.openControlOtherError++;
            r.openOutcome="invalid_control";throw e;
        }catch(Exception e){r.openControlOtherError++;r.openOutcome="invalid_control";throw e;}
    }
    static boolean descriptorShape(Decoded d){
        return d.ch==SETTINGS&&d.cmd==EVENT&&(d.flag==0||d.flag==1)&&d.seq==0&&d.state>=2&&d.ts>0;
    }
    static byte[] ackData(Profile p,byte[] h)throws Exception{
        byte[] a=h.clone();a[54]=(byte)DATA;a[55]|=(byte)ACK;return join(a,tag(a,new byte[0],p.password));
    }

    // Small bounded strict JSON parser. Duplicate object keys fail closed, no Android dependencies.
    static final class Json {
        final String s;int i;
        Json(byte[] raw)throws Exception{
            need(raw.length<=16384,"descriptor_size");
            try{s=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();}
            catch(CharacterCodingException e){throw new Blocked("descriptor_invalid");}
        }
        void ws(){while(i<s.length()&&" \t\r\n".indexOf(s.charAt(i))>=0)i++;}
        char take()throws Blocked{need(i<s.length(),"descriptor_invalid");return s.charAt(i++);}
        void expect(char c)throws Blocked{ws();need(take()==c,"descriptor_invalid");}
        String string()throws Blocked{
            ws();need(take()=='"',"descriptor_invalid");StringBuilder b=new StringBuilder();
            while(true){
                char c=take();if(c=='"')return b.toString();need(c>=0x20,"descriptor_invalid");
                if(c=='\\'){
                    char e=take();
                    if(e=='"'||e=='\\'||e=='/')b.append(e);
                    else if(e=='b')b.append('\b');else if(e=='f')b.append('\f');else if(e=='n')b.append('\n');else if(e=='r')b.append('\r');else if(e=='t')b.append('\t');
                    else if(e=='u'){
                        need(i+4<=s.length(),"descriptor_invalid");try{b.append((char)Integer.parseInt(s.substring(i,i+4),16));}catch(Exception x){throw new Blocked("descriptor_invalid");}i+=4;
                    }else throw new Blocked("descriptor_invalid");
                }else b.append(c);
            }
        }
        Object value(int depth)throws Blocked{
            need(depth<=8,"descriptor_invalid");ws();need(i<s.length(),"descriptor_invalid");char c=s.charAt(i);
            if(c=='"')return string();
            if(c=='{'){
                i++;Map<String,Object> m=new HashMap<>();ws();if(i<s.length()&&s.charAt(i)=='}'){i++;return m;}
                while(true){String k=string();need(!m.containsKey(k),"duplicate_key");expect(':');m.put(k,value(depth+1));ws();char z=take();if(z=='}')return m;need(z==',',"descriptor_invalid");}
            }
            if(c=='['){
                i++;List<Object>a=new ArrayList<>();ws();if(i<s.length()&&s.charAt(i)==']'){i++;return a;}
                while(true){a.add(value(depth+1));ws();char z=take();if(z==']')return a;need(z==',',"descriptor_invalid");}
            }
            if(s.startsWith("true",i)){i+=4;return Boolean.TRUE;}
            if(s.startsWith("false",i)){i+=5;return Boolean.FALSE;}
            if(s.startsWith("null",i)){i+=4;return null;}
            int a=i;
            while(i<s.length()&&"-+0123456789.eE".indexOf(s.charAt(i))>=0)i++;
            String n=s.substring(a,i);need(n.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?"),"descriptor_invalid");
            try{return n.matches("-?(0|[1-9][0-9]*)")?Long.valueOf(n):n;}catch(Exception e){throw new Blocked("descriptor_invalid");}
        }
        @SuppressWarnings("unchecked") Map<String,Object> object()throws Blocked{
            Object x=value(0);ws();need(i==s.length()&&x instanceof Map,"descriptor_invalid");return (Map<String,Object>)x;
        }
    }
    static final class Descriptor {
        final InetSocketAddress media;final byte[] subscription,sps,pps;
        Descriptor(InetSocketAddress m,byte[] sub,byte[] s,byte[] p){media=m;subscription=sub;sps=s;pps=p;}
        void destroy(){Arrays.fill(subscription,(byte)0);}
    }
    static Map<String,Object> descriptorObject(byte[] payload)throws Exception{return descriptorObject(payload,SELECTED);}
    static Map<String,Object> descriptorObject(byte[] payload,String selected)throws Exception{
        Map<String,Object>d=new Json(payload).object();boolean found=false;
        for(String key:new String[]{"objectid","objectId","id"})if(d.containsKey(key)){
            found=true;need(selected.equals(d.get(key)),"descriptor_object_unbound");
        }
        need(found,"descriptor_object_unbound");return d;
    }
    static Descriptor descriptor(Profile profile,Decoded dec,boolean fixture)throws Exception{
        need(descriptorShape(dec),"descriptor_binding_unverified");Map<String,Object>d=descriptorObject(dec.p,profile.camera);
        Object ho=d.get("videoHost"),po=d.get("videoPort"),to=d.get("videoToken"),sp=d.get("spropParameter");
        need(ho instanceof String&&(po instanceof String||po instanceof Long)&&to instanceof String&&sp instanceof String,"descriptor_invalid");
        String host=(String)ho,port=String.valueOf(po),token=(String)to,sprop=(String)sp;
        need(port.matches("[0-9]{1,5}"),"descriptor_route_invalid");int p=Integer.parseInt(port);need(p>=1&&p<=65535,"descriptor_route_invalid");
        byte[] ip=ipv4(host);need(fixture?isLoopback(ip):isGlobal(ip),"media_route_invalid");
        need(host.equals(profile.host),"media_host_unverified");
        InetSocketAddress media=new InetSocketAddress(InetAddress.getByAddress(ip),p);need(!media.equals(profile.peer),"media_peer_collision");
        need(token.length()>=1&&token.length()<=1022&&sprop.length()>=1&&sprop.length()<=4096,"descriptor_invalid");
        for(int i=0;i<token.length();i++)need(token.charAt(i)>=32&&token.charAt(i)<=126,"descriptor_token_invalid");
        byte[] sps=null,pps=null;
        for(String x:sprop.split(",",-1)){
            if(x.isEmpty())continue;byte[] n;
            try{n=Base64.getDecoder().decode(x);}catch(Exception e){throw new Blocked("sprop_invalid");}
            need(n.length>=1&&n.length<=32768,"sprop_invalid");int t=n[0]&31;
            need(t==7||t==8,"sprop_invalid");if(t==7)sps=n;else pps=n;
        }
        need(sps!=null&&pps!=null,"parameter_sets_missing");
        return new Descriptor(media,join(new byte[]{0,0},token.getBytes(StandardCharsets.US_ASCII)),sps,pps);
    }
    static final class Rtp {
        int seq,pt;long ts,ssrc;boolean marker;byte[] payload;
    }
    static Rtp rtp(byte[] d)throws Blocked{
        need(d!=null&&d.length>=12&&d.length<=65535&&(d[0]&255)>>6==2,"rtp_header");
        Rtp r=new Rtp();r.pt=d[1]&127;r.marker=(d[1]&128)!=0;need(r.pt>=96&&r.pt<=127,"payload_type");
        ByteBuffer b=ByteBuffer.wrap(d).order(ByteOrder.BIG_ENDIAN);
        r.seq=b.getShort(2)&65535;r.ts=Integer.toUnsignedLong(b.getInt(4));r.ssrc=Integer.toUnsignedLong(b.getInt(8));
        int off=12+(d[0]&15)*4,end=d.length;need(off<=end,"csrc");
        if((d[0]&16)!=0){need(off+4<=end,"extension_header");int words=b.getShort(off+2)&65535;off+=4+words*4;}
        if((d[0]&32)!=0){int pad=d[end-1]&255;need(pad>0&&pad<=end-off,"padding");end-=pad;}
        need(off<end,"payload_size");r.payload=Arrays.copyOfRange(d,off,end);return r;
    }
    static final class Au {final byte[] data;final boolean idr;Au(byte[] d,boolean i){data=d;idr=i;}}
    static final class Assembler {
        final Map<Integer,byte[]> params=new HashMap<>();final List<byte[]> nals=new ArrayList<>();
        Long ssrc=null,ts=null;Integer lastSeq=null;int size=0;ByteArrayOutputStream fu=null;int fuHeader;
        boolean damaged=false,needIdr=true;
        Assembler(byte[] s,byte[] p){params.put(7,s);params.put(8,p);}
        void damage(){damaged=true;needIdr=true;fu=null;}
        void reset(Long t){ts=t;nals.clear();size=0;fu=null;damaged=false;}
        void append(byte[] n){
            if(n.length==0||n.length>MAX_NAL||size+n.length>MAX_AU||(n[0]&128)!=0||(n[0]&31)<1||(n[0]&31)>23){damage();return;}
            nals.add(n.clone());size+=n.length;
        }
        void consume(byte[] p){
            int typ=p[0]&31;if((p[0]&128)!=0){damage();return;}
            if(typ>=1&&typ<=23){if(fu!=null){damage();return;}append(p);return;}
            if(typ==24){
                if(fu!=null){damage();return;}int off=1;List<byte[]> all=new ArrayList<>();
                while(off<p.length){if(off+2>p.length){damage();return;}int n=((p[off]&255)<<8)|(p[off+1]&255);off+=2;if(n<=0||off+n>p.length){damage();return;}all.add(Arrays.copyOfRange(p,off,off+n));off+=n;}
                if(all.isEmpty()){damage();return;}for(byte[] n:all)append(n);return;
            }
            if(typ==28){
                if(p.length<3){damage();return;}int h=p[1]&255,t=h&31;boolean start=(h&128)!=0,end=(h&64)!=0;
                if((h&32)!=0||t<1||t>23||(start&&end)){damage();return;}
                int nh=(p[0]&224)|t;
                if(start){if(fu!=null){damage();return;}fu=new ByteArrayOutputStream();fuHeader=nh;fu.write(nh);fu.write(p,2,p.length-2);}
                else{if(fu==null||fuHeader!=nh){damage();return;}fu.write(p,2,p.length-2);if(fu.size()>MAX_NAL){damage();return;}if(end){byte[] n=fu.toByteArray();fu=null;append(n);}}
                return;
            }
            damage();
        }
        Au feed(byte[] raw){
            Rtp r;try{r=rtp(raw);}catch(Exception e){damage();return null;}
            if(ssrc==null)ssrc=r.ssrc;if(ssrc.longValue()!=r.ssrc)return null;
            if(lastSeq!=null&&lastSeq==r.seq)return null;
            boolean gap=lastSeq!=null&&r.seq!=((lastSeq+1)&65535);lastSeq=r.seq;
            if(ts==null)reset(r.ts);
            else if(ts.longValue()!=r.ts){if(!nals.isEmpty()||fu!=null)needIdr=true;reset(r.ts);}
            if(gap)damage();if(!damaged)consume(r.payload);if(!r.marker)return null;if(fu!=null)damage();
            Au result=null;
            if(!damaged){
                boolean idr=false,vcl=false,hasS=false,hasP=false;
                for(byte[] n:nals){int t=n[0]&31;if(t==7||t==8)params.put(t,n);if(t==7)hasS=true;if(t==8)hasP=true;if(t==5)idr=true;if(t>=1&&t<=5)vcl=true;}
                if(vcl&&(!needIdr||idr&&params.containsKey(7)&&params.containsKey(8))){
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    if(idr&&!hasS){out.write(START,0,4);byte[] n=params.get(7);out.write(n,0,n.length);}
                    if(idr&&!hasP){out.write(START,0,4);byte[] n=params.get(8);out.write(n,0,n.length);}
                    for(byte[] n:nals){out.write(START,0,4);out.write(n,0,n.length);}
                    result=new Au(out.toByteArray(),idr);needIdr=false;
                }
            }
            reset(null);return result;
        }
    }
    static final class Reorder {
        Integer expected=null;final Map<Integer,byte[]> pending=new HashMap<>();
        List<byte[]> drain(){List<byte[]> out=new ArrayList<>();while(expected!=null&&pending.containsKey(expected)){out.add(pending.remove(expected));expected=(expected+1)&65535;}return out;}
        int nearest(){int best=-1,delta=65536;for(Integer x:pending.keySet()){int d=(x-expected)&65535;if(d<delta){delta=d;best=x;}}return best;}
        List<byte[]> push(byte[] p,int seq){
            if(expected==null)expected=seq;int delta=(seq-expected)&65535;
            if(delta>=32768||pending.containsKey(seq))return Collections.emptyList();
            if(delta>=32){pending.clear();expected=seq;}
            pending.put(seq,p);List<byte[]> out=drain();if(pending.size()>=31){expected=nearest();out.addAll(drain());}return out;
        }
        List<byte[]> expire(){if(pending.isEmpty())return Collections.emptyList();expected=nearest();return drain();}
    }
    static final class Incoming {final byte[] raw;final InetSocketAddress peer;Incoming(byte[] r,InetSocketAddress p){raw=r;peer=p;}}
    static long now(){return System.nanoTime();}
    static long ms(long n){return n/1000000L;}
    static void send(DatagramSocket s,byte[] b,InetSocketAddress peer)throws Exception{s.send(new DatagramPacket(b,b.length,peer));}
    static Incoming read(DatagramSocket s,long deadline,int capMs,byte[] b)throws Exception{
        long n=deadline==Long.MAX_VALUE?capMs*1000000L:deadline-now();need(n>0,"control_timeout");s.setSoTimeout((int)Math.max(1,Math.min(capMs,(n+999999)/1000000)));
        DatagramPacket p=new DatagramPacket(b,b.length);
        try{s.receive(p);}catch(SocketTimeoutException e){return null;}
        return new Incoming(Arrays.copyOf(b,p.getLength()),new InetSocketAddress(p.getAddress(),p.getPort()));
    }
    // Close diagnostics contain only fixed categories and counts. No raw IDs, peer,
    // sequence/state numbers, payloads, signatures or media bytes leave this scope.
    enum CloseKind {
        EXACT, OPEN_DUPLICATE, ACK_BAD_SEQ, ACK_BAD_STATE, ACK_BAD_BOTH, ACK_BAD_SHAPE,
        ASYNC_DESCRIPTOR, DESCRIPTOR_REJECTED, ASYNC_EVENT, CONTROL_OTHER,
        CONTROL_SIZE, CONTROL_MAGIC, CONTROL_CHECKSUM, CONTROL_IDENTITY, PROVIDER_ERROR, CONTROL_ERROR,
        MEDIA_RTP, MEDIA_INVALID, FOREIGN
    }
    static CloseKind classifyClose(Profile p,Incoming in,InetSocketAddress media,Long ssrc){
        if(media!=null&&media.equals(in.peer)){
            try{Rtp r=rtp(in.raw);need(in.raw.length<=2000&&r.pt==96&&(ssrc==null||ssrc.longValue()==r.ssrc),"rtp_scope");return CloseKind.MEDIA_RTP;}
            catch(Exception e){return CloseKind.MEDIA_INVALID;}
        }
        if(!p.peer.equals(in.peer))return CloseKind.FOREIGN;
        final Decoded d;
        try{d=reverse(p,in.raw,in.peer);}
        catch(Blocked e){
            String code=e.getMessage();
            if("invalid_control_size".equals(code))return CloseKind.CONTROL_SIZE;
            if("invalid_magic".equals(code))return CloseKind.CONTROL_MAGIC;
            if("bad_checksum".equals(code))return CloseKind.CONTROL_CHECKSUM;
            if("header_identity_unverified".equals(code))return CloseKind.CONTROL_IDENTITY;
            if("provider_error".equals(code))return CloseKind.PROVIDER_ERROR;
            return CloseKind.CONTROL_ERROR;
        }catch(Exception e){return CloseKind.CONTROL_ERROR;}
        // EXACT iff the same strict shape + bound CLOSE sequence and state.
        if(d.ch==EV&&d.cmd==EVENT&&d.flag==ACK&&d.p.length==0){
            if(d.seq==4&&d.state==3)return CloseKind.EXACT;
            if(d.seq==2&&d.state==1)return CloseKind.OPEN_DUPLICATE;
            if(d.seq==4)return CloseKind.ACK_BAD_STATE;
            if(d.state==3)return CloseKind.ACK_BAD_SEQ;
            return CloseKind.ACK_BAD_BOTH;
        }
        if((d.flag&ACK)!=0)return CloseKind.ACK_BAD_SHAPE;
        if(d.ch==SETTINGS){
            if(!descriptorShape(d))return CloseKind.DESCRIPTOR_REJECTED;
            try{Descriptor async=descriptor(p,d,p.peer.getAddress().isLoopbackAddress());async.destroy();return CloseKind.ASYNC_DESCRIPTOR;}
            catch(Exception e){return CloseKind.DESCRIPTOR_REJECTED;}
        }
        if(d.cmd==EVENT&&(d.flag==0||d.flag==1)&&d.seq==0&&d.state!=0&&d.ts!=0)return CloseKind.ASYNC_EVENT;
        return CloseKind.CONTROL_OTHER;
    }
    static void recordClose(Result r,CloseKind k){
        r.closeTotalDatagrams++;
        if(k==CloseKind.FOREIGN){r.closeForeignDatagrams++;r.closeInvalidIgnored++;return;}
        if(k==CloseKind.MEDIA_RTP||k==CloseKind.MEDIA_INVALID){
            r.closeMediaDatagrams++;
            if(k==CloseKind.MEDIA_RTP)r.closeRtpIgnored++;else{r.closeMediaInvalid++;r.closeInvalidIgnored++;}
            return;
        }
        r.closeControlDatagrams++;
        switch(k){
            case CONTROL_SIZE:r.closeControlBadSize++;r.closeInvalidIgnored++;return;
            case CONTROL_MAGIC:r.closeControlBadMagic++;r.closeInvalidIgnored++;return;
            case CONTROL_CHECKSUM:r.closeControlBadChecksum++;r.closeInvalidIgnored++;return;
            case CONTROL_IDENTITY:r.closeControlBadIdentity++;r.closeInvalidIgnored++;return;
            case CONTROL_ERROR:r.closeControlOtherError++;r.closeInvalidIgnored++;return;
            default:r.closeControlValid++;
        }
        switch(k){
            case EXACT:break;
            case OPEN_DUPLICATE:r.closeOpenAckDuplicates++;r.closeAsyncIgnored++;break;
            case ACK_BAD_SEQ:r.closeAckBadSeq++;r.closeUnboundAck++;break;
            case ACK_BAD_STATE:r.closeAckBadState++;r.closeUnboundAck++;break;
            case ACK_BAD_BOTH:r.closeAckBadBoth++;r.closeUnboundAck++;break;
            case ACK_BAD_SHAPE:r.closeAckShapeRejected++;r.closeInvalidIgnored++;break;
            case ASYNC_DESCRIPTOR:r.closeAsyncDescriptors++;r.closeAsyncIgnored++;break;
            case DESCRIPTOR_REJECTED:r.closeDescriptorRejected++;r.closeInvalidIgnored++;break;
            case ASYNC_EVENT:r.closeAsyncEvents++;r.closeAsyncIgnored++;break;
            case CONTROL_OTHER:r.closeControlOther++;r.closeInvalidIgnored++;break;
            case PROVIDER_ERROR:r.closeProviderError++;r.closeInvalidIgnored++;break;
            default:r.closeControlOtherError++;r.closeInvalidIgnored++;
        }
    }
    // Manual viewing has no wall-clock end. Bound rate and memory instead of
    // accumulating whole-session caps. Thirty one-second buckets approximate
    // a rolling 30s window; constant small memory, independent per socket.
    static final class WindowBudget {
        private static final int SLOTS=30;
        private final int[] packets=new int[SLOTS],wire=new int[SLOTS],units=new int[SLOTS],output=new int[SLOTS],kicks=new int[SLOTS];
        private long second=Long.MIN_VALUE;private int slot=0;
        private long packetTotal,wireTotal,unitTotal,outputTotal,kickTotal;
        private void rotate(long ns)throws Blocked{
            long t=Math.floorDiv(ns,1000000000L);
            if(second==Long.MIN_VALUE){second=t;return;}
            need(t>=second,"budget_clock");
            long delta=t-second;
            if(delta>=SLOTS){
                Arrays.fill(packets,0);Arrays.fill(wire,0);Arrays.fill(units,0);Arrays.fill(output,0);Arrays.fill(kicks,0);
                packetTotal=wireTotal=unitTotal=outputTotal=kickTotal=0;slot=0;
            }else for(long i=0;i<delta;i++){
                slot=(slot+1)%SLOTS;
                packetTotal-=packets[slot];wireTotal-=wire[slot];unitTotal-=units[slot];outputTotal-=output[slot];kickTotal-=kicks[slot];
                packets[slot]=wire[slot]=units[slot]=output[slot]=kicks[slot]=0;
            }
            second=t;
        }
        void packet(long ns,int bytes)throws Blocked{
            rotate(ns);need(bytes>=0&&packetTotal+1<=MAX_PACKETS&&wireTotal+bytes<=MAX_WIRE,"wire_cap");
            packets[slot]++;wire[slot]+=bytes;packetTotal++;wireTotal+=bytes;
        }
        void au(long ns,int bytes)throws Blocked{
            rotate(ns);need(bytes>=0&&unitTotal+1<=MAX_UNITS&&outputTotal+bytes<=MAX_OUTPUT,"output_cap");
            units[slot]++;output[slot]+=bytes;unitTotal++;outputTotal+=bytes;
        }
        void keepalive(long ns)throws Blocked{
            rotate(ns);need(kickTotal+1<=MAX_KEEPALIVES,"keepalive_cap");kicks[slot]++;kickTotal++;
        }
    }
    static int saturatingAdd(int old,int value){return (int)Math.min(Integer.MAX_VALUE,(long)old+value);}
    /** Bound callback work, but tolerate a single Android scheduling/GC spike.
     * No queue allocation here; each AU is a freshly allocated immutable array.
     * Independent lane only: three consecutive >50ms or one >250ms closes.
     */
    static final class SinkBudget {
        int consecutive;
        void observe(Result r,long elapsedNs,boolean independent)throws Blocked {
            r.maxSinkCallbackMs=Math.max(r.maxSinkCallbackMs,ms(elapsedNs));
            if(elapsedNs<=50000000L){consecutive=0;r.sinkConsecutiveSlow=0;return;}
            r.slowSinkCallbacks=saturatingAdd(r.slowSinkCallbacks,1);
            r.sinkConsecutiveSlow=++consecutive;
            need(independent&&elapsedNs<=250000000L&&consecutive<3,"sink_backpressure");
        }
    }
    static final class Media {
        final Result r;final Callback cb;final Assembler assembler;final long durationNs;final WindowBudget budget=new WindowBudget();final LeaseRegistry registry;final String camera;final boolean independent;final SinkBudget sinkBudget=new SinkBudget();
        long first=0,end,last,lastAu=0,subscriptionStart,lastProgress=0;Long ssrc=null;
        Media(Result r,Callback cb,Descriptor d,long durationNs,LeaseRegistry registry,String camera,boolean independent){this.independent=independent;this.r=r;this.cb=cb;assembler=new Assembler(d.sps,d.pps);this.durationNs=durationNs;this.registry=registry;this.camera=camera;last=now();subscriptionStart=last;end=last+INITIAL_AU_NS;}
        void emit(List<byte[]> packets)throws Exception{
            for(byte[] p:packets){
                Au au=assembler.feed(p);if(au==null)continue;
                long t=now();if(first==0){first=t;r.firstAuMs=ms(t-subscriptionStart);end=durationNs==0?Long.MAX_VALUE:t+durationNs;registry.ready(camera,t);}lastAu=t;
                need(durationNs==0||t-first<=durationNs+500000000L,"output_cap");budget.au(t,au.data.length);
                long before=now();cb.onAccessUnit(au.data,(t-first)/1000L,au.idr);sinkBudget.observe(r,now()-before,independent);
                r.outputBytes=saturatingAdd(r.outputBytes,au.data.length);r.units=saturatingAdd(r.units,1);if(au.idr)r.idrUnits=saturatingAdd(r.idrUnits,1);else r.predictiveUnits=saturatingAdd(r.predictiveUnits,1);
            }
        }
        void receive(DatagramSocket socket,InetSocketAddress peer,byte[] subscription,AtomicBoolean stop,byte[] buffer)throws Exception{
            Reorder reorder=new Reorder();long nextKick=now()+KEEPALIVE_NS;
            try{while(now()<end&&!stop.get()){
                if(lastProgress==0||now()-lastProgress>=1000000000L){lastProgress=now();progress(cb,r,"media",lastAu);}
                if(lastAu!=0&&now()-lastAu>STALE_AU_NS)throw new Blocked("stale_access_units");
                // Exact verified A7RtpClient/HACS media-token repeat, not control keepalive.
                if(now()>=nextKick){
                    budget.keepalive(now());
                    send(socket,subscription,peer);r.keepaliveSent=saturatingAdd(r.keepaliveSent,1);nextKick=now()+KEEPALIVE_NS;
                }
                Incoming in;try{in=read(socket,end,100,buffer);}catch(Blocked e){if(now()>=end)break;throw e;}
                if(in==null){if(now()-last>100000000L)emit(reorder.expire());continue;}
                if(now()>=end)break;
                budget.packet(now(),in.raw.length);r.packets=saturatingAdd(r.packets,1);r.wireBytes=saturatingAdd(r.wireBytes,in.raw.length);
                if(!peer.equals(in.peer)){r.foreignPackets=saturatingAdd(r.foreignPackets,1);continue;}
                Rtp p;try{p=rtp(in.raw);need(p.pt==96&&in.raw.length<=2000,"rtp_scope");}catch(Exception e){r.rejectedPackets=saturatingAdd(r.rejectedPackets,1);continue;}
                if(ssrc==null)ssrc=p.ssrc;if(ssrc.longValue()!=p.ssrc){r.rejectedPackets=saturatingAdd(r.rejectedPackets,1);continue;}
                r.validRtpPackets=saturatingAdd(r.validRtpPackets,1);last=now();emit(reorder.push(in.raw,p.seq));
            }}finally{if(first!=0)r.mediaWindowMs=ms(now()-first);}
            if(!stop.get())need(first!=0&&r.idrUnits>0&&r.predictiveUnits>0,"insufficient_access_units");
        }
    }
    static void status(Callback c,String s){try{c.onStatus(s);}catch(Exception ignored){}}
    public static Result run(CleverProfile source,Callback callback,AtomicBoolean stop){return run(source,CameraCatalog.HALL,callback,stop);}
    public static Result run(CleverProfile source,String selected,Callback callback,AtomicBoolean stop){
        Result r=new Result();Profile p=null;byte[] pw=null;boolean lease=false;
        try{
            if(source==null||callback==null||stop==null)throw new Blocked("profile_invalid");
            if(selected==null||!CameraCatalog.contains(selected)){r.detail="camera_not_allowed";status(callback,"blocked");return r;}
            lease=acquireCamera(selected,stop);if(!lease){r.detail=hasUncertainSession()?"provider_session_uncertain":"camera_busy_or_cap";status(callback,"blocked");return r;}
            pw=source.pass.getBytes(StandardCharsets.US_ASCII);
            // Reject non-ASCII rather than silently replacing it.
            for(int i=0;i<source.pass.length();i++)need(source.pass.charAt(i)>=32&&source.pass.charAt(i)<=126,"profile_invalid");
            p=new Profile(source.host,source.port,source.device,source.server,pw,false,selected);
            boolean recovery=PRODUCTION.isRecoveryActive(selected),dual=PRODUCTION.isDualActive(selected);
            Result result=runInternal(p,callback,stop,false,recovery||dual?30000L:0L,PRODUCTION); // recovery/controlled dual bounded; ordinary manual no timer
            result.dualTrial=dual;
            if(result.openSent&&!result.closeAck)markUncertainSession();
            PRODUCTION.finishRecovery(selected,result.openAck&&result.closeAck&&result.localClosed);
            return result;
        }catch(Exception e){r.detail="profile_invalid";status(callback,"blocked");return r;}
        finally{if(pw!=null)Arrays.fill(pw,(byte)0);if(p!=null)p.destroy();if(lease){PRODUCTION.finishRecovery(selected,false);releaseCamera(selected);}}
    }
    static Result runFixture(Profile p,Callback cb,AtomicBoolean stop,long durationMs){
        return runFixtureWithRegistry(p,cb,stop,durationMs,FIXTURE,false);
    }
    static Result runFixtureWithRegistry(Profile p,Callback cb,AtomicBoolean stop,long durationMs,LeaseRegistry registry,boolean shareGuard){
        if(!registry.acquire(p.camera,stop,now())){Result r=new Result();r.detail="camera_busy_or_cap";return r;}
        try{Result r=runInternal(p,cb,stop,true,durationMs,registry);if(shareGuard&&r.openSent&&!r.closeAck)registry.mark();return r;}
        finally{registry.release(p.camera);}
    }
    /** Viewer may reconnect only after a proved exact close; security failures never retry. */
    public static boolean canReconnect(Result r){return !hasUncertainSession()&&r!=null&&!r.dualTrial&&r.openAck&&r.closeAck&&("encoded_capture_closed".equals(r.status)||("blocked".equals(r.status)&&("stale_access_units".equals(r.detail)||"insufficient_access_units".equals(r.detail))));}
    public static long reconnectDelayMs(Result r){return canReconnect(r)?Math.max(1000L,MIN_OPEN_INTERVAL_MS-r.elapsedMs):-1L;}
    static Result runInternal(Profile p,Callback cb,AtomicBoolean stop,boolean fixture,long durationMs,LeaseRegistry registry){
        return runInternal(p,cb,stop,fixture,durationMs,registry,false);
    }
    // v003 four independent owner profiles: exact native EV classifier and
    // fully validated reordered descriptor buffered only on this fresh socket.
    static Result runIndependentProfile(Profile p,Callback cb,AtomicBoolean stop,boolean fixture,long durationMs,LeaseRegistry registry){
        return runInternal(p,cb,stop,fixture,durationMs,registry,true);
    }
    private static boolean independentAsyncEvent(Decoded d)throws Exception{
        if(d.ch!=EV||d.cmd!=EVENT||(d.flag!=0&&d.flag!=1)||d.seq!=0||d.state<=0||d.ts<=0)return false;
        if(d.p.length!=0)new Json(d.p).object(); // strict JSON, no ACK or cache
        return true;
    }
    private static Result runInternal(Profile p,Callback cb,AtomicBoolean stop,boolean fixture,long durationMs,LeaseRegistry registry,boolean independent){
        Result r=new Result();DatagramSocket s=null;Descriptor desc=null;Media media=null;Decoded candidate=null;long start=now(),openStart=0;byte[] receiveBuffer=new byte[MAX_CONTROL];
        try{
            need(cb!=null&&stop!=null&&(durationMs==0L||fixture&&durationMs>=2000&&durationMs<=30000||!fixture&&durationMs==30000L&&(registry.isRecoveryActive(p.camera)||registry.isDualActive(p.camera))),"duration_invalid");
            need(fixture?p.peer.getAddress().isLoopbackAddress():isGlobal(p.peer.getAddress().getAddress()),"route_not_approved");
            if(stop.get()){r.status="stopped";r.detail="stopped_before_open";return r;}
            s=new DatagramSocket(null);s.bind(new InetSocketAddress(fixture?InetAddress.getByAddress(new byte[]{127,0,0,1}):null,0));s.setReceiveBufferSize(2*1024*1024);
            openStart=now();byte[] openPacket=build(p,"openCamera",2,1);r.openAttempted=true;send(s,openPacket,p.peer);r.openSent=true;r.openOutcome="waiting";status(cb,"opening");progress(cb,r,"opening",0);
            long initialEnd=openStart+OPEN_WAIT_NS;
            for(int i=0;i<MAX_CONTROL_READS;i++){
                if(now()>=initialEnd){r.openOutcome=r.openAck?"timeout_descriptor":"timeout_no_exact_ack";throw new Blocked("control_timeout");}
                Incoming in;try{in=read(s,initialEnd,250,receiveBuffer);}catch(Blocked e){r.openOutcome=r.openAck?"timeout_descriptor":"timeout_no_exact_ack";throw e;}
                if(in==null){r.openTimeoutPolls++;continue;}
                r.openTotalDatagrams++;
                // Foreign UDP is discarded before parsing, bounded by the same deadline/read cap.
                if(!p.peer.equals(in.peer)){r.openForeign++;r.openIgnoredForeign++;continue;}
                Decoded d=checkedOpenReverse(r,p,in); // malformed/authenticated security rejection remains fatal
                if(independent){
                    if(d.ch==EV){
                        if(d.cmd==EVENT&&d.flag==ACK&&d.p.length==0){
                            if(!matchingOpenAck(r,d))continue;
                            if(!r.openAck){r.openAck=true;r.openAckLatencyMs=ms(now()-openStart);r.openOutcome="exact_open_ack";progress(cb,r,"open_ack",0);}
                            if(stop.get())break;
                            if(candidate==null)continue;
                            d=candidate;candidate=null;
                        }else if(independentAsyncEvent(d)){r.openIgnoredAsync++;continue;}
                        else{r.openAckBadShape++;r.openOutcome="ack_rejected";throw new Blocked("event_shape_unverified");}
                    }
                    if(!descriptorShape(d)){r.openDescriptorRejected++;r.openOutcome="descriptor_rejected";throw new Blocked("descriptor_binding_unverified");}
                    try{
                        Descriptor validated=descriptor(p,d,fixture);
                        if(!r.openAck){
                            validated.destroy();
                            if(candidate!=null&&(!Arrays.equals(candidate.h,d.h)||!Arrays.equals(candidate.p,d.p))){
                                r.openConflictingPreAck++;throw new Blocked("conflicting_preack_descriptor");
                            }
                            if(candidate==null){candidate=d;r.openBufferedPreAck++;}
                            continue;
                        }
                        desc=validated;
                    }catch(Blocked e){r.openDescriptorRejected++;r.openOutcome="descriptor_rejected";throw e;}
                    catch(Exception e){r.openDescriptorRejected++;r.openOutcome="descriptor_rejected";throw e;}
                }else{
                    if(d.ch==EV&&d.cmd==EVENT&&d.flag==ACK&&d.p.length==0){
                        if(!matchingOpenAck(r,d))continue;
                        if(!r.openAck){r.openAck=true;r.openAckLatencyMs=ms(now()-openStart);r.openOutcome="exact_open_ack";progress(cb,r,"open_ack",0);}
                        if(stop.get())break;continue;
                    }
                    if(descriptorShape(d)){
                        if(!selectedDescriptorOnly(r,d,p))continue;
                        if(!r.openAck){r.openIgnoredBeforeAckDescriptor++;continue;}
                        if(stop.get())break;
                        try{desc=descriptor(p,d,fixture);}catch(Blocked e){r.openDescriptorRejected++;r.openOutcome="descriptor_rejected";throw e;}
                        catch(Exception e){r.openDescriptorRejected++;r.openOutcome="descriptor_rejected";throw e;}
                    }else if(authenticatedAsync(d)){r.openIgnoredAsync++;continue;}
                    else if(d.ch==SETTINGS){r.openDescriptorRejected++;r.openOutcome="descriptor_rejected";throw new Blocked("descriptor_binding_unverified");}
                    else{matchingOpenAck(r,d);throw new Blocked("ack_unverified");}
                }
                r.matchedDescriptor=true;r.mediaPeerVerified=true;r.descriptorLatencyMs=ms(now()-openStart);r.openOutcome="descriptor_verified";progress(cb,r,"descriptor",0);
                if(!registry.bindMedia(p.camera,desc.media)){r.openOutcome="active_media_peer_collision";throw new Blocked("active_media_peer_collision");}
                long before=now();cb.onDescriptor(desc.sps.clone(),desc.pps.clone());need(now()-before<=(independent?250000000L:50000000L),"sink_backpressure");
                if(stop.get())break;
                send(s,ackData(p,d.h),p.peer);
                send(s,desc.subscription,desc.media);r.subscriptionSent=true;r.openWaitMs=ms(now()-openStart);status(cb,"media");progress(cb,r,"media",0);
                media=new Media(r,cb,desc,durationMs*1000000L,registry,p.camera,independent);media.receive(s,desc.media,desc.subscription,stop,receiveBuffer);
                r.status=stop.get()?"stopped":"encoded_capture";r.detail="media_window_complete";break;
            }
            if(stop.get()){r.status="stopped";r.detail="owner_stop";}
            else {if(!r.subscriptionSent&&("waiting".equals(r.openOutcome)||"exact_open_ack".equals(r.openOutcome)))r.openOutcome=now()>=initialEnd?(r.openAck?"timeout_descriptor":"timeout_no_exact_ack"):(r.openAck?"packet_cap_descriptor":"packet_cap");need(r.subscriptionSent&&r.units>0,"control_packet_limit");}
        }catch(Blocked e){r.status="blocked";r.detail=e.getMessage();}
        catch(Exception e){r.status="blocked";r.detail="control_media_failed";}
        finally{
            if(r.openSent&&r.openWaitMs<0){r.openWaitMs=ms(now()-openStart);if("waiting".equals(r.openOutcome))r.openOutcome="io_failed";}
            if(candidate!=null)Arrays.fill(candidate.p,(byte)0);
            if(desc!=null)desc.destroy();
            if(s!=null){
                try{
                    if(r.openAck){
                        r.closeAttempted=true;long closeStart=now(),end=closeStart+CLOSE_WAIT_NS;
                        r.closeOutcome="send_or_io_failed";progress(cb,r,"closing",media==null?0:media.lastAu);
                        try{
                            // One close send only. Five seconds bounded (historical HACS timeout: six).
                            send(s,build(p,"closeCamera",4,3),p.peer);
                            r.closeOutcome="waiting";int reads=0;
                            for(;reads<MAX_CLOSE_READS&&now()<end;reads++){
                                Incoming in;try{in=read(s,end,250,receiveBuffer);}catch(Blocked e){break;}
                                if(in==null){r.closeTimeoutPolls++;continue;}
                                // Hard monotonic 5s deadline even if a datagram arrived
                                // immediately before socket timeout; bounded packet AND byte budget.
                                if(now()>end)break;
                                if(in.raw.length>MAX_CLOSE_WIRE-r.closeWireBytes){r.closeOutcome="byte_cap";break;}
                                r.closeWireBytes+=in.raw.length;
                                CloseKind k=classifyClose(p,in,desc==null?null:desc.media,media==null?null:media.ssrc);
                                recordClose(r,k);
                                if(k==CloseKind.EXACT){r.closeAck=true;r.closeAckLatencyMs=ms(now()-closeStart);r.closeOutcome="exact_ack";break;}
                            }
                            if(!r.closeAck){
                                if("byte_cap".equals(r.closeOutcome)){/* retain explicit resource cap */}
                                else if(reads>=MAX_CLOSE_READS)r.closeOutcome="packet_cap";
                                else if(r.closeTotalDatagrams==0)r.closeOutcome="timeout_no_datagrams";
                                else if(r.closeControlDatagrams>0)r.closeOutcome="timeout_control_no_exact_ack";
                                else if(r.closeMediaDatagrams>0)r.closeOutcome="timeout_media_no_control";
                                else r.closeOutcome="timeout_foreign_only";
                            }
                            need(r.closeAck,"close_unconfirmed");
                        }catch(Exception e){if("waiting".equals(r.closeOutcome))r.closeOutcome="send_or_io_failed";throw e;}
                        finally{r.closeWaitMs=ms(now()-closeStart);}
                    }
                }catch(Exception e){r.status="blocked";r.detail="close_unconfirmed";}
                finally{s.close();r.localClosed=true;}
            }
            r.elapsedMs=ms(now()-start);
            if(r.closeAck&&"encoded_capture".equals(r.status))r.status="encoded_capture_closed";
            status(cb,r.status);progress(cb,r,"closed",media==null?0:media.lastAu);
        }
        return r;
    }
}

