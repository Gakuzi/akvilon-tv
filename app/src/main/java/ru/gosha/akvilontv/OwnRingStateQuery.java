package ru.gosha.akvilontv;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Isolated read-only own ring-state query, not a registration or a listener.
 * Native InHome 4.3.13 ordinary property GET: cmd1 flag0 channel0x02000201,
 * empty requestData, timestamp/state zero, monotonic message sequence.
 * Uses the already-proven direct/HACS control identity codec (dst device,
 * src protocol pseudo 0:1); no alternate roles or provider guesses.
 * Native GET dispatch uses cmd1/response flag2 and property revision, not a
 * proven sequence echo. Echo and non-echo outcomes stay distinct.
 * No camera, media, door, gate, FCM, subscription, retry, ACK or raw logging.
 */
final class OwnRingStateQuery {
    static final int CHANNEL=0x02000201, GET=1, DATA=2, EVENT=3, ACK=2;
    static final int REQUEST_SEQ=1, MAX_READS=32, MAX_PACKET=65535;
    static final long MAGIC=0x0005000200011004L;
    private static final String LOCAL_LEASE="__own_ring_query__"; // local registry only, NEVER wire
    enum Status { IDLE, RINGING, TALKING }
    enum Shape { GET_RESPONSE, PUSH, OTHER_CHANNEL, BAD_SHAPE }
    // Fixed classifications only: no raw values, keys, lengths, IDs or exception strings.
    enum PropertyFailure { EMPTY, TOO_SHORT, TOO_LARGE, JSON_OBJECT_DELIMITER, JSON_ARRAY, JSON_NULL, NON_OBJECT, INVALID_JSON_OR_UTF8, MISSING_RING_STATUS, MISSING_DOOR_STATE, MISSING_SPEAKING, RING_STATUS_TYPE, DOOR_STATE_TYPE, SPEAKING_TYPE, STATUS_ENUM, DOOR_ENUM, RING_ID_TYPE, RING_ID_SHAPE, ACTIVE_RING_ID_MISSING, TIMESTAMP_ZERO_OR_NEGATIVE, OTHER }
    enum BodySize { EMPTY, ONE_TO_THREE, FOUR_TO_SIXTEEN, SEVENTEEN_TO_128, ONE29_TO_4096, OVER_4096 }
    static BodySize bodySize(byte[] b){
        int n=b==null?0:b.length;
        return n==0?BodySize.EMPTY:n<4?BodySize.ONE_TO_THREE:n<=16?BodySize.FOUR_TO_SIXTEEN:n<=128?BodySize.SEVENTEEN_TO_128:n<=4096?BodySize.ONE29_TO_4096:BodySize.OVER_4096;
    }
    static PropertyFailure classifyFailure(DirectCameraClient.Decoded d){
        byte[] b=d.p;
        if(b==null||b.length==0)return PropertyFailure.EMPTY;
        if(b.length<4)return PropertyFailure.TOO_SHORT;
        if(b.length>4096)return PropertyFailure.TOO_LARGE;
        int a=0,z=b.length-1;
        while(a<=z&&(b[a]==' '||b[a]=='\n'||b[a]=='\r'||b[a]=='\t'))a++;
        while(z>=a&&(b[z]==' '||b[z]=='\n'||b[z]=='\r'||b[z]=='\t'))z--;
        if(a<=z&&b[a]=='['&&b[z]==']')return PropertyFailure.JSON_ARRAY;
        if(z-a==3&&b[a]=='n'&&b[a+1]=='u'&&b[a+2]=='l'&&b[a+3]=='l')return PropertyFailure.JSON_NULL;
        if(a>z||b[a]!='{'||b[z]!='}')return PropertyFailure.NON_OBJECT;
        if(b[0]!='{'||b[1]!='\n'||b[b.length-2]!='}'||b[b.length-1]!='\n')return PropertyFailure.JSON_OBJECT_DELIMITER;
        final Map<String,Object> x;
        try{x=new DirectCameraClient.Json(b).object();}catch(Exception e){return PropertyFailure.INVALID_JSON_OR_UTF8;}
        if(!x.containsKey("ringStatus"))return PropertyFailure.MISSING_RING_STATUS;
        if(!x.containsKey("doorState"))return PropertyFailure.MISSING_DOOR_STATE;
        if(!x.containsKey("speaking"))return PropertyFailure.MISSING_SPEAKING;
        Object st=x.get("ringStatus"),door=x.get("doorState"),speaking=x.get("speaking"),id=x.get("ringId");
        if(!(st instanceof Long))return PropertyFailure.RING_STATUS_TYPE;
        if(!(door instanceof Long))return PropertyFailure.DOOR_STATE_TYPE;
        if(!(speaking instanceof Boolean)&&!(speaking instanceof Long&&((Long)speaking==0L||(Long)speaking==1L)))return PropertyFailure.SPEAKING_TYPE;
        if((Long)st<0||(Long)st>2)return PropertyFailure.STATUS_ENUM;
        if((Long)door<0||(Long)door>1)return PropertyFailure.DOOR_ENUM;
        if(id!=null){
            if(!(id instanceof String||id instanceof Long))return PropertyFailure.RING_ID_TYPE;
            String opaque=String.valueOf(id);
            if(opaque.isEmpty()||opaque.length()>128)return PropertyFailure.RING_ID_SHAPE;
            for(int i=0;i<opaque.length();i++)if(opaque.charAt(i)<32||opaque.charAt(i)==127)return PropertyFailure.RING_ID_SHAPE;
        }
        if((Long)st!=0&&(id==null||"0".equals(String.valueOf(id))))return PropertyFailure.ACTIVE_RING_ID_MISSING;
        if(d.ts<=0)return PropertyFailure.TIMESTAMP_ZERO_OR_NEGATIVE;
        return PropertyFailure.OTHER;
    }
    static final class Snapshot {
        final Status status;
        final boolean speaking;
        private final String ringId; // opaque event ID, never a door/camera/source ID
        final long timestamp,revision;
        Snapshot(Status s,boolean speaking,String id,long ts,long rev){this.status=s;this.speaking=speaking;this.ringId=id;this.timestamp=ts;this.revision=rev;}
        boolean sameEvent(Snapshot other){return other!=null&&ringId!=null&&ringId.equals(other.ringId);}
        String opaqueEventId(){return ringId;}
        @Override public String toString(){return "OwnRingState["+status+",details=redacted]";}
    }
    static final class Result {
        String status="not_started";
        boolean requestSent,localClosed,authenticatedGet,sequenceEcho,authenticatedPush,queryBound;
        int datagrams,foreign,otherChannel,invalidShape,invalidProperty,stale,securityRejected,timeouts,getResponses,pushResponses;
        long elapsedMs;
        int rejectedGetShape,rejectedPushShape,rejectedSequenceEcho,rejectedTimestampPositive;
        final int[] propertyFailures=new int[PropertyFailure.values().length];
        final int[] bodySizes=new int[BodySize.values().length];
        void recordPropertyFailure(DirectCameraClient.Decoded d,Shape sh){
            invalidProperty++;
            if(sh==Shape.GET_RESPONSE)rejectedGetShape++;else rejectedPushShape++;
            if(d.seq==REQUEST_SEQ)rejectedSequenceEcho++;
            if(d.ts>0)rejectedTimestampPositive++;
            bodySizes[bodySize(d.p).ordinal()]++;
            propertyFailures[classifyFailure(d).ordinal()]++;
        }
        Snapshot snapshot,getSnapshot,pushSnapshot;
        @Override public String toString(){return "RingQueryResult["+status+",authenticatedGet="+authenticatedGet+",sequenceEcho="+sequenceEcho+",authenticatedPush="+authenticatedPush+"]";}
    }
    static final class Versions {
        private long timestamp=-1,revision=-1;
        boolean accept(long ts,long rev){
            if(ts<=0||rev<0||ts<timestamp||ts==timestamp&&rev<=revision)return false;
            timestamp=ts;revision=rev;return true;
        }
    }
    private OwnRingStateQuery(){}
    /** One exact native ordinary GET frame using the verified codec; body empty. */
    static byte[] request(DirectCameraClient.Profile profile)throws Exception{
        ByteBuffer h=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        h.putLong(MAGIC).putShort((short)16).putInt(REQUEST_SEQ);
        h.put(DirectCameraClient.a7(profile.device,1)).put(DirectCameraClient.a7("0:1",0));
        h.putLong(0).put((byte)GET).put((byte)0).putInt(CHANNEL).putInt(0);
        byte[] empty=new byte[0];
        return DirectCameraClient.join(h.array(),DirectCameraClient.tag(h.array(),empty,profile.password));
    }
    static Shape shape(DirectCameraClient.Decoded d){
        if(d.ch!=CHANNEL)return Shape.OTHER_CHANNEL;
        if(d.cmd==GET&&d.flag==ACK)return Shape.GET_RESPONSE;
        if((d.cmd==DATA||d.cmd==EVENT)&&(d.flag==0||d.flag==1))return Shape.PUSH;
        return Shape.BAD_SHAPE;
    }
    /** Strict native JSON fields/format; source remains unmapped, no hardcoded entrance. */
    static Snapshot property(DirectCameraClient.Decoded d)throws Exception{
        byte[] b=d.p;
        DirectCameraClient.need(b!=null&&b.length>=4&&b.length<=4096&&b[0]=='{'&&b[1]=='\n'&&b[b.length-2]=='}'&&b[b.length-1]=='\n',"ring_property_shape");
        Map<String,Object> x=new DirectCameraClient.Json(b).object();
        Object st=x.get("ringStatus"),door=x.get("doorState"),speaking=x.get("speaking"),id=x.get("ringId");
        DirectCameraClient.need(st instanceof Long&&door instanceof Long,"ring_property_type");
        long v=(Long)st,doorValue=(Long)door;
        DirectCameraClient.need(v>=0&&v<=2&&doorValue>=0&&doorValue<=1,"ring_property_enum");
        boolean my;
        if(speaking instanceof Boolean)my=(Boolean)speaking;
        else if(speaking instanceof Long&&((Long)speaking==0L||(Long)speaking==1L))my=(Long)speaking==1L;
        else throw new DirectCameraClient.Blocked("ring_property_type");
        String opaque=null;
        if(id!=null){
            DirectCameraClient.need(id instanceof String||id instanceof Long,"ring_id_type");
            opaque=String.valueOf(id);
            DirectCameraClient.need(!opaque.isEmpty()&&opaque.length()<=128,"ring_id_shape");
            for(int i=0;i<opaque.length();i++)DirectCameraClient.need(opaque.charAt(i)>=32&&opaque.charAt(i)!=127,"ring_id_shape");
        }
        DirectCameraClient.need(v==0||opaque!=null&&!"0".equals(opaque),"ring_id_missing");
        DirectCameraClient.need(d.ts>0,"ring_timestamp");
        return new Snapshot(Status.values()[(int)v],my,opaque,d.ts,d.state);
    }
    static Result run(CleverProfile source,AtomicBoolean stop){
        Result r=new Result();DirectCameraClient.Profile p=null;byte[] pw=null;boolean lease=false;
        try{
            if(source==null||stop==null||stop.get()){r.status="cancelled";return r;}
            if(DirectCameraClient.hasUncertainSession()||DirectCameraClient.activeProductionSessions()!=0){r.status="competing_or_uncertain_session";return r;}
            lease=DirectCameraClient.acquireCamera(LOCAL_LEASE,stop);
            if(!lease){r.status="competing_or_uncertain_session";return r;}
            pw=source.pass.getBytes(StandardCharsets.US_ASCII);
            for(int i=0;i<source.pass.length();i++)DirectCameraClient.need(source.pass.charAt(i)>=32&&source.pass.charAt(i)<=126,"profile_invalid");
            // Profile camera field is only the existing local validation contract; no camera ID is serialized by GET.
            p=new DirectCameraClient.Profile(source.host,source.port,source.device,source.server,pw,false);
            return query(p,stop,false,6000);
        }catch(Exception e){r.status="profile_invalid";return r;}
        finally{if(pw!=null)Arrays.fill(pw,(byte)0);if(p!=null)p.destroy();if(lease)DirectCameraClient.releaseCamera(LOCAL_LEASE);}
    }
    static Result runFixture(DirectCameraClient.Profile p,AtomicBoolean stop,long timeoutMs){return query(p,stop,true,timeoutMs);}
    private static Result query(DirectCameraClient.Profile p,AtomicBoolean stop,boolean fixture,long timeoutMs){
        Result r=new Result();DatagramSocket socket=null;long t0=System.nanoTime();Versions versions=new Versions();Snapshot bestGet=null,bestPush=null;
        try{
            DirectCameraClient.need(p!=null&&stop!=null&&timeoutMs>=1000&&timeoutMs<=6000&&(fixture||timeoutMs==6000),"query_scope");
            DirectCameraClient.need(fixture?p.peer.getAddress().isLoopbackAddress():DirectCameraClient.isGlobal(p.peer.getAddress().getAddress()),"route_not_approved");
            if(stop.get()){r.status="cancelled";return r;}
            socket=new DatagramSocket(null);socket.bind(new InetSocketAddress(fixture?InetAddress.getByAddress(new byte[]{127,0,0,1}):null,0));
            byte[] q=request(p);socket.send(new DatagramPacket(q,q.length,p.peer));r.requestSent=true;
            long end=System.nanoTime()+timeoutMs*1000000L;byte[] buffer=new byte[MAX_PACKET];
            for(int i=0;i<MAX_READS&&System.nanoTime()<end&&!stop.get();i++){
                long left=end-System.nanoTime();if(left<=0)break;
                socket.setSoTimeout((int)Math.max(1,Math.min(250,(left+999999)/1000000)));
                DatagramPacket d=new DatagramPacket(buffer,buffer.length);
                try{socket.receive(d);}catch(SocketTimeoutException e){r.timeouts++;continue;}
                r.datagrams++;InetSocketAddress peer=new InetSocketAddress(d.getAddress(),d.getPort());
                if(!p.peer.equals(peer)){r.foreign++;continue;}
                final DirectCameraClient.Decoded parsed;
                try{parsed=DirectCameraClient.reverse(p,Arrays.copyOf(buffer,d.getLength()),peer);}
                catch(Exception e){r.securityRejected++;r.status="security_rejected";return r;}
                Shape sh=shape(parsed);
                if(sh==Shape.OTHER_CHANNEL){r.otherChannel++;continue;}
                if(sh==Shape.BAD_SHAPE){r.invalidShape++;continue;}
                final Snapshot snap;
                try{snap=property(parsed);}catch(Exception e){r.recordPropertyFailure(parsed,sh);continue;}
                if(!versions.accept(parsed.ts,parsed.state)){r.stale++;continue;}
                if(sh==Shape.GET_RESPONSE){
                    r.getResponses++;r.authenticatedGet=true;bestGet=snap;r.getSnapshot=snap;
                    if(parsed.seq==REQUEST_SEQ){
                        r.sequenceEcho=true;r.queryBound=true;r.snapshot=snap;r.status="authenticated_ring_get_echo";return r;
                    }
                    // Native property dispatch does not prove echo. Retain distinct
                    // authenticated-property evidence while waiting for exact echo.
                }else{
                    r.pushResponses++;r.authenticatedPush=true;bestPush=snap;r.pushSnapshot=snap;
                }
            }
            if(stop.get()){r.status="cancelled";return r;}
            if(bestGet!=null){r.snapshot=bestGet;r.status="authenticated_ring_get_unbound";}
            else if(bestPush!=null){r.snapshot=bestPush;r.status="authenticated_ring_push_unbound";}
            else if(r.invalidShape>0||r.invalidProperty>0)r.status="authenticated_ring_shape_rejected";
            else r.status="timeout_no_authenticated_ring";
        }catch(Exception e){r.status="query_io_or_scope_failed";}
        finally{if(socket!=null){socket.close();r.localClosed=true;}r.elapsedMs=(System.nanoTime()-t0)/1000000L;}
        return r;
    }
}

