import ru.gosha.akvilontv.update.UpdatePolicy;import java.net.URI;
public class UpdatePolicyTest {
 static int n=0;static void yes(boolean v){++n;if(!v)throw new AssertionError("case "+n);}
 public static void main(String[] args)throws Exception{
  String d="a".repeat(64),s="sha256:"+d,p=UpdatePolicy.PACKAGE,k=UpdatePolicy.SIGNER,t="v0.7.35-beta.2",name="akvilon.apk",url="https://github.com/Gakuzi/akvilon-tv/releases/download/"+t+"/"+name;
  yes(UpdatePolicy.approved(false,false,false,"v1.2.3"));
  yes(!UpdatePolicy.approved(false,false,true,t));
  yes(UpdatePolicy.approved(true,false,true,t));yes(!UpdatePolicy.approved(true,false,false,"v1.2.3"));
  yes(!UpdatePolicy.approved(true,true,true,t));
  yes(!UpdatePolicy.approved(true,false,false,t));
  yes(!UpdatePolicy.approved(true,false,true,"v0.7.23-test.34"));
  yes(UpdatePolicy.asset(t,name,url,s,10));yes(!UpdatePolicy.asset(t,name,url,s,0));
  yes(!UpdatePolicy.asset(t,name,url,s,UpdatePolicy.MAX_APK+1));
  yes(!UpdatePolicy.asset(t,name,url,"sha256:bad",10));
  yes(!UpdatePolicy.asset(t,name,url.replace("Gakuzi","unknown"),s,10));
  yes(!UpdatePolicy.asset(t,"../x.apk",url,s,10));
  yes(UpdatePolicy.redirect(new URI("https://release-assets.githubusercontent.com/asset?q=x")));
  yes(!UpdatePolicy.redirect(new URI("https://evil.example/asset")));
  yes(!UpdatePolicy.redirect(new URI("http://release-assets.githubusercontent.com/asset")));
  yes(!UpdatePolicy.redirect(new URI("https://release-assets.githubusercontent.com@evil.example/")));
  yes(UpdatePolicy.installed(p,k));yes(!UpdatePolicy.installed("ru.gosha.akvilontv.demo",k));
  yes(UpdatePolicy.archive(p,k,45,46,s,d));yes(!UpdatePolicy.archive(p,k,45,45,s,d));
  yes(!UpdatePolicy.archive(p,k,45,44,s,d));yes(!UpdatePolicy.archive(p,"bad",45,46,s,d));
  yes(!UpdatePolicy.archive("other",k,45,46,s,d));yes(!UpdatePolicy.archive(p,k,45,46,s,"b".repeat(64)));
  yes(UpdatePolicy.install(true,true,true,true));yes(!UpdatePolicy.install(true,false,true,true));
  yes(!UpdatePolicy.install(true,true,false,true));yes(!UpdatePolicy.install(true,true,true,false));yes(!UpdatePolicy.install(false,true,true,true));
  System.out.println("PASS "+n+" policy cases");
 }
}
