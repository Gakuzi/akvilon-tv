package ru.gosha.akvilontv;

import java.io.ByteArrayOutputStream;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CountDownLatch;

public final class DirectCameraClientSyntheticTest {
    static final byte[] PW="fixture-only".getBytes(StandardCharsets.US_ASCII);
    static final String DEVICE="9:123",SERVER="9:456",CAMERA=CameraCatalog.HALL;
    static final int EV=0x30401,SETTINGS=0x2030401;
    static void check(boolean v,String msg){if(!v)throw new AssertionError(msg);}
    static byte[] cat(byte[]... a){int n=0;for(byte[]x:a)n+=x.length;byte[]o=new byte[n];int p=0;for(byte[]x:a){System.arraycopy(x,0,o,p,x.length);p+=x.length;}return o;}
    static byte[] sig(byte[] h,byte[] p)throws Exception{MessageDigest m=MessageDigest.getInstance("MD5");m.update(Arrays.copyOfRange(h,46,64));m.update(p);m.update(PW);return m.digest();}
    static byte[] reverse(byte[] base,byte[] p,int ch,int seq,int state,int flag,boolean bad)throws Exception{
        byte[] h=Arrays.copyOf(base,64),a=Arrays.copyOfRange(h,14,30),b=Arrays.copyOfRange(h,30,46);
        System.arraycopy(b,0,h,14,16);System.arraycopy(a,0,h,30,16);
        ByteBuffer z=ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        z.putInt(10,seq);z.putLong(46,99);h[54]=3;h[55]=(byte)flag;z.putInt(56,ch);z.putInt(60,state);
        byte[] tag=sig(h,p);if(bad)tag[0]^=1;return cat(h,p,tag);
    }
    static void blocked(Throwing q,String code)throws Exception{
        try{q.run();throw new AssertionError("accepted "+code);}
        catch(DirectCameraClient.Blocked e){check(code.equals(e.getMessage()),"unexpected error "+e.getMessage());}
    }
    interface Throwing {void run()throws Exception;}
    static List<byte[]> nals(byte[] b){
        List<int[]> starts=new ArrayList<>();
        for(int i=0;i+3<=b.length;){
            int n=0;
            if(i+4<=b.length&&b[i]==0&&b[i+1]==0&&b[i+2]==0&&b[i+3]==1)n=4;
            else if(b[i]==0&&b[i+1]==0&&b[i+2]==1)n=3;
            if(n!=0){starts.add(new int[]{i,i+n});i+=n;}else i++;
        }
        List<byte[]> out=new ArrayList<>();
        for(int i=0;i<starts.size();i++){int a=starts.get(i)[1],z=i+1<starts.size()?starts.get(i+1)[0]:b.length;if(z>a)out.add(Arrays.copyOfRange(b,a,z));}
        return out;
    }
    static byte[] pkt(int seq,long ts,byte[] p,boolean marker){
        ByteBuffer h=ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN);
        h.put((byte)0x80).put((byte)(96|(marker?128:0))).putShort((short)seq).putInt((int)ts).putInt(54321);
        return cat(h.array(),p);
    }
    static final class Fixture {
        final byte[] sps,pps;final String sprop;final List<byte[]> packets;final int frames;
        Fixture(byte[] src)throws Exception{
            List<byte[]> ns=nals(src);byte[] s=null,p=null;List<List<byte[]>> aus=new ArrayList<>();List<byte[]> cur=new ArrayList<>();
            for(byte[]n:ns){int t=n[0]&31;if(t==7&&s==null)s=n;if(t==8&&p==null)p=n;if(t==9&&!cur.isEmpty()){aus.add(cur);cur=new ArrayList<>();}cur.add(n);}
            if(!cur.isEmpty())aus.add(cur);check(s!=null&&p!=null,"fixture parameter sets");
            sps=s;pps=p;sprop=Base64.getEncoder().encodeToString(s)+","+Base64.getEncoder().encodeToString(p);frames=aus.size();
            packets=new ArrayList<>();int seq=65510;
            for(int i=0;i<aus.size();i++){
                List<byte[]> pieces=new ArrayList<>(),params=new ArrayList<>();
                for(byte[] n:aus.get(i)){
                    int t=n[0]&31;if(t==7||t==8){params.add(n);continue;}
                    if(!params.isEmpty()){pieces.add(stap(params));params.clear();}
                    if(n.length<=600)pieces.add(n);
                    else{
                        int h=n[0]&255,off=1;
                        while(off<n.length){int z=Math.min(n.length,off+500);byte f=(byte)((h&31)|(off==1?128:0)|(z==n.length?64:0));pieces.add(cat(new byte[]{(byte)((h&224)|28),f},Arrays.copyOfRange(n,off,z)));off=z;}
                    }
                }
                if(!params.isEmpty())pieces.add(stap(params));
                for(int j=0;j<pieces.size();j++){packets.add(pkt(seq,90000+i*18000L,pieces.get(j),j==pieces.size()-1));seq=(seq+1)&65535;}
            }
        }
        static byte[] stap(List<byte[]> ns){ByteArrayOutputStream o=new ByteArrayOutputStream();o.write(0x78);for(byte[]n:ns){o.write(n.length>>8);o.write(n.length);o.write(n,0,n.length);}return o.toByteArray();}
    }
    static final class Peer implements AutoCloseable {
        final DatagramSocket control,media;final DirectCameraClient.Profile profile;final Fixture f;final String mode,camera;
        final AtomicBoolean done=new AtomicBoolean();Thread ct,mt;volatile InetSocketAddress client,mediaClient;volatile boolean samePort;
        volatile int opens,closes,subs,descriptorAcks,keepalives;volatile String failure="";
        Peer(Fixture f,String mode)throws Exception{this(f,mode,CAMERA);}
        Peer(Fixture f,String mode,String selected)throws Exception{
            this.f=f;this.mode=mode;this.camera=selected;InetAddress loop=InetAddress.getByAddress(new byte[]{127,0,0,1});
            control=new DatagramSocket(new InetSocketAddress(loop,0));media=new DatagramSocket(new InetSocketAddress(loop,0));control.setSoTimeout(100);media.setSoTimeout(100);
            profile=new DirectCameraClient.Profile("127.0.0.1",control.getLocalPort(),DEVICE,SERVER,PW,true,selected);
            ct=new Thread(this::controlLoop);mt=new Thread(this::mediaLoop);ct.start();mt.start();
        }
        byte[] desc(boolean wrong){return ("{\"objectid\":\""+(wrong?"10:999999":camera)+"\",\"videoHost\":\"127.0.0.1\",\"videoPort\":"+media.getLocalPort()+",\"videoToken\":\"fixture-media\",\"spropParameter\":\""+f.sprop+"\"}").getBytes(StandardCharsets.UTF_8);}
        static DatagramPacket recv(DatagramSocket s)throws Exception{byte[]b=new byte[65535];DatagramPacket p=new DatagramPacket(b,b.length);s.receive(p);return p;}
        static void send(DatagramSocket s,byte[] b,InetSocketAddress to)throws Exception{s.send(new DatagramPacket(b,b.length,to));}
        void controlLoop(){
            try{
                while(!done.get()){
                    DatagramPacket q;try{q=recv(control);}catch(SocketTimeoutException e){continue;}
                    byte[]raw=Arrays.copyOf(q.getData(),q.getLength());InetSocketAddress src=new InetSocketAddress(q.getAddress(),q.getPort());
                    byte[]h=Arrays.copyOf(raw,64),p=Arrays.copyOfRange(raw,64,raw.length-16),t=Arrays.copyOfRange(raw,raw.length-16,raw.length);
                    check(MessageDigest.isEqual(t,sig(h,p)),"request tag");
                    ByteBuffer b=ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);int seq=b.getInt(10),state=b.getInt(60),cmd=h[54]&255,flag=h[55]&255;
                    if(cmd==2&&(flag&2)!=0&&p.length==0){descriptorAcks++;continue;}
                    String text=new String(p,StandardCharsets.US_ASCII);
                    if(text.equals("{\"id\":\""+camera+"\",\"name\":\"openCamera\"}")){
                        check(seq==2&&state==1&&cmd==3&&flag==0,"open binding");opens++;client=src;
                        send(control,reverse(h,new byte[0],EV,2,1,2,mode.equals("bad_checksum")),src);
                        if(!mode.equals("bad_checksum"))send(control,reverse(h,desc(mode.equals("wrong_camera")),SETTINGS,0,77,0,false),src);
                    }else if(text.equals("{\"id\":\""+camera+"\",\"name\":\"closeCamera\"}")){
                        check(seq==4&&state==3&&src.equals(client),"close binding");closes++;
                        if(mode.equals("no_close_ack"))send(control,reverse(h,new byte[0],EV,99,88,2,false),src);
                        else{
                            send(control,reverse(h,new byte[0],EV,2,1,2,false),src);
                            send(control,reverse(h,desc(false),SETTINGS,0,77,0,false),src);
                            if(!f.packets.isEmpty())send(media,f.packets.get(0),src);
                            send(control,reverse(h,new byte[0],EV,4,3,2,false),src);
                        }
                    }else throw new AssertionError("unexpected operation");
                }
            }catch(Throwable e){if(!done.get())failure="control_fixture_failed";}
        }
        void mediaLoop(){
            try{
                while(!done.get()){
                    DatagramPacket q;try{q=recv(media);}catch(SocketTimeoutException e){continue;}
                    byte[] b=Arrays.copyOf(q.getData(),q.getLength());
                    check(Arrays.equals(b,cat(new byte[]{0,0},"fixture-media".getBytes(StandardCharsets.US_ASCII))),"subscription");
                    InetSocketAddress src=new InetSocketAddress(q.getAddress(),q.getPort());
                    if(!src.equals(client))continue;
                    boolean initial=mediaClient==null||!mediaClient.equals(src);
                    if(initial){mediaClient=src;subs++;samePort=src.equals(client);if(mode.equals("late_initial"))continue;}
                    else{keepalives++;check(src.equals(client),"keepalive same socket");if(!mode.equals("late_initial")||keepalives!=1)continue;}
                    long t=System.nanoTime(),ts0=DirectCameraClient.rtp(f.packets.get(0)).ts;
                    for(byte[] p:f.packets){
                        long pTs=DirectCameraClient.rtp(p).ts;if(mode.equals("stale")&&pTs!=ts0)break;
                        long due=t+((pTs-ts0)&0xffffffffL)*1000000000L/90000L;
                        while(!done.get()&&System.nanoTime()<due)Thread.sleep(2);
                        if(done.get())break;send(media,p,src);
                    }
                }
            }catch(Throwable e){if(!done.get())failure="media_fixture_failed";}
        }
        public void close(){done.set(true);control.close();media.close();try{ct.join(300);mt.join(300);}catch(Exception ignored){}profile.destroy();}
    }
    static final class Receiver implements DirectCameraClient.Callback {
        final Fixture f;final ByteArrayOutputStream out=new ByteArrayOutputStream();final AtomicBoolean stop;final boolean stopFirst;long last=-1;int desc,units,idr;
        Receiver(Fixture f,AtomicBoolean s,boolean b){this.f=f;stop=s;stopFirst=b;}
        public void onDescriptor(byte[]s,byte[]p){check(Arrays.equals(s,f.sps)&&Arrays.equals(p,f.pps),"descriptor parameters");desc++;}
        public void onAccessUnit(byte[]a,long us,boolean i){check(us>=last,"monotonic arrival");last=us;check(a.length>4&&a[0]==0&&a[1]==0&&a[2]==0&&a[3]==1,"AnnexB");out.write(a,0,a.length);units++;if(i)idr++;if(stopFirst)stop.set(true);}
        public void onStatus(String c){}
    }
    static void protocolTests(Fixture f)throws Exception{
        try(Peer peer=new Peer(f,"normal")){
            DirectCameraClient.Profile p=peer.profile;byte[] open=DirectCameraClient.build(p,"openCamera",2,1);
            byte[] h=Arrays.copyOf(open,64),data=Arrays.copyOfRange(open,64,open.length-16);
            check(ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN).getLong()==0x0005000200011004L,"magic");
            check(MessageDigest.isEqual(Arrays.copyOfRange(open,open.length-16,open.length),sig(h,data)),"legacy checksum");
            byte[] ack=reverse(h,new byte[0],EV,2,1,2,false);
            DirectCameraClient.exactAck(DirectCameraClient.reverse(p,ack,p.peer),2,1);
            blocked(()->DirectCameraClient.reverse(p,ack,new InetSocketAddress("127.0.0.1",p.port+1)),"wrong_control_peer");
            byte[] bad=ack.clone();bad[bad.length-1]^=1;blocked(()->DirectCameraClient.reverse(p,bad,p.peer),"bad_checksum");
            byte[] wrong=ack.clone();wrong[14]^=1;byte[] wh=Arrays.copyOf(wrong,64);wrong=cat(wh,sig(wh,new byte[0]));final byte[] wi=wrong;blocked(()->DirectCameraClient.reverse(p,wi,p.peer),"header_identity_unverified");
            blocked(()->DirectCameraClient.exactAck(DirectCameraClient.reverse(p,ack,p.peer),4,3),"ack_unverified");
            byte[] duplicate=("{\"objectid\":\""+CAMERA+"\",\"objectid\":\""+CAMERA+"\"}").getBytes(StandardCharsets.US_ASCII);
            blocked(()->DirectCameraClient.descriptorObject(duplicate),"duplicate_key");
            blocked(()->new DirectCameraClient.Profile("127.0.0.1",12345,DEVICE,SERVER,PW,false),"route_not_approved");
            DirectCameraClient.Reorder re=new DirectCameraClient.Reorder();
            check(re.push(new byte[]{1},65535).size()==1,"wrap first");check(re.push(new byte[]{3},1).isEmpty(),"reorder gap");check(re.push(new byte[]{2},0).size()==2,"reorder drain wrap");
        }
    }
    static void runCase(Fixture f,String mode,boolean stopFirst,Path output)throws Exception{
        try(Peer p=new Peer(f,mode)){
            AtomicBoolean stop=new AtomicBoolean();Receiver cb=new Receiver(f,stop,stopFirst);
            DirectCameraClient.Result r=DirectCameraClient.runFixture(p.profile,cb,stop,2000);
            check(r.localClosed&&p.opens==1&&p.failure.isEmpty(),"local/socket fixture");
            if(mode.equals("normal")&&!stopFirst){
                check(r.status.equals("encoded_capture_closed")&&r.openAck&&r.matchedDescriptor&&r.mediaPeerVerified&&r.subscriptionSent&&r.closeAck,"normal result");
                check(p.samePort&&p.subs==1&&p.closes==1&&p.descriptorAcks==1&&r.keepaliveSent>=1&&p.keepalives>=1,"single same-socket lifecycle and exact keepalive");
                check(cb.desc==1&&cb.units==f.frames&&r.units==f.frames&&cb.idr>=2&&r.predictiveUnits>0,"complete decoded AU structure");
                check(r.closeAsyncIgnored>=2,"async close demux");
                Files.write(output,cb.out.toByteArray());
                System.out.println("SYNTHETIC_SAME_SOCKET_H264_PASS units="+r.units+" closeAck="+r.closeAck);
            }else if(mode.equals("wrong_camera")){
                check(r.status.equals("blocked")&&r.detail.equals("descriptor_object_unbound")&&r.openAck&&r.closeAck&&!r.subscriptionSent&&p.subs==0&&p.closes==1&&r.keepaliveSent==0&&!DirectCameraClient.canReconnect(r),"wrong object fail closed");
            }else if(mode.equals("bad_checksum")){
                check(r.status.equals("blocked")&&r.detail.equals("bad_checksum")&&!r.openAck&&!r.subscriptionSent&&!r.closeAttempted&&p.subs==0&&r.keepaliveSent==0&&!DirectCameraClient.canReconnect(r),"checksum fail closed");
            }else if(mode.equals("no_close_ack")){
                check(r.status.equals("blocked")&&r.detail.equals("close_unconfirmed")&&r.closeAttempted&&!r.closeAck&&r.closeUnboundAck>=1&&p.closes==1&&!DirectCameraClient.canReconnect(r),"unbound close fail closed");
            }else if(stopFirst){
                check(r.status.equals("stopped")&&r.closeAck&&p.closes==1&&cb.units>=1&&!DirectCameraClient.canReconnect(r),"owner stop exact close");
            }
        }
    }
    static void newTests(Fixture f)throws Exception{
        check(CameraCatalog.contains(CAMERA)&&!CameraCatalog.contains("99:999999999"),"verified catalogue");
        blocked(()->new DirectCameraClient.Profile("192.0.2.1",12345,DEVICE,SERVER,PW,false,"99:999999999"),"camera_not_allowed");
        try(Peer p=new Peer(f,"stale","99:900001")){
            AtomicBoolean stop=new AtomicBoolean();Receiver cb=new Receiver(f,stop,false);
            DirectCameraClient.Result r=DirectCameraClient.runFixture(p.profile,cb,stop,6000);
            check(r.status.equals("blocked")&&r.detail.equals("stale_access_units")&&r.closeAck&&p.closes==1&&p.subs==1&&r.keepaliveSent>=2&&p.keepalives>=2,"stale closes with exact repeats");
            check(DirectCameraClient.canReconnect(r)&&DirectCameraClient.reconnectDelayMs(r)+r.elapsedMs>=20000,"stale safe cooldown");
        }
        try(Peer p=new Peer(f,"normal","99:900002")){
            AtomicBoolean a=new AtomicBoolean();DirectCameraClient.Result r1=DirectCameraClient.runFixture(p.profile,new Receiver(f,a,false),a,2000);
            check(r1.closeAck&&DirectCameraClient.canReconnect(r1)&&DirectCameraClient.reconnectDelayMs(r1)+r1.elapsedMs>=20000,"normal reconnect eligibility");
            AtomicBoolean b=new AtomicBoolean();DirectCameraClient.Result r2=DirectCameraClient.runFixture(p.profile,new Receiver(f,b,false),b,2000);
            check(r2.closeAck&&p.opens==2&&p.closes==2&&p.subs==2,"sequential reopened after close");
        }
        try(Peer p=new Peer(f,"late_initial","99:900003")){
            AtomicBoolean stop=new AtomicBoolean();Receiver cb=new Receiver(f,stop,false);
            DirectCameraClient.Result r=DirectCameraClient.runFixture(p.profile,cb,stop,2000);
            check(r.status.equals("encoded_capture_closed")&&r.closeAck&&r.keepaliveSent>=1&&p.keepalives>=1&&p.opens==1&&p.subs==1&&p.closes==1&&p.samePort&&cb.units==f.frames,"first RTP only after same-socket re-kick");
        }
        DirectCameraClient.LeaseRegistry single=new DirectCameraClient.LeaseRegistry(1);
        check(single.acquire("one")&&!single.acquire("two")&&!single.acquire("one"),"production single cap");
        single.release("one");check(single.acquire("two"),"release permits next");single.mark();single.release("two");check(single.uncertain()&&!single.acquire("one"),"global uncertain lockout");
        Peer[] peers=new Peer[3];Thread[] threads=new Thread[2];DirectCameraClient.Result[] results=new DirectCameraClient.Result[2];CountDownLatch start=new CountDownLatch(1);
        try{
            for(int i=0;i<3;i++)peers[i]=new Peer(f,"normal","99:"+String.valueOf(901000+i));
            for(int i=0;i<2;i++){
                final int j=i;threads[i]=new Thread(()->{try{start.await();AtomicBoolean stop=new AtomicBoolean();results[j]=DirectCameraClient.runFixture(peers[j].profile,new Receiver(f,stop,false),stop,2000);}catch(Exception e){throw new RuntimeException(e);}});threads[i].start();
            }
            start.countDown();long until=System.nanoTime()+1000000000L;while(DirectCameraClient.activeCount()!=2&&System.nanoTime()<until)Thread.sleep(5);
            check(DirectCameraClient.activeCount()==2,"two fixture active leases");
            AtomicBoolean stop=new AtomicBoolean();DirectCameraClient.Result fifth=DirectCameraClient.runFixture(peers[2].profile,new Receiver(f,stop,false),stop,2000);
            check(fifth.detail.equals("camera_busy_or_cap")&&!fifth.openSent&&peers[2].opens==0,"third denied before network");
            DirectCameraClient.Result duplicate=DirectCameraClient.runFixture(peers[0].profile,new Receiver(f,stop,false),stop,2000);
            check(duplicate.detail.equals("camera_busy_or_cap")&&!duplicate.openSent,"same camera denied");
            for(Thread th:threads)th.join(7000);
            for(int i=0;i<2;i++)check(results[i]!=null&&results[i].closeAck&&results[i].units==f.frames&&peers[i].samePort&&peers[i].opens==1&&peers[i].subs==1&&peers[i].closes==1,"parallel exact lifecycle");
            check(DirectCameraClient.activeCount()==0,"all leases released");
        }finally{for(Peer p:peers)if(p!=null)p.close();}
        System.out.println("SYNTHETIC_KEEPALIVE_LATE_RTP_SINGLE_CAP_UNCERTAIN_TWO_FIXTURE_CAP_PASS");
    }
    public static void main(String[]args)throws Exception{
        Fixture f=new Fixture(Files.readAllBytes(Paths.get(args[0])));check(f.frames==10,"fixture frame count");
        protocolTests(f);runCase(f,"normal",false,Paths.get(args[1]));
        runCase(f,"wrong_camera",false,Paths.get(args[1]));runCase(f,"bad_checksum",false,Paths.get(args[1]));
        runCase(f,"no_close_ack",false,Paths.get(args[1]));runCase(f,"normal",true,Paths.get(args[1]));
        System.out.println("SYNTHETIC_PROTOCOL_NEGATIVE_STOP_CLOSE_PASS");
        newTests(f);
    }
}

