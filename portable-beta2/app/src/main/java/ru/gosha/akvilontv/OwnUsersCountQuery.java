package ru.gosha.akvilontv;

import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Isolated single read-only count query candidate for native UsersModel.
 * Never requests a detail record, never registers/subscribes or mutates users.
 * All candidate response assumptions are explicit and fail closed.
 */
final class OwnUsersCountQuery {
    static final int CHANNEL=0x00090401, REQUEST_SEQ=1, MAX_USERS=128;
    static final long MAGIC=0x0005000200011004L;
    private static final String LOCAL_LEASE="__own_users_count__";
    enum Rejection { EMPTY_BODY, INVALID_LENGTH, COUNT_BOUNDS, DUPLICATE_OBJECT, INVALID_OBJECT, UNKNOWN }
    static final class Result {
        String status="not_started";
        boolean requestSent,localClosed,signedCountCandidate,sequenceEcho,queryBound,completePage;
        int count=-1,rows=-1,datagrams,foreign,otherChannel,invalidShape,securityRejected,timeouts;
        final int[] bodyFailures=new int[Rejection.values().length];
        @Override public String toString(){return "OwnUsersCountResult["+status+",count="+count+"]";}
    }
    private static final class Invalid extends Exception {
        private static final long serialVersionUID=1L;
        final Rejection reason;
        Invalid(Rejection r){reason=r;}
    }
    static byte[] requestBody(){
        // Native GetExRequest: type1, sentinel -1, zero filters, incReq at24.
        return ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(1).putLong(-1L).putLong(0L).putInt(0).putInt(0).putInt(0).array();
    }
    static byte[] request(DirectCameraClient.Profile p)throws Exception{
        byte[] body=requestBody();
        ByteBuffer h=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        h.putLong(MAGIC).putShort((short)16).putInt(REQUEST_SEQ);
        h.put(DirectCameraClient.a7(p.device,1)).put(DirectCameraClient.a7("0:1",0));
        h.putLong(0).put((byte)1).put((byte)0).putInt(CHANNEL).putInt(0);
        return DirectCameraClient.join(h.array(),body,DirectCameraClient.tag(h.array(),body,p.password));
    }
    static final class Count {
        final int total,rows;
        Count(int t,int r){total=t;rows=r;}
    }
    static Count countCandidate(byte[] body)throws Invalid{
        if(body==null||body.length==0)throw new Invalid(Rejection.EMPTY_BODY);
        if(body.length<8)throw new Invalid(Rejection.INVALID_LENGTH);
        ByteBuffer b=ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN);
        int n=Byte.toUnsignedInt(b.get(0)); // native byte, NOT HACS uint32 count
        long total=Integer.toUnsignedLong(b.getInt(4));
        if(n>MAX_USERS||total>MAX_USERS||total<n)throw new Invalid(Rejection.COUNT_BOUNDS);
        if(body.length!=8+16*n)throw new Invalid(Rejection.INVALID_LENGTH);
        HashSet<Long> seen=new HashSet<>();
        for(int i=0;i<n;i++){
            long id=b.getLong(8+16*i);
            // Native version and extra are not identities and are not exposed.
            if(id<0)throw new Invalid(Rejection.INVALID_OBJECT);
            if(!seen.add(id))throw new Invalid(Rejection.DUPLICATE_OBJECT);
        }
        return new Count((int)total,n);
    }
    /** Owner-triggered diagnostic only. Never call at startup or while viewing. */
    static Result run(CleverProfile source,AtomicBoolean stop){
        Result r=new Result(); DirectCameraClient.Profile p=null;byte[] pw=null;boolean lease=false;
        try{
            if(source==null||stop==null||stop.get()){r.status="cancelled";return r;}
            if(DirectCameraClient.hasUncertainSession()||DirectCameraClient.activeProductionSessions()!=0){r.status="competing_or_uncertain_session";return r;}
            lease=DirectCameraClient.acquireCamera(LOCAL_LEASE,stop);
            if(!lease){r.status="competing_or_uncertain_session";return r;}
            pw=source.pass.getBytes(StandardCharsets.US_ASCII);
            for(int i=0;i<source.pass.length();i++)DirectCameraClient.need(source.pass.charAt(i)>=32&&source.pass.charAt(i)<=126,"profile_invalid");
            p=new DirectCameraClient.Profile(source.host,source.port,source.device,source.server,pw,false);
            return query(p,stop,false,6000);
        }catch(Exception e){r.status="profile_invalid";return r;}
        finally{if(pw!=null)Arrays.fill(pw,(byte)0);if(p!=null)p.destroy();if(lease)DirectCameraClient.releaseCamera(LOCAL_LEASE);}
    }
    static Result runFixture(DirectCameraClient.Profile p,AtomicBoolean stop,long timeoutMs){return query(p,stop,true,timeoutMs);}
    private static Result query(DirectCameraClient.Profile p,AtomicBoolean stop,boolean fixture,long timeoutMs){
        Result r=new Result();
        if(p==null||stop==null||timeoutMs<1000||timeoutMs>6000||(!fixture&&timeoutMs!=6000)||
                !(fixture?p.peer.getAddress().isLoopbackAddress():DirectCameraClient.isGlobal(p.peer.getAddress().getAddress()))){r.status="scope_blocked";return r;}
        try(DatagramSocket s=new DatagramSocket(null)){
            if(stop.get()){r.status="cancelled";return r;}
            s.bind(new InetSocketAddress(fixture?InetAddress.getByAddress(new byte[]{127,0,0,1}):null,0));
            byte[] q=request(p);s.send(new DatagramPacket(q,q.length,p.peer));r.requestSent=true;Arrays.fill(q,(byte)0);
            long end=System.nanoTime()+timeoutMs*1000000L;byte[] buffer=new byte[65535];
            for(int i=0;i<32&&System.nanoTime()<end&&!stop.get();i++){
                long left=end-System.nanoTime();if(left<=0)break;
                s.setSoTimeout((int)Math.max(1,Math.min(250,(left+999999)/1000000)));
                DatagramPacket d=new DatagramPacket(buffer,buffer.length);
                try{s.receive(d);}catch(SocketTimeoutException e){r.timeouts++;continue;}
                r.datagrams++;InetSocketAddress peer=new InetSocketAddress(d.getAddress(),d.getPort());
                if(!p.peer.equals(peer)){r.foreign++;continue;}
                DirectCameraClient.Decoded dec;
                try{dec=DirectCameraClient.reverse(p,Arrays.copyOf(buffer,d.getLength()),peer);}
                catch(Exception e){r.securityRejected++;r.status="security_rejected";return r;}
                if(dec.ch!=CHANNEL){r.otherChannel++;continue;}
                if(dec.cmd!=1||dec.flag!=2){r.invalidShape++;continue;}
                try{
                    Count n=countCandidate(dec.p);
                    r.signedCountCandidate=true;
                    if(dec.seq==REQUEST_SEQ){r.count=n.total;r.rows=n.rows;r.completePage=n.rows==n.total;r.sequenceEcho=true;r.queryBound=true;r.status="signed_count_candidate_echo";return r;}
                    // Authenticated shape alone is not request binding. No list or count
                    // is asserted as the owner catalogue on a non-echo response.
                    r.status="signed_count_candidate_unbound";
                }catch(Invalid e){r.bodyFailures[e.reason.ordinal()]++;}
                finally{Arrays.fill(dec.p,(byte)0);}
            }
            if(stop.get())r.status="cancelled";
            else if(!r.signedCountCandidate)r.status="no_verified_count";
        }catch(Exception e){r.status="io_or_scope_failed";}
        finally{r.localClosed=true;}
        return r;
    }
}
