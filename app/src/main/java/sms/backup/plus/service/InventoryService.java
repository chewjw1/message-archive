// SMS Backup+ Private 3.9. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.Intent;
import android.net.Uri;
import android.os.*;
import sms.backup.plus.R;

/** Foreground host for an explicitly accepted read-only inventory. */
public final class InventoryService extends Service {
    private static final String CHANNEL="gmail_coverage_progress";
    private static final String PAUSE=sms.backup.plus.BuildConfig.APPLICATION_ID+".PAUSE_INVENTORY";
    private static final int NOTICE=939;
    private final Handler main=new Handler(Looper.getMainLooper());
    private NotificationManager manager;
    private volatile String current;
    private volatile boolean stopping;
    private long lastUpdate;

    @Override public IBinder onBind(Intent intent){return null;}
    private Notification notice(String token,String progress){
        Intent open=new Intent(this,InventoryActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent show=PendingIntent.getActivity(this,NOTICE,open,PendingIntent.FLAG_IMMUTABLE);
        Intent pause=new Intent(this,InventoryService.class).setAction(PAUSE)
            .setData(Uri.parse("archive:///coverage").buildUpon().appendPath(token).build())
            .putExtra("token",token);
        PendingIntent stop=PendingIntent.getService(this,NOTICE,pause,PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_private_status)
            .setContentTitle("Checking your Gmail archive")
            .setContentText(progress.split("\n",2)[0])
            .setStyle(new Notification.BigTextStyle().bigText(progress))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(show)
            .addAction(new Notification.Action.Builder(null,"Pause",stop).build()).build();
    }
    private void update(String token,String report){
        if(stopping||!token.equals(current))return;
        long now=SystemClock.elapsedRealtime();
        if(now-lastUpdate<1200)return;
        lastUpdate=now;
        try{manager.notify(NOTICE,notice(token,report));}catch(RuntimeException ignored){}
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        String token=intent==null?null:intent.getStringExtra("token");
        if(token==null||token.isEmpty()||current!=null||PAUSE.equals(intent.getAction())){
            if(current==null)stopSelf(id);
            else if(current.equals(token)&&PAUSE.equals(intent.getAction()))pause();
            return START_NOT_STICKY;
        }
        if(!InventoryRun.claim(token)){stopSelf(id);return START_NOT_STICKY;}
        current=token;stopping=false;lastUpdate=0;
        try{
            manager=getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Gmail coverage",NotificationManager.IMPORTANCE_LOW));
            startForeground(NOTICE,notice(token,"Starting scan…"));
            new Thread(()->work(token),"archive-coverage").start();
        }catch(RuntimeException|OutOfMemoryError unavailable){
            try{InventoryRun.failed(this,token);}finally{finish(token);}
        }
        return START_NOT_STICKY;
    }
    private void work(String token){
        PowerManager.WakeLock lock=null;
        try{
            try{
                lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"SMSBackup:coverage");
                lock.setReferenceCounted(false);
                lock.acquire(2*60*60*1000L);
            }catch(RuntimeException unavailable){
                InventoryRun.failed(this,token);
                return;
            }
            InventoryRun.execute(this,token,progress->update(token,progress));
        }finally{
            try{if(lock!=null&&lock.isHeld())lock.release();}
            finally{main.post(()->finish(token));}
        }
    }
    private void finish(String token){
        if(!token.equals(current))return;
        current=null;
        try{stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
        finally{InventoryRun.finish(token);}
    }
    private void pause(){
        if(current==null||stopping)return;
        stopping=true;
        InventoryRun.stop();
    }
    @Override public void onTimeout(int id,int type){
        pause();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){
        // The worker still owns the inventory lock while sockets and SQLite unwind.
        pause();super.onDestroy();
    }
}
