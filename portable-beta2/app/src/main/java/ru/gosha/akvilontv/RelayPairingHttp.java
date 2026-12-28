package ru.gosha.akvilontv;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Only verified HTTPS origin, POST body tokens, exact routes, no redirects or custom trust. */
final class RelayPairingHttp implements Closeable {
    private final RelayPairingSession session;
    private volatile HttpsURLConnection active;
    private volatile boolean closed;
    RelayPairingHttp(RelayPairingSession session){this.session=session;}
    void open()throws Exception {post("open",true);}
    byte[] take()throws Exception {
        byte[] raw=post("take",true);if(raw==null)return null;
        try{
            JSONObject j=new JSONObject(new String(raw,StandardCharsets.US_ASCII));
            String encoded=j.optString("frame","");
            if(encoded.length()<401||encoded.length()>44100)throw new IOException("invalid frame");
            // Core's general QR decoder is capped at 600 chars, use Android canonical Base64 for packet size.
            byte[] out=android.util.Base64.decode(encoded,android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP|android.util.Base64.NO_PADDING);
            if(out.length<301||out.length>LocalPairingCore.MAX_FRAME||
                !android.util.Base64.encodeToString(out,android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP|android.util.Base64.NO_PADDING).equals(encoded))throw new IOException("invalid frame");
            return out;
        }finally{LocalPairingCore.wipe(raw);}
    }
    private byte[] post(String route,boolean track)throws Exception{
        if(!route.matches("open|take|cancel")||(track&&closed))throw new IOException("canceled");
        HttpsURLConnection c=(HttpsURLConnection)new URL(session.base+"api/"+route).openConnection();
        if(track)active=c;
        byte[] body=null;
        try{
            if(track&&closed)throw new IOException("canceled");c.setInstanceFollowRedirects(false);c.setConnectTimeout(4000);c.setReadTimeout(4000);c.setUseCaches(false);c.setRequestMethod("POST");c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Cache-Control","no-store");
            JSONObject obj=new JSONObject();obj.put("ticket",session.ticket);obj.put("pull",session.pull);body=obj.toString().getBytes(StandardCharsets.US_ASCII);
            c.setFixedLengthStreamingMode(body.length);try(OutputStream out=c.getOutputStream()){out.write(body);}
            int status=c.getResponseCode();
            if("take".equals(route)&&status==204)return null;
            if(("open".equals(route)&&status==201)||("cancel".equals(route)&&status==204))return null;
            if(!"take".equals(route)||status!=200)throw new IOException("relay_request_failed");
            try(InputStream in=c.getInputStream()){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[2048];int n;
                while((n=in.read(buffer))!=-1){if(out.size()+n>45000)throw new IOException("relay_response_too_large");out.write(buffer,0,n);}return out.toByteArray();}
        }finally{LocalPairingCore.wipe(body);c.disconnect();if(track)active=null;}
    }
    public void close(){closed=true;HttpsURLConnection c=active;if(c!=null)c.disconnect();}
    void cancelBestEffort(){try{post("cancel",false);}catch(Exception ignored){}}
}
