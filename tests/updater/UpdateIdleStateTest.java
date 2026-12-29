import ru.gosha.akvilontv.update.UpdateIdleState;
import java.util.Arrays;
public class UpdateIdleStateTest {
 static boolean allow(boolean[] b){return UpdateIdleState.allowed(b[0],b[1],b[2],b[3],b[4],b[5],b[6],b[7],b[8],b[9],b[10],b[11],b[12],b[13],b[14],b[15]);}
 public static void main(String[] args){boolean[] b=new boolean[16];Arrays.fill(b,true);if(!allow(b))throw new AssertionError("all idle");for(int i=0;i<b.length;i++){b[i]=false;if(allow(b))throw new AssertionError("unsafe signal "+i);b[i]=true;}System.out.println("PASS 17 independent idle gate cases");}
}
