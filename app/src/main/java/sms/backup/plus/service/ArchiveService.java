// Private edition of SMS Backup+, Apache 2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.os.*;
import sms.backup.plus.R;

public final class ArchiveService extends Service {
    private static final String CHANNEL="archive_progress";
    private static final int NOTICE=913;
    private volatile boolean cancelled;
    private JobSockets sockets;
    private android.net.Uri stopUri;
    private void cancel(){cancelled=true;if(sockets!=null)sockets.cancel();}
    private NotificationManager manager;
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onCreate(){
        super.onCreate();
        manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Backup progress",NotificationManager.IMPORTANCE_LOW));
    }
    private Notification notice(String text){
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,ArchiveActivity.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,ArchiveService.class).setAction("stop").setData(stopUri),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_private_status)
            .setContentTitle("SMS Archive").setContentText(text.split("\n")[0])
            .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(new Notification.Action.Builder(null,"Stop",stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null){stopSelf();return START_NOT_STICKY;}
        String mode=intent.getAction();
        if("stop".equals(mode)){
            if(manual&&stopUri!=null&&stopUri.equals(intent.getData()))cancel();
            if(!manual)stopSelf();
            return START_NOT_STICKY;
        }
        if(Backfill.exists(Vault.prefs(this))||Engine.APPLY.equals(mode)||Engine.AUTO.equals(mode)||!Engine.running.compareAndSet(false,true)){
            if(!manual)stopSelf();
            return START_NOT_STICKY;
        }
        manual=true;cancelled=false;Engine.stop=false;
        stopUri=android.net.Uri.parse("archive:///stop/"+java.util.UUID.randomUUID());
        JobSockets session=new JobSockets();sockets=session;
        Engine.status="Starting…";
        try{
            startForeground(NOTICE,notice(Engine.status));
        }catch(RuntimeException e){
            Vault.prefs(this).edit().putString("last","Android paused the check. Reopen the app and try again.").apply();
            finishJob();return START_NOT_STICKY;
        }
        new Thread(()->{
            PowerManager.WakeLock lock=null;
            try{
                lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"SMSBackup:archive");
                lock.setReferenceCounted(false);
                lock.acquire(2*60*60*1000L);
                Engine engine=new Engine(this,mode,()->cancelled,s->manager.notify(NOTICE,notice(s)));
                engine.labelGrant=intent.getStringExtra(LabelSetup.EXTRA);
                engine.sockets=session;engine.run();
            }catch(RuntimeException e){
                Vault.prefs(this).edit().putString("last","Check permissions and phone storage, then try again.").apply();
            }finally{
                session.close();
                if(lock!=null&&lock.isHeld())lock.release();
                new Handler(Looper.getMainLooper()).post(this::finishJob);
            }
        },"archive").start();
        return START_NOT_STICKY;
    }
    private boolean manual;
    private void finishJob(){
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();manual=false;
        Engine.running.set(false);
    }
    @Override public void onTimeout(int id,int type){
        cancel();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){cancel();super.onDestroy();}
}
