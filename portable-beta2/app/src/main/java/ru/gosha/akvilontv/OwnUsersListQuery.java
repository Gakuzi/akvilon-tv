package ru.gosha.akvilontv;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
/** Manual owner list only; strict same socket; never mutates, registers or retries. */
final class OwnUsersListQuery {
 static final int CHANNEL=0x00090401;
 static final long TOTAL_MS=40000, RESPONSE_MS=6000;
 private static final String LEASE="__own_users_list__";
 static final class Result {
  String status="not_started";
  int declaredTotal=-1,pageCount=-1,requests,detailRequests,verifiedRows,foreign,otherChannel,invalidShape,securityRejected,timeouts;
  boolean countAuthenticated,countBound,completePage,complete,localClosed;
  long elapsedMs;
  final List<OwnUsersProjectionQuery.Row> rows=new ArrayList<>();
  @Override public String toString(){return "OwnUsersListResult["+status+",verifiedRows="+verifiedRows+"]";}
 }
 static Result run(CleverProfile source,AtomicBoolean stop){
  Result r=new Result();DirectCameraClient.Profile p=null;byte[] pw=null;boolean lease=false;
  try{
   if(source==null||stop==null||stop.get()){r.status="cancelled";return r;}
   if(DirectCameraClient.hasUncertainSession()||DirectCameraClient.activeProductionSessions()!=0){r.status="competing_or_uncertain_session";return r;}
   lease=DirectCameraClient.acquireCamera(LEASE,stop);
   if(!lease){r.status="competing_or_uncertain_session";return r;}
   pw=source.pass.getBytes(StandardCharsets.US_ASCII);
   for(int i=0;i<source.pass.length();i++)DirectCameraClient.need(source.pass.charAt(i)>=32&&source.pass.charAt(i)<=126,"profile_invalid");
   p=new DirectCameraClient.Profile(source.host,source.port,source.device,source.server,pw,false);
   return query(p,stop,false,TOTAL_MS,RESPONSE_MS);
  }catch(Exception e){r.status="profile_invalid";return r;}
  finally{if(pw!=null)Arrays.fill(pw,(byte)0);if(p!=null)p.destroy();if(lease)DirectCameraClient.releaseCamera(LEASE);}
 }
 static Result runFixture(DirectCameraClient.Profile p,AtomicBoolean stop,long totalMs,long responseMs){return query(p,stop,true,totalMs,responseMs);}
 private static DirectCameraClient.Decoded await(DatagramSocket s,DirectCameraClient.Profile p,AtomicBoolean stop,Result r,long end)throws Exception{
  byte[] buffer=new byte[65535];
  try{
   for(int i=0;i<32&&System.nanoTime()<end&&!stop.get();i++){
    long left=end-System.nanoTime();if(left<=0)break;
    s.setSoTimeout((int)Math.max(1,Math.min(250,(left+999999)/1000000)));
    DatagramPacket d=new DatagramPacket(buffer,buffer.length);
    try{s.receive(d);}catch(SocketTimeoutException e){r.timeouts++;continue;}
    InetSocketAddress peer=new InetSocketAddress(d.getAddress(),d.getPort());
    if(!p.peer.equals(peer)){r.foreign++;continue;}
    byte[] raw=Arrays.copyOf(buffer,d.getLength());DirectCameraClient.Decoded dec;
    try{dec=DirectCameraClient.reverse(p,raw,peer);}
    catch(Exception e){r.securityRejected++;r.status="security_rejected";return null;}
    finally{Arrays.fill(raw,(byte)0);}
    if(dec.ch!=CHANNEL){r.otherChannel++;Arrays.fill(dec.p,(byte)0);continue;}
    if(dec.cmd!=1||dec.flag!=2){r.invalidShape++;Arrays.fill(dec.p,(byte)0);r.status="response_shape_unverified";return null;}
    return dec;
   }
   r.status=stop.get()?"cancelled":"response_timeout";return null;
  }finally{Arrays.fill(buffer,(byte)0);}
 }
 private static void send(DatagramSocket s,DirectCameraClient.Profile p,byte[] q,Result r,boolean detail)throws Exception{
  try{s.send(new DatagramPacket(q,q.length,p.peer));r.requests++;if(detail)r.detailRequests++;}
  finally{Arrays.fill(q,(byte)0);}
 }
 private static long deadline(long totalEnd,long responseMs){return Math.min(totalEnd,System.nanoTime()+responseMs*1000000L);}
 private static Result query(DirectCameraClient.Profile p,AtomicBoolean stop,boolean fixture,long totalMs,long responseMs){
  Result r=new Result();DatagramSocket s=null;long start=System.nanoTime();
  try{
   DirectCameraClient.need(p!=null&&stop!=null&&totalMs>=1000&&totalMs<=TOTAL_MS&&responseMs>=1000&&responseMs<=RESPONSE_MS&&(fixture||totalMs==TOTAL_MS&&responseMs==RESPONSE_MS),"scope");
   DirectCameraClient.need(fixture?p.peer.getAddress().isLoopbackAddress():DirectCameraClient.isGlobal(p.peer.getAddress().getAddress()),"scope");
   if(stop.get()){r.status="cancelled";return r;}
   long totalEnd=start+totalMs*1000000L;
   s=new DatagramSocket(null);s.bind(new InetSocketAddress(fixture?InetAddress.getByAddress(new byte[]{127,0,0,1}):null,0));
   send(s,p,OwnUsersCountQuery.request(p),r,false);
   DirectCameraClient.Decoded dec=await(s,p,stop,r,deadline(totalEnd,responseMs));if(dec==null)return r;
   OwnUsersProjectionQuery.Catalogue catalog;
   try{
    r.countAuthenticated=true;OwnUsersCountQuery.Count count;
    try{count=OwnUsersCountQuery.countCandidate(dec.p);}catch(Exception e){r.status="count_shape_unverified";return r;}
    if(dec.seq!=OwnUsersCountQuery.REQUEST_SEQ){r.status="signed_count_candidate_unbound";return r;}
    r.countBound=true;r.declaredTotal=count.total;r.pageCount=count.rows;r.completePage=count.rows==count.total;
    if(!r.completePage){r.status="catalogue_partial_no_details";return r;}
    if(count.total>OwnUsersProjectionQuery.MAX_DETAIL){r.status="catalogue_over_detail_limit";return r;}
    try{catalog=OwnUsersProjectionQuery.catalogue(dec,OwnUsersCountQuery.REQUEST_SEQ);}catch(Exception e){r.status="catalogue_object_unverified";return r;}
   }finally{Arrays.fill(dec.p,(byte)0);}
   for(int i=0;i<catalog.count();i++){
    if(stop.get()||System.nanoTime()>=totalEnd){r.status=stop.get()?"cancelled":"list_deadline";return r;}
    send(s,p,OwnUsersProjectionQuery.detailRequest(p,catalog,i),r,true);
    DirectCameraClient.Decoded item=await(s,p,stop,r,deadline(totalEnd,responseMs));if(item==null)return r;
    try{r.rows.add(OwnUsersProjectionQuery.detail(item,catalog,i));r.verifiedRows++;}
    catch(Exception e){r.status="detail_unverified";return r;}
    finally{Arrays.fill(item.p,(byte)0);}
   }
   r.complete=true;r.status="verified_owner_list";return r;
  }catch(Exception e){r.status="io_or_scope_failed";}
  finally{if(s!=null){s.close();r.localClosed=true;}r.elapsedMs=(System.nanoTime()-start)/1000000L;}
  return r;
 }
}
