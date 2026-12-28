// SMS Backup+ Private 3.12.1. Apache-2.0.
package sms.backup.plus.service;

import android.content.SharedPreferences;
import android.os.SystemClock;
import com.sun.mail.iap.CommandFailedException;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Manual and scheduled backups. The producer owns the phone cursor, filters, checkpoint and
 * progress. A session has one outstanding task, one private file and at most
 * four unverified APPENDUIDs. No other thread touches its IMAP state while
 * running. All use the same account DB, with atomic reservations before send.
 */
final class UploadPool implements AutoCloseable {
    static final int MAX=4, GROUP=4;
    static final long QUIET=15*60_000L;
    private static final long LARGE=1024L*1024;
    static String cooldown(String email){return "backfill.cooldown."+Match.sha(email);}
    static void slow(SharedPreferences p,String email){
        p.edit().putLong(cooldown(email),System.currentTimeMillis()+QUIET).commit();
    }
    static void recovery(SharedPreferences p,String email){
        String key=cooldown(email);
        long deadline=System.currentTimeMillis()+UploadPace.PROBE;
        if(p.getLong(key,0)<deadline)p.edit().putLong(key,deadline).commit();
    }
    static boolean limited(Exception e){
        return e instanceof Mailbox.Limited||e instanceof Mailbox.Refusal&&((Mailbox.Refusal)e).temporary||
            e instanceof CommandFailedException&&Mailbox.busy((CommandFailedException)e);
    }
    private final Transfer transfer;
    private final Engine engine;
    private final PreviewCache previews;
    private final TransferMeter meter;
    private final Index index;
    private final Transfer.Connection connect;
    private final File dir;
    private final ExecutorService workers;
    private final List<Lane> lanes=new ArrayList<>();
    private final BlockingQueue<Lane> finished=new LinkedBlockingQueue<>();
    private final AtomicReference<Throwable> failure=new AtomicReference<>();
    private final int max;
    private int turn;
    private final UploadPace pace;
    private volatile boolean stopping,single;

