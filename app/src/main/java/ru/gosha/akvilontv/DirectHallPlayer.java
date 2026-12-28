package ru.gosha.akvilontv;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.graphics.Outline;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.TextureView;
import android.view.Surface;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.nio.ByteBuffer;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
final class DirectHallPlayer {
    interface Status{void status(String value);}
    interface Thumbnail{void ready(String id,String dataUrl);}
    private static final java.util.concurrent.ConcurrentHashMap<String,ReentrantLock> LOCKS=new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<String> QUARANTINED=java.util.Collections.synchronizedSet(new java.util.HashSet<String>()); // one native viewer socket sequence at a time
    private final Context context;private final FrameLayout root;private final Status status;private final Thumbnail thumb;private final Handler main=new Handler(Looper.getMainLooper());
    private Session current;
    DirectHallPlayer(Context c,FrameLayout r,Status s,Thumbnail t){context=c;root=r;status=s;thumb=t;}
    private final class Session {
        final AtomicBoolean stopped=new AtomicBoolean(false),producerDone=new AtomicBoolean(false),rendered=new AtomicBoolean(false),thumbSent=new AtomicBoolean(false);
        final AtomicInteger generation=new AtomicInteger(0);final CountDownLatch descriptor=new CountDownLatch(1),surfaceReady=new CountDownLatch(1),closed=new CountDownLatch(1);
        volatile boolean cleanClose=true;volatile long attemptStartMs,lastFrameMs,lastMetricMs,firstFrameMs;final AtomicInteger renderedFrames=new AtomicInteger(0);
        final ArrayBlockingQueue<AU> queue=new ArrayBlockingQueue<>(4);
        final String id;volatile boolean continuous,visible=true,recovery;volatile byte[] sps,pps;volatile Surface surface;volatile TextureView view;volatile boolean waitIdr=true;
        volatile AtomicBoolean attemptStop;volatile int attemptNumber;
        volatile long sessionStartMs=System.currentTimeMillis();volatile boolean holdingFrame,terminal,staleAnnounced; ImageView frozenView; Bitmap frame; long lastSnapshotMs;
        Session(String id,boolean repeat,boolean recovery){this.id=id;continuous=repeat;this.recovery=recovery;}
    }
    private static final class AU{final byte[] data;final long pts;final int generation;AU(byte[] d,long p,int g){data=d;pts=p;generation=g;}}
    void display(CleverProfile profile,String id,int x,int y,int width,int height,boolean continuous){display(profile,id,x,y,width,height,continuous,false);}
    void display(CleverProfile profile,String id,int x,int y,int width,int height,boolean continuous,boolean recovery){
        stop();if(profile==null||!CameraCatalog.contains(id)||width<32||height<32||x<0||y<0||x+width>root.getWidth()+2||y+height>root.getHeight()+2){status.status("error");return;}
        final Session s=new Session(id,continuous,recovery);current=s;status.status("preparing_direct");
        context.getSharedPreferences("direct_diagnostics_"+s.id.replace(':','_'),Context.MODE_PRIVATE).edit().clear().putLong("started_ms",System.currentTimeMillis()).putBoolean("rendered",false).apply();
        TextureView view=new TextureView(context);s.view=view;view.setAlpha(0f);view.setFocusable(false);
        if(!continuous){view.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),24f*context.getResources().getDisplayMetrics().density);}});view.setClipToOutline(true);}
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(width,height);lp.leftMargin=x;lp.topMargin=y;
        view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
            @Override public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){s.surface=new Surface(t);s.surfaceReady.countDown();}
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t){requestStop(s);s.surfaceReady.countDown();return true;}
            @Override public void onSurfaceTextureUpdated(SurfaceTexture t){}
        });
        root.addView(view,0,lp);
        ImageView frozen=new ImageView(context);s.frozenView=frozen;frozen.setScaleType(ImageView.ScaleType.FIT_XY);frozen.setFocusable(false);frozen.setVisibility(View.GONE);if(!continuous){frozen.setOutlineProvider(view.getOutlineProvider());frozen.setClipToOutline(true);}root.addView(frozen,1,new FrameLayout.LayoutParams(lp));
        main.postDelayed(()->checkStale(s),500);
        new Thread(()->produce(profile,s),"akvilon-direct-udp").start();
        new Thread(()->decode(s),"akvilon-avc-decoder").start();
    }
    private void produce(CleverProfile profile,Session s){
        ReentrantLock lock=LOCKS.computeIfAbsent(s.id,k->new ReentrantLock(true));boolean locked=false;try{
            locked=lock.tryLock(5,TimeUnit.SECONDS);if(context.getSharedPreferences("direct_guard",Context.MODE_PRIVATE).getBoolean("uncertain",false))DirectCameraClient.markUncertainSession();if(!locked||s.stopped.get()||(QUARANTINED.contains(s.id)||DirectCameraClient.hasUncertainSession())&&!(s.recovery&&DirectCameraClient.recoveryPermitted(s.id)))throw new IllegalStateException();
            int retries=0,attempts=0;DirectCameraClient.Result result;
            do{
                if(s.stopped.get())break;
                final long offset=System.nanoTime()/1000L;
                s.attemptStop=new AtomicBoolean(false);if(s.stopped.get()){s.attemptStop.set(true);break;}s.waitIdr=true;s.queue.clear();
                s.attemptStartMs=System.currentTimeMillis();s.attemptNumber=attempts+1;event(s,"attempt_start","",0,0,0);s.firstFrameMs=0;s.renderedFrames.set(0);
                context.getSharedPreferences("direct_diagnostics_"+s.id.replace(':','_'),Context.MODE_PRIVATE).edit()
                    .putInt("current_attempt",attempts+1).putLong("attempt_start_ms",s.attemptStartMs).putBoolean("attempt_in_progress",true)
                    .putBoolean("rendered",false).putInt("rendered_frames",0).apply();
                s.cleanClose=false;
                result=DirectCameraClient.run(profile,s.id,new DirectCameraClient.Callback(){
                    @Override public void onDescriptor(byte[] a,byte[] b){
                        if(s.stopped.get())return;s.sps=copyBounded(a,4096);s.pps=copyBounded(b,4096);s.rendered.set(false);s.generation.incrementAndGet();s.descriptor.countDown();event(s,"open_ack_descriptor","",Math.max(0,System.currentTimeMillis()-s.attemptStartMs),0,0);
                    }
                    @Override public void onAccessUnit(byte[] data,long pts,boolean idr){
                        if(s.stopped.get()||data==null||data.length==0||data.length>1024*1024)return;
                        if(s.waitIdr&&!idr)return;if(idr)s.waitIdr=false;
                        AU au=new AU(Arrays.copyOf(data,data.length),offset+pts,s.generation.get());
                        if(!s.queue.offer(au)){s.queue.clear();s.waitIdr=true;if(idr){s.queue.offer(au);s.waitIdr=false;}}
                    }
                    @Override public void onStatus(String code){if("opening".equals(code))event(s,"open_sent","",0,0,0);}
                },s.attemptStop);
                attempts++;event(s,"session_result",result.detail,result.elapsedMs,result.closeAckLatencyMs,result.openAck?(result.closeAck?2:1):0);s.cleanClose=!result.openSent||(result.closeAck&&result.localClosed);
                if(!s.cleanClose){event(s,"close_unknown",result.openAck?result.closeOutcome:result.detail,result.closeWaitMs,result.closeTotalDatagrams,result.closeControlDatagrams);QUARANTINED.add(s.id);context.getSharedPreferences("direct_guard",Context.MODE_PRIVATE).edit().putBoolean("uncertain",true).putString("uncertain_reason",result.openAck?"close":"open").putLong("uncertain_since_ms",System.currentTimeMillis()).apply();}
                else if(s.recovery&&result.openAck&&result.closeAck&&result.localClosed&&!DirectCameraClient.hasUncertainSession()){
                    QUARANTINED.remove(s.id);context.getSharedPreferences("direct_guard",Context.MODE_PRIVATE).edit().putBoolean("uncertain",false).remove("uncertain_reason").remove("uncertain_since_ms").apply();
                }
                context.getSharedPreferences("direct_diagnostics_"+s.id.replace(':','_'),Context.MODE_PRIVATE).edit()
                    .putBoolean("open_ack",result.openAck).putBoolean("descriptor",result.matchedDescriptor).putInt("packets",result.packets)
                    .putInt("units",result.units).putInt("idr_units",result.idrUnits).putInt("predictive_units",result.predictiveUnits)
                    .putBoolean("close_ack",result.closeAck).putBoolean("local_closed",result.localClosed)
                    .putLong("elapsed_ms",result.elapsedMs).putString("result_code",result.status).putString("result_detail",result.detail).putInt("attempts",attempts).putInt("keepalive_sent",result.keepaliveSent).putInt("close_rtp_ignored",result.closeRtpIgnored)
                    .putInt("close_async_ignored",result.closeAsyncIgnored).putInt("close_invalid_ignored",result.closeInvalidIgnored)
                    .putInt("close_unbound_ack",result.closeUnboundAck).putBoolean("close_attempted",result.closeAttempted)
                    .putLong("first_au_ms",result.firstAuMs).putLong("close_wait_ms",result.closeWaitMs).putLong("close_ack_latency_ms",result.closeAckLatencyMs).putString("close_outcome",result.closeOutcome)
                    .putInt("close_total_datagrams",result.closeTotalDatagrams).putInt("close_control_datagrams",result.closeControlDatagrams)
                    .putInt("close_media_datagrams",result.closeMediaDatagrams).putInt("close_foreign_datagrams",result.closeForeignDatagrams)
                    .putInt("close_timeout_polls",result.closeTimeoutPolls).putInt("close_control_valid",result.closeControlValid)
                    .putInt("close_media_invalid",result.closeMediaInvalid).putInt("close_open_ack_duplicates",result.closeOpenAckDuplicates)
                    .putInt("close_async_descriptors",result.closeAsyncDescriptors).putInt("close_async_events",result.closeAsyncEvents)
                    .putInt("close_ack_bad_seq",result.closeAckBadSeq).putInt("close_ack_bad_state",result.closeAckBadState).putInt("close_ack_bad_both",result.closeAckBadBoth)
                    .putInt("close_ack_shape_rejected",result.closeAckShapeRejected).putInt("close_descriptor_rejected",result.closeDescriptorRejected)
                    .putInt("close_control_other",result.closeControlOther).putInt("close_control_bad_size",result.closeControlBadSize)
                    .putInt("close_control_bad_magic",result.closeControlBadMagic).putInt("close_control_bad_checksum",result.closeControlBadChecksum)
                    .putInt("close_control_bad_identity",result.closeControlBadIdentity).putInt("close_provider_error",result.closeProviderError)
                    .putInt("close_control_other_error",result.closeControlOtherError)
                    .putInt("rendered_frames",s.renderedFrames.get()).putLong("media_window_ms",result.mediaWindowMs)
                    .putBoolean("attempt_in_progress",false).apply();
                if(s.stopped.get())break;
                if(!s.cleanClose){s.terminal=true;post(s,"close_unknown");break;}
                if(s.terminal){post(s,"offline");break;}
                if(s.recovery||!s.continuous){s.terminal=true;post(s,"direct_finished");break;}
                if(!DirectCameraClient.canReconnect(result)){s.terminal=true;post(s,"offline");break;}
                if(s.renderedFrames.get()>0)retries=0;else retries++;
                if(!StreamPresentation.mayRetry(retries,gap(s),offlineLimit())){s.terminal=true;post(s,"offline");break;}
                long delay=DirectCameraClient.reconnectDelayMs(result);if(delay<0)break;delay=StreamPresentation.backoff(retries,delay);
                post(s,"reconnect");
                event(s,"reconnect",result.detail,delay,retries,gap(s));long until=android.os.SystemClock.elapsedRealtime()+delay;
                while(!s.stopped.get()&&android.os.SystemClock.elapsedRealtime()<until){if(StreamPresentation.offline(gap(s),offlineLimit())){s.terminal=true;post(s,"offline");break;}Thread.sleep(100);}
                if(s.terminal)break;
            }while(!s.stopped.get());
        }catch(Exception e){if(!s.stopped.get()){s.terminal=true;post(s,"error");}}
        finally{s.producerDone.set(true);s.descriptor.countDown();if(locked)lock.unlock();s.closed.countDown();}
    }
    private static byte[] copyBounded(byte[] b,int max){if(b==null||b.length<1||b.length>max)throw new IllegalArgumentException();return Arrays.copyOf(b,b.length);}
    private static byte[] annexB(byte[] nal){
        if(nal.length>=4&&nal[0]==0&&nal[1]==0&&(nal[2]==1||nal[2]==0&&nal[3]==1))return nal;
        byte[] out=new byte[nal.length+4];out[3]=1;System.arraycopy(nal,0,out,4,nal.length);return out;
    }
    private void event(Session s,String name,String reason,long a,long b,long c){StreamEventLog.append(context,s.id,s.attemptNumber,name,reason,a,b,c);}
    private long gap(Session s){return Math.max(0,System.currentTimeMillis()-(s.lastFrameMs>0?s.lastFrameMs:s.sessionStartMs));}
    private long offlineLimit(){return context.getSharedPreferences("call_settings",Context.MODE_PRIVATE).getLong("offline_budget_ms",StreamPresentation.DEFAULT_OFFLINE_MS);}
    private void snapshot(Session s){if(s.view==null||!s.view.isAvailable()||!s.rendered.get())return;try{int w=Math.max(1,Math.min(640,s.view.getWidth())),h=Math.max(1,Math.min(480,s.view.getHeight()*w/Math.max(1,s.view.getWidth())));Bitmap b=s.view.getBitmap(w,h);if(b==null)return;Bitmap old=s.frame;s.frame=b;s.lastSnapshotMs=System.currentTimeMillis();if(s.holdingFrame&&s.frozenView!=null)s.frozenView.setImageBitmap(b);if(old!=null&&old!=b&&!s.holdingFrame)old.recycle();}catch(Exception ignored){}}
    private void hold(Session s,String code){if(current!=s||s.stopped.get())return;if(!s.holdingFrame&&s.rendered.get())snapshot(s);s.holdingFrame=s.frame!=null;if(s.holdingFrame&&s.frozenView!=null){s.frozenView.setImageBitmap(s.frame);s.frozenView.setVisibility(s.visible?View.VISIBLE:View.GONE);}status.status(StreamPresentation.retainedStatus(code,s.holdingFrame));}
    private void checkStale(Session s){if(current!=s||s.stopped.get())return;long g=gap(s);if(s.continuous&&!s.terminal&&StreamPresentation.stale(g)&&s.lastFrameMs>0&&!s.staleAnnounced){s.staleAnnounced=true;event(s,"stale","frame_gap",g,0,0);hold(s,"reconnect");}if(s.continuous&&!s.terminal&&StreamPresentation.offline(g,offlineLimit())){s.terminal=true;event(s,"offline","no_frame_budget",g,0,0);AtomicBoolean flag=s.attemptStop;if(flag!=null)flag.set(true);hold(s,"offline");}if(!s.terminal)main.postDelayed(()->checkStale(s),500);}
    private void post(Session s,String code){main.post(()->{if(current==s&&!s.stopped.get()){if("offline".equals(code))event(s,"offline","terminal",gap(s),0,0);if(s.continuous)hold(s,code);else status.status(code);}});}
    private MediaCodec newDecoder(Session s,int gen)throws Exception{
        int[] dim=SpsDimensions.parse(s.sps);
        MediaFormat f=MediaFormat.createVideoFormat("video/avc",dim[0],dim[1]);f.setByteBuffer("csd-0",ByteBuffer.wrap(annexB(s.sps)));f.setByteBuffer("csd-1",ByteBuffer.wrap(annexB(s.pps)));f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,1024*1024);
        MediaCodec codec=MediaCodec.createDecoderByType("video/avc");try{
            codec.configure(f,s.surface,null,0);
            codec.setOnFrameRenderedListener((m,pts,nano)->{
                if(current==s&&!s.stopped.get()&&s.generation.get()==gen){
                    long now=System.currentTimeMillis(),prior=s.lastFrameMs;s.lastFrameMs=now;s.staleAnnounced=false;int frames=s.renderedFrames.incrementAndGet();
                    boolean resumed=s.holdingFrame;boolean first=s.rendered.compareAndSet(false,true);
                    if(resumed){s.holdingFrame=false;if(s.frozenView!=null){s.frozenView.setVisibility(View.GONE);s.frozenView.setImageDrawable(null);}status.status("playing_direct");}
                    if(first||now-s.lastSnapshotMs>=1000)snapshot(s);
                    if(first){event(s,"first_render","",Math.max(0,now-s.attemptStartMs),dim[0],dim[1]);s.firstFrameMs=now;s.view.setAlpha(s.visible?1f:0f);context.getSharedPreferences("direct_diagnostics_"+s.id.replace(':','_'),Context.MODE_PRIVATE).edit()
                        .putBoolean("rendered",true).putInt("width",dim[0]).putInt("height",dim[1])
                        .putLong("first_frame_ms",now).putLong("first_render_delay_ms",Math.max(0,now-s.attemptStartMs))
                        .putLong("gap_from_previous_frame_ms",prior>0?Math.max(0,now-prior):0).apply();
                        status.status("playing_direct");status.status("direct_dimensions_"+dim[0]+"x"+dim[1]);
                        if(s.thumbSent.compareAndSet(false,true)&&thumb!=null)main.postDelayed(()->captureThumb(s),150);
                    }
                    if(first||now-s.lastMetricMs>=1000){s.lastMetricMs=now;context.getSharedPreferences("direct_diagnostics_"+s.id.replace(':','_'),Context.MODE_PRIVATE).edit().putLong("last_frame_ms",now).putInt("rendered_frames",frames).apply();}
                }
            },main);codec.start();return codec;
        }catch(Exception e){try{codec.release();}catch(Exception ignored){}throw e;}
    }
    private void captureThumb(Session s){
        // Tiny equivalent of the currently viewed frame, local ephemeral RAM only. No files/network.
        if(current!=s||s.stopped.get()||s.view==null)return;
        try{Bitmap b=s.view.getBitmap(160,90);if(b==null)return;ByteArrayOutputStream out=new ByteArrayOutputStream();b.compress(Bitmap.CompressFormat.JPEG,55,out);b.recycle();if(out.size()<32768)thumb.ready(s.id,"data:image/jpeg;base64,"+android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP));}catch(Exception ignored){}
    }
    private void decode(Session s){
        MediaCodec codec=null;int configured=0;
        try{
            if(!s.descriptor.await(12,TimeUnit.SECONDS)||!s.surfaceReady.await(4,TimeUnit.SECONDS)||s.stopped.get()||s.sps==null||s.pps==null||s.surface==null)throw new IllegalStateException();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();AU pending=null;
            while(!s.stopped.get()&&(!s.producerDone.get()||!s.queue.isEmpty()||pending!=null)){
                int gen=s.generation.get();if(gen!=configured){if(codec!=null)codec.release();codec=null;pending=null;if(gen>0){codec=newDecoder(s,gen);configured=gen;}}
                if(codec==null){Thread.sleep(20);continue;}
                if(pending==null)pending=s.queue.poll(20,TimeUnit.MILLISECONDS);
                if(pending!=null){if(pending.generation!=configured){pending=null;continue;}
                    int i=codec.dequeueInputBuffer(2000);if(i>=0){ByteBuffer b=codec.getInputBuffer(i);if(b==null||b.capacity()<pending.data.length)throw new IllegalStateException();b.clear();b.put(pending.data);codec.queueInputBuffer(i,0,pending.data.length,pending.pts,0);pending=null;}}
                for(int j=0;j<8;j++){int o=codec.dequeueOutputBuffer(info,0);if(o>=0)codec.releaseOutputBuffer(o,true);else if(o==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED)continue;else break;}
            }if(!s.stopped.get()&&!s.terminal)post(s,"error");
        }catch(Exception e){if(!s.stopped.get()&&!s.terminal){s.terminal=true;post(s,"error");}AtomicBoolean flag=s.attemptStop;if(flag!=null)flag.set(true);}
        finally{if(codec!=null)try{codec.release();}catch(Exception ignored){}s.queue.clear();Surface surface=s.surface;s.surface=null;if(surface!=null)try{surface.release();}catch(Exception ignored){}}
    }
    private void requestStop(Session s){s.stopped.set(true);AtomicBoolean flag=s.attemptStop;if(flag!=null)flag.set(true);}
    void layout(int x,int y,int w,int h){
        Session s=current;if(s==null||s.view==null)return;
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(w,h);lp.leftMargin=x;lp.topMargin=y;s.view.setLayoutParams(lp);if(s.frozenView!=null)s.frozenView.setLayoutParams(new FrameLayout.LayoutParams(lp));
    }
    void visible(boolean yes){Session s=current;if(s==null||s.view==null)return;s.visible=yes;s.view.setAlpha(yes&&s.rendered.get()?1f:0f);if(s.frozenView!=null)s.frozenView.setVisibility(yes&&s.holdingFrame?View.VISIBLE:View.GONE);}
    boolean finished(){Session s=current;return s!=null&&s.producerDone.get()&&s.cleanClose;}
    void extend(){Session s=current;if(s!=null)s.continuous=true;}
    void stopAndThen(java.util.function.Consumer<Boolean> after){
        Session s=current;current=null;if(s==null){if(after!=null)after.accept(!DirectCameraClient.hasUncertainSession());return;}
        requestStop(s);s.surfaceReady.countDown();s.descriptor.countDown();s.queue.clear();if(s.view!=null)root.removeView(s.view);if(s.frozenView!=null){s.frozenView.setImageDrawable(null);root.removeView(s.frozenView);}if(s.frame!=null){s.frame.recycle();s.frame=null;}
        if(after!=null)new Thread(()->{
            boolean clean=false;try{clean=s.closed.await(10,TimeUnit.SECONDS)&&s.cleanClose&&!DirectCameraClient.hasUncertainSession();}catch(InterruptedException ignored){}
            final boolean result=clean;main.post(()->after.accept(result));
        },"wait-exact-camera-close").start();
    }
    void stop(){stopAndThen(null);}
}
