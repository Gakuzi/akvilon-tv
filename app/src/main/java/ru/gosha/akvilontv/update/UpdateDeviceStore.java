package ru.gosha.akvilontv.update;
import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
/** Scoped encrypted device delivery credentials; no user input, raw GitHub token or secret logs. */
final class UpdateDeviceStore {
 static final String ORIGIN=ru.gosha.akvilontv.BuildConfig.RELEASE_FEED_ORIGIN;
 static boolean originConfigured(){return ORIGIN!=null&&ORIGIN.matches("https://[a-z][a-z0-9-]*(\\.[a-z0-9][a-z0-9-]*)+");}
 private static final String ALIAS="akvilon.update.enrollment.v2";
 private final String appPackage;private final SharedPreferences prefs;
 UpdateDeviceStore(Context c){Context a=c.getApplicationContext();appPackage=a.getPackageName();prefs=a.getSharedPreferences("private_update_enrollment",Context.MODE_PRIVATE);}
 static String channel(UpdateController.Channel c){return c.name().toLowerCase(java.util.Locale.ROOT);}
 private static String cred(String value){if(value==null||!value.matches("[A-Za-z0-9._~-]{32,512}"))throw new SecurityException("invalid scoped credential");return value;}
 private byte[] aad(String ch){return (ALIAS+"\n"+appPackage+"\n"+ORIGIN+"\n"+ch).getBytes(StandardCharsets.US_ASCII);}
 private SecretKey key(boolean create)throws Exception{KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(!ks.containsAlias(ALIAS)){if(!create)throw new SecurityException("credential unavailable");KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());return g.generateKey();}return (SecretKey)ks.getKey(ALIAS,null);}
 synchronized boolean configured(UpdateController.Channel ch){String p=channel(ch);return prefs.contains(p+"_iv")&&prefs.contains(p+"_encrypted");}
 synchronized void save(UpdateController.Channel ch,String credential,String id)throws Exception{String p=channel(ch);if(id==null||!id.matches("[a-f0-9]{32}"))throw new SecurityException("invalid device identifier");Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));c.updateAAD(aad(p));byte[] ciphertext=c.doFinal((cred(credential)+"\n"+id).getBytes(StandardCharsets.US_ASCII));if(!prefs.edit().putString(p+"_iv",Base64.encodeToString(c.getIV(),Base64.NO_WRAP)).putString(p+"_encrypted",Base64.encodeToString(ciphertext,Base64.NO_WRAP)).commit())throw new java.io.IOException("credential not stored");}
 synchronized String read(UpdateController.Channel ch)throws Exception{String p=channel(ch);String enc=prefs.getString(p+"_encrypted",null),iv=prefs.getString(p+"_iv",null);if(enc==null||iv==null)return null;Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));c.updateAAD(aad(p));String[] lines=new String(c.doFinal(Base64.decode(enc,Base64.NO_WRAP)),StandardCharsets.US_ASCII).split("\n",-1);if(lines.length!=2||!lines[1].matches("[a-f0-9]{32}"))throw new SecurityException("invalid stored device");return cred(lines[0]);}
 synchronized void clear(UpdateController.Channel ch)throws Exception{String p=channel(ch);if(!prefs.edit().remove(p+"_iv").remove(p+"_encrypted").commit())throw new java.io.IOException("credential not cleared");if(!configured(UpdateController.Channel.STABLE)&&!configured(UpdateController.Channel.BETA)&&!configured(UpdateController.Channel.DEV)){KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(ALIAS);}}
}
