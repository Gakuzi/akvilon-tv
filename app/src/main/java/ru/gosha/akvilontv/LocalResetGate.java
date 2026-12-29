package ru.gosha.akvilontv;
import android.content.*;
/** Declines reset whenever any identity might have a live unresolved provider session. */
final class LocalResetGate {
 static String reason(Context c){return reason(c,true);}
 static String reason(Context c,boolean includePending){if(DirectCameraClient.hasUncertainSession())return "Основное подключение: предыдущий сеанс не подтверждён.";for(String slot:new String[]{"base","camera1","camera2","camera3","camera4"}){SharedPreferences p=ProfileStore.guardFor(c,slot);if(p.getBoolean("uncertain",false))return ProfileStore.label(slot)+": предыдущий сеанс не подтверждён.";if(includePending&&p.getBoolean("pending",false))return ProfileStore.label(slot)+": завершение сеанса не подтверждено.";}return null;}
}
