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
    ProfileStore(Context context){prefs=context.getSharedPreferences("secure_connection",Context.MODE_PRIVATE);}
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
            return prefs.edit().putString("iv",Base64.encodeToString(c.getIV(),Base64.NO_WRAP))
                .putString("encrypted",Base64.encodeToString(ciphertext,Base64.NO_WRAP)).commit();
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
    void remove(){prefs.edit().remove("iv").remove("encrypted").apply();}
}
