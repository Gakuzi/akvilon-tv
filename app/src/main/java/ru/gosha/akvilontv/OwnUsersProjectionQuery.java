package ru.gosha.akvilontv;

import java.nio.*;
import java.util.*;

/**
 * Source-only detail request/response codec. No network entrypoint.
 * Requires previously verified complete echo-bound catalogue on same peer.
 * All object IDs remain process-private and never appear in Result/diagnostics.
 */
final class OwnUsersProjectionQuery {
    static final int MAX_DETAIL=16;
    static final long MAGIC=0x0005000200011004L;
    static final int CHANNEL=0x00090401;
    static final class ObjectRef {
        private final long id,version;
        ObjectRef(long id,long version){this.id=id;this.version=version;}
        private String full(){return Long.toUnsignedString(version)+":"+Long.toUnsignedString(id);}
        @Override public String toString(){return "ObjectRef[redacted]";}
    }
    static final class Catalogue {
        private final List<ObjectRef> refs;
        Catalogue(List<ObjectRef> refs){this.refs=Collections.unmodifiableList(refs);}
        int count(){return refs.size();}
        ObjectRef at(int i){return refs.get(i);}
        @Override public String toString(){return "Catalogue[count="+count()+"]";}
    }
    static final class Row {
        final String name,role;
        final boolean activated;
        Row(String n,String r,boolean a){name=n;role=r;activated=a;}
        @Override public String toString(){return "OwnUserRow[redacted]";}
    }
    private OwnUsersProjectionQuery(){}
    static Catalogue catalogue(DirectCameraClient.Decoded d,int expectedSeq)throws Exception{
        DirectCameraClient.need(d!=null&&d.ch==CHANNEL&&d.cmd==1&&d.flag==2&&d.seq==expectedSeq&&d.p!=null&&d.p.length>=8,"catalogue_unbound");
        ByteBuffer b=ByteBuffer.wrap(d.p).order(ByteOrder.LITTLE_ENDIAN);
        int n=Byte.toUnsignedInt(b.get(0));
        long total=Integer.toUnsignedLong(b.getInt(4));
        DirectCameraClient.need(n<=MAX_DETAIL&&total==n&&d.p.length==8+n*16,"catalogue_incomplete_or_limit");
        HashSet<Long> seen=new HashSet<>();List<ObjectRef> refs=new ArrayList<>();
        for(int i=0;i<n;i++){
            long id=b.getLong(8+16*i),version=Integer.toUnsignedLong(b.getInt(16+16*i));
            DirectCameraClient.need(id>=0&&seen.add(id),"catalogue_object_invalid");
            refs.add(new ObjectRef(id,version));
        }
        return new Catalogue(refs);
    }
    static byte[] detailRequest(DirectCameraClient.Profile p,Catalogue c,int index)throws Exception{
        DirectCameraClient.need(c!=null&&index>=0&&index<c.count()&&c.count()<=MAX_DETAIL,"detail_scope");
        ObjectRef ref=c.at(index);int counter=index+1,seq=index+2;
        byte[] body=ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(2).putLong(ref.id).putInt((int)ref.version).putLong(0L).putInt(counter).putInt(0).array();
        ByteBuffer h=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        h.putLong(MAGIC).putShort((short)16).putInt(seq);
        h.put(DirectCameraClient.a7(p.device,1)).put(DirectCameraClient.a7("0:1",0));
        h.putLong(0).put((byte)1).put((byte)0).putInt(CHANNEL).putInt(0);
        return DirectCameraClient.join(h.array(),body,DirectCameraClient.tag(h.array(),body,p.password));
    }
    private static String clean(Object o,int max)throws Exception{
        DirectCameraClient.need(o instanceof String,"detail_field_type");
        String s=(String)o;
        DirectCameraClient.need(!s.trim().isEmpty()&&s.length()<=max,"detail_field_size");
        for(int i=0;i<s.length();i++)DirectCameraClient.need(s.charAt(i)>=32&&s.charAt(i)!=127,"detail_field_invalid");
        return s;
    }
    static String roleName(Object role){
        String[] names={"Неизвестно","Жилец","Арендатор","Мастер","Собственник","Ребёнок","Панель","Планшет","Инженер","Управляющий","Гость"};
        if(!(role instanceof Long))return names[0];
        long v=(Long)role;return v>=1&&v<=10?names[(int)v]:names[0];
    }
    static Row detail(DirectCameraClient.Decoded d,Catalogue c,int index)throws Exception{
        DirectCameraClient.need(c!=null&&index>=0&&index<c.count()&&d!=null&&d.ch==CHANNEL&&d.cmd==1&&d.flag==2&&d.seq==index+2&&d.p!=null&&d.p.length>0&&d.p.length<=4096,"detail_unbound");
        DirectCameraClient.need(d.p.length>=4&&d.p[0]=='{'&&d.p[1]=='\n'&&d.p[d.p.length-2]=='}'&&d.p[d.p.length-1]=='\n',"detail_json_wrapper_unverified");
        Map<String,Object> x=new DirectCameraClient.Json(d.p).object();
        DirectCameraClient.need(c.at(index).full().equals(x.get("objectid")),"detail_object_unbound");
        String name=clean(x.get("name"),128);
        Object role=x.get("user"),rules=x.get("rules");
        if(rules instanceof Map&&((Map<?,?>)rules).containsKey("user"))role=((Map<?,?>)rules).get("user");
        // Native source identifies field, not all actual role encodings.
        // Expose recognized role only after exact type/meaning is verified.
        String roleLabel=roleName(role);
        Object active=x.get("isActivate");
        DirectCameraClient.need(active instanceof Boolean,"activation_type_unverified");
        return new Row(name,roleLabel,(Boolean)active);
    }
}
