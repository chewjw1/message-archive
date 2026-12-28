// SMS Backup+ Private 3.12.1. Apache-2.0.
package sms.backup.plus.service;

import android.os.SystemClock;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.protocol.*;
import java.util.*;
import java.util.concurrent.*;
import javax.mail.internet.InternetHeaders;
import static sms.backup.plus.service.Coverage.*;
import sms.backup.plus.service.Coverage.Record;

/** Foreground, read-only receipt checks. A search is a list of candidates,
 * never proof of a delivery or permission to send a missing item. */
final class GmailCheck {
    static final long WAIT=20_000L;
    private static final String[] LABELS={"All Mail","Spam","Trash"};
    private static final String FIELDS="UID BODY.PEEK[HEADER.FIELDS (MESSAGE-ID X-SMSSYNC-KEY X-SMSSYNC-DATE X-SMSSYNC-DATATYPE)]";
    interface Login {IMAPProtocol open(JobSockets sockets)throws Exception;}
    private final Mailbox.Guard guard;
    private JobSockets sockets;
    private boolean stopped,expired;
    private volatile String phase="Connecting to Gmail";
    private long pulse;
    private volatile int attempt;
    volatile int checked;
    int found;
    private Outcome last;
    GmailCheck(Mailbox.Guard guard){this.guard=guard;}
    synchronized void stop(){
        stopped=true;
        if(sockets!=null)sockets.cancel();
    }
    synchronized void watch(long now){
        if(sockets!=null&&!stopped&&!expired&&now-pulse>=WAIT){
            expired=true;
            sockets.cancel();
        }
    }
    private synchronized void active()throws Match.Stop{
        if(stopped)throw new Match.Stop("Check stopped.");
        guard.check();
        if(expired)throw new Mailbox.Retry("Gmail took too long to respond.");
    }
    private synchronized void stage(String text)throws Match.Stop{
        active();phase=text;pulse=SystemClock.elapsedRealtime();
    }
    String display(long seconds){
        return (attempt==1?"Retry  ·  ":"")+phase+"  ·  "+seconds+"s"+(checked>0?"\n"+checked+" checked":"");
    }
    private synchronized JobSockets begin()throws Match.Stop{
        expired=false;stage(attempt==0?"Connecting to Gmail":"Reconnecting to Gmail");
        return sockets=new JobSockets();
    }
    private synchronized boolean end(){
        sockets=null;
        return expired;
    }
    private static Match.Stop invalid(){
        return new Match.Stop("Gmail returned unexpected message details. Unconfirmed messages stay on hold.");
    }
    private static final class Candidate {
        final Record record;
        int hits;
        boolean outside,conflict;
        Candidate(Record r){record=r;}
        Outcome outcome(){
            if(conflict||hits>1||outside&&hits>0)return Outcome.MULTIPLE;
            if(outside)return Outcome.OUTSIDE;
            return hits==1?Outcome.HEADER:Outcome.UNCONFIRMED;
        }
    }
    /** Only v3 uploads have a deterministic RFC 822 Message-ID. Validate every
     * UID and all identity fields before allowing even one result to be saved. */
    private Map<String,Candidate> lookup(Mailbox box,String[] folders,List<Record> group)throws Exception{
        Map<String,Candidate> byId=new LinkedHashMap<>();
        StringJoiner query=new StringJoiner(" ","UID SEARCH X-GM-RAW \"in:anywhere {","}\"");
        for(Record r:group){
            if(!r.keyed()||r.stamp.ms!=Match.millis(r.stamp.ms))throw invalid();
            String id=r.stamp.key+"@sms-backup-plus.local";
            if(byId.put("<"+id+">",new Candidate(r))!=null)throw invalid();
            query.add("rfc822msgid:"+id);
        }
        for(int i=0;i<3;i++){
            String place=LABELS[i]+" ("+(i+1)+"/3)";
            stage("Opening "+place);box.select(folders[i]);
            stage("Searching "+place);
            Set<Long> expected=new LinkedHashSet<>(search(box.request(query.toString())));
            if(expected.isEmpty())continue;
            StringJoiner ids=new StringJoiner(",");
            for(long uid:expected)ids.add(Long.toString(uid));
            stage("Reading headers in "+place);
            Set<Integer> seen=new HashSet<>();
            for(Response reply:box.request("UID FETCH "+ids+" ("+FIELDS+")")){
                if(!(reply instanceof FetchResponse))continue;
                FetchResponse f=(FetchResponse)reply;
                UID u=f.getItem(UID.class);
                BODY part=f.getItem(BODY.class);
                if(u==null||!expected.remove(u.uid)||part==null||!part.isHeader()||part.getOrigin()!=-1||
                    f.getItemCount()!=2||f.getNumber()<=0||!seen.add(f.getNumber()))throw invalid();
                Match.Stamp actual=Mailbox.read(f);
                InternetHeaders h=new InternetHeaders(part.getByteArrayInputStream());
                String id=Match.header(h,"Message-ID").replaceAll("\\s","");
                Candidate c=byId.get(id);
                if(c==null)throw invalid();
                Match.Stamp wanted=c.record.stamp;
                if(actual==null||!wanted.key.equals(actual.key)||actual.ms!=wanted.ms||!wanted.kind.equals(actual.kind))
                    c.conflict=true;
                else if(i==0)c.hits++;
                else c.outside=true;
            }
            if(!expected.isEmpty())throw invalid();
        }
        return byId;
    }
    private void save(Index index,Record r,Outcome result)throws Match.Stop{
        stage("Saving check results");
        // A single matching header cannot clear a previous content conflict.
        if(result==Outcome.HEADER&&"conflict".equals(r.state))result=Outcome.MULTIPLE;
        record(index,r,result,System.currentTimeMillis());
        if(result==Outcome.BODY||result==Outcome.HEADER)found++;
        checked++;last=result;
    }
    private void page(Index index,List<Record> records,Device phone,Mailbox box)throws Exception{
        box.beforeWrite=this::active;
        String[] folders=null;
        while(checked<records.size()){
            Record r=records.get(checked);
            if(phone!=null||!r.keyed()){
                stage(phone==null?"Checking older backup":"Comparing with this phone");
                String hash=phone==null?null:localHash(phone,r.stamp);
                Outcome result=Coverage.check(box,r,hash);
                // The date-bounded lookup cannot disprove a previous delivery.
                save(index,r,result==Outcome.ABSENT?Outcome.UNCONFIRMED:result);
                continue;
            }
            if(folders==null){stage("Finding Gmail folders");folders=box.coverageFolders();}
            int end=checked+1,limit=Math.min(records.size(),checked+(attempt==0?PAGE:3));
            while(end<limit&&records.get(end).keyed())end++;
            for(Candidate c:lookup(box,folders,records.subList(checked,end)).values())
                save(index,c.record,c.outcome());
        }
    }
    String run(Index index,List<Record> records,Device phone,Login login)throws Exception{
        if(records.isEmpty()||records.size()>PAGE||phone!=null&&records.size()!=1)throw invalid();
        ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
        try{
            timer.scheduleWithFixedDelay(()->watch(SystemClock.elapsedRealtime()),1,1,TimeUnit.SECONDS);
            for(attempt=0;attempt<2;attempt++){
                Exception problem=null;
                boolean timeout;
                try(JobSockets group=begin();Mailbox box=new Mailbox(login.open(group),index,this::stage)){
                    page(index,records,phone,box);
                    return checked==1?last.text:found+" of "+checked+" confirmed in Gmail.";
                }catch(Exception failure){problem=failure;}
                finally{timeout=end();}
                synchronized(this){if(stopped)throw new Match.Stop("Check stopped.");}
                guard.check();
                if(UploadPool.limited(problem))throw new Match.Stop("Gmail is busy. Try checking again later.");
                if(!timeout&&!Transfer.temporary(problem))throw problem;
            }
            throw new Match.Stop("Gmail didn’t respond. Try checking again later.");
        }finally{timer.shutdownNow();}
    }
}
