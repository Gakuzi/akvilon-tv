package ru.gosha.akvilontv;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
/** Local stills only, one encrypted file per assigned camera. No upload or raw stream. */
final class ThumbnailCache {
    static final long TTL=24L*60*60*1000;
    static final int LIMIT=32768;
    private static final String PREFIX="data:image/jpeg;base64,";
    private static final String ALIAS="akvilon_thumb_aes_gcm_v1";
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    static final class Entry{final String id,data;final long at;Entry(String i,String d,long t){id=i;data=d;at=t;}}
    static String scope(Context c){return c.getSharedPreferences("secure_connection",Context.MODE_PRIVATE).getString("cache_scope","legacy");}
    static boolean profileExists(Context c){return c.getSharedPreferences("secure_connection",Context.MODE_PRIVATE).contains("encrypted");}
    private static File folder(Context c){return new File(c.getFilesDir(),"encrypted_thumbs_v1");}
    private static File file(Context c,String id){return new File(folder(c),id.replace(':','_')+".bin");}
    private static SecretKey key()throws Exception{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());return g.generateKey();}
    private static byte[] aad(String scope,String id,long at){return ("akvilon-thumbnail-v1:"+scope+":"+id+":"+at).getBytes(StandardCharsets.UTF_8);}
    static void put(Context context,String id,String data,long at){if(!CameraCatalog.contains(id)||data==null||!data.startsWith(PREFIX)||data.length()>48000||!profileExists(context))return;Context c=context.getApplicationContext();String sc=scope(c);IO.execute(()->putNow(c,id,data,at,sc));}
    private static synchronized boolean putNow(Context c,String id,String data,long at,String sc){if(!profileExists(c)||!sc.equals(scope(c)))return false;byte[] raw=null;FileOutputStream out=null;AtomicFile target=new AtomicFile(file(c,id));try{raw=Base64.decode(data.substring(PREFIX.length()),Base64.DEFAULT);if(raw.length<4||raw.length>LIMIT||raw[0]!=(byte)0xff||raw[1]!=(byte)0xd8)return false;if(!folder(c).exists()&&!folder(c).mkdirs())return false;Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());cipher.updateAAD(aad(sc,id,at));byte[] encrypted=cipher.doFinal(raw);out=target.startWrite();DataOutputStream d=new DataOutputStream(out);d.writeLong(at);d.write(cipher.getIV());d.write(encrypted);d.flush();target.finishWrite(out);out=null;return true;}catch(Exception ignored){if(out!=null)target.failWrite(out);return false;}finally{if(raw!=null)Arrays.fill(raw,(byte)0);}}
    static boolean putVerified(Context c,String id,String data,long at){if(!CameraCatalog.contains(id)||data==null||!data.startsWith(PREFIX)||data.length()>48000||!profileExists(c))return false;return putNow(c.getApplicationContext(),id,data,at,scope(c));}
    static void load(Context context,java.util.function.Consumer<List<Entry>> consumer){Context c=context.getApplicationContext();String sc=scope(c);IO.execute(()->{List<Entry> entries=read(c,sc);new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{if(profileExists(c)&&sc.equals(scope(c)))consumer.accept(entries);});});}
    private static synchronized List<Entry> read(Context c,String sc){List<Entry> result=new ArrayList<>();if(!profileExists(c)||!sc.equals(scope(c)))return result;long now=System.currentTimeMillis();for(String[] row:CameraCatalog.rows()){String id=row[0];File f=file(c,id);if(!f.isFile())continue;byte[] raw=null;try{long size=f.length();if(size<40||size>LIMIT+40)throw new IOException();try(DataInputStream in=new DataInputStream(new AtomicFile(f).openRead())){long at=in.readLong();if(at>now+60000||now-at>TTL)throw new IOException();byte[] iv=new byte[12];in.readFully(iv);byte[] encrypted=new byte[(int)size-20];in.readFully(encrypted);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,iv));cipher.updateAAD(aad(sc,id,at));raw=cipher.doFinal(encrypted);if(raw.length>LIMIT||raw.length<4||raw[0]!=(byte)0xff||raw[1]!=(byte)0xd8)throw new IOException();result.add(new Entry(id,PREFIX+Base64.encodeToString(raw,Base64.NO_WRAP),at));}}catch(Exception ignored){new AtomicFile(f).delete();}finally{if(raw!=null)Arrays.fill(raw,(byte)0);}}return result;}
    static synchronized void clear(Context c){File[] files=folder(c).listFiles();if(files!=null)for(File f:files)if(f.isFile())f.delete();}
}
