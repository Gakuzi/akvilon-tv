package ru.gosha.akvilontv;
import java.util.ArrayList;import java.util.List;
/** Ordered one-shot preview pass, maximum four user-selected catalogue cameras. */
final class FirstFramePass {
 static final long FRAME_DEADLINE_MS=13000L;
 private final List<String> ids;private int next;private String current;private boolean cancelled;
 FirstFramePass(List<String> selected){ids=CameraSelection.clean(selected,CameraSelection.HOME_LIMIT);}
 synchronized String takeNext(){if(cancelled||current!=null||next>=ids.size())return null;return current=ids.get(next++);}
 synchronized boolean finish(String id,boolean exactLocalClose){if(cancelled||current==null||!current.equals(id))return false;current=null;if(!exactLocalClose){cancelled=true;return false;}return true;}
 synchronized void cancel(){cancelled=true;current=null;}
 synchronized boolean running(){return !cancelled&&(current!=null||next<ids.size());}
 synchronized boolean matches(List<String> selected){return ids.equals(CameraSelection.clean(selected,CameraSelection.HOME_LIMIT));}
 synchronized List<String> remaining(){return new ArrayList<>(ids.subList(Math.min(next,ids.size()),ids.size()));}
}
