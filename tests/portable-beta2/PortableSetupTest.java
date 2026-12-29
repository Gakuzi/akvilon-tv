package ru.gosha.akvilontv;
import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.QRCodeReader;
final class PortableSetupTest {
 static int n;
 static void ok(boolean b){if(!b)throw new AssertionError();n++;}
 public static void main(String[] args)throws Exception{
  String raw="CLEVERB;VERSION;2;DEVICEID;1:123;PASS;fixture;UDP;192.0.2.1;19090;SERVERID;2:456;DEF_UDP";
  CleverProfile p=CleverProfile.parse(raw);ok(p.port==19090&&p.device.equals("1:123")&&p.server.equals("2:456")&&p.pass.equals("fixture"));
  CleverProfile q=CleverProfile.parse(p.canonical());ok(q.host.equals(p.host)&&q.pass.equals(p.pass));
  for(String bad:new String[]{"SB;CODE;fixture",raw.replace(";19090",""),raw.replace(";DEVICEID;1:123",";DEVICEID;1:123;DEVICEID;1:124"),raw.replace("192.0.2.1","example.com")}){
   try{CleverProfile.parse(bad);throw new AssertionError();}catch(IllegalArgumentException ex){n++;}
  }
  BitMatrix m=AuthorQr.encode(192);int[] px=new int[192*192];for(int y=0;y<192;y++)for(int x=0;x<192;x++)px[y*192+x]=m.get(x,y)?0xff000000:0xffffffff;
  Result qr=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(192,192,px))));ok(qr.getText().equals("https://e-klimov.ru"));
  ok(ScreenInteractiveGate.eligible(true,2)&&!ScreenInteractiveGate.eligible(false,2)&&!ScreenInteractiveGate.eligible(true,1));
  System.out.println("PASS "+n+" portable setup/QR/screen-policy assertions");
 }
}
