// Private edition of SMS Backup+, Apache 2.0.
package sms.backup.plus.service;

import android.content.*;
import androidx.annotation.NonNull;
import androidx.work.*;
import java.text.DateFormat;
import java.util.Date;
import sms.backup.plus.mail.DataType;

/** Automatic work has a separate opt-in date and an upper bound on data sources.
 * Changing the manual source list can only REMOVE automatic access. */
public final class ArchiveWorker extends Worker {
    static final String NAME="future-only",LAST_SUCCESS="auto.success",STATE="auto.state",NEXT="auto.next";
    static final int SHORT_RETRIES=3;
    static final String FAILURES="auto.failures.318";
    static volatile boolean inProgress;
    private final JobSockets sockets=new JobSockets();
    public ArchiveWorker(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}

    static int effective(SharedPreferences p){
        int consent=p.getInt("autoMask",0),selected=p.getInt("mask",7);
        if(p.getLong("auto",0)<=0||consent<1||consent>7||selected<1||selected>7)return 0;
        return consent&selected;
    }
    static synchronized void narrow(Context c,int mask){
        SharedPreferences p=Vault.prefs(c);
        if(p.getLong("auto",0)<=0)return;
        int allowed=mask<1||mask>7?0:effective(p)&mask;
        if(allowed==0){set(c,false,0);return;}
        if(allowed==p.getInt("autoMask",0))return;
        p.edit().putInt("autoMask",allowed).remove(LAST_SUCCESS).remove(NEXT).remove(STATE)
            .putString("autoReport","Automatic sources reduced. Turn automatic backups off and back on to include more sources.").apply();
    }
    static synchronized void set(Context c,boolean on,int mask){
        SharedPreferences s=Vault.prefs(c);
        SharedPreferences.Editor e=s.edit().remove(STATE).remove(LAST_SUCCESS).remove(NEXT).remove("autoReport").remove(AutoRuns.KEY).remove(FAILURES);
        int selected=s.getInt("mask",7);
        if(!on||mask<1||mask>7||selected!=mask){
            e.putLong("auto",0).remove("autoMask").remove(AutoSchedule.DIRTY).apply();
            // The persisted gate closes even if Android has already stopped the scheduler.
            try{WorkManager.getInstance(c).cancelUniqueWork(NAME);}catch(IllegalStateException ignored){}
            return;
        }
        if(!s.contains("sealed"))return;
        e.putLong("auto",System.currentTimeMillis()).putInt("autoMask",mask)
            .putInt(AutoSchedule.HOURS,AutoSchedule.hours(s)).putBoolean(AutoSchedule.DIRTY,true).apply();
        AutoSchedule.reconcile(c);
    }
    static String status(SharedPreferences p){
        if(effective(p)==0)return "Off";
        if(p.getBoolean(AutoSchedule.DIRTY,false))return "Scheduling";
        if(Backfill.exists(p))return p.getBoolean(Backfill.RUN,false)?"Waiting":"Paused";
        switch(p.getString(STATE,"")){
            case "retry":return "Retry queued";
            case "error":case "held":return "Needs review";
            case "busy":case "more":return "Waiting";
            default:return "On";
        }
    }
    static String heading(SharedPreferences p){
        String state=status(p);
        if(!state.equals("Needs review"))return state;
        return p.getString(STATE,"").equals("held")?"Items skipped":"Check failed";
    }
    static String summary(SharedPreferences p){
        if(effective(p)==0)return "Automatic backups are off.";
        String text;
        if(Backfill.exists(p)){
            text=p.getBoolean(Backfill.RUN,false)?"Waiting for your current backup to finish.":
                "Resume your paused backup to restart automatic backups.";
        }else{
            text=p.getString("autoReport","Waiting for an unmetered network and enough battery.");
            switch(p.getString(STATE,"")){
                case "retry":text="Android will retry automatically.\n"+text;break;
                case "busy":text="Waiting for the next check.";break;
                case "more":text=(AutoSchedule.hours(p)==AutoSchedule.HOURLY?"More items may remain for the next run.":"The next batch is queued.")+"\n"+text;break;
                case "held":text="Some items were left out. The next check will look again.\n"+text;break;
                case "error":text="The last check failed. Check your connection and Gmail settings.\n"+text;break;
            }
        }
        if(effective(p)!=p.getInt("mask",7))text+="\nTurn automatic backups off and back on to include more sources.";
        long when=p.getLong(LAST_SUCCESS,0);
        return text+"\nLast completed check  ·  "+(when==0?"None yet":
            DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(when)));
    }
    // If one busy source took the full quota, give another source the first
    // opportunity next run. Single-use and manual preview ordering is unchanged.
    static DataType[] order(SharedPreferences p){
        DataType[] rows=DataType.values();
        int first=Math.floorMod(p.getInt(NEXT,0),rows.length);
        DataType[] out=new DataType[rows.length];
        for(int i=0;i<rows.length;i++)out[i]=rows[(first+i)%rows.length];
        return out;
    }
    static synchronized Result finish(SharedPreferences p,long from,int mask,int attempt,boolean ok,
                                       boolean transientError,boolean held,boolean capped){
        if(from!=p.getLong("auto",0)||mask==0||effective(p)!=mask)return Result.success();
        SharedPreferences.Editor e=p.edit();
        boolean retry=!ok&&transientError&&!held&&attempt<SHORT_RETRIES;
        if(retry)e.putInt(FAILURES,attempt+1);else e.remove(FAILURES);
        if(!ok)e.putString(STATE,retry?"retry":"error");
        else if(held)e.putString(STATE,"held");
        else if(capped)e.putString(STATE,"more");
        else e.remove(STATE).remove(NEXT).putLong(LAST_SUCCESS,System.currentTimeMillis());
        if(ok&&capped){
            for(DataType t:order(p))if((mask&(1<<t.ordinal()))!=0){
                e.putInt(NEXT,(t.ordinal()+1)%DataType.values().length);break;
            }
        }
        e.apply();
        // Keep every attempt bounded. Daily and weekly workers keep draining
        // a capped run with WorkManager backoff unless evidence needs review.
        if(ok&&capped&&!held&&AutoSchedule.hours(p)!=AutoSchedule.HOURLY)return Result.retry();
        if(ok)return Result.success();
        return retry?Result.retry():Result.failure();
    }
    @Override public void onStopped(){sockets.cancel();super.onStopped();}
    @NonNull @Override public Result doWork(){
        Context c=getApplicationContext();
        SharedPreferences p=Vault.prefs(c);
        narrow(c,p.getInt("mask",7));
        long from=p.getLong("auto",0);
        int mask=effective(p);
        if(mask==0||isStopped())return Result.success();
        Result result=attempt(c,p,from,mask);
        if(!isStopped()&&!Result.retry().equals(result))AutoSchedule.afterRun(c,from);
        return result;
    }
    private Result attempt(Context c,SharedPreferences p,long from,int mask){
        long deadline=android.os.SystemClock.elapsedRealtime()+7*60000L;
        boolean longer=AutoSchedule.hours(p)!=AutoSchedule.HOURLY;
        if(Backfill.exists(p)){
            boolean running=p.getBoolean(Backfill.RUN,false);
            AutoRuns.begin(p,from,System.currentTimeMillis()).end(System.currentTimeMillis(),0,
                running?AutoRuns.Outcome.WAIT:AutoRuns.Outcome.PAUSE);
            return longer&&running?Result.retry():Result.success();
        }
        if(InventoryRun.busy()||!Engine.running.compareAndSet(false,true)){
            if(!inProgress)AutoRuns.begin(p,from,System.currentTimeMillis()).end(System.currentTimeMillis(),0,AutoRuns.Outcome.WAIT);
            p.edit().putString(STATE,"busy").apply();
            return longer||getRunAttemptCount()<SHORT_RETRIES?Result.retry():Result.success();
        }
        inProgress=true;
        AutoRuns activity=null;
        AutoRuns.Outcome outcome=AutoRuns.Outcome.STOP;
        int confirmed=0;
        try{
            if(isStopped()||Backfill.exists(p)||p.getLong("auto",0)!=from||effective(p)!=mask)return Result.success();
            activity=AutoRuns.begin(p,from,System.currentTimeMillis());
            PreviewCache.maintain(c);
            Engine.stop=false;
            Engine engine=new Engine(c,Engine.AUTO,this::isStopped,s->{});
            if(engine.from!=from||engine.mask!=mask)return Result.success();
            if(AutoSchedule.hours(p)==AutoSchedule.DAILY)engine.autoDeadline=deadline;
            // Successful continuations and time waiting behind a
            // manual backup do not consume the connection retry budget.
            int failures=Math.min(getRunAttemptCount(),p.getInt(FAILURES,0));
            try{engine.sockets=sockets.forJob(c,getNetwork(),true);}
            catch(java.io.IOException e){
                p.edit().putString("autoReport","Waiting for an unmetered network.").apply();
                outcome=failures<SHORT_RETRIES?AutoRuns.Outcome.RETRY:AutoRuns.Outcome.FAIL;
                return finish(p,from,mask,failures,false,true,false,false);
            }
            boolean ok=engine.run();
            confirmed=(int)engine.written;
            if(isStopped()||Engine.stop||p.getLong("auto",0)!=from||mask!=effective(p))return Result.success();
            Result result=finish(p,from,mask,failures,ok,engine.retryable,engine.needsReview,engine.reachedLimit());
            if(engine.needsReview)outcome=AutoRuns.Outcome.CHECK;
            else if(!ok)outcome=Result.retry().equals(result)?AutoRuns.Outcome.RETRY:AutoRuns.Outcome.FAIL;
            else outcome=engine.reachedLimit()?AutoRuns.Outcome.MORE:AutoRuns.Outcome.OK;
            return result;
        }finally{
            try{if(activity!=null)activity.end(System.currentTimeMillis(),confirmed,outcome);}
            finally{sockets.close();inProgress=false;Engine.running.set(false);}
        }
    }
}
