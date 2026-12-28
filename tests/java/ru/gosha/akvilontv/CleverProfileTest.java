package ru.gosha.akvilontv;
public final class CleverProfileTest {
 public static void main(String[] x){
  CleverProfile a=CleverProfile.parse("CLEVERB;CODE;1;VERSION;3;DEVICEID;10:123;PASS;SYNTHETIC_ONLY;UDP;192.0.2.20;19090;SERVERID;2:456;SUID;aabbccdd");
  if(!a.host.equals("192.0.2.20")||a.port!=19090||!a.device.equals("10:123")||!a.server.equals("2:456")||!a.pass.equals("SYNTHETIC_ONLY"))throw new AssertionError();
  CleverProfile b=CleverProfile.parse(a.canonical());if(!b.suid.equals(a.suid))throw new AssertionError();
  CleverProfile c=CleverProfile.parse("CLEVERH;UDP=192.0.2.21:1234;DEVICE_ID=10:124;SERVER_ID=2:457;PASS=FAKE;SUID=112233");
  if(c.port!=1234||!c.host.equals("192.0.2.21"))throw new AssertionError();
  for(String bad:new String[]{"http://example.com","CLEVERB;HOST=a;PORT=99999","CLEVERB;HOST=example.com;DEVICE_ID=10:124;SERVER_ID=2:457;PASS=FAKE;SUID=oops"}){
   try{CleverProfile.parse(bad);throw new AssertionError("accepted invalid");}catch(IllegalArgumentException expected){}
  }
  System.out.println("PASS: CLEVERB/CLEVERH exact fields, pair/equals, UDP port, roundtrip, invalid rejection; synthetic only");
 }
}
