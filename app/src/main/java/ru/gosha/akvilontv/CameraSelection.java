package ru.gosha.akvilontv;
import java.util.ArrayList;
import java.util.List;
/** Separate ordered home slots and unbounded catalogue favorites; pure state. */
final class CameraSelection {
 static final int HOME_LIMIT=4;
 static List<String> clean(List<String> input,int cap){List<String> out=new ArrayList<>();for(String id:input)if(CameraCatalog.contains(id)&&!out.contains(id)&&out.size()<cap)out.add(id);return out;}
 static List<String> toggleFavorite(List<String> input,String id){List<String> a=clean(input,Integer.MAX_VALUE);if(!CameraCatalog.contains(id))return a;if(a.contains(id))a.remove(id);else a.add(id);return a;}
 static List<String> placeHome(List<String> input,String id,int pos){List<String> a=clean(input,HOME_LIMIT);if(!CameraCatalog.contains(id)||pos<0||pos>=HOME_LIMIT||pos>a.size())return a;int old=a.indexOf(id);if(pos==a.size()){if(old<0&&a.size()<HOME_LIMIT)a.add(id);else if(old>=0){a.remove(old);a.add(id);}return a;}if(old>=0&&old!=pos){String other=a.get(pos);a.set(pos,id);a.set(old,other);}else if(old<0)a.set(pos,id);return a;}
 static List<String> removeHome(List<String> input,String id){List<String>a=clean(input,HOME_LIMIT);a.remove(id);return a;}
 static String nextFavorite(List<String> input,String selected,int direction){List<String>a=clean(input,Integer.MAX_VALUE);if(a.isEmpty())return null;int i=a.indexOf(selected);if(i<0)return direction<0?a.get(a.size()-1):a.get(0);return a.get((i+(direction<0?-1:1)+a.size())%a.size());}
}
