package ru.gosha.akvilontv;
import java.nio.*;
import java.util.*;

/** Independently authored native catalogue candidate; no network, private IDs or fallback list. */
final class GenericCameraCatalog {
 static final int CAMERA_CHANNEL=0x10401, CMD_GET=1, REQUEST_FLAG=0;
 static final int MAX_CAMERAS=255; // native count byte, no invented total field
 static final class Id {
   final long number;final int version;
   Id(long n,int v){if(n<0||v<0)throw new IllegalArgumentException("negative id");number=n;version=v;}
   public boolean equals(Object o){return o instanceof Id&&((Id)o).number==number&&((Id)o).version==version;}
   public int hashCode(){return Objects.hash(number,version);}
   String canonical(){return version+":"+number;}
 }
 static final class Query {
   final int cmd=CMD_GET,flag=REQUEST_FLAG,channel=CAMERA_CHANNEL;
   final long timestamp=0,revision=0;
   final byte[] body; final Id selected;
   Query(int type,Id id,int counter){
     selected=id;
     ByteBuffer b=ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
     b.putInt(type).putLong(id==null?-1L:id.number).putInt(id==null?0:id.version).putLong(0).putInt(counter).putInt(0);
     body=b.array();
   }
 }
 static Query list(int counter){return new Query(1,null,counter);}
 static Query detail(Id id,Set<Id> authenticatedIds,int counter){
   if(id==null||!authenticatedIds.contains(id))throw new IllegalArgumentException("not authorized");
   return new Query(2,id,counter);
 }
 static final class Index {
   final long serverUpdateTime;final int count;final Set<Id> ids;
   Index(long t,int count,Set<Id> i){serverUpdateTime=t;this.count=count;ids=Collections.unmodifiableSet(new LinkedHashSet<>(i));}
   boolean complete(){return count==ids.size();}
 }
 // Strict native page shape, not historical HACS tolerant minimum-length parser.
 // n=first byte, serverUpdateTime=u32@4, id/version/extra start@8, stride16.
 // Native accessor timeUpdateOnServer() @0x13e11c4 returns model+0x38,
 // populated from body@4 by loadListData @0x13e1668/1680.
 static Index index(byte[] body){
   if(body==null||body.length<8)throw new IllegalArgumentException("catalog shape");
   ByteBuffer b=ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN);
   int n=body[0]&255;long serverUpdateTime=Integer.toUnsignedLong(b.getInt(4));
   if(body.length!=8+16*n)throw new IllegalArgumentException("catalog shape");
   Set<Id> ids=new LinkedHashSet<>();
   for(int i=0;i<n;i++){int p=8+16*i;Id id=new Id(b.getLong(p),b.getInt(p+8));if(!ids.add(id))throw new IllegalArgumentException("duplicate id");}
   return new Index(serverUpdateTime,n,ids);
 }
 static final class Camera {
   final Id id;final String name;
   Camera(Id i,String n){id=i;name=n;}
 }
 static final class VerifiedIndex {
   // Existing signed verifier must produce this only after exact peer, identity,
   // tag, channel and pending request context passed. No native seq echo assumption.
   final boolean authenticated,correlated;
   final String scope;
   final int channel;
   final byte[] body;
   VerifiedIndex(boolean a,boolean c,String s,int h,byte[] b){authenticated=a;correlated=c;scope=s;channel=h;body=b;}
 }
 static final class VerifiedDetail {
   final boolean authenticated,correlated;final String scope,idText,name;final int channel;
   VerifiedDetail(boolean a,boolean c,String s,int h,String id,String n){authenticated=a;correlated=c;scope=s;channel=h;idText=id;name=n;}
 }
 interface Backend {
   // Current provider response shape/correlation must be independently verified
   // before implementing transport; no broad subscriptions or automatic retries.
   boolean liveVerified();
   VerifiedIndex requestIndex(Query q)throws Exception;
   VerifiedDetail requestDetail(Query q)throws Exception;
 }
 enum Status {COMPLETE,UNVERIFIED,INCOMPLETE,INVALID,FAILED}
 static final class Result {
   final Status status;final List<Camera> items;
   Result(Status s,List<Camera> i){status=s;items=Collections.unmodifiableList(new ArrayList<>(i));}
 }
 static Result stop(Status s){return new Result(s,Collections.emptyList());}
 static boolean scope(String expected,String actual){return expected!=null&&!expected.isEmpty()&&expected.equals(actual);}
 static Camera project(VerifiedDetail d,String expected,Id id){
   if(d==null||!d.authenticated||!d.correlated||!scope(expected,d.scope)||d.channel!=CAMERA_CHANNEL||!id.canonical().equals(d.idText)||
      d.name==null||d.name.trim().isEmpty()||d.name.length()>128||d.name.matches("(?s).*\\p{Cntrl}.*"))throw new IllegalArgumentException("detail shape");
   return new Camera(id,d.name.trim());
 }
 // Metadata only; no thumbnails/stream opens. All entries staged, published atomically
 // only after coherent complete list and one verified detail per exact returned ID.
 static Result discover(String authorizedScope,Backend transport){
   if(authorizedScope==null||authorizedScope.isEmpty()||!transport.liveVerified())return stop(Status.UNVERIFIED);
   try{
     VerifiedIndex p=transport.requestIndex(list(0));
     if(p==null||!p.authenticated||!p.correlated||!scope(authorizedScope,p.scope)||p.channel!=CAMERA_CHANNEL)return stop(Status.INVALID);
     Index ix=index(p.body);
     if(!ix.complete())return stop(Status.INCOMPLETE); // no guessed pagination or all-camera opens
     List<Camera> staged=new ArrayList<>();int counter=1;
     for(Id id:ix.ids)staged.add(project(transport.requestDetail(detail(id,ix.ids,counter++)),authorizedScope,id));
     if(staged.size()!=ix.count)return stop(Status.INCOMPLETE);
     return new Result(Status.COMPLETE,staged);
   }catch(IllegalArgumentException ex){return stop(Status.INVALID);}
   catch(Exception ex){return stop(Status.FAILED);}
 }
}
