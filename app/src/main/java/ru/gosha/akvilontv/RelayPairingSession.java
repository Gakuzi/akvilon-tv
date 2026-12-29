package ru.gosha.akvilontv;
import java.net.URI;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Temporary operator-owned HTTPS relay; server never sees this private key or plaintext. */
final class RelayPairingSession {
    static final String PREFIX="AKVTVRELAY1";
    final String base,offerText,ticket,pull;
    private final byte[] ticketBytes;
    private final LocalPairingCore.Clock clock;
    private final long deadline;
    private PrivateKey privateKey;
    private LocalPairingCore.Pending pending;
    private boolean used;
    RelayPairingSession(String trustedBase,LocalPairingCore.Clock clock)throws Exception{
        base=validateBase(trustedBase);
        KeyPairGenerator kg=KeyPairGenerator.getInstance("RSA");kg.initialize(2048,new SecureRandom());
        KeyPair kp=kg.generateKeyPair();privateKey=kp.getPrivate();ticketBytes=LocalPairingCore.random(16);
        ticket=LocalPairingCore.encode(ticketBytes);byte[] pullBytes=LocalPairingCore.random(32);pull=LocalPairingCore.encode(pullBytes);LocalPairingCore.wipe(pullBytes);
        offerText=PREFIX+"|"+base+"|"+ticket+"|"+LocalPairingCore.encode(kp.getPublic().getEncoded());
        this.clock=clock;deadline=clock.now()+LocalPairingCore.TTL_MS;
    }
    static String validateBase(String value)throws Exception{
        if(value==null||value.length()>200)throw new IllegalArgumentException("bad HTTPS base");
        URI u=new URI(value);
        String p=u.getRawPath();
        if(!"https".equals(u.getScheme())||u.getHost()==null||u.getRawUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null||
            (u.getPort()!=-1&&u.getPort()!=443)||p==null||!p.matches("/[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*/")||
            !u.getHost().matches("[A-Za-z0-9][A-Za-z0-9.-]*\\.[A-Za-z]{2,}")||!value.equals("https://"+u.getHost()+p))throw new IllegalArgumentException("bad HTTPS base");
        return value;
    }
    String qrUrl(){return base+"#p="+LocalPairingCore.encode(offerText.getBytes(StandardCharsets.US_ASCII));}
    synchronized boolean expired(){return clock.now()>=deadline;}
    synchronized LocalPairingCore.Pending accept(byte[] frame)throws Exception{
        if(expired()){clear();throw new LocalPairingCore.PairingException();}
        if(used||privateKey==null)throw new LocalPairingCore.PairingException();
        byte[] key=null,raw=null;
        try{
            if(frame==null||frame.length<301||frame.length>LocalPairingCore.MAX_FRAME)throw new LocalPairingCore.PairingException();
            ByteBuffer b=ByteBuffer.wrap(frame);byte[] t=new byte[16];b.get(t);
            if(!MessageDigest.isEqual(t,ticketBytes))throw new LocalPairingCore.PairingException();
            byte[] wrapped=new byte[256];b.get(wrapped);byte[] iv=new byte[12];b.get(iv);byte[] ct=new byte[b.remaining()];b.get(ct);
            key=LocalPairingCore.rsaCipher(Cipher.DECRYPT_MODE,privateKey).doFinal(wrapped);if(key.length!=32)throw new LocalPairingCore.PairingException();
            MessageDigest aad=MessageDigest.getInstance("SHA-256");aad.update((PREFIX+" envelope").getBytes(StandardCharsets.US_ASCII));aad.update(offerText.getBytes(StandardCharsets.US_ASCII));aad.update(wrapped);
            Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");aes.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));aes.updateAAD(aad.digest());
            raw=aes.doFinal(ct);LocalPairingCore.validateText(raw);
            MessageDigest d=MessageDigest.getInstance("SHA-256");d.update((PREFIX+" compare").getBytes(StandardCharsets.US_ASCII));
            String code=String.format(Locale.ROOT,"%06d",(ByteBuffer.wrap(d.digest(frame)).getInt()&0xffffffffL)%1000000);
            used=true;privateKey=null;pending=new LocalPairingCore.Pending(code,raw,clock,deadline);raw=null;return pending;
        }catch(Exception e){throw new LocalPairingCore.PairingException();}
        finally{LocalPairingCore.wipe(key);LocalPairingCore.wipe(raw);}
    }
    synchronized void clear(){used=true;privateKey=null;if(pending!=null)pending.clear();}
}
