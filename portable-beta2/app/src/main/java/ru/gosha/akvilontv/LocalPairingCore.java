package ru.gosha.akvilontv;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Source-only local onboarding, never an inHome invitation or protocol request. */
final class LocalPairingCore {
    static final int TTL_MS=120000, MAX_TEXT=32768, MAX_FRAME=33068;
    static final String PREFIX="AKVTVPAIR1";
    private static final SecureRandom RNG=new SecureRandom();
    private static final byte[] DOMAIN="AKVTVPAIR1 envelope".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SAS_DOMAIN="AKVTVPAIR1 compare".getBytes(StandardCharsets.US_ASCII);
    private static final char[] ALPHABET="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();
    interface Clock { long now(); }
    static final class PairingException extends Exception { PairingException(){super("pairing_rejected");} }
    static final class Offer {
        final String host; final int port; final byte[] ticket; final RSAPublicKey key;
        Offer(String host,int port,byte[] ticket,PublicKey key) throws PairingException {
            if(!privateIpv4(host)||port<1||port>65535||ticket.length!=16||!(key instanceof RSAPublicKey))throw new PairingException();
            RSAPublicKey k=(RSAPublicKey)key;
            if(k.getModulus().bitLength()!=2048||!k.getPublicExponent().equals(java.math.BigInteger.valueOf(65537)))throw new PairingException();
            this.host=host;this.port=port;this.ticket=ticket.clone();this.key=k;
        }
        String text(){ return PREFIX+"|"+host+"|"+port+"|"+encode(ticket)+"|"+encode(key.getEncoded()); }
        static Offer parse(String input)throws PairingException{
            try {
                if(input==null||input.length()>700)throw new PairingException();
                String[] x=input.split("\\|",-1);
                if(x.length!=5||!PREFIX.equals(x[0])||!x[2].matches("[1-9][0-9]{0,4}"))throw new PairingException();
                byte[] ticket=decode(x[3]),der=decode(x[4]);
                if(ticket.length!=16||der.length<250||der.length>400)throw new PairingException();
                PublicKey k=KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
                if(!Arrays.equals(k.getEncoded(),der))throw new PairingException();
                Offer offer=new Offer(x[1],Integer.parseInt(x[2]),ticket,k);
                if(!offer.text().equals(input))throw new PairingException();
                return offer;
            }catch(Exception e){throw new PairingException();}
        }
    }
    static final class Outgoing {
        final byte[] frame; final String code;
        Outgoing(byte[] frame,String code){this.frame=frame;this.code=code;}
        void clear(){Arrays.fill(frame,(byte)0);}
    }
    static final class Pending {
        final String code; private byte[] raw; private final Clock clock; private final long end;
        Pending(String code,byte[] raw,Clock clock,long end){this.code=code;this.raw=raw;this.clock=clock;this.end=end;}
        synchronized byte[] takeForConfirmedSave()throws PairingException{
            if(raw==null||clock.now()>=end){clear();throw new PairingException();}
            byte[] out=raw;raw=null;return out;
        }
        synchronized void clear(){if(raw!=null){Arrays.fill(raw,(byte)0);raw=null;}}
    }
    static final class Session {
        final Offer offer; private PrivateKey privateKey; private final Clock clock; private final long deadline; private boolean used;
        private Pending pending;
        Session(String host,int port,Clock clock)throws PairingException{
            try {
                KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA");gen.initialize(2048,RNG); KeyPair kp=gen.generateKeyPair();
                byte[] t=random(16);offer=new Offer(host,port,t,kp.getPublic());privateKey=kp.getPrivate();
                this.clock=clock;deadline=clock.now()+TTL_MS;
            }catch(Exception e){throw new PairingException();}
        }
        synchronized boolean expired(){return clock.now()>=deadline;}
        synchronized Pending accept(byte[] frame)throws PairingException{
            if(expired()){clear();throw new PairingException();}if(used||privateKey==null)throw new PairingException();
            byte[] key=null,raw=null;
            try {
                if(frame==null||frame.length<16+256+12+16+1||frame.length>MAX_FRAME)throw new PairingException();
                ByteBuffer b=ByteBuffer.wrap(frame);byte[] t=new byte[16];b.get(t);
                if(!MessageDigest.isEqual(t,offer.ticket))throw new PairingException();
                byte[] wrapped=new byte[256];b.get(wrapped);byte[] iv=new byte[12];b.get(iv);byte[] ct=new byte[b.remaining()];b.get(ct);
                Cipher rsa=rsaCipher(Cipher.DECRYPT_MODE,privateKey);key=rsa.doFinal(wrapped);if(key.length!=32)throw new PairingException();
                Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
                aes.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));aes.updateAAD(aad(offer,wrapped));
                raw=aes.doFinal(ct);
                validateText(raw);
                String code=code(frame);
                used=true;privateKey=null; // no second ciphertext is accepted
                pending=new Pending(code,raw,clock,deadline);
                raw=null;return pending;
            }catch(Exception e){throw new PairingException();}
            finally{wipe(key);wipe(raw);}
        }
        synchronized void clear(){used=true;privateKey=null;if(pending!=null)pending.clear();}
    }
    static Outgoing encrypt(Offer offer,byte[] plaintext)throws PairingException{
        byte[] key=null;
        try {
            validateText(plaintext);key=random(32);byte[] iv=random(12);
            byte[] wrapped=rsaCipher(Cipher.ENCRYPT_MODE,offer.key).doFinal(key);
            if(wrapped.length!=256)throw new PairingException();
            Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));aes.updateAAD(aad(offer,wrapped));
            byte[] ct=aes.doFinal(plaintext);
            byte[] frame=ByteBuffer.allocate(16+256+12+ct.length).put(offer.ticket).put(wrapped).put(iv).put(ct).array();
            return new Outgoing(frame,code(frame));
        }catch(Exception e){throw new PairingException();}finally{wipe(key);}
    }
    static Cipher rsaCipher(int mode,Key key)throws GeneralSecurityException{
        Cipher c=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        c.init(mode,key,new OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT));
        return c;
    }
    private static byte[] aad(Offer offer,byte[] wrapped)throws Exception{
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        sha.update(DOMAIN);sha.update(offer.text().getBytes(StandardCharsets.US_ASCII));sha.update(wrapped);return sha.digest();
    }
    private static String code(byte[] frame)throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");d.update(SAS_DOMAIN);
        long value=ByteBuffer.wrap(d.digest(frame)).getInt()&0xffffffffL;
        return String.format(Locale.ROOT,"%06d",value%1000000);
    }
    static void validateText(byte[] raw)throws PairingException{
        if(raw==null||raw.length<1||raw.length>MAX_TEXT)throw new PairingException();
        try{
            CharBuffer cb=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw));
            if(cb.length()<1||cb.length()>8192)throw new PairingException();
            while(cb.hasRemaining()){char c=cb.get();if(c==0||Character.isISOControl(c)&&c!='\n'&&c!='\r'&&c!='\t')throw new PairingException();}
        }catch(Exception e){throw new PairingException();}
    }
    static boolean privateIpv4(String host){
        try {
            if(host==null||!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))return false;
            String[] p=host.split("\\.");int[] b=new int[4];
            for(int i=0;i<4;i++){b[i]=Integer.parseInt(p[i]);if(b[i]>255||!p[i].equals(Integer.toString(b[i])))return false;}
            if(b[3]==0||b[3]==255)return false; // conservative reject network/broadcast-like host
            return b[0]==10||(b[0]==172&&b[1]>=16&&b[1]<=31)||(b[0]==192&&b[1]==168);
        }catch(Exception e){return false;}
    }
    static boolean sameSubnet(InetAddress a, InetAddress b, int prefix){
        if(!(a instanceof Inet4Address)||!(b instanceof Inet4Address)||prefix<8||prefix>30)return false;
        int n=ByteBuffer.wrap(a.getAddress()).getInt(),m=ByteBuffer.wrap(b.getAddress()).getInt();
        int mask=-1<<(32-prefix);return (n&mask)==(m&mask);
    }
    static byte[] random(int n){byte[] b=new byte[n];RNG.nextBytes(b);return b;}
    static void wipe(byte[] b){if(b!=null)Arrays.fill(b,(byte)0);}
    static String encode(byte[] bytes){
        StringBuilder s=new StringBuilder();int acc=0,bits=0;
        for(byte b:bytes){acc=(acc<<8)|(b&255);bits+=8;while(bits>=6){bits-=6;s.append(ALPHABET[(acc>>bits)&63]);}}
        if(bits>0)s.append(ALPHABET[(acc<<(6-bits))&63]);return s.toString();
    }
    static byte[] decode(String s)throws PairingException{
        if(s==null||s.length()>600||s.length()%4==1)throw new PairingException();
        ByteArrayOutputStream out=new ByteArrayOutputStream();int acc=0,bits=0;
        for(int i=0;i<s.length();i++){int v=-1;for(int j=0;j<64;j++)if(ALPHABET[j]==s.charAt(i)){v=j;break;}if(v<0)throw new PairingException();
            acc=(acc<<6)|v;bits+=6;if(bits>=8){bits-=8;out.write((acc>>bits)&255);}}
        byte[] b=out.toByteArray();if(!encode(b).equals(s))throw new PairingException();return b;
    }
    static void writeFrame(OutputStream out,byte[] frame)throws IOException{
        if(frame==null||frame.length<301||frame.length>MAX_FRAME)throw new IOException("frame rejected");
        DataOutputStream d=new DataOutputStream(out);d.writeInt(frame.length);d.write(frame);d.flush();
    }
    static byte[] readFrame(InputStream in)throws IOException{
        DataInputStream d=new DataInputStream(in);int n=d.readInt();if(n<301||n>MAX_FRAME)throw new IOException("frame rejected");
        byte[] frame=new byte[n];d.readFully(frame);return frame;
    }
}
