// SMS Backup+ Private 3.17.2. Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.work.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** One login-bound, unmetered job. WorkManager owns retries after process death.
 * Only digests are placed in WorkManager. Credentials never leave the vault. */
public class GroupWorker extends Worker {
    static final String NAME="private.groups.3172",CHANGED=NAME+".changed";
    static final AtomicBoolean REPAIRING=new AtomicBoolean();
    private volatile LetterReader network;
    public GroupWorker(@NonNull Context context,@NonNull WorkerParameters params){super(context,params);}
    static String session(SharedPreferences p){
        String a=p.getString("account","");
        return a.isEmpty()||!p.contains("sealed")?"":Match.sha(a+"/"+Backfill.login(p));
    }
    static String owner(Context c){return Match.sha(MessageFilter.settings(c).getString("self",""));}
    static boolean busy(SharedPreferences p){
        return Engine.running.get()||InventoryRun.busy()||
                (Backfill.exists(p)&&p.getBoolean(Backfill.RUN,false));
    }
    static OneTimeWorkRequest request(String session){
        Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true).build();
        return new OneTimeWorkRequest.Builder(GroupWorker.class).setConstraints(constraints)
            .setInputData(new Data.Builder().putString("scope",session).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR,30,TimeUnit.SECONDS)
            .addTag(NAME).build();
    }
    static void schedule(Context c){
        SharedPreferences p=Vault.prefs(c);
        String identity=session(p);
        if(identity.isEmpty()||!c.getDatabasePath("coverage39-"+Match.sha(p.getString("account",""))+".db").isFile())return;
        try{
            WorkManager.getInstance(c).enqueueUniqueWork(NAME+"."+identity,ExistingWorkPolicy.KEEP,request(identity));
        }catch(IllegalStateException unavailable){/* Next launch or coverage publication tries again. */}
    }
    static void cancel(Context c){
        try{WorkManager.getInstance(c).cancelAllWorkByTag(NAME);}catch(IllegalStateException ignored){}
    }
    @Override public void onStopped(){
        LetterReader n=network;if(n!=null)n.close();super.onStopped();
    }
    java.util.Map<String,byte[]> headers(LetterReader reader,java.util.List<String> ids)throws Exception{
        return reader.browse().groupHeaders(ids);
    }
    @NonNull @Override public Result doWork(){
        Context c=getApplicationContext();
        SharedPreferences p=Vault.prefs(c);
        String identity=getInputData().getString("scope"),email=p.getString("account","");
        if(identity==null||identity.isEmpty()||!identity.equals(session(p)))return Result.success();
        if(!c.getDatabasePath("coverage39-"+Match.sha(email)+".db").isFile())return Result.success();
        if(busy(p)||!REPAIRING.compareAndSet(false,true))return Result.retry();
        long until=SystemClock.elapsedRealtime()+240000L;
        String stamp=owner(c);
        Mailbox.Guard guard=()->{
            if(isStopped()||Thread.currentThread().isInterrupted()||!identity.equals(session(p))||
               !stamp.equals(owner(c))||busy(p))throw new Match.Stop("Grouping paused.");
        };
        GroupSweep sweep=null;
        try{
            guard.check();
            try(Catalog catalog=new Catalog(c,email)){
                if(catalog.number("active")==0)return Result.success();
                try(History h=new History(catalog);LetterReader reader=new LetterReader(c,email)){
                    network=reader;guard.check();
                    h.prepare(n->{if(isStopped()||busy(p)||!identity.equals(session(p)))throw new IllegalStateException();});
                    guard.check();
                    sweep=new GroupSweep(h,new NameBook(c).self,stamp);
                    int committed=0;
                    while(sweep.step(ids->headers(reader,ids),guard)){
                        if(sweep.moved>0&&(committed==0||committed%8==0))notifyChange(p,identity);
                        committed++;
                        if(SystemClock.elapsedRealtime()>=until)return Result.retry();
                    }
                    return Result.success();
                }
            }
        }catch(Exception problem){
            if(!identity.equals(session(p)))return Result.success();
            // On failure no cursor is advanced. A paused run can resume after reboot.
            return Result.retry();
        }finally{
            network=null;REPAIRING.set(false);
            if(sweep!=null&&sweep.moved>0)notifyChange(p,identity);
        }
    }
    private static void notifyChange(SharedPreferences p,String expected){
        if(expected.equals(session(p)))p.edit().putLong(CHANGED,SystemClock.elapsedRealtimeNanos()).apply();
    }
}
