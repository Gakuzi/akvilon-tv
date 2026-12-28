package ru.gosha.akvilontv;

import java.net.*;
import java.nio.*;
import java.security.MessageDigest;
import java.util.*;

/**
 * Native read-only camera catalogue transport. Wire verified against a real
 * owner profile: signed GET index and one exact returned detail, ch 0x10401.
 * No baked-in camera IDs, registration, media, door, user or audio methods.
 * A fresh socket has exactly one outstanding request; native reply seq was 0
 * rather than echo. No stronger cryptographic request correlation is claimed.
 * UI owns a per-profile client and supplies an exclusive idle lease.
 */
final class CatalogDiscoveryClient implements AutoCloseable {
    private static final long MAGIC=0x0005000200011004L;
    private static final int GET=1, ACK=2, CAMERA=0x10401;
    static final int MAX_BATCH=8;
    private static final int WAIT_MS=4000, PACE_MS=150;
    interface IdleLease { boolean held(String scope); }
    enum Status { READY, STALE, BLOCKED, CLOSED, INVALID }
    static final class Credential implements AutoCloseable {
        final String scope,device,server;
        final InetSocketAddress peer;
        private final byte[] password;
        final boolean fixture;
        private boolean closed;
        Credential(String scope,String host,int port,String device,String server,byte[] secret,boolean fixture)throws Exception {
            if(scope==null||scope.trim().isEmpty()||scope.length()>128||port<1||port>65535||
                    secret==null||secret.length==0||secret.length>1024)throw new IllegalArgumentException("profile");
            byte[] ip=DirectCameraClient.ipv4(host);
            if(fixture?!DirectCameraClient.isLoopback(ip):!DirectCameraClient.isGlobal(ip))throw new IllegalArgumentException("route");
            DirectCameraClient.pair(device);DirectCameraClient.pair(server);
            for(byte b:secret)if((b&255)<32||(b&255)>126)throw new IllegalArgumentException("secret");
            this.scope=scope;this.device=device;this.server=server;this.fixture=fixture;
            this.peer=new InetSocketAddress(InetAddress.getByAddress(ip),port);this.password=secret.clone();
        }
        synchronized byte[] tag(byte[] h,byte[] p)throws Exception{
            if(closed)throw new IllegalStateException("profile_closed");
            return DirectCameraClient.tag(h,p,password);
        }
        @Override public synchronized void close(){Arrays.fill(password,(byte)0);closed=true;}
        @Override public String toString(){return "CatalogueCredential[redacted]";}
    }
    static final class Snapshot {
        final String scope;
        final Set<GenericCameraCatalog.Id> ids;
        final Map<GenericCameraCatalog.Id,String> names;
        final Set<GenericCameraCatalog.Id> verifiedNames;
        final boolean fresh;
        final Status status;
        Snapshot(String scope,Set<GenericCameraCatalog.Id> ids,Map<GenericCameraCatalog.Id,String> names,
                 Set<GenericCameraCatalog.Id> verifiedNames,boolean fresh,Status status){
            this.scope=scope;this.ids=Collections.unmodifiableSet(new LinkedHashSet<>(ids));
            this.names=Collections.unmodifiableMap(new LinkedHashMap<>(names));
            this.verifiedNames=Collections.unmodifiableSet(new LinkedHashSet<>(verifiedNames));
            this.fresh=fresh;this.status=status;
        }
        @Override public String toString(){return "CatalogueSnapshot[count="+ids.size()+",names="+verifiedNames.size()+",fresh="+fresh+",status="+status+"]";}
        boolean allowsFresh(String requestedScope,GenericCameraCatalog.Id id){return fresh&&scope.equals(requestedScope)&&ids.contains(id);}
    }
    private final Credential profile;
    private final IdleLease lease;
    private Snapshot current;
    private boolean closed,halted=true;
    private int counter;
    private long nextRequestNs;
    private CatalogDiscoveryClient(Credential p,IdleLease lease){
        this.profile=p;this.lease=lease;
        current=new Snapshot(p.scope,Collections.emptySet(),Collections.emptyMap(),Collections.emptySet(),false,Status.BLOCKED);
    }
    /** Explicit owner action creates this client for only one authenticated profile. */
    static CatalogDiscoveryClient create(Credential p,boolean ownerAuthorized,IdleLease lease){
        if(p==null||!ownerAuthorized||lease==null)throw new IllegalArgumentException("authorization");
        return new CatalogDiscoveryClient(p,lease);
    }
    synchronized Snapshot snapshot(){return current;}
    private boolean ready(){return !closed&&lease.held(profile.scope);}
    private static boolean safeName(String name){for(int i=0;i<name.length();){int cp=name.codePointAt(i);int t=Character.getType(cp);if(t==Character.CONTROL||t==Character.FORMAT||t==Character.SURROGATE||t==Character.PRIVATE_USE||t==Character.UNASSIGNED)return false;i+=Character.charCount(cp);}return true;}
    private static void need(boolean b,String code)throws Exception{if(!b)throw new IllegalArgumentException(code);}
    static byte[] build(Credential p,GenericCameraCatalog.Query q,int seq)throws Exception {
        need(q!=null&&q.channel==CAMERA&&q.cmd==GET&&q.flag==0&&q.timestamp==0&&q.revision==0&&q.body.length==32,"query");
        ByteBuffer h=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        h.putLong(MAGIC).putShort((short)16).putInt(seq).put(DirectCameraClient.a7(p.device,1)).put(DirectCameraClient.a7("0:1",0));
        h.putLong(0).put((byte)GET).put((byte)0).putInt(CAMERA).putInt(0);
        return DirectCameraClient.join(h.array(),q.body,p.tag(h.array(),q.body));
    }
    /** Same exact signed peer/header/tag checks as video codec, without selected-camera dependency. */
    static byte[] verify(Credential p,byte[] raw,InetSocketAddress from,int sentSeq)throws Exception {
        need(p.peer.equals(from),"peer");
        need(raw!=null&&raw.length>=80&&raw.length<=65535,"packet_size");
        byte[] h=Arrays.copyOfRange(raw,0,64),body=Arrays.copyOfRange(raw,64,raw.length-16),tag=Arrays.copyOfRange(raw,raw.length-16,raw.length);
        ByteBuffer b=ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        need(b.getLong(0)==MAGIC&&(b.getShort(8)&65535)==16,"header");
        need(MessageDigest.isEqual(tag,p.tag(h,body)),"tag");
        need(MessageDigest.isEqual(Arrays.copyOfRange(h,14,30),DirectCameraClient.a7("0:1",0))&&
            MessageDigest.isEqual(Arrays.copyOfRange(h,30,46),DirectCameraClient.a7(p.device,1)),"identity");
        need((h[54]&255)==GET&&(h[55]&255)==ACK&&b.getInt(56)==CAMERA,"response");
        long seq=Integer.toUnsignedLong(b.getInt(10));
        need(seq==0||seq==Integer.toUnsignedLong(sentSeq),"sequence");
        need(Integer.toUnsignedLong(b.getInt(60))>0&&b.getLong(46)!=0,"fresh_response_shape");
        return body;
    }
    private byte[] exchange(GenericCameraCatalog.Query q,int seq)throws Exception{
        need(ready(),"lease");
        long wait=nextRequestNs-System.nanoTime();
        if(wait>0){Thread.sleep((wait+999999)/1000000);need(ready(),"lease");}
        byte[] request=build(profile,q,seq);byte[] raw=new byte[65535];
        try(DatagramSocket socket=new DatagramSocket(null)){
            InetAddress bind=profile.fixture?InetAddress.getByAddress(new byte[]{127,0,0,1}):null;
            socket.bind(new InetSocketAddress(bind,0));socket.setSoTimeout(WAIT_MS);
            need(ready(),"lease");
            // Exactly one send and one receive on this newly bound socket. No retransmits.
            socket.send(new DatagramPacket(request,request.length,profile.peer));
            nextRequestNs=System.nanoTime()+PACE_MS*1000000L;
            DatagramPacket d=new DatagramPacket(raw,raw.length);socket.receive(d);
            need(ready(),"lease");
            return verify(profile,Arrays.copyOfRange(raw,0,d.getLength()),(InetSocketAddress)d.getSocketAddress(),seq);
        }finally{Arrays.fill(raw,(byte)0);Arrays.fill(request,(byte)0);}
    }
    private Snapshot state(boolean fresh,Status status){
        return new Snapshot(profile.scope,current.ids,current.names,current.verifiedNames,fresh,status);
    }
    /** Explicit user refresh only; atomically replaces IDs after strict signed list shape. */
    synchronized Snapshot refreshIndex(){
        if(closed)return current;
        if(!ready()){halted=true;return current=state(false,Status.BLOCKED);}
        try{
            byte[] body=exchange(GenericCameraCatalog.list(0),2);
            GenericCameraCatalog.Index ix;
            try{ix=GenericCameraCatalog.index(body);need(ix.complete(),"index_shape");}
            finally{Arrays.fill(body,(byte)0);}
            Map<GenericCameraCatalog.Id,String> oldNames=new LinkedHashMap<>();
            for(GenericCameraCatalog.Id id:ix.ids)if(current.names.containsKey(id))oldNames.put(id,current.names.get(id));
            // Old matching name cache remains display-only until individual details reverify.
            current=new Snapshot(profile.scope,ix.ids,oldNames,Collections.emptySet(),true,Status.READY);
            counter=1;halted=false;return current;
        }catch(Exception e){halted=true;return current=state(false,Status.STALE);}
    }
    /** Explicit UI-visible priority IDs only. At most eight per call; no automatic continuation. */
    synchronized Snapshot loadDetails(List<GenericCameraCatalog.Id> requested){
        if(closed)return current;
        if(halted||!current.fresh||!ready())return current=state(current.fresh,Status.BLOCKED);
        boolean invalid=requested==null||requested.size()>MAX_BATCH;if(!invalid)for(GenericCameraCatalog.Id id:requested)if(id==null||!current.ids.contains(id)){invalid=true;break;}
        if(invalid){
            halted=true;return current=state(current.fresh,Status.INVALID);
        }
        Set<GenericCameraCatalog.Id> unique=new LinkedHashSet<>(requested);
        Map<GenericCameraCatalog.Id,String> staged=new LinkedHashMap<>(current.names);
        Set<GenericCameraCatalog.Id> verified=new LinkedHashSet<>(current.verifiedNames);
        try{
            for(GenericCameraCatalog.Id id:unique){
                if(verified.contains(id))continue;
                need(counter<=255,"counter_cap");
                byte[] body=exchange(GenericCameraCatalog.detail(id,current.ids,counter),2+2*counter);
                counter++;
                try{
                    Map<String,Object> obj=new DirectCameraClient.Json(body).object();
                    Object oid=obj.get("objectid"),name=obj.get("name");
                    need(oid instanceof String&&name instanceof String&&((String)name).length()<=128&&
                        safeName((String)name),"detail");
                    GenericCameraCatalog.Camera camera=GenericCameraCatalog.project(new GenericCameraCatalog.VerifiedDetail(true,true,profile.scope,CAMERA,(String)oid,(String)name),profile.scope,id);
                    staged.put(id,camera.name);verified.add(id);
                }finally{Arrays.fill(body,(byte)0);}
            }
            return current=new Snapshot(profile.scope,current.ids,staged,verified,true,Status.READY);
        }catch(Exception e){
            // Preserve prior cache atomically. No retry until explicit index refresh.
            halted=true;return current=state(current.fresh,Status.STALE);
        }
    }
    @Override public synchronized void close(){
        closed=true;halted=true;profile.close();
        current=new Snapshot(profile.scope,Collections.emptySet(),Collections.emptyMap(),Collections.emptySet(),false,Status.CLOSED);
    }
}
