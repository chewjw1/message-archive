// SMS Backup+ Private 3.18. Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import androidx.work.*;
import java.util.concurrent.TimeUnit;

/** Frequency is independent of the consent date, sources, phone window and upload cursor. */
final class AutoSchedule {
    static final String HOURS="auto.hours",DIRTY="auto.reconcile";
    static final int HOURLY=1,DAILY=24,WEEKLY=168;
    static final int[] VALUES={DAILY,WEEKLY,HOURLY};
    static final String[] LABELS={"Daily","Weekly","Hourly"};
    static int index(int hours){
        for(int i=0;i<VALUES.length;i++)if(VALUES[i]==hours)return i;
        throw new IllegalArgumentException("Unknown frequency");
    }
    static int hours(SharedPreferences p){
        // Pre-3.18 active installs already run hourly. New opt-ins default to daily.
        int value=p.getInt(HOURS,p.getLong("auto",0)>0?HOURLY:DAILY);
        return value==HOURLY||value==WEEKLY?value:DAILY;
    }
    static String label(SharedPreferences p){return LABELS[index(hours(p))];}
    static PeriodicWorkRequest request(int hours){
        index(hours);
        Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true).build();
        return new PeriodicWorkRequest.Builder(ArchiveWorker.class,hours,TimeUnit.HOURS)
            .setConstraints(constraints).setInitialDelay(hours,TimeUnit.HOURS)
            .setBackoffCriteria(hours==HOURLY?BackoffPolicy.EXPONENTIAL:BackoffPolicy.LINEAR,
                hours==HOURLY?120:30,TimeUnit.SECONDS).build();
    }
    static void change(Context context,int hours){
        index(hours);
        synchronized(ArchiveWorker.class){
            SharedPreferences p=Vault.prefs(context);
            if(p.contains(HOURS)&&hours==hours(p)&&!p.getBoolean(DIRTY,false))return;
            boolean enabled=ArchiveWorker.effective(p)!=0;
            p.edit().putInt(HOURS,hours).putBoolean(DIRTY,enabled).apply();
            if(enabled)reconcile(context);
        }
    }
    static void reconcile(Context context){
        synchronized(ArchiveWorker.class){
            SharedPreferences p=Vault.prefs(context);
            if(ArchiveWorker.effective(p)==0||!p.contains("sealed"))return;
            final int cadence=hours(p);
            final long start=p.getLong("auto",0);
            boolean change=p.getBoolean(DIRTY,false);
            // KEEP repairs a missing registration on startup. UPDATE changes the
            // next run without cancelling a running worker or resetting consent.
            try{
                Operation op=WorkManager.getInstance(context).enqueueUniquePeriodicWork(ArchiveWorker.NAME,
                    change?ExistingPeriodicWorkPolicy.UPDATE:ExistingPeriodicWorkPolicy.KEEP,request(cadence));
                op.getResult().addListener(()->{
                    boolean failed;
                    try{op.getResult().get();failed=false;}
                    catch(InterruptedException e){Thread.currentThread().interrupt();failed=true;}
                    catch(Exception unavailable){failed=true;}
                    synchronized(ArchiveWorker.class){
                        if(start!=p.getLong("auto",0)||hours(p)!=cadence)return;
                        if(failed)p.edit().putBoolean(DIRTY,true).apply();
                        else if(change)p.edit().remove(DIRTY).apply();
                    }
                },Runnable::run);
            }catch(IllegalStateException notReady){
                p.edit().putBoolean(DIRTY,true).apply();
            }
        }
    }
}
