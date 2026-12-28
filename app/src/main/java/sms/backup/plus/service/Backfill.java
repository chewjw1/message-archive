// SMS Backup+ Private 3.8. Apache-2.0.
package sms.backup.plus.service;

import android.app.job.*;
import android.content.*;
import android.os.*;
import java.util.*;
import java.text.DateFormat;

/** Main-thread controller. A scheduling token is valid for just one Start or Resume.
 * The old plan, account-specific ledger and one small cursor are the entire queue. */
final class Backfill {
    static final int JOB=0x535036,CONTINUATION=JOB+1;
    static final String SLICE="backfill.slice";
    static final String TOKEN="backfill.id", RUN="backfill.run", SCOPE="backfill.scope",
        STAMP="backfill.login", UNMETERED="backfill.unmetered", TOTAL="backfill.total",
        KIND="backfill.kind", SLOT="backfill.slot", DONE="backfill.done", VERIFIED="backfill.verified",
        NOTE="backfill.note", RETRIES="backfill.retries", LAST="backfill.last", ATTEMPTS="backfill.attempts",
        UNSURE="backfill.unsure", WAIT="backfill.wait", DISPLAY="backfill.display", LAUNCHED="backfill.launched";
    static boolean exists(SharedPreferences p){return p.contains(TOKEN);}
    static boolean owns(SharedPreferences p,String id){return id!=null&&!id.isEmpty()&&id.equals(p.getString(TOKEN,""));}
    static boolean active(SharedPreferences p,String id){return owns(p,id)&&p.getBoolean(RUN,false);}
    static String login(SharedPreferences p){return Match.sha(p.getString("nonce","")+"/"+p.getString("sealed",""));}
    static String scope(Context c){
        SharedPreferences p=Vault.prefs(c);
        return MessageFilter.scope(p.getString("account",""),p.getInt("mask",7),p.getLong("from",Match.FIRST),
            p.getLong("until",0),MessageFilter.revision(c));
    }
    static boolean ready(SharedPreferences p,String scope){
        return p.contains("sealed")&&!p.getString("account","").isEmpty()&&p.getLong("proposed",0)>0
            &&scope.equals(p.getString("ready",""))&&!p.contains("missingCheckpoint");
    }
    static boolean valid(SharedPreferences p,String scope){
        return ready(p,scope)&&scope.equals(p.getString(SCOPE,""))&&login(p).equals(p.getString(STAMP,""))
            &&p.getLong(TOTAL,-1)==p.getLong("proposed",0);
    }
    static JobInfo job(Context c,String id,boolean unmetered){
        return job(c,id,unmetered,JOB);
    }
    private static JobInfo job(Context c,String id,boolean unmetered,int jobId){
        PersistableBundle extras=new PersistableBundle();extras.putString(TOKEN,id);
        JobInfo.Builder b=new JobInfo.Builder(jobId,new ComponentName(c,BackfillJob.class)).setExtras(extras)
            .setRequiredNetworkType(unmetered?JobInfo.NETWORK_TYPE_UNMETERED:JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true).setBackoffCriteria(30000L,JobInfo.BACKOFF_POLICY_LINEAR);
        if(Build.VERSION.SDK_INT>=34)b.setUserInitiated(true);
        return b.build();
    }
    static boolean pending(Context c,String id){
        try{
            JobScheduler scheduler=c.getSystemService(JobScheduler.class);
            for(int jobId:new int[]{JOB,CONTINUATION}){
                JobInfo job=scheduler.getPendingJob(jobId);
                if(job!=null&&job.getService().equals(new ComponentName(c,BackfillJob.class))&&id.equals(job.getExtras().getString(TOKEN)))return true;
            }
            return false;
        }catch(RuntimeException e){return false;}
    }
    // Only called after explicit confirmation in the visible activity. "ready" allows
    // re-authorizing an interrupted 3.5 preview, never automatic transfer of consent.
    static synchronized String start(Context c,String approved,String resumeId,boolean unmetered){
        SharedPreferences p=Vault.prefs(c);
        if(!Engine.running.compareAndSet(false,true))return "Another task is running. Try again in a moment.";
        try{
            boolean resume=resumeId!=null;
            if((resume?!owns(p,resumeId):exists(p)))return "Backup status changed. Check progress.";
            if(!scope(c).equals(approved)||!ready(p,approved)||resume&&!valid(p,approved))
                return "Your selection changed. Cancel the old backup, then check for new items.";
            String id=UUID.randomUUID().toString();
            SharedPreferences.Editor e=p.edit().remove("approved").putString(TOKEN,id).putBoolean(RUN,true)
                .putString(WAIT,"Waiting for Android and "+(unmetered?"an unmetered network.":"a network."))
                .putInt(UNSURE,0).remove(SLICE);
            // A missing Android job may never have delivered onStopJob. Preserve
            // this observation before Resume sets a new token and waiting state.
            if(resume){
                boolean orphan=active(p,resumeId)&&!pending(c,resumeId);
                Interruptions.add(p,e,orphan?Interruptions.Event.ORPHAN:Interruptions.Event.RESUMED);
            }
            if(!resume)e.putString(SCOPE,approved).putString(STAMP,login(p)).putBoolean(UNMETERED,unmetered)
                .putLong(TOTAL,p.getLong("proposed",0)).putInt(KIND,0).putLong(SLOT,-1)
                .putLong(DISPLAY,0).putLong(DONE,0).putLong(VERIFIED,0).remove(LAST).remove(NOTE).putInt(ATTEMPTS,0).putInt(RETRIES,0);
            if(!e.commit()){
                pause(p,id,"Couldn’t save your progress. Check phone storage.");
                return "Couldn’t save your progress.";
            }
            Engine.status="";
            try{
                if(c.getSystemService(JobScheduler.class).schedule(job(c,id,p.getBoolean(UNMETERED,true)))==JobScheduler.RESULT_SUCCESS)
                    return "";
            }catch(RuntimeException ignored){}
            pause(p,id,"Allow background activity in Android settings, then resume the backup.");
            return "Android couldn’t start the backup.";
        }finally{Engine.running.set(false);}
    }
    static synchronized boolean pause(SharedPreferences p,String id,String why){
        return pause(p,id,why,Interruptions.Event.BLOCKED);
    }
    static synchronized boolean pause(SharedPreferences p,String id,String why,Interruptions.Event event){
        if(!owns(p,id))return false;
        return Interruptions.add(p,p.edit(),event).putBoolean(RUN,false).putString(NOTE,why).remove(WAIT).commit();
    }
    static synchronized void stop(Context c,String id,boolean discard){
        SharedPreferences p=Vault.prefs(c);
        if(!owns(p,id))return;
        pause(p,id,"Your place is saved.",discard?Interruptions.Event.CANCELED:Interruptions.Event.PAUSED);
        if(discard)clear(p,"Backup canceled. Your saved messages and Gmail index are safe.");
        for(int job:new int[]{JOB,CONTINUATION})try{c.getSystemService(JobScheduler.class).cancel(job);}catch(RuntimeException ignored){}
    }
    static boolean clear(SharedPreferences p,String report){return clear(p,report,null);}
    static boolean clear(SharedPreferences p,String report,String finished){
        return clear(p.edit(),report,finished);
    }
    static boolean complete(SharedPreferences p,String report,PlanPage.Totals totals,String scope){
        SharedPreferences.Editor e=p.edit().putLong("backfill.result.held",totals.held)
            .putLong("backfill.result.pending",totals.pending).putLong("backfill.result.verified",totals.verified)
            .putLong("backfill.result.matched",totals.matched).putLong("backfill.result.when",System.currentTimeMillis())
            .putString("backfill.result.report",report);
        return clear(e,report,totals.held==0&&totals.pending==0&&p.getLong("previewUncertain",0)==0?scope:null);
    }
    private static boolean clear(SharedPreferences.Editor e,String report,String finished){
        e.putString("last",report).remove("approved").remove(SLICE);
        if(finished!=null)e.putString(PhoneWindow.FINISHED,finished);else e.remove(PhoneWindow.FINISHED);
        for(String k:new String[]{TOKEN,RUN,SCOPE,STAMP,UNMETERED,TOTAL,KIND,SLOT,DONE,VERIFIED,NOTE,RETRIES,LAST,ATTEMPTS,UNSURE,WAIT,DISPLAY,LAUNCHED})e.remove(k);
        return e.commit();
    }
    // Pre-34 jobs voluntarily yield before the OS time limit. This is a normal
    // continuation. A separate job ID avoids replacing a still-ending attempt.
    static synchronized boolean continueLater(SharedPreferences p,String id){
        if(!active(p,id))return false;
        if(p.edit().putBoolean(SLICE,true).putString(WAIT,"Waiting for Android to continue.").commit())return true;
        pause(p,id,"Couldn’t save progress. Check phone storage.");return false;
    }
    static synchronized boolean scheduleNext(Context c,String id,int previousJob){
        SharedPreferences p=Vault.prefs(c);
        if(Build.VERSION.SDK_INT>=34||!active(p,id)||!p.getBoolean(SLICE,false))return false;
        int next=previousJob==JOB?CONTINUATION:JOB;
        try{
            if(c.getSystemService(JobScheduler.class).schedule(job(c,id,p.getBoolean(UNMETERED,true),next))==JobScheduler.RESULT_SUCCESS){
                p.edit().remove(SLICE).apply();return true;
            }
        }catch(RuntimeException ignored){}
        pause(p,id,"Android paused the backup. Tap Resume.");
        return false;
    }
    static synchronized boolean retry(SharedPreferences p,String id,String why){
        return retry(p,id,why,Interruptions.Event.NETWORK);
    }
    static synchronized boolean retry(SharedPreferences p,String id,String why,Interruptions.Event event){
        if(!active(p,id))return false;
        if(Interruptions.add(p,p.edit(),event).remove(SLICE).putString(NOTE,why).putInt(RETRIES,p.getInt(RETRIES,0)+1)
            .putString(WAIT,"Android will retry automatically.").commit())return true;
        pause(p,id,"Couldn’t save progress. Check phone storage.");
        return false;
    }
    static String counts(long done,long total,long confirmed){
        return String.format(Locale.US,"%,d of %,d checked  ·  %,d left\n%,d verified in Gmail",done,total,Math.max(0,total-done),confirmed);
    }
    static String summary(SharedPreferences p,boolean running,boolean scheduled){
        String s=running&&!Engine.status.isEmpty()?Engine.status:counts(p.getLong(DISPLAY,0),p.getLong(TOTAL,0),p.getLong(VERIFIED,0));
        if(!running&&p.getBoolean(RUN,false))s+="\n"+(scheduled?p.getString(WAIT,"Waiting for Android."):
            "Android stopped the job. Tap Resume to continue.");
        long last=p.getLong(LAST,0);
        if(last>0)s+="\nLast saved  ·  "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(last));
        int attempts=p.getInt(ATTEMPTS,0),retries=p.getInt(RETRIES,0);
        s+="\n"+(p.getBoolean(UNMETERED,true)?"Unmetered only":"Any network");
        if(attempts>0)s+="  ·  Run "+attempts;
        if(retries>0)s+="  ·  Retries "+retries;
        String why=p.getString(NOTE,"");
        return why.isEmpty()?s:s+"\n"+(running?"Last stop  ·  ":"")+why;
    }
}
