package ru.gosha.update;
import android.app.job.JobParameters;import android.app.job.JobService;import android.os.Handler;import android.os.Looper;
/** Subclass with app-specific metadata probe. Explicit manifest service, exported=false. */
public abstract class UpdateNoticeJobService extends JobService {
 private UpdateNoticeCoordinator.Cancel active;
 protected abstract UpdateNoticeCoordinator.Config noticeConfig();
 @Override public final boolean onStartJob(JobParameters params){if(!UpdateNoticeCoordinator.screenOn(this))return false;UpdateNoticeCoordinator.Config config;try{config=noticeConfig();}catch(Exception fail){return false;}if(config==null)return false;UpdateNoticeCoordinator.Cancel token=new UpdateNoticeCoordinator.Cancel();active=token;boolean started=UpdateNoticeCoordinator.start(config,NoticePolicy.Trigger.PERIODIC,token,()->new Handler(Looper.getMainLooper()).post(()->{if(active==token){active=null;jobFinished(params,false);}}));if(!started)active=null;return started;}
 @Override public final boolean onStopJob(JobParameters params){if(active!=null){active.cancel();active=null;}return false;}
}
