// SMS Backup+ Private 3.8. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.net.*;
import android.os.*;
import sms.backup.plus.R;
import static sms.backup.plus.service.Backfill.*;

/** Each start owns one worker. The worker retains the writer lock until its IMAP
 * connection has closed, including after a system stop during an in-flight APPEND. */
public final class BackfillJob extends JobService {
    private static final String CHANNEL="archive_progress";
    private static final int NOTICE=936;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Attempt current;
    private NotificationManager manager;
    public static final class Pause extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent i){
            if(i.getData()!=null)Backfill.stop(c,i.getData().getLastPathSegment(),false);
        }
    }
    @Override public void onCreate(){
        super.onCreate();manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Backup progress",NotificationManager.IMPORTANCE_LOW));
    }
    Notification notice(String id,String text){
        PendingIntent open=PendingIntent.getActivity(this,36,new Intent(this,ArchiveActivity.class),PendingIntent.FLAG_IMMUTABLE);
        Intent intent=new Intent(this,Pause.class).setData(Uri.parse("archive:///pause/"+id));
        PendingIntent action=PendingIntent.getBroadcast(this,37,intent,PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_private_status)
            .setContentTitle("Backing up to Gmail").setContentText(text.split("\n")[0])
            .setStyle(new Notification.BigTextStyle().bigText(text)).setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open)
            .addAction(new Notification.Action.Builder(null,"Pause",action).build()).build();
    }
    static final class Attempt {
        final JobParameters params;
        final String id;
        volatile boolean stopped;
        final Recovery recovery=new Recovery();
        Attempt(JobParameters params){this.params=params;id=params.getExtras().getString(TOKEN,"");}
    }
    private void show(Attempt a,String text){
        if(a.stopped||current!=a||!active(Vault.prefs(this),a.id))return;
        Notification n=notice(a.id,text);
        if(Build.VERSION.SDK_INT>=34)setNotification(a.params,NOTICE,n,JOB_END_NOTIFICATION_POLICY_REMOVE);
        else manager.notify(NOTICE,n);
    }
    private void dismiss(){if(Build.VERSION.SDK_INT<34)manager.cancel(NOTICE);}
    @Override public boolean onStartJob(JobParameters params){
        Attempt a=new Attempt(params);
        SharedPreferences p=Vault.prefs(this);
        if(!active(p,a.id))return false;
        // Process loss between scheduling a continuation and finishing the old
        // job can leave both pre-34 jobs pending. Only one may own the queue.
        if(current!=null&&!current.stopped&&current.id.equals(a.id))return false;
        current=a;
        try{show(a,"Opening your backup…");}
        catch(RuntimeException ex){current=null;pause(p,a.id,"Check notification access, then resume the backup.");return false;}
        if(!Engine.running.compareAndSet(false,true)){
            main.post(()->finish(a,active(p,a.id)));
            return true;
        }
        Engine.stop=false;Engine.status="Opening your backup…";
        new Thread(()->{
            boolean again=false;
            try{
                again=a.recovery.run(getApplicationContext(),a.id,()->a.stopped,
                    msg->main.post(()->{
                        try{show(a,msg);}catch(RuntimeException ignored){}
                    }),(email,session)->{
                    int mask=p.getInt("mask",7);
                    if(((mask&3)!=0&&checkSelfPermission(android.Manifest.permission.READ_SMS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                        ||((mask&4)!=0&&checkSelfPermission(android.Manifest.permission.READ_CALL_LOG)!=android.content.pm.PackageManager.PERMISSION_GRANTED))
                        throw new SecurityException();
                    JobSockets sockets=session.forJob(this,a.params.getNetwork(),p.getBoolean(UNMETERED,true));
                    if(a.stopped||!active(p,a.id))throw new Match.Stop("Backup stopped.");
                    return Mailbox.connect(email,Vault.open(this,email),sockets);
                },UploadPool.MAX);
            }catch(RuntimeException ex){
                if(!a.stopped&&active(p,a.id))pause(p,a.id,"Check app permissions, then resume the backup.");
            }finally{
                a.recovery.cancel();
                Engine.running.set(false);
                final boolean retry=again;
                main.post(()->finish(a,retry));
            }
        },"archive-backfill").start();
        return true;
    }
    private void finish(Attempt a,boolean again){
        if(a.stopped||current!=a)return;
        current=null;dismiss();
        SharedPreferences p=Vault.prefs(this);
        boolean next=again&&active(p,a.id)&&Build.VERSION.SDK_INT<34&&p.getBoolean(SLICE,false);
        // Hand off before completing the current job to survive process loss.
        if(next)scheduleNext(this,a.id,a.params.getJobId());
        jobFinished(a.params,!next&&again&&active(p,a.id));
    }
    static boolean interrupted(SharedPreferences p,String id,int reason){
        if(!active(p,id))return false;
        if(Build.VERSION.SDK_INT>=31&&(reason==JobParameters.STOP_REASON_USER||reason==JobParameters.STOP_REASON_CANCELLED_BY_APP)){
            pause(p,id,"Stopped by request. Tap Resume to continue.",Interruptions.Event.PAUSED);return false;
        }
        String why="Android paused the backup"+(reason<0?".":" (reason "+reason+").");
        Interruptions.Event event=Interruptions.Event.OS;
        if(Build.VERSION.SDK_INT>=31)switch(reason){
            case JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY:
                why="Network disconnected.";event=Interruptions.Event.NETWORK;break;
            case JobParameters.STOP_REASON_TIMEOUT:
                why="Android ended this run at its time limit.";event=Interruptions.Event.TIME;break;
            case JobParameters.STOP_REASON_QUOTA:
                why="Android limited background time.";event=Interruptions.Event.POWER;break;
            case JobParameters.STOP_REASON_BACKGROUND_RESTRICTION:
                why="Android restricted background activity.";event=Interruptions.Event.POWER;break;
            case JobParameters.STOP_REASON_DEVICE_STATE:
                why="Android paused background activity.";event=Interruptions.Event.POWER;break;
            case JobParameters.STOP_REASON_PREEMPT:why="Android scheduled other work first.";break;
        }
        return retry(p,id,why,event);
    }
    @Override public void onNetworkChanged(JobParameters params){
        Attempt a=current;
        if(a!=null&&a.params.getJobId()==params.getJobId()&&a.id.equals(params.getExtras().getString(TOKEN,"")))
            a.recovery.networkChanged(params.getNetwork());
    }
    @Override public boolean onStopJob(JobParameters params){
        Attempt a=current;
        if(a==null||a.params.getJobId()!=params.getJobId()||!a.id.equals(params.getExtras().getString(TOKEN,"")))return false;
        a.stopped=true;a.recovery.cancel();current=null;dismiss();
        return interrupted(Vault.prefs(this),a.id,Build.VERSION.SDK_INT>=31?params.getStopReason():-1);
    }
    @Override public void onDestroy(){
        if(current!=null){current.stopped=true;current.recovery.cancel();current=null;dismiss();}
        super.onDestroy();
    }
}
