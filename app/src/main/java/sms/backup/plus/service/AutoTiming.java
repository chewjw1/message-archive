// SMS Archive. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Foreground read-only view of the current automatic job. Android may defer an
 * eligible run. Never infer a scheduled time from the last successful backup. */
final class AutoTiming {
    private final Handler main=new Handler(Looper.getMainLooper());
    private LiveData<List<WorkInfo>> live;
    private Runnable refresh;
    private WorkInfo job;
    private boolean received;
    private final Observer<List<WorkInfo>> observer=rows->{
        received=true;
        job=null;
        if(rows!=null)for(WorkInfo row:rows){
            if(row.getState().isFinished()||row.getPeriodicityInfo()==null)continue;
            job=row;
            if(row.getState()==WorkInfo.State.RUNNING)break;
        }
        main.removeCallbacks(refresh);
        main.post(refresh);
        // Switch to the due label once, without polling or enqueuing new work.
        if(job!=null&&job.getState()==WorkInfo.State.ENQUEUED){
            long when=job.getNextScheduleTimeMillis(),now=System.currentTimeMillis();
            if(when>now&&when<Long.MAX_VALUE)main.postDelayed(refresh,when-now);
        }
    };

    void watch(Context context,boolean enabled,Runnable update){
        if(!enabled){stop();return;}
        if(refresh!=null)return;
        try{
            observe(WorkManager.getInstance(context).getWorkInfosForUniqueWorkLiveData(ArchiveWorker.NAME),update);
        }catch(IllegalStateException unavailable){received=true;}
    }
    void observe(LiveData<List<WorkInfo>> source,Runnable update){
        stop();
        live=source;refresh=update;
        live.observeForever(observer);
    }
    void stop(){
        if(live!=null)live.removeObserver(observer);
        if(refresh!=null)main.removeCallbacks(refresh);
        live=null;refresh=null;job=null;received=false;
    }

    static String stamp(long time){
        return DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(time));
    }
    String next(SharedPreferences prefs){
        return next(prefs,job,received,System.currentTimeMillis());
    }
    static String next(SharedPreferences prefs,WorkInfo work,boolean received,long now){
        if(ArchiveWorker.effective(prefs)==0)return "Off";
        if(Backfill.exists(prefs))return prefs.getBoolean(Backfill.RUN,false)?
            "Waiting for this backup to finish":"Resume your paused backup first";
        if(ArchiveWorker.inProgress||work!=null&&work.getState()==WorkInfo.State.RUNNING)return "Running now";
        if(prefs.getBoolean(AutoSchedule.DIRTY,false)||!received)return "Checking schedule…";
        if(work==null||work.getState().isFinished())return "No active schedule";
        if(work.getState()!=WorkInfo.State.ENQUEUED)return "Waiting for Android";
        WorkInfo.PeriodicityInfo period=work.getPeriodicityInfo();
        if(period==null||period.getRepeatIntervalMillis()!=TimeUnit.HOURS.toMillis(AutoSchedule.hours(prefs)))
            return "Updating schedule…";
        long when=work.getNextScheduleTimeMillis();
        if(when<=0||when==Long.MAX_VALUE)return "Time unavailable";
        if(when<=now)return "Due since "+stamp(when)+" · waiting for Android";
        if(work.getRunAttemptCount()>0&&"more".equals(prefs.getString(ArchiveWorker.STATE,"")))
            return "Continue from "+stamp(when);
        return (work.getRunAttemptCount()>0?"Retry from ":"From ")+stamp(when);
    }
    static String last(SharedPreferences prefs){
        if(ArchiveWorker.effective(prefs)==0)return "Off";
        AutoRuns.Entry run=AutoRuns.latest(prefs);
        if(run==null)return "No runs yet";
        String result=run.outcome.label;
        if(run.count>0||run.outcome==AutoRuns.Outcome.OK)result+=" · "+run.count+" confirmed";
        return result+"\n"+stamp(run.start);
    }
}
