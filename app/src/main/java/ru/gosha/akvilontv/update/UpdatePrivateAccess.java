package ru.gosha.akvilontv.update;
import android.content.Context;
import ru.gosha.update.*;
import java.io.IOException;
import java.util.EnumMap;
/** Fixed-origin scoped channel access; pairing starts only on a user press. */
@android.annotation.TargetApi(28)
final class UpdatePrivateAccess implements UpdateController.PrivateAccess {
 private final String appPackage;private final UpdateDeviceStore store;
 private final EnumMap<UpdateController.Channel,AuthorizedFeed> feeds=new EnumMap<>(UpdateController.Channel.class);
 private volatile UpdateController.Channel pendingChannel;private volatile PairingClient client;private volatile PairingClient.Pending pending;private volatile long nextPoll;private final java.util.concurrent.atomic.AtomicLong epoch=new java.util.concurrent.atomic.AtomicLong();
 UpdatePrivateAccess(Context c){appPackage=c.getApplicationContext().getPackageName();store=new UpdateDeviceStore(c);}
 boolean available(){return UpdateDeviceStore.originConfigured();}
 public synchronized AuthorizedFeed forChannel(UpdateController.Channel ch){if(!available()||!store.configured(ch))return null;AuthorizedFeed feed=feeds.get(ch);if(feed==null){String channel=UpdateDeviceStore.channel(ch);DeviceGrantProvider grant=new DeviceGrantProvider(UpdateDeviceStore.ORIGIN,appPackage,channel,()->{try{return store.read(ch);}catch(Exception e){throw new IOException("device credential unavailable");}});feed=new AuthorizedFeed(UpdateDeviceStore.ORIGIN,"Gakuzi/akvilon-tv",appPackage,channel,grant);feeds.put(ch,feed);}return feed;}
 boolean pending(UpdateController.Channel ch){return pending!=null&&pendingChannel==ch;}
 boolean due(UpdateController.Channel ch){return pending(ch)&&android.os.SystemClock.elapsedRealtime()>=nextPoll;}
 String start(UpdateController.Channel ch)throws Exception{if(!available())throw new SecurityException("private feed not provisioned");cancel();long current=epoch.get();AndroidPairingKey key=AndroidPairingKey.loadOrCreate(appPackage,UpdateDeviceStore.channel(ch));PairingClient c=new PairingClient(UpdateDeviceStore.ORIGIN,appPackage,UpdateDeviceStore.channel(ch),key.publicKey(),key);PairingClient.Pending request=c.start(true);if(epoch.get()!=current)return "pair_cancelled";client=c;pending=request;pendingChannel=ch;nextPoll=android.os.SystemClock.elapsedRealtime()+21000;return "pair_pending";}
 String poll(UpdateController.Channel ch)throws Exception{PairingClient c=client;PairingClient.Pending p=pending;long current=epoch.get();if(c==null||p==null||!pending(ch)||!due(ch))return "pair_pending";nextPoll=android.os.SystemClock.elapsedRealtime()+22000;PairingClient.PollResult r=c.poll(p);if(epoch.get()!=current)return "pair_cancelled";if(r.state==PairingClient.State.PENDING)return "pair_pending";store.save(ch,r.enrolled.credential,r.enrolled.deviceId);synchronized(this){feeds.remove(ch);}cancel();return "pair_ready";}
 void cancel(){epoch.incrementAndGet();pendingChannel=null;pending=null;client=null;nextPoll=0;}
 synchronized void disconnect(UpdateController.Channel ch)throws Exception{cancel();store.clear(ch);feeds.remove(ch);}
}
