package ru.gosha.akvilontv;
public final class RecoveryGateTest{
 public static void main(String[]args){
  DirectCameraClient.LeaseRegistry r=new DirectCameraClient.LeaseRegistry(1);
  if(!r.acquire("10:1")||r.acquire("10:2"))throw new AssertionError();
  r.mark();r.release("10:1");if(r.acquire("10:1"))throw new AssertionError();
  if(!r.authorizeRecovery("10:1")||r.authorizeRecovery("10:2")||r.acquire("10:2"))throw new AssertionError();
  if(!r.acquire("10:1")||r.acquire("10:1"))throw new AssertionError();
  r.finishRecovery("10:1",false);r.release("10:1");if(!r.uncertain()||r.acquire("10:1"))throw new AssertionError();
  if(!r.authorizeRecovery("10:1")||!r.acquire("10:1"))throw new AssertionError();
  r.finishRecovery("10:1",true);r.release("10:1");if(r.uncertain()||!r.acquire("10:2"))throw new AssertionError();
  r.release("10:2");System.out.println("PASS explicit single recovery, no automatic unlock, failed recovery retains guard, exact verified close only clears");
 }
}
