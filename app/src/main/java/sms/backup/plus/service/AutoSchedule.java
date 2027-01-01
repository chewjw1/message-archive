// SMS Backup+ Private 3.18. Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import androidx.work.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;

/** Frequency is independent of the consent date, sources, phone window and upload cursor. */
final class AutoSchedule {
    static final String HOURS="auto.hours",DIRTY="auto.reconcile";
    static final String MINUTE="auto.minute",ALIGNED="auto.aligned";
    static final int DEFAULT_MINUTE=120,DAILY_BATCH=1000,OTHER_BATCH=100;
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
    static int minute(SharedPreferences p){
        int value=p.getInt(MINUTE,DEFAULT_MINUTE);
        return value>=0&&value<1440?value:DEFAULT_MINUTE;
    }
    static String timeLabel(Context context,SharedPreferences p){
        String pattern=android.text.format.DateFormat.is24HourFormat(context)?"HH:mm":"h:mm a";
        return LocalTime.ofSecondOfDay(minute(p)*60L).format(DateTimeFormatter.ofPattern(pattern));
    }
    // Recompute from a local date. A missing hour moves forward through the
    // DST gap. A repeated time uses its first occurrence only.
    static long nextNight(long now,int minute,ZoneId zone){
        LocalDate date=Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalTime time=LocalTime.ofSecondOfDay(minute*60L);
        long today=date.atTime(time).atZone(zone).toInstant().toEpochMilli();
        return today>now?today:date.plusDays(1).atTime(time).atZone(zone).toInstant().toEpochMilli();
    }
    static PeriodicWorkRequest request(int hours){
        return request(hours,DEFAULT_MINUTE,System.currentTimeMillis(),ZoneId.systemDefault());
    }
    static PeriodicWorkRequest request(int hours,int minute,long now,ZoneId zone){
        index(hours);
        Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true).build();
        PeriodicWorkRequest.Builder work=new PeriodicWorkRequest.Builder(ArchiveWorker.class,hours,TimeUnit.HOURS)
            .setConstraints(constraints).setInitialDelay(hours,TimeUnit.HOURS)
            .setBackoffCriteria(hours==HOURLY?BackoffPolicy.EXPONENTIAL:BackoffPolicy.LINEAR,
                hours==HOURLY?120:30,TimeUnit.SECONDS);
        // UPDATE retains the previous override unless it is explicitly cleared.
        if(hours==DAILY)work.setNextScheduleTimeOverride(nextNight(now,minute,zone));
        else work.clearNextScheduleTimeOverride();
        return work.build();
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
    static void changeTime(Context context,int value){
        if(value<0||value>=1440)throw new IllegalArgumentException("Invalid time");
        synchronized(ArchiveWorker.class){
            SharedPreferences p=Vault.prefs(context);
            if(hours(p)!=DAILY||value==minute(p))return;
            boolean enabled=ArchiveWorker.effective(p)!=0;
            p.edit().putInt(MINUTE,value).putBoolean(DIRTY,enabled).apply();
            if(enabled)reconcile(context);
        }
    }
    static void reconcile(Context context){schedule(context,0);}
    // A periodic override applies to one run. Only re-arm after a terminal
    // attempt, leaving retries and successful continuations on their backoff.
    static void afterRun(Context context,long from){
        if(from>0)schedule(context,from);
    }
    private static void schedule(Context context,long completed){
        synchronized(ArchiveWorker.class){
            SharedPreferences p=Vault.prefs(context);
            if(ArchiveWorker.effective(p)==0||!p.contains("sealed"))return;
            final int cadence=hours(p);
            final long start=p.getLong("auto",0);
            if(completed!=0&&(completed!=start||cadence!=DAILY))return;
            final ZoneId zone=ZoneId.systemDefault();
            final int time=minute(p);
            String alignment=zone.getId()+"/"+time;
            String state=p.getString(ArchiveWorker.STATE,"");
            boolean pending="more".equals(state)||"retry".equals(state)||"busy".equals(state);
            boolean align=cadence==DAILY&&!pending&&!alignment.equals(p.getString(ALIGNED,""));
            boolean change=completed!=0||p.getBoolean(DIRTY,false)||align;
            // KEEP repairs a missing registration on startup. UPDATE changes the
            // next run without cancelling a running worker or resetting consent.
            try{
                Operation op=WorkManager.getInstance(context).enqueueUniquePeriodicWork(ArchiveWorker.NAME,
                    change?ExistingPeriodicWorkPolicy.UPDATE:ExistingPeriodicWorkPolicy.KEEP,
                    request(cadence,time,System.currentTimeMillis(),zone));
                op.getResult().addListener(()->{
                    boolean failed;
                    try{op.getResult().get();failed=false;}
                    catch(InterruptedException e){Thread.currentThread().interrupt();failed=true;}
                    catch(Exception unavailable){failed=true;}
                    synchronized(ArchiveWorker.class){
                        if(start!=p.getLong("auto",0)||hours(p)!=cadence||minute(p)!=time)return;
                        if(failed)p.edit().putBoolean(DIRTY,true).apply();
                        else if(change){
                            SharedPreferences.Editor edit=p.edit().remove(DIRTY);
                            if(cadence==DAILY)edit.putString(ALIGNED,alignment);else edit.remove(ALIGNED);
                            edit.apply();
                        }
                    }
                },Runnable::run);
            }catch(IllegalStateException notReady){
                p.edit().putBoolean(DIRTY,true).apply();
            }
        }
    }
}
