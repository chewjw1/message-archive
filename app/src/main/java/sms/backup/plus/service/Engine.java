// Private edition of SMS Backup+, Apache 2.0.
package sms.backup.plus.service;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteException;
import android.os.SystemClock;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import sms.backup.plus.mail.DataType;

final class Engine {
    static final String FULL="full-preview",FILTER="filter",CHECK="check",PREVIEW="preview",APPLY="apply",PILOT="pilot",AUTO="auto";
    static final AtomicBoolean running=new AtomicBoolean();
    static volatile boolean stop;
    static volatile String status="";
    static final String[] names={"SMS","MMS / RCS","Calls"};
    final Context ctx;
    final SharedPreferences prefs;
    final String mode,email,scope;
    final int mask;
    final long from,until,phoneFrom;
    final String autoScope;
    final boolean preview,automatic,check,local;
    final MessageFilter filter;
    Transfer transfer;
    PlanPage page;
    FilterLog log;
    GapBook gaps;
    boolean readOnly(){return preview||local;}
    final BooleanSupplier cancelled;
    final Mailbox.Progress notify;
    long nextRefresh,lastNote;
    int written,mediaCandidates,autoSubmitted;
    final int autoLimit;
    long autoDeadline=Long.MAX_VALUE;
    private boolean yielded;
    private UploadPool scheduled;
    private final String session;
    long uncertain,historical,reused;
    final Set<Long> pendingSlots=new HashSet<>();
    boolean retryable,flight;
    volatile boolean needsReview;
    javax.net.SocketFactory sockets;
    String previewKey;
    // Only the live confirmation intent can carry this. Never persisted as permission.
    String labelGrant;
    boolean stagedPreview;
    long candidateBytes;
    final Audit317 audit=new Audit317();
    StringBuilder report=new StringBuilder();
    Engine(Context c,String mode,BooleanSupplier cancelled,Mailbox.Progress n){
        ctx=c;this.mode=mode;this.cancelled=cancelled;notify=n;
        preview=PREVIEW.equals(mode)||FULL.equals(mode);automatic=AUTO.equals(mode);check=CHECK.equals(mode);local=FILTER.equals(mode);
        filter=new MessageFilter(c);
        prefs=Vault.prefs(c);session=GroupWorker.session(prefs);
        email=check||local?"":prefs.getString("account","");
        autoLimit=AutoSchedule.hours(prefs)==AutoSchedule.DAILY?AutoSchedule.DAILY_BATCH:AutoSchedule.OTHER_BATCH;
        mask=automatic?ArchiveWorker.effective(prefs):prefs.getInt("mask",7);
        from=prefs.getLong(automatic?"auto":"from",Match.FIRST);
        until=check||preview||local?System.currentTimeMillis():automatic?System.currentTimeMillis()-60000:prefs.getLong("until",0);
        scope=MessageFilter.scope(email,mask,from,until,filter.revision);
        autoScope=automatic?MessageFilter.scope(email,mask,from,0,filter.revision):"";
        phoneFrom=automatic?PhoneWindow.automatic(prefs,autoScope,from,until):from;
    }
    static String describeMask(int m){
        List<String> types=new ArrayList<>();
        for(int i=0;i<names.length;i++)if((m&(1<<i))!=0)types.add(names[i]);
        return String.join(", ",types);
    }
    void active()throws Match.Stop{
        if(automatic&&(!session.equals(GroupWorker.session(prefs))||Backfill.exists(prefs)))
            throw new Match.Stop("Automatic backup paused.");
        if(transfer!=null){
            transfer.guard();
            if(android.os.Build.VERSION.SDK_INT<34&&SystemClock.elapsedRealtime()-transfer.started>7*60000L)throw new Transfer.Slice();
        }
        if(!filter.revision.equals(MessageFilter.revision(ctx)))throw new Match.Stop("Filters changed. Check for new items again.");
        if(stop||cancelled.getAsBoolean()||Thread.currentThread().isInterrupted()||(automatic&&(prefs.getLong("auto",0)!=from||mask==0||mask!=ArchiveWorker.effective(prefs))))
            throw new Match.Stop("Stopped. Check for new items to continue.");
    }
    void progress(String msg)throws Match.Stop{
        active();
        status=transfer==null?msg:transfer.status();
        if(SystemClock.elapsedRealtime()-lastNote>1400){notify.say(msg);lastNote=SystemClock.elapsedRealtime();}
    }
    boolean run(){
        String resultKey=automatic?"autoReport":"last";
        try{
            if(preview||local||automatic){
                log=new FilterLog(ctx,automatic?MessageFilter.BACKGROUND:MessageFilter.MANUAL);
                log.begin(filter.revision,automatic?"Automatic exclusions":local?"Phone only":"Gmail preview");
            }
            execute();
            return true;
        }catch(Exception e){
            if(automatic&&UploadPool.limited(e))UploadPool.slow(prefs,email);
            retryable=!flight&&Transfer.temporary(e);
            if(e instanceof Mailbox.MissingIndex && !email.isEmpty()){
                prefs.edit().putString("missingCheckpoint",Match.sha(email)).remove("approved").remove("ready").apply();
            }
            if(preview&&e instanceof LabelSetup.Needed){
                int missing=((LabelSetup.Needed)e).labels;
                String binding=LabelSetup.binding(prefs,missing);
                if(!binding.isEmpty()&&session.equals(GroupWorker.session(prefs))&&mask==prefs.getInt("mask",0))
                    prefs.edit().remove("missingCheckpoint").putString(LabelSetup.OFFER,binding)
                        .putInt(LabelSetup.MISSING,missing).apply();
            }
            String reason;
            if(e instanceof Match.Stop)reason=e.getMessage();
            else if(e instanceof SecurityException) reason="Android denied access. Check the selected phone permissions.";
            else if(e instanceof java.security.GeneralSecurityException)reason="Could not unlock sign-in. Disconnect and enter a fresh app password.";
            else if(e instanceof SQLiteException)reason="Check free space on this phone. Don’t clear app data.";
            else if(e instanceof javax.net.ssl.SSLException)reason="Secure Gmail connection failed. Check your network and phone clock.";
            else reason="Interrupted ("+e.getClass().getSimpleName()+"). Check access, network and Gmail limits. Preview again to resume.";
            if(!automatic&&!check&&!local)prefs.edit().remove("approved").apply();
            String summary=reason+(written==0?"":"\n"+written+" uploads confirmed before the stop.");
            prefs.edit().putString(resultKey,summary).commit();
            return false;
        }finally{if(log!=null)log.close();if(gaps!=null)gaps.close();}
    }
    void execute()throws Exception{
        active();
        if(mask==0||mask>7||from<Match.FIRST||until<from)throw new Match.Stop("Choose sources and a valid start date.");
        Device phone=new Device(ctx,email);
        if(check){
            for(DataType type:DataType.values())if((mask&(1<<type.ordinal()))!=0){
                try{report.append(phone.probe(type,from,until)).append("\n");}
                catch(Exception e){report.append(type).append("  ·  Access unavailable\n\n");}
            }
            prefs.edit().putString("last","Phone check  ·  read only\n"+report.toString().trim()).commit();
            return;
        }
        if(local){
            if(!prefs.contains("ready")){
                gaps=new GapBook(ctx);
                gaps.begin(true,filter.revision,"");
            }
            for(DataType t:DataType.values())if((mask&(1<<t.ordinal()))!=0 && t!=DataType.CALLLOG)
                inspect(t,phone,null,null);
            active();
            if(log!=null)log.finish();
            if(gaps!=null)gaps.finish();
            prefs.edit().putString("last","Filter preview  ·  phone only\n"+report.toString().trim()+"\n"+
                filter.summary().trim()+"\n\nYour backup hasn’t changed.").commit();
            return;
        }
        if(email.isEmpty())throw new Match.Stop("Connect your Gmail account first.");
        int create=0;
        if(labelGrant!=null){
            create=LabelSetup.offered(prefs);
            checkLabelGrant(create);
        }
        if(preview){
            if(!prefs.edit().remove("approved").remove("ready").remove("summary")
                    .remove(LabelSetup.MISSING).remove(LabelSetup.OFFER).commit())
                throw new Match.Stop("Unable to reset preview.");
        }else if(!automatic){
            if(!(APPLY.equals(mode)||PILOT.equals(mode))||!scope.equals(prefs.getString("approved","")))
                throw new Match.Stop("Source selection changed. Check for new items again.");
            // A pilot consumes the single-use grant. Full backfills use Backfill.start.
            if(!prefs.edit().remove("approved").commit())throw new Match.Stop("Could not lock the preview.");
        }
        progress("Connecting securely to Gmail…");
        try(Index idx=new Index(ctx,email);
            Mailbox box=new Mailbox(Mailbox.connect(email,Vault.open(ctx,email),sockets),idx,this::progress)){
            box.beforeWrite=this::active;
            box.previews=new PreviewCache(ctx,email);
            try{
            idx.collectNames=phone.names.history;
            phone.names.bind(idx);
            if(create!=0){
                final int requested=create;
                progress("Setting up Gmail labels…");
                box.setup((mask&3)!=0,(mask&4)!=0,requested,()->checkLabelGrant(requested));
            }
            refresh(box);
            if(preview){
                previewKey=MessageFilter.scope(email,mask,from,0,filter.revision);
                PreviewBatch.begin(idx,previewKey);
                stagedPreview=true;
                gaps=new GapBook(ctx);gaps.begin(false,filter.revision,email);
            }
            inspectTypes(phone,idx,box,account->Mailbox.connect(account,Vault.open(ctx,account),sockets));
            active();
            if(log!=null)log.finish();
            if(gaps!=null)gaps.finish();
            report.append(filter.summary());
            long unknown=idx.unknown();
            // A stopped manual upload outside the automatic window should not
            // cause perpetual replays of the user's entire opt-in history.
            if(uncertain>0||(!automatic&&unknown>0))needsReview=true;
            if(historical>0)report.append(String.format(Locale.US,"\n%,d older items matched by time only.",historical));
            if(reused>0)report.append(String.format(Locale.US,"\n%,d items reused from the last check. We’ll check again before saving.",reused));
            if(unknown!=0)report.append("\n").append(unknown).append(" awaiting confirmation from Gmail.");
            if(preview){
                audit.verify(idx);
                long count=idx.total("plan");
                if(count>0)report.append(String.format(Locale.US,
                    "\n%,d with media   ·   %s to upload\nAllow extra space in Gmail.",
                    mediaCandidates,bytes(candidateBytes)));
                String summary=String.format(Locale.US,"Preview  ·  %,d to back up\n%s",count,report.toString().trim());
                SharedPreferences.Editor edit=prefs.edit().putLong("until",until).putString("ready",scope).putLong("proposed",count)
                    .putString("summary",summary).putString("last",summary);
                audit.save(edit,scope);
                edit.putLong("previewUncertain",uncertain+Math.max(0,unknown-pendingSlots.size())).putLong("previewHistorical",historical);
                edit.remove(PhoneWindow.FINISHED);
                if(count>0)edit.putString("approved",scope);
                else if(!needsReview)edit.putString(PhoneWindow.FINISHED,scope);
                if(!edit.commit())throw new Match.Stop("Could not save the preview.");
                PreviewBatch.finish(idx);
            }else{
                String summary=(automatic?"Automatic  ·  ":PILOT.equals(mode)?"Test backup  ·  ":"Backup  ·  ")+written+" confirmed\n"+report.toString().trim();
                if(automatic)PhoneWindow.mark(prefs,autoScope,from,phoneFrom,until,reachedLimit()||needsReview);
                else summary+="\nContinue with the saved list or check for new items.";
                prefs.edit().putString(automatic?"autoReport":"last",summary).apply();
            }
            }finally{flight|=box.inFlight;}
        }finally{phone.temp.delete();}
    }
    void checkLabelGrant(int missing)throws Match.Stop{
        active();
        if(!PREVIEW.equals(mode)||missing==0||labelGrant==null||labelGrant.isEmpty()||
                !labelGrant.equals(LabelSetup.binding(prefs,missing))||mask!=prefs.getInt("mask",0)||
                !session.equals(GroupWorker.session(prefs)))
            throw new Match.Stop("The account or label selection changed. Check for new items again.");
    }
    void inspectTypes(Device phone,Index idx,Mailbox box,Transfer.Connection connection)throws Exception{
        try(UploadPool pool=automatic?new UploadPool(this,idx,box,connection):null){
            scheduled=pool;
            for(DataType t:automatic?ArchiveWorker.order(prefs):DataType.values()){
                if((mask&(1<<t.ordinal()))==0)continue;
                inspect(t,phone,idx,box);
                if(pool!=null)pool.drain();
                if(reachedLimit())break;
            }
        }finally{scheduled=null;}
    }
    void refresh(Mailbox box)throws Exception{
        long start=SystemClock.elapsedRealtime();
        box.scan((mask&3)!=0,(mask&4)!=0,FULL.equals(mode));
        if(transfer!=null&&transfer.meter!=null)transfer.meter.refresh(SystemClock.elapsedRealtime()-start);
        if(prefs.contains("missingCheckpoint"))prefs.edit().remove("missingCheckpoint").apply();
        nextRefresh=SystemClock.elapsedRealtime()+60000;
    }
    boolean reachedLimit(){
        return (PILOT.equals(mode)&&written>=10)||(automatic&&(yielded||Math.max(written,autoSubmitted)>=autoLimit));
    }
    private boolean canInspect(){
        // Stop submitting early enough to drain and verify outstanding writes.
        // The phone window stays put until a later pass checks every source.
        if(automatic&&(autoSubmitted>0||written>0)&&SystemClock.elapsedRealtime()>=autoDeadline)yielded=true;
        return !reachedLimit();
    }
    void inspect(DataType t,Device phone,Index idx,Mailbox box)throws Exception{
        int matched=0,held=0,added=0,processed=0,excluded=0,hints=0;
        String label=names[t.ordinal()];
        progress("Checking "+label+"…");
        long start=page==null?phoneFrom:Math.max(from,page.first-RecentNotices.WINDOW);
        long end=page==null?until:Math.min(until,page.last);
        PreviewBatch batch=preview?new PreviewBatch(idx,true,stagedPreview):null;
        long consumed=Long.MIN_VALUE,selected=0;
        try(Cursor c=phone.rows(t,start,end)){
            int all=c.getCount(); long started=SystemClock.elapsedRealtime();
            int date=c.getColumnIndexOrThrow("date");
            while(canInspect()&&c.moveToNext()){
                active();
                if(preview&&processed%PreviewBatch.SIZE==0)batch.fill(c,date,t);
                processed++;
                if(page==null&&((processed-1)%500==0 || SystemClock.elapsedRealtime()-lastNote>2000)){
                    progress(String.format(Locale.US,"%s  ·  %,d of %,d checked\n%,d matched   ·   %,d filtered   ·   %,d held\n%,d %s%s",
                        label,processed-1,all,matched,excluded,held,added,local?"kept":preview?"to back up":"confirmed",
                        readOnly()?pace(started,processed-1,all):""));
                }
                String kind=t.name();
                long ms=Match.millis(c.getLong(date)),slot=Match.slot(t==DataType.CALLLOG,ms);
                String reason=null;
                PreviewBatch.Hit hit=preview?batch.seen.get(slot):null;
                if(ms<0)reason="Unsupported date";
                else if(ms<start||ms>end)continue;
                else if(hit!=null)reason=hit.reason(kind,ms);
                else if(!preview&&!local)reason=idx.existing(kind,ms);
                selected++;
                // Existing evidence suppresses automatic writes. A timestamp alone
                // never establishes an exact match. Only preview compares content.
                if("matched".equals(reason)||(hit!=null&&reason==null&&(hit.key==null||hit.key.isEmpty()))){
                    if(consumed==slot)reason="Several phone items share a timestamp";
                    else{
                        consumed=slot;
                        filter.notices.matched(phone.resolver,c,t,ms);
                        if(gaps!=null)gaps.count(ms,GapBook.MATCH);
                        hints++;historical++;continue;
                    }
                }
                if(page!=null&&!page.dates.contains(ms))continue;
                if(reason==null&&hit==null&&!local&&t!=DataType.CALLLOG){
                    long sent=Device.sent(c);
                    if(sent>0&&sent/1000!=ms/1000&&idx.has(Match.slot(false,sent)))reason="Sent time overlaps a backup";
                }
                long preparing=transfer==null?0:SystemClock.elapsedRealtime();
                Device.Prepared item=null;
                PreviewBatch.Candidate next=null;
                MessageFilter.Row row=null;
                ChatMeta chat=null;
                if(reason==null)try{
                    if(t!=DataType.CALLLOG){
                        row=MessageFilter.read(phone.resolver,c,t,ms);
                        if(hit==null&&filter.exclude(row,phone.resolver,log)){
                            if(gaps!=null)gaps.count(ms,GapBook.SKIP);
                            excluded++;continue;
                        }
                        chat=phone.describe(c,row);
                    }
                    if(local){if(gaps!=null)gaps.add(ms,row,chat);filter.notices.retained(row);added++;continue;}
                    String fingerprint=preview&&stagedPreview&&hit==null&&row!=null&&row.media&&row.mms!=null?
                        PreviewBatch.fingerprint(row,chat):"";
                    if(!fingerprint.isEmpty())next=batch.cached(slot,fingerprint);
                    if(next==null){
                        item=phone.prepare(c,t,ms,chat,!readOnly());
                        if(item!=null)next=new PreviewBatch.Candidate(item.stamp,item.metadata,fingerprint,item.encodedBytes);
                    }else reused++;
                    if(next==null)reason="Missing content or address";
                    else if(hit!=null){
                        if(!hit.key.equals(next.stamp.key))reason="Different content at this timestamp";
                        else if(consumed==slot)reason="Several items match one Gmail backup";
                        else{
                            consumed=slot; filter.notices.retained(row);
                            if(gaps!=null)gaps.count(ms,GapBook.MATCH);
                            matched++;continue;
                        }
                    }else if(PriorPilot.seen(next.stamp))reason="Previous private test • review before resending";
                    else if(idx.legacyMatch(next.stamp))reason="Same record ID and address";
                    else if(idx.knownIdentity(next.stamp))reason="Already indexed under another time";
                    else if(preview){
                        if(!batch.propose(next))reason="Another candidate at this time";
                    }else if(!automatic&&!idx.approved(next.stamp,next.metadata))reason="Outside preview or changed";
                    else item.save(phone.temp);
                }catch(Device.Large e){reason="Larger than 24 MiB encoded";}
                catch(Match.Stop|SecurityException|SQLiteException e){throw e;}
                catch(Exception e){reason="Unreadable content ("+e.getClass().getSimpleName()+")";}
                if(reason!=null){
                    if(!readOnly())phone.temp.delete();
                    if(preview)batch.hold(kind,ms,reason);
                    if(hit!=null&&"pending".equals(hit.state))pendingSlots.add(slot);
                    if(gaps!=null)gaps.count(ms,GapBook.HELD);
                    held++;continue;
                }
                if(preview){
                    if(gaps!=null)gaps.add(ms,row,chat);
                    candidateBytes+=next.bytes;
                    if(row!=null&&row.media)mediaCandidates++;
                }
                if(!readOnly()){
                    try{
                        if(transfer!=null)transfer.meter.prepared(SystemClock.elapsedRealtime()-preparing);
                        if(SystemClock.elapsedRealtime()>=nextRefresh){
                            if(transfer!=null)transfer.uploads.drain();
                            if(scheduled!=null)scheduled.drain();
                            refresh(box);
                        }
                        active();
                        if(transfer!=null){
                            transfer.uploads.offer(item.stamp,phone.temp,row!=null&&row.media);
                        }else if(scheduled!=null){
                            if(!scheduled.offer(item.stamp,phone.temp,row!=null&&row.media)){held++;continue;}
                            autoSubmitted++;
                        }else{
                            if(!box.write(item.stamp,phone.temp)){held++;continue;}
                            written++;
                        }
                    }finally{phone.temp.delete();}
                }
                filter.notices.retained(row);
                added++;
            }
            if(!reachedLimit()&&processed!=all)throw new Match.Stop("Phone messages changed. Check for new items again.");
            if(batch!=null)batch.flush();
        }
        if(preview)audit.count(selected,matched,hints,excluded,held,added);
        uncertain+=held;
        if(held>0)needsReview=true;
        report.append(String.format(Locale.US,"\n%s   ·   %,d %s\n%,d already matched   ·   %,d filtered   ·   %,d held\n",label,added,local?"kept":preview?"to back up":"confirmed",matched,excluded,held));
        if(hints>0)report.append(String.format(Locale.US,"%,d previously found in Gmail (content unchecked)\n",hints));
    }
    static String bytes(long v){
        double n=v;int i=0;
        String[] units={"B","KiB","MiB","GiB","TiB"};
        while(n>=1024 && i<units.length-1){n/=1024;i++;}
        return String.format(Locale.US,"%,.1f %s",n,units[i]);
    }
    static String pace(long since,int done,int total){
        long elapsed=SystemClock.elapsedRealtime()-since;
        if(done<=0||elapsed<4000||done>=total)return "";
        long seconds=(long)Math.ceil((total-done)*elapsed/(1000.0*done));
        String estimate=seconds<60?"<1 min":seconds<3600?((seconds+59)/60)+" min":
            (seconds/3600)+" h "+(seconds%3600)/60+" min";
        return String.format(Locale.US,"\n%,d/min  ·  ~%s left in this stage",Math.max(1,Math.round(done*60000.0/elapsed)),estimate);
    }
}
