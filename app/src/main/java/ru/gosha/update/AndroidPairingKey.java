package ru.gosha.update;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
/** App-local hardware-backed when platform permits, never exports private key. */
public final class AndroidPairingKey implements PairingClient.ProofSigner {
 private final PrivateKey key;private final PublicKey publicKey;
 private AndroidPairingKey(PrivateKey k,PublicKey p){key=k;publicKey=p;}
 public static synchronized AndroidPairingKey loadOrCreate(String packageName,String channel)throws GeneralSecurityException,java.io.IOException{
  if(packageName==null||!packageName.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")||!java.util.Arrays.asList("stable","beta","dev").contains(channel))throw new SecurityException("invalid pairing scope");
  String alias=packageName+".update.pairing.p256.v1."+channel;
  KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
  if(!store.containsAlias(alias)){
   KeyPairGenerator generator=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");
   generator.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY).setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256).setUserAuthenticationRequired(false).build());
   generator.generateKeyPair();
  }
  KeyStore.Entry entry=store.getEntry(alias,null);
  if(!(entry instanceof KeyStore.PrivateKeyEntry))throw new GeneralSecurityException("pairing key unavailable");
  KeyStore.PrivateKeyEntry p=(KeyStore.PrivateKeyEntry)entry;
  if(!"EC".equals(p.getPrivateKey().getAlgorithm())||!"EC".equals(p.getCertificate().getPublicKey().getAlgorithm()))throw new GeneralSecurityException("pairing key wrong algorithm");
  return new AndroidPairingKey(p.getPrivateKey(),p.getCertificate().getPublicKey());
 }
 public PublicKey publicKey(){return publicKey;}
 @Override public byte[] sign(byte[] canonical)throws GeneralSecurityException{
  if(canonical==null||canonical.length==0||canonical.length>4096)throw new GeneralSecurityException("pairing proof bound");
  Signature signature=Signature.getInstance("SHA256withECDSA");signature.initSign(key);signature.update(canonical);return signature.sign();
 }
}
