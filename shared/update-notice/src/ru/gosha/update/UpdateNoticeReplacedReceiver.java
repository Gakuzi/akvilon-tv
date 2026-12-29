package ru.gosha.update;
import android.content.BroadcastReceiver;import android.content.Context;import android.content.Intent;
/** Clear stale available-update badge after successful system package replacement; no network or new job. */
public final class UpdateNoticeReplacedReceiver extends BroadcastReceiver {
 @Override public void onReceive(Context c,Intent intent){if(intent!=null&&Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))UpdateNoticeCoordinator.clearActive(c.getApplicationContext());}
}
