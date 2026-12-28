package ru.gosha.akvilontv;
import java.security.*;
import java.security.spec.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.*;
import javax.crypto.spec.*;
import com.google.zxing.*;
import com.google.zxing.common.*;
public final class CryptoPairTest{
 public static void main(String[] args)throws Exception{
  byte[] raw="CLEVERB;HOST=192.0.2.21;PORT=19090;DEVICE_ID=10:111;SERVER_ID=2:222;PASS=SYNTHETIC_ONLY;SUID=112233".getBytes(StandardCharsets.UTF_8);
  String id="synthetic_pair_fixture_0123456789";byte[] aad=("TV-PAIR-FIXTURE-V1\0"+id).getBytes(StandardCharsets.US_ASCII);
  SecureRandom random=new SecureRandom();byte[] key=new byte[32],iv=new byte[12];random.nextBytes(key);random.nextBytes(iv);
  KeyPairGenerator rg=KeyPairGenerator.getInstance("RSA");rg.initialize(2048);KeyPair rsa=rg.generateKeyPair();
  OAEPParameterSpec spec=new OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT);
  Cipher re=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");re.init(Cipher.ENCRYPT_MODE,rsa.getPublic(),spec);byte[] wrapped=re.doFinal(key);
  Cipher ae=Cipher.getInstance("AES/GCM/NoPadding");ae.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));ae.updateAAD(aad);byte[] encrypted=ae.doFinal(raw);
  re.init(Cipher.DECRYPT_MODE,rsa.getPrivate(),spec);byte[] decodedKey=re.doFinal(wrapped);
  ae.init(Cipher.DECRYPT_MODE,new SecretKeySpec(decodedKey,"AES"),new GCMParameterSpec(128,iv));ae.updateAAD(aad);
  CleverProfile p=CleverProfile.parse(new String(ae.doFinal(encrypted),StandardCharsets.UTF_8));if(!p.host.equals("192.0.2.21"))throw new AssertionError();
  encrypted[0]^=1;try{ae.init(Cipher.DECRYPT_MODE,new SecretKeySpec(decodedKey,"AES"),new GCMParameterSpec(128,iv));ae.updateAAD(aad);ae.doFinal(encrypted);throw new AssertionError();}catch(AEADBadTagException expected){}
  KeyPairGenerator eg=KeyPairGenerator.getInstance("EC");eg.initialize(new ECGenParameterSpec("secp256r1"));KeyPair ec=eg.generateKeyPair();
  Signature sig=Signature.getInstance("SHA256withECDSA");sig.initSign(ec.getPrivate());sig.update(aad);byte[] signed=sig.sign();sig.initVerify(ec.getPublic());sig.update(aad);if(!sig.verify(signed))throw new AssertionError();
  BitMatrix matrix=new com.google.zxing.qrcode.QRCodeWriter().encode("https://example.invalid/akvilon-pair/"+id,BarcodeFormat.QR_CODE,360,360);
  int[] pixels=new int[360*360];for(int y=0;y<360;y++)for(int x=0;x<360;x++)pixels[y*360+x]=matrix.get(x,y)?0xff000000:0xffffffff;
  Result result=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(360,360,pixels))));
  if(!result.getText().endsWith(id))throw new AssertionError();
  System.out.println("PASS: synthetic RSA-OAEP SHA256/MGF1, AES256-GCM tamper rejection, P256 signing, local QR roundtrip");
 }
}
