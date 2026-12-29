package ru.gosha.akvilontv;

import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class CatalogDiscoveryClientTest {
    static int checks;
    static void ok(boolean v){if(!v)throw new AssertionError("check "+checks);checks++;}
    static GenericCameraCatalog.Id item(long n){return new GenericCameraCatalog.Id(n,7);}
    static byte[] index(){
        ByteBuffer b=ByteBuffer.allocate(8+16*69).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(69).putInt(0xFFFFFFFE);
        for(int i=0;i<69;i++)b.putLong(1000+i).putInt(7).putInt(0);
        return b.array();
    }
    static byte[] response(CatalogDiscoveryClient.Credential p,byte[] req,byte[] body,String mutate)throws Exception{
        byte[] h=Arrays.copyOf(req,64);
        System.arraycopy(DirectCameraClient.a7("0:1",0),0,h,14,16);
        System.arraycopy(DirectCameraClient.a7(p.device,1),0,h,30,16);
        ByteBuffer b=ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(10,0).putLong(46,1111).put(55,(byte)2).putInt(60,77);
        if("channel".equals(mutate))b.putInt(56,0x90401);
        if("flag".equals(mutate))b.put(55,(byte)0x82);
        if("identity".equals(mutate))h[30]^=1;
        if("seq".equals(mutate))b.putInt(10,99);
        if("state".equals(mutate))b.putInt(60,0);
        byte[] tag=p.tag(h,body);
        if("tag".equals(mutate))tag[0]^=1;
        return DirectCameraClient.join(h,body,tag);
    }
    static class Peer implements AutoCloseable {
        final DatagramSocket s;
        final CatalogDiscoveryClient.Credential p;
        final AtomicBoolean running=new AtomicBoolean(true);
        final Thread t;
        volatile int sends,details;
        volatile String mode="good";
        volatile Throwable error;
        final List<Integer> sourcePorts=Collections.synchronizedList(new ArrayList<>());
        Peer()throws Exception{
            s=new DatagramSocket(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),0));s.setSoTimeout(100);
            p=new CatalogDiscoveryClient.Credential("fixture-scope","127.0.0.1",s.getLocalPort(),"1:11","2:22","fixture-secret".getBytes(StandardCharsets.US_ASCII),true);
            t=new Thread(this::loop);t.start();
        }
        void loop(){
            try{
                while(running.get()){
                    DatagramPacket d=new DatagramPacket(new byte[1024],1024);
                    try{s.receive(d);}catch(SocketTimeoutException e){continue;}
                    byte[] req=Arrays.copyOf(d.getData(),d.getLength());sends++;sourcePorts.add(d.getPort());
                    ByteBuffer b=ByteBuffer.wrap(req).order(ByteOrder.LITTLE_ENDIAN);
                    if(req.length!=112||b.get(54)!=1||b.getInt(56)!=0x10401)throw new AssertionError("request");
                    int type=b.getInt(64);byte[] body;
                    if(type==1){
                        if(b.getLong(68)!=-1||b.getInt(88)!=0)throw new AssertionError("list");
                        body=index();
                        if("index_shape".equals(mode))body=Arrays.copyOf(body,body.length-1);
                    }else if(type==2){
                        long n=b.getLong(68);int ver=b.getInt(76);details++;
                        if(n<1000||n>=1069||ver!=7)throw new AssertionError("detail_scope");
                        body=("{\"objectid\":\"7:"+("wrong_item".equals(mode)?9999:n)+"\",\"name\":\"Fixture\"}").getBytes(StandardCharsets.UTF_8);
                    }else throw new AssertionError("type");
                    byte[] raw=response(p,req,body,mode);
                    s.send(new DatagramPacket(raw,raw.length,d.getSocketAddress()));
                }
            }catch(SocketException e){if(running.get())error=e;}catch(Throwable e){error=e;}
        }
        @Override public void close()throws Exception{running.set(false);s.close();t.join(1000);p.close();if(error!=null)throw new AssertionError(error);}
    }
    static void negative(CatalogDiscoveryClient.Credential p,byte[] req,byte[] raw,int port)throws Exception{
        try{CatalogDiscoveryClient.verify(p,raw,new InetSocketAddress("127.0.0.1",port),2);throw new AssertionError("accepted");}
        catch(IllegalArgumentException ex){checks++;}
    }
    public static void main(String[] args)throws Exception{
        try(Peer p=new Peer();CatalogDiscoveryClient c=CatalogDiscoveryClient.create(p.p,true,scope->scope.equals("fixture-scope"))){
            CatalogDiscoveryClient.Snapshot r=c.refreshIndex();ok(r.fresh&&r.ids.size()==69&&p.sends==1&&p.details==0);
            ok(r.allowsFresh("fixture-scope",item(1000))&&!r.allowsFresh("other",item(1000)));
            r=c.loadDetails(Arrays.asList(item(1002),item(1000)));ok(r.status==CatalogDiscoveryClient.Status.READY&&r.verifiedNames.size()==2&&p.details==2);
            ok(new HashSet<>(p.sourcePorts).size()==3);
            r=c.loadDetails(Arrays.asList(item(1000)));ok(p.details==2&&r.verifiedNames.size()==2);
            int before=p.sends;r=c.loadDetails(Arrays.asList(item(9999)));ok(r.status==CatalogDiscoveryClient.Status.INVALID&&p.sends==before);
            c.loadDetails(Arrays.asList(item(1004)));ok(p.sends==before);
            p.mode="tag";r=c.refreshIndex();ok(!r.fresh&&r.ids.size()==69&&r.names.size()==2&&r.status==CatalogDiscoveryClient.Status.STALE);
            p.mode="good";r=c.refreshIndex();ok(r.fresh&&r.ids.size()==69&&r.names.size()==2&&r.verifiedNames.isEmpty());
            p.mode="wrong_item";before=p.sends;r=c.loadDetails(Arrays.asList(item(1005),item(1006)));ok(r.status==CatalogDiscoveryClient.Status.STALE&&p.sends==before+1&&r.names.size()==2);
            before=p.sends;c.loadDetails(Arrays.asList(item(1007)));ok(p.sends==before);
            byte[] req=CatalogDiscoveryClient.build(p.p,GenericCameraCatalog.list(0),2);
            for(String mutation:Arrays.asList("channel","flag","identity","seq","state","tag"))negative(p.p,req,response(p.p,req,index(),mutation),p.s.getLocalPort());
            negative(p.p,req,response(p.p,req,index(),""),p.s.getLocalPort()+1);
        }
        try(Peer p=new Peer();CatalogDiscoveryClient c=CatalogDiscoveryClient.create(p.p,true,scope->false)){
            ok(c.refreshIndex().status==CatalogDiscoveryClient.Status.BLOCKED&&p.sends==0);
        }
        System.out.println("PASS "+checks+" source-only loopback catalogue checks");
    }
}
