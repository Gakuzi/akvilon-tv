package ru.gosha.akvilontv;
import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
final class ProfileStore {
    private static final String ALIAS="akvilon_profile_aes_gcm_v1";
    private static final byte[] AAD="akvilon-local-profile-v1".getBytes(StandardCharsets.UTF_8);
    private final SharedPreferences prefs;
    private final String slot;private final Context context;
    static boolean validSlot(String slot){return "base".equals(slot)||"camera1".equals(slot)||"camera2".equals(slot)||"camera3".equals(slot)||"camera4".equals(slot);}
        static int baseDuplicateSlot(Context c){CleverProfile base=primary(c);if(base==null)return 0;for(int i=1;i<=4;i++){CleverProfile other=loadSlot(c,"camera"+i);if(other!=null&&other.device.equals(base.device))return i;}return 0;}
    static boolean baseHandoffAllowed(Context c){SharedPreferences base=guardFor(c,"base");if(base.getBoolean("uncertain",false)||base.getBoolean("pending",false))return false;return baseAliasAvailable(c);}
    static boolean baseAliasAvailable(Context c){int i=baseDuplicateSlot(c);return i==0||(!guardFor(c,"camera"+i).getBoolean("uncertain",false)&&!guardFor(c,"camera"+i).getBoolean("pending",false));}
    static SharedPreferences guard(Context context){return guardFor(context,"base");}
    static CleverProfile primary(Context context){return loadSlot(context,"base");}
    static SharedPreferences guardFor(Context context,String slot){if(!validSlot(slot))throw new IllegalArgumentException();return context.getSharedPreferences("base".equals(slot)?"direct_guard":"direct_guard_"+slot,Context.MODE_PRIVATE);}
    static SharedPreferences cameraDiag(Context context,String id){return context.getSharedPreferences("direct_diagnostics_"+id.replace(':','_'),Context.MODE_PRIVATE);}
    static String activeLabel(Context context){return "Основное подключение";}
    static String label(String slot){return "base".equals(slot)?"Основное подключение":"Камера "+slot.substring(6);}
    static CleverProfile loadSlot(Context context,String slot){return validSlot(slot)?new ProfileStore(context,slot).load():null;}
    static boolean hasSlot(Context context,String slot){return validSlot(slot)&&new ProfileStore(context,slot).hasProfile();}
    static boolean distinctSlot(Context context,String slot,CleverProfile profile){if(!validSlot(slot)||profile==null)return false;for(String other:new String[]{"base","camera1","camera2","camera3","camera4"}){if(other.equals(slot))continue;CleverProfile old=loadSlot(context,other);if(old!=null&&old.device.equals(profile.device))return false;}return true;}
    static boolean saveConfirmed(Context context,String slot,CleverProfile profile){
        if(!distinctSlot(context,slot,profile)||DirectCameraClient.activeProductionSessions()!=0)return false;
        SharedPreferences g=guardFor(context,slot);if(g.getBoolean("uncertain",false)||g.getBoolean("pending",false))return false;
        ProfileStore target=new ProfileStore(context,slot);CleverProfile old=target.load();
        if(old!=null&&!old.device.equals(profile.device))return false;
        return target.save(profile);
    }
    ProfileStore(Context context){this(context,"base");}
    private ProfileStore(Context context,String slot){this.context=context.getApplicationContext();this.slot=slot;prefs=context.getSharedPreferences("base".equals(slot)?"secure_connection":"secure_connection_"+slot,Context.MODE_PRIVATE);}
    private SecretKey key()throws Exception{
        KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);
        if(k.containsAlias(ALIAS))return (SecretKey)k.getKey(ALIAS,null);
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());
        return g.generateKey();
    }
    boolean save(CleverProfile profile){
        byte[] raw=null;
        try{
            raw=profile.canonical().getBytes(StandardCharsets.UTF_8);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD(AAD);
            byte[] ciphertext=c.doFinal(raw);
            SharedPreferences.Editor editor=prefs.edit().putString("iv",Base64.encodeToString(c.getIV(),Base64.NO_WRAP)).putString("encrypted",Base64.encodeToString(ciphertext,Base64.NO_WRAP));if("base".equals(slot))editor.putString("cache_scope",java.util.UUID.randomUUID().toString());boolean saved=editor.commit();if(saved&&"base".equals(slot)){ThumbnailCache.clear(context);CameraCatalog.clear(context);}return saved;
        }catch(Exception e){return false;}finally{if(raw!=null)Arrays.fill(raw,(byte)0);}
    }
    boolean hasProfile(){return prefs.contains("iv")&&prefs.contains("encrypted");}
    CleverProfile load(){
        if(!hasProfile())return null;
        byte[] plaintext=null;
        try{
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(prefs.getString("iv",""),Base64.NO_WRAP)));c.updateAAD(AAD);
            plaintext=c.doFinal(Base64.decode(prefs.getString("encrypted",""),Base64.NO_WRAP));
            return CleverProfile.parse(new String(plaintext,StandardCharsets.UTF_8));
        }catch(Exception e){return null;}finally{if(plaintext!=null)Arrays.fill(plaintext,(byte)0);}
    }
    void remove(){prefs.edit().remove("iv").remove("encrypted").remove("cache_scope").commit();if("base".equals(slot)){ThumbnailCache.clear(context);CameraCatalog.clear(context);}}
}
