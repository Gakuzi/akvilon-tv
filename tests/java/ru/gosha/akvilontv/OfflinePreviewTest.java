package ru.gosha.akvilontv;
import java.util.concurrent.atomic.AtomicBoolean;
public final class OfflinePreviewTest {
 public static void main(String[] args)throws Exception{
    CleverProfile profile=CleverProfile.parse("CLEVERB;HOST=192.0.2.1;PORT=1234;DEVICE_ID=99:1;SERVER_ID=99:2;PASS=SYNTHETIC_ONLY");
    DirectCameraClient.Callback cb=new DirectCameraClient.Callback(){public void onDescriptor(byte[] s,byte[] p){throw new AssertionError();}public void onAccessUnit(byte[] a,long u,boolean i){throw new AssertionError();}public void onStatus(String c){}};
    DirectCameraClient.Result live=DirectCameraClient.run(profile,CameraCatalog.HALL,cb,new AtomicBoolean());
    if(live.openSent||!"live_provider_disabled".equals(live.detail))throw new AssertionError("production route not gated");
    DirectCameraClient.Profile fixture=new DirectCameraClient.Profile("127.0.0.1",12345,"99:1","99:2","synthetic-only".getBytes(java.nio.charset.StandardCharsets.US_ASCII),true,CameraCatalog.HALL);
    try{DirectCameraClient.Result internal=DirectCameraClient.runInternal(fixture,cb,new AtomicBoolean(),false,0L);if(internal.openSent||!"live_provider_disabled".equals(internal.detail))throw new AssertionError("internal production route not gated");}finally{fixture.destroy();}
    if(CameraCatalog.rows().length!=4)throw new AssertionError("fixture catalogue");System.out.println("OFFLINE_PREVIEW_NO_PROVIDER_NETWORK_PASS");
 }
}
