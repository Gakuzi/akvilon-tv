package ru.gosha.akvilontv;
public final class SpsDimensionsTest {
 public static void main(String[] args)throws Exception {
  DirectCameraClientSyntheticTest.Fixture f=new DirectCameraClientSyntheticTest.Fixture(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[0])));
  int[] d=SpsDimensions.parse(f.sps);
  if(d[0]!=160||d[1]!=96)throw new AssertionError(d[0]+"x"+d[1]);
  try{SpsDimensions.parse(new byte[]{0x67,0x01});throw new AssertionError();}catch(IllegalArgumentException expected){}
  System.out.println("PASS SPS dimensions "+d[0]+"x"+d[1]);
 }
}
