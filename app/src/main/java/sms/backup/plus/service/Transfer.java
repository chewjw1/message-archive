// SMS Backup+ Private 3.8.2. Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import android.os.SystemClock;
import com.sun.mail.iap.*;
import com.sun.mail.imap.protocol.IMAPProtocol;
import java.util.*;
import java.util.function.BooleanSupplier;
import sms.backup.plus.mail.DataType;
import static sms.backup.plus.service.Backfill.*;

/** One JobScheduler attempt, with a fresh IMAP session. No credentials in job extras. */
final class Transfer {
    interface Connection {IMAPProtocol open(String account)throws Exception;}
    final SharedPreferences p;
    final String id;
    final Engine engine;
    final BooleanSupplier stopped;
    final Mailbox.Progress display;
    static volatile TransferMeter live;
    TransferMeter meter;
    UploadPool uploads;
    boolean unconfirmed,reconnect,madeProgress,returning;
    Recovery.Window window;
    private int consecutiveMissing;
    private boolean recordedDelay;
    private static final class Recheck extends Mailbox.Retry{
        Recheck(){super("Checking delayed confirmations.");}
    }
    private void heartbeat(){if(window!=null)window.progress();}
    private void progressSaved(){
        heartbeat();
        if(!madeProgress&&returning)Interruptions.event(p,id,Interruptions.Event.RETURNED);
        madeProgress=true;
        consecutiveMissing=0;
    }
    void delayed(int n)throws Match.Stop{
        engine.active();
        // These rows are already reserved. They count as checked, never as saved.
        checked+=n;
        consecutiveMissing+=n;
        heartbeat();
        if(!recordedDelay){
            Interruptions.event(p,id,Interruptions.Event.DELAYED);
            recordedDelay=true;
        }
        synchronized(Backfill.class){
            engine.active();
            p.edit().putLong(DISPLAY,checked).apply();
        }
        Engine.status=status();
        // If the entire session stops providing proof, don't turn a network
        // failure into thousands of pending writes. Reopen and reconcile first.
        if(consecutiveMissing>=3){unconfirmed=true;throw new Recheck();}
    }
    long started,baseTime,uploadTarget,checked,total,verified,lastSaved;
    String phase="Checking Gmail…";
    Transfer(Context c,String id,BooleanSupplier stopped,Mailbox.Progress display){
        this.id=id;this.stopped=stopped;this.display=display;
        p=Vault.prefs(c);
        engine=new Engine(c,Engine.APPLY,()->stopped.getAsBoolean()||!active(p,id),this::notice);
        engine.transfer=this;
    }
    void guard()throws Match.Stop{
        if(window!=null&&(window.stalled||window.changedNetwork))throw new Mailbox.Retry("Connection interrupted.");
        if(!active(p,id)||!valid(p,engine.scope)||!engine.email.equals(p.getString("account",""))
            ||engine.mask!=p.getInt("mask",7)||engine.from!=p.getLong("from",Match.FIRST)||engine.until!=p.getLong("until",0))
            throw new Match.Stop("Your selection changed. Cancel this backup, then check for new items.");
    }
    void notice(String msg)throws Match.Stop{
        heartbeat();
        phase=msg.split("\n",2)[0];
        Engine.status=status();
        display.say(Engine.status);
    }
    String status(){
        String rate=baseTime==0?"":Engine.pace(baseTime,engine.written,(int)Math.min(Integer.MAX_VALUE,uploadTarget))
            .replace("/min"," uploads/min").replace(" left in this stage"," left");
        return counts(checked,total,verified)+rate+"\n"+phase;
    }
    void confirmed(int n)throws Match.Stop{
        progressSaved();
        engine.written+=n;
        verified+=n;checked+=n;
        long now=SystemClock.elapsedRealtime();
        synchronized(Backfill.class){
            if(!active(p,id))return;
            // The SQLite commit in Index.confirmBatch is authoritative. The counters
            // are UI hints, re-derived from that ledger at the start of each run.
            p.edit().putLong(LAST,System.currentTimeMillis()).putLong(VERIFIED,verified)
                .putLong(DISPLAY,checked).putInt(UNSURE,0).apply();
        }
        Engine.status=status();
        if(now-lastSaved>1600){lastSaved=now;display.say(Engine.status);}
    }
    boolean run(Connection connection){return run(connection,1);}
    boolean run(Connection connection,int ceiling){
        if(!active(p,id)||stopped.getAsBoolean())return false;
        started=window==null?SystemClock.elapsedRealtime():window.jobStart;
        try{
            engine.active();
            if(engine.mask<1||engine.mask>7||engine.from<Match.FIRST||engine.until<engine.from)
                throw new Match.Stop("The saved list is invalid. Cancel this backup, then check for new items.");
            synchronized(Backfill.class){
                engine.active();
                total=p.getLong(TOTAL,0);verified=p.getLong(VERIFIED,0);checked=p.getLong(DISPLAY,0);
                boolean recovered=p.getInt(ATTEMPTS,0)>0&&!p.contains(WAIT);
                SharedPreferences.Editor edit=p.edit().putInt(ATTEMPTS,p.getInt(ATTEMPTS,0)+1).remove(WAIT);
                returning=p.getInt(ATTEMPTS,0)>0;
                if(recovered){
                    String reason=exitReason(engine.ctx,p.getLong(LAUNCHED,0));
                    edit.putString(NOTE,reason);
                    Interruptions.add(p,edit,reason.equals("Android reclaimed memory.")?
                        Interruptions.Event.MEMORY:Interruptions.Event.EXIT);
                }
                edit.putLong(LAUNCHED,System.currentTimeMillis());
                if(!edit.commit())throw new Match.Stop("Cannot save progress. Check storage.");
            }
            Device phone=new Device(engine.ctx,engine.email);
            UploadPool.clean(engine.ctx.getCacheDir());
            try(Index idx=new Index(engine.ctx,engine.email)){
                if(idx.total("plan")!=total)throw new Match.Stop("The saved list is unavailable. Cancel this backup, then check for new items.");
                engine.progress("Connecting securely to Gmail…");
                try(Mailbox box=new Mailbox(connection.open(engine.email),idx,engine::progress)){
                    idx.collectNames=phone.names.history;phone.names.bind(idx);
                    box.beforeWrite=engine::active;
                    engine.refresh(box);
                    meter=new TransferMeter();
                    live=meter;
                    try(UploadPool pool=new UploadPool(this,idx,box,connection,ceiling)){
                        uploads=pool;
                        process(phone,idx,box);
                    }finally{
                        live=null;uploads=null;
                        unconfirmed|=box.inFlight;
                    }
                }
            }finally{phone.temp.delete();}
            return false;
        }catch(Exception e){
            synchronized(Backfill.class){
                if(stopped.getAsBoolean()||!active(p,id))return false;
                if(window!=null&&(window.stalled||window.changedNetwork)&&
                    (e instanceof ConnectionException||e instanceof Mailbox.Retry||
                    e instanceof java.io.IOException&&!(e instanceof Match.Stop)&&!(e instanceof Mailbox.Refusal))
                    &&!UploadPool.limited(e)){
                    reconnect=true;
                    return window.stalled?retry(p,id,"Connection stalled. Your place is saved.",Interruptions.Event.STALLED):
                        retry(p,id,"Network changed. Your place is saved.");
                }
                if(e instanceof Mailbox.MissingIndex)
                    p.edit().putString("missingCheckpoint",Match.sha(engine.email)).remove("ready").commit();
                if(e instanceof Slice)return Backfill.continueLater(p,id);
                if(UploadPool.limited(e)){
                    UploadPool.slow(p,engine.email);
                    return retry(p,id,"Gmail is limiting uploads. Retrying more slowly.",Interruptions.Event.LIMITED);
                }
                if(e instanceof Mailbox.Uncertain){
                    // Missing acknowledgements are handled by the lane. A wrong UID,
                    // epoch or message identity must never be treated as a delay.
                    pause(p,id,"Gmail returned an unexpected confirmation. Review this backup.",
                        Interruptions.Event.UNSAFE);return false;
                }
                if(unconfirmed&&temporary(e)){
                    UploadPool.recovery(p,engine.email);
                    int n=p.getInt(UNSURE,0)+1;p.edit().putInt(UNSURE,n).commit();
                    if(n<=2){
                        reconnect=true;
                        return retry(p,id,"Checking what Gmail saved before continuing.",Interruptions.Event.DELAYED);
                    }
                    pause(p,id,reason(Mailbox.uncertain()),Interruptions.Event.UNSAFE);return false;
                }
                if(temporary(e)){
                    reconnect=true;
                    return retry(p,id,"Lost connection to Gmail. Your progress is saved.");
                }
                pause(p,id,reason(e));return false;
            }
        }
    }
    void process(Device phone,Index idx,Mailbox box)throws Exception{
        PlanPage.Totals counts=new PlanPage.Totals(idx);
        updateReceipts(counts.verified);
        verified=counts.verified;
        checked=p.getLong(DONE,0);
        uploadTarget=Math.min(total-checked,counts.held);baseTime=SystemClock.elapsedRealtime();
        for(DataType t:DataType.values()){
            int k=t.ordinal();
            if(k<p.getInt(KIND,0)||(engine.mask&(1<<k))==0)continue;
            long after=p.getInt(KIND,0)==k?p.getLong(SLOT,-1):-1;
            while(true){
                engine.active();
                PlanPage page=new PlanPage(idx,t,after);
                if(page.size==0)break;
                long end=checked+page.size;
                checked+=page.accounted;
                if(!page.dates.isEmpty()){
                    engine.page=page;
                    engine.inspect(t,phone,idx,box);
                    uploads.drain();
                }
                engine.active();
                checked=end;after=page.after;
                synchronized(Backfill.class){
                    engine.active();
                    if(!p.edit().putLong(SLOT,after).putInt(KIND,k).putLong(DONE,checked)
                        .putLong(DISPLAY,checked).putLong(VERIFIED,verified).commit())
                        throw new Match.Stop("Could not save the next batch. Check storage.");
                }
                heartbeat();
                Engine.status=status();
            }
        }
        engine.active();
        if(checked!=total)throw new Match.Stop("The item count changed. Cancel this backup, then check for new items.");
        PlanPage.Totals end=new PlanPage.Totals(idx);
        updateReceipts(end.verified);
        if(end.pending>0)end=recheck(idx,box,end);
        engine.active();
        if(end.total!=total)throw new Match.Stop("The list changed. Cancel this backup, then check for new items.");
        String result=String.format(Locale.US,"Backfill finished  ·  %,d checked\n%,d verified in Gmail  ·  %,d matched\n"+
            "%,d held  ·  %,d awaiting confirmation\n%,d runs  ·  %,d automatic retries",total,end.verified,end.matched,end.held,
            end.pending,p.getInt(ATTEMPTS,0),p.getInt(RETRIES,0));
        if(end.held>0)result+="\nCheck skipped items for changes, file size or possible duplicates.";
        if(end.pending>0)result+="\nItems waiting for confirmation won’t be sent again.";
        synchronized(Backfill.class){
            engine.active();
            if(p.contains(NOTE))result+="\nLast stop  ·  "+p.getString(NOTE,"");
            Backfill.complete(p,result,end,engine.scope);
        }
    }
    private void updateReceipts(long count)throws Match.Stop{
        if(count<=verified)return;
        synchronized(Backfill.class){
            engine.active();
            progressSaved();
            verified=count;
            Interruptions.add(p,p.edit(),Interruptions.Event.VERIFIED)
                .putLong(LAST,System.currentTimeMillis()).putLong(VERIFIED,count).putInt(UNSURE,0).apply();
        }
    }
    // This stage has no writer. It sees only new headers after the saved
    // checkpoint, including late deliveries from old clients and earlier runs.
    private PlanPage.Totals recheck(Index idx,Mailbox box,PlanPage.Totals result)throws Exception{
        Interruptions.event(p,id,Interruptions.Event.CHECK);
        for(int delay:new int[]{0,2000,6000}){
            engine.active();
            String msg="Checking confirmations…";
            Engine.status=msg;
            display.say(msg);
            for(int left=delay;left>0;left-=250){
                engine.active();
                SystemClock.sleep(250);
            }
            engine.active();
            engine.refresh(box);
            result=new PlanPage.Totals(idx);
            updateReceipts(result.verified);
            if(result.pending==0)return result;
        }
        Interruptions.event(p,id,Interruptions.Event.HELD);
        return result;
    }
    static String exitReason(Context c,long since){
        if(android.os.Build.VERSION.SDK_INT>=30&&since>0)try{
            android.app.ActivityManager am=c.getSystemService(android.app.ActivityManager.class);
            for(android.app.ApplicationExitInfo info:am.getHistoricalProcessExitReasons(c.getPackageName(),0,1)){
                if(info.getTimestamp()<since)break;
                switch(info.getReason()){
                    case android.app.ApplicationExitInfo.REASON_LOW_MEMORY:return "Android reclaimed memory.";
                    case android.app.ApplicationExitInfo.REASON_CRASH:
                    case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE:return "The app closed unexpectedly.";
                    case android.app.ApplicationExitInfo.REASON_ANR:return "The app stopped responding.";
                    case android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE:return "Android limited resource use.";
                    case android.app.ApplicationExitInfo.REASON_PERMISSION_CHANGE:return "Phone permissions changed.";
                    case android.app.ApplicationExitInfo.REASON_USER_REQUESTED:return "The app was closed by request.";
                    default:break;
                }
            }
        }catch(RuntimeException ignored){}
        return "Checking what Gmail saved before the interruption.";
    }
    static class Slice extends Match.Stop {Slice(){super("Android job time slice ended.");}}
    static boolean temporary(Exception e){
        if(e instanceof Mailbox.Refusal)return ((Mailbox.Refusal)e).temporary;
        if(e instanceof Slice||e instanceof Mailbox.Retry)return true;
        if(e instanceof Match.Stop||e instanceof javax.net.ssl.SSLException)return false;
        if(e instanceof CommandFailedException)return Mailbox.busy((CommandFailedException)e);
        return e instanceof java.io.IOException||e instanceof ConnectionException;
    }
    static String reason(Exception e){
        if(e instanceof Mailbox.Refusal)return "Gmail declined the upload. Check account storage and IMAP access before resuming.";
        if(e instanceof Mailbox.Uncertain)return "Gmail hasn’t confirmed several items. Check Gmail before resuming.";
        if(e instanceof Match.Stop)return e.getMessage();
        if(e instanceof SecurityException)return "Android denied access. Check phone permissions, then resume.";
        if(e instanceof java.security.GeneralSecurityException)return "Sign-in could not be unlocked. Cancel and reconnect Gmail.";
        if(e instanceof android.database.sqlite.SQLiteException)return "Check free space on this phone. Don’t clear app data.";
        if(e instanceof javax.net.ssl.SSLException)return "Secure connection failed. Check the network and phone clock.";
        if(e instanceof ProtocolException)return "Gmail rejected a request. Check storage, access and IMAP limits before resuming.";
        return "Transfer paused ("+e.getClass().getSimpleName()+"). Check storage and permissions.";
    }
}
