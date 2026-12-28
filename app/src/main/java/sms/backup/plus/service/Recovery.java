// SMS Backup+ Private 3.12. Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import android.net.Network;
import android.os.*;
import com.sun.mail.imap.protocol.IMAPProtocol;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static sms.backup.plus.service.Backfill.*;

/** One writer for the entire Android job. A reconnect starts only after
 * the previous pool, connections and database have closed. */
final class Recovery {
    static final long STALL=180_000L;
    static final long[] DELAYS={2_000L,5_000L,15_000L};
    interface Login {IMAPProtocol open(String email,JobSockets sockets)throws Exception;}
    interface Wait {void sleep(long ms);}
    static final class Window {
        final long jobStart;
        final JobSockets sockets=new JobSockets();
        volatile boolean stalled,changedNetwork;
        private boolean done;
        private long pulse;
        Window(long jobStart){this.jobStart=jobStart;pulse=SystemClock.elapsedRealtime();}
        synchronized void progress(){if(!stalled&&!done)pulse=SystemClock.elapsedRealtime();}
        synchronized void inspect(long now){
            if(!done&&!stalled&&now-pulse>=STALL){
                stalled=true;
                // Only a socket close. Never start a second writer from this thread.
                sockets.cancel();
            }
        }
        synchronized void finish(){done=true;}
    }
    private volatile Window current;
    private volatile boolean canceled;
    private final Wait wait;
    Recovery(){this(SystemClock::sleep);}
    Recovery(Wait wait){this.wait=wait;}
    void cancel(){
        canceled=true;
        Window w=current;
        if(w!=null)w.sockets.cancel();
    }
    void networkChanged(Network assigned){
        Window w=current;
        if(w!=null&&w.sockets.network!=null&&!w.sockets.network.equals(assigned)){
            w.changedNetwork=true;
            w.sockets.cancel();
        }
    }
    void inspect(long now){
        Window w=current;
        if(w!=null)w.inspect(now);
    }
    private boolean ready(SharedPreferences p,String id,BooleanSupplier stopped){
        return !canceled&&!stopped.getAsBoolean()&&active(p,id)&&!Engine.stop;
    }
    boolean run(Context c,String id,BooleanSupplier stopped,Mailbox.Progress display,Login login,int width){
        SharedPreferences p=Vault.prefs(c);
        int failures=0;
        long origin=SystemClock.elapsedRealtime();
        ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor(r->new Thread(r,"archive-watch"));
        try{
            timer.scheduleWithFixedDelay(()->inspect(SystemClock.elapsedRealtime()),10,10,TimeUnit.SECONDS);
            while(ready(p,id,stopped)){
                Window w=new Window(origin);
                current=w;
                Transfer attempt=new Transfer(c,id,()->canceled||stopped.getAsBoolean(),display);
                attempt.window=w;
                boolean again;
                try{
                    if(!ready(p,id,stopped))return false;
                    again=attempt.run(email->login.open(email,w.sockets),width);
                }finally{
                    w.finish();current=null;w.sockets.close();
                }
                if(!again||!ready(p,id,stopped))return false;
                if(!attempt.reconnect)return true; // quotas, OS handoff, integrity stop or actual rate limit
                if(attempt.madeProgress)failures=0;
                if(failures>=DELAYS.length){
                    Interruptions.event(p,id,Interruptions.Event.WAIT);
                    return true;
                }
                long delay=DELAYS[failures++];
                if(Build.VERSION.SDK_INT<34&&SystemClock.elapsedRealtime()-origin+delay>=420_000)
                    return continueLater(p,id);
                String msg="Reconnecting in "+(delay/1000)+" seconds…";
                Engine.status=msg;
                try{display.say(msg);}catch(Match.Stop ignored){return ready(p,id,stopped);}
                for(long left=delay;left>0&&ready(p,id,stopped);left-=250)wait.sleep(Math.min(250,left));
            }
            return false;
        }finally{timer.shutdownNow();}
    }
}