    UploadPool(Transfer t,Index index,Mailbox primary,Transfer.Connection connect,int ceiling){
        this(t,t.engine,index,primary,connect,ceiling);
    }
    UploadPool(Engine auto,Index index,Mailbox primary,Transfer.Connection connect){
        this(null,auto,index,primary,connect,MAX);
    }
    private UploadPool(Transfer t,Engine owner,Index index,Mailbox primary,Transfer.Connection connect,int ceiling){
        if(t==null&&!owner.automatic)throw new IllegalArgumentException();
        engine=owner;transfer=t;meter=t==null?new TransferMeter():t.meter;this.index=index;this.connect=connect;
        dir=engine.ctx.getCacheDir();
        previews=new PreviewCache(engine.ctx,engine.email);
        long remaining=engine.prefs.getLong(cooldown(engine.email),0)-System.currentTimeMillis();
        pace=new UploadPace(ceiling,SystemClock.elapsedRealtime(),remaining);
        max=pace.cap;
        single=max==1||remaining>0;
        workers=Executors.newFixedThreadPool(max,r->new Thread(r,"archive-upload"));
        lanes.add(new Lane(primary,0));
        pace.report(meter,1);
    }
    private static File part(File dir,int i){return new File(dir,"archive-part-"+i+".tmp");}
    static void clean(File dir){
        for(int i=0;i<MAX;i++)part(dir,i).delete();
    }
    private static void raise(Throwable error)throws Exception{
        if(error instanceof Error)throw (Error)error;
        if(error instanceof Exception)throw (Exception)error;
        if(error!=null)throw new IllegalStateException(error);
    }
    private void check()throws Exception{
        raise(failure.get());
        if(stopping)throw new Match.Stop("Transfer stopped.");
        engine.active();
    }
    private void expand()throws Exception{
        check();
        Mailbox box;
        try{
            box=new Mailbox(connect.open(engine.email),null,msg->{});
        }catch(Exception error){
            // No APPEND or reservation here. Keep the healthy sessions working.
            check();
            boolean limit=limited(error);
            if(limit)slow(engine.prefs,engine.email);
            pace.loginFailure(lanes.size(),SystemClock.elapsedRealtime(),limit,Transfer.temporary(error));
            return;
        }
        box.beforeWrite=engine::active;
        lanes.add(new Lane(box,lanes.size()));
        pace.opened();
    }
    private int resize()throws Exception{
        int goal=pace.desired(SystemClock.elapsedRealtime());
        if(lanes.size()<goal&&turn>=lanes.size()){
            expand();
            goal=pace.desired(SystemClock.elapsedRealtime());
        }
        if(lanes.size()>goal){
            // A departing worker must finish its write AND all UID checks first.
            // drain() also consumes every completion so take() cannot reuse it.
            drain();
            goal=pace.desired(SystemClock.elapsedRealtime());
            while(lanes.size()>goal)lanes.remove(lanes.size()-1).box.close();
        }
        single=goal==1;
        pace.report(meter,lanes.size());
        return lanes.size();
    }
    boolean offer(Match.Stamp stamp,File ready,boolean media)throws Exception{
        check();
        for(Lane lane:lanes)if(lane.task!=null&&lane.task.isDone())lane.join();
        int width=resize();
        int preferred=turn%width;
        Lane chosen=lanes.get(preferred);
        for(int i=1;i<width&&chosen.task!=null;i++){
            Lane candidate=lanes.get((preferred+i)%width);
            if(candidate.task==null||candidate.task.isDone()){chosen=candidate;break;}
        }
        // A video on one connection must not block shorter messages on
        // other connections. Each task posts exactly one completion.
        if(chosen.task!=null&&!chosen.task.isDone())chosen=finished.take();
        chosen.join();
        check();
        if(!ready.renameTo(chosen.file))throw new Device.Storage();
        // Reserve on the producer, in phone order. The next row can refer
        // to this row's sent time before a network task would have started.
        int length=chosen.box.prepare(stamp,chosen.file);
        check();
        if(!index.reserve(stamp)){chosen.file.delete();return false;}
        chosen.uncertain=true;
        chosen.start(stamp,media,length);
        turn++;
        if(max==1)chosen.join();
        return true;
    }
    /** No scan, type change or durable page advance may cross this barrier. */
    void drain()throws Exception{
        for(Lane lane:lanes)lane.join();
        check();
        for(Lane lane:lanes)if(!lane.proofs.isEmpty())lane.start(null,false,0);
        for(Lane lane:lanes)lane.join();
        check();
    }
    final class Lane {
        final Mailbox box;
        final File file;
        final List<Mailbox.Receipt> proofs=new ArrayList<>(GROUP);
        Future<Integer> task;
        long oldest;
        boolean uncertain;
        int delayed;
        long smallMs=-1,checkMs=-1;
        Lane(Mailbox box,int i){this.box=box;box.previews=previews;file=part(dir,i);}
        void start(Match.Stamp stamp,boolean media,int bytes){
            task=workers.submit(()->{
                try{
                    if(stamp==null)return flush();
                    long start=SystemClock.elapsedRealtime();
                    try{
                        Mailbox.Receipt receipt=box.appendPrepared(stamp,file,bytes);
                        proofs.add(receipt);receipt.stage(file);
                    }catch(Mailbox.MissingReceipt missing){
                        // APPEND may already be durable. Leave the reservation in SQLite.
                        uncertain=false;
                        delayed++;
                        return 0;
                    }catch(Mailbox.Refusal no){
                        // Only a tagged APPEND NO permits releasing this identity.
                        index.refused(stamp);uncertain=false;
                        if(no.tooBig&&!no.temporary){
                            index.held(stamp.kind,stamp.ms,"Too large for Gmail");
                            if(transfer!=null)Interruptions.event(transfer.p,transfer.id,Interruptions.Event.LARGE);
                            else engine.needsReview=true;
                            return 0;
                        }
                        throw no;
                    }
                    uncertain=false;
                    long now=SystemClock.elapsedRealtime();
                    meter.appended(now-start,bytes,media);
                    if(bytes<=256*1024)smallMs=now-start;
                    if(proofs.size()==1)oldest=start;
                    if(proofs.size()>=GROUP||single||
                        bytes>=LARGE||now-oldest>=10_000)return flush();
                    return 0;
                }catch(Throwable err){
                    failure.compareAndSet(null,err);
                    throw err;
                }finally{try{file.delete();}finally{finished.add(this);}}
            });
        }
        int flush()throws Exception{
            uncertain=true;
            long start=SystemClock.elapsedRealtime();
            List<Mailbox.Receipt> verified=proofs;
            try{box.verify(proofs);}
            catch(Mailbox.MissingReceipt incomplete){
                // Recheck each UID separately, never trust an incomplete group. Other
                // malformed replies, a wrong identity or a broken connection still abort.
                verified=new ArrayList<>(proofs.size());
                for(Mailbox.Receipt r:proofs){
                    engine.active();
                    try{box.verify(Collections.singletonList(r));verified.add(r);}
                    catch(Mailbox.MissingReceipt absent){delayed++;}
                }
            }
            int n=verified.size();
            long elapsed=SystemClock.elapsedRealtime()-start;
            checkMs=elapsed;
            if(n>0){
                index.confirmBatch(verified);
                for(Mailbox.Receipt receipt:verified)receipt.publish();
                meter.verified(elapsed,n);
            }
            uncertain=false;
            proofs.clear();
            return n;
        }
        void join()throws Exception{
            if(task==null)return;
            int n;
            try{n=task.get();}
            catch(ExecutionException e){raise(failure.get());raise(e.getCause());return;}
            finished.remove(this);
            task=null;
            pace.sample(n,delayed,smallMs,checkMs,SystemClock.elapsedRealtime());
            smallMs=checkMs=-1;
            if(n>0){if(transfer!=null)transfer.confirmed(n);else engine.written+=n;}
            if(delayed>0){
                int count=delayed;delayed=0;
                if(transfer==null){
                    engine.flight=true;engine.needsReview=true;
                    throw Mailbox.uncertain();
                }
                transfer.delayed(count);
            }
        }
    }
    @Override public void close(){
        stopping=true;
        workers.shutdown();
        // Do not surrender the single-writer token or close SQLite underneath
        // a still-running task. JobService cancels the tracked sockets on stop.
        boolean interrupted=false;
        for(;;)try{
            if(workers.awaitTermination(1,TimeUnit.SECONDS))break;
        }catch(InterruptedException e){interrupted=true;}
        for(Lane lane:lanes){
            if(transfer==null){
                if(lane.uncertain||!lane.proofs.isEmpty()||lane.delayed>0){
                    engine.flight=true;engine.needsReview=true;
                }
            }else if(lane.uncertain)transfer.unconfirmed=true;
            lane.file.delete();
            if(lane!=lanes.get(0))lane.box.close();
        }
        if(interrupted)Thread.currentThread().interrupt();
    }
}
