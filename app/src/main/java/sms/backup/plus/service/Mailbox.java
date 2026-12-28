// Private edition of SMS Backup+, Apache 2.0.
package sms.backup.plus.service;

import com.sun.mail.iap.*;
import com.sun.mail.imap.AppendUID;
import com.sun.mail.imap.protocol.*;
import java.io.*;
import java.util.*;
import javax.mail.Flags;

/** One authenticated connection. Backups only APPEND to existing labels. Setup requires separate consent.
 * No sensitive IMAP transcript, SMTP, search-result truncation or folder deletes. */
final class Mailbox implements AutoCloseable {
    interface Progress { void say(String s) throws Match.Stop; }
    static final String FIELDS="UID BODY.PEEK[HEADER.FIELDS (X-SMSSYNC-DATE X-SMSSYNC-DATATYPE X-SMSSYNC-KEY X-SMSSYNC-ID X-SMSSYNC-ADDRESS MESSAGE-ID X-SMSSYNC-TYPE X-ARCHIVE-NAMES FROM TO)]";
    private static final String VERIFY_FIELDS="UID BODY.PEEK[HEADER.FIELDS (X-SMSSYNC-DATE X-SMSSYNC-DATATYPE X-SMSSYNC-KEY)]";
    interface Guard {void check()throws Match.Stop;}
    Guard beforeWrite=()->{};
    boolean inFlight;
    PreviewCache previews;
    static class Retry extends Match.Stop { Retry(String why){super(why);} }
    static final class Limited extends Retry {
        Limited(){super("Gmail is temporarily limiting this session.");}
    }
    static boolean busy(CommandFailedException e){
        String s=String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        return s.contains("temporar")||s.contains("[unavailable]")||s.contains("try again later")||
            s.contains("rate limit")||s.contains("ratelimit")||s.contains("rate-limit")||
            s.contains("too many simultaneous connections")||s.contains("too many requests")||
            s.contains("throttl")||s.contains("bandwidth limit")||s.contains("account exceeded command");
    }
    private final IMAPProtocol p;
    private final Progress progress;
    private final Index index;
    private final String[] system=new String[3];
    private String selected="";
    private long selectedEpoch;
    static IMAPProtocol connect(String email,String password) throws Exception {
        return connect(email,password,null);
    }
    static IMAPProtocol connect(String email,String password,javax.net.SocketFactory sockets)throws Exception{
        JobSockets tracked=sockets instanceof JobSockets?(JobSockets)sockets:null;
        List<java.net.Socket> prior=tracked==null?null:tracked.beforeLogin();
        try{return login(email,password,sockets);}
        catch(Exception e){
            if(tracked!=null)tracked.failedLogin(prior);
            throw e;
        }
    }
    private static IMAPProtocol login(String email,String password,javax.net.SocketFactory sockets)throws Exception{
        Properties props=new Properties();
        if(sockets!=null){
            props.put("mail.imaps.socketFactory",sockets);
            props.setProperty("mail.imaps.socketFactory.fallback","false");
        }
        props.setProperty("mail.imaps.ssl.checkserveridentity","true");
        props.setProperty("mail.imaps.connectiontimeout","20000");
        props.setProperty("mail.imaps.timeout","60000");
        props.setProperty("mail.imaps.writetimeout","90000");
        props.setProperty("mail.imaps.ssl.protocols","TLSv1.2");
        IMAPProtocol im=new InventoryWire.Session(props);
        try {
            try{im.login(email,password);}catch(CommandFailedException e){
                if(busy(e))throw new Limited();
                throw new Match.Stop("Gmail sign-in failed. Check the address and the 16-character Google app password.");
            }
            im.capability();
            if(!im.hasCapability("X-GM-EXT-1") || !im.hasCapability("UIDPLUS"))
                throw new Match.Stop("Gmail verification is unavailable. Uploads blocked.");
            return im;
        }catch(Exception e){im.disconnect();throw e;}
    }
    Mailbox(IMAPProtocol p,Index index,Progress progress) {
        this.p=p;this.index=index;this.progress=progress;
    }
    @Override public void close(){p.disconnect();}
    static final class MissingIndex extends Match.Stop {
        MissingIndex(int n){
            super(String.format(Locale.US,"%,d emails to check. Tap Scan Gmail or restore a saved index. Nothing has been uploaded.",n));
        }
    }
    void scan(boolean messages,boolean calls) throws Exception {
        scan(messages,calls,false);
    }
    void scan(boolean messages,boolean calls,boolean permitFull) throws Exception {
        progress.say("Checking Gmail folders…");
        GmailFolders folders=discover();
        int missing=LabelSetup.missing(folders,index,messages,calls);
        if(missing!=0)throw new LabelSetup.Needed(missing);
        validateAndScan(messages,calls,permitFull);
    }
    long epoch(){return selectedEpoch;}
    Response[] request(String command)throws Exception{
        beforeWrite.check();
        Response[] replies=p.command(command,null);
        completePage(replies);
        return replies;
    }
    private void completePage(Response[] replies)throws Exception{
        complete(replies);
        for(int i=0;i<replies.length;i++){
            Response r=replies[i];
            if((i<replies.length-1&&r.isTagged())||r.isContinuation()||
                (r.isOK()&&r.toString().toUpperCase(Locale.ROOT).contains("[UIDVALIDITY "))||
                (r instanceof IMAPResponse&&((IMAPResponse)r).keyEquals("FETCH")&&!(r instanceof FetchResponse)))
                throw new Match.Stop("Gmail changed during the check. Try checking again.");
        }
    }
    void checkStep(String text)throws Match.Stop{progress.say(text);}
    String[] coverageFolders()throws Exception{discover();return system.clone();}
    private GmailFolders discover()throws Exception{
        selected="";selectedEpoch=0;
        GmailFolders folders=new GmailFolders(p.list("","*"));
        System.arraycopy(folders.system,0,system,0,3);
        return folders;
    }

    // Kept separate from scan(). No scheduled task or upload retry can create labels.
    void setup(boolean sms,boolean calls,int approved,Guard consent)throws Exception{
        consent.check();
        int missing=LabelSetup.missing(discover(),index,sms,calls);
        if(missing==0||missing!=approved)throw new Match.Stop("Gmail labels changed. Check for new items again.");
        try{
            if((approved&LabelSetup.TEXT)!=0){consent.check();p.create("SMS");}
            if((approved&LabelSetup.CALLS)!=0){consent.check();p.create("Call log");}
        }catch(CommandFailedException denied){
            throw new Match.Stop("Gmail couldn’t create a label. Show existing labels in IMAP, then check again.");
        }
        consent.check();
        if(LabelSetup.missing(discover(),index,sms,calls)!=0)
            throw new Match.Stop("Check the new labels in Gmail and show them in IMAP before continuing.");
    }

    private int destinationCount(String label)throws Exception{
        int count=GmailFolders.count(p.examine(label));
        if(count==0&&index.populated(label))
            throw new Match.Stop("The "+label+" label was populated and now looks empty. Check Gmail before continuing.");
        return count;
    }
    private void validateAndScan(boolean messages,boolean calls,boolean permitFull)throws Exception{
        int n=messages?destinationCount("SMS"):0, k=calls?destinationCount("Call log"):0;
        long found=0;
        int all=0;
        long emptyEpoch=0;
        for(int i=0;i<3;i++){
            String folder=system[i];
            MailboxInfo m=p.examine(folder);
            int count=GmailFolders.count(m);
            if(i==0)all=count;
            GmailFolders.checkLimit(count,all);
            if(i==0){
                if(all<Math.max(n,k))throw new Match.Stop("All Mail does not cover the selected labels. Check Gmail’s IMAP settings.");
                Index.Check previous=index.check(folder,m.uidvalidity);
                if(!previous.present&&!permitFull)throw new MissingIndex(all);
                if(all==0){
                    if(previous.uid!=0||previous.pos!=0||previous.recognized!=0)
                        throw new Match.Stop("All Mail unexpectedly looks empty. Check the connected Gmail account and IMAP settings.");
                    if(!previous.present)emptyEpoch=m.uidvalidity;
                }
            }
            found+=folder(folder,GmailFolders.NAMES[i],m);
        }
        if(found<Math.max(n,k))throw new Match.Stop("Fewer backup headers than expected. Check Gmail visibility. No uploads allowed.");
        // A zero UID records explicit scan consent for a genuinely empty mailbox.
        // Store it only after every folder passes. It is never sent as an IMAP UID.
        if(emptyEpoch!=0)index.page(system[0],emptyEpoch,0,0,0,Collections.emptyList());
        if(n>0)index.rememberLabel("SMS");
        if(k>0)index.rememberLabel("Call log");
        progress.say(String.format(Locale.US,"Gmail checked  ·  %,d backup headers found",found));
    }
    private long uid(int position) throws Exception {
        UID item=p.fetchUID(position);
        if(item==null||item.uid<=0)throw new Retry("Gmail changed during lookup. Please resume.");
        return item.uid;
    }
    /** A positional hint is never trusted after expunges. Find the first UID beyond the checkpoint. */
    int next(Index.Check mark,int count) throws Exception{
        if(count==0 || mark.uid==0)return 1;
        if(mark.pos>0 && mark.pos<=count && uid(mark.pos)==mark.uid)return mark.pos+1;
        int lo=1,hi=count+1;
        while(lo<hi){
            int mid=lo+(hi-lo)/2;
            if(uid(mid)<=mark.uid)lo=mid+1;else hi=mid;
        }
        return lo;
    }
    long folder(String folder,String display,MailboxInfo m) throws Exception{
        GmailFolders.count(m);
        Index.Check mark=index.check(folder,m.uidvalidity);
        if(mark.uid>=m.uidnext)throw new Match.Stop("Unexpected mailbox ID change. Please check IMAP settings.");
        int start=next(mark,m.total),origin=start;
        long started=android.os.SystemClock.elapsedRealtime();
        while(start<=m.total){
            progress.say(String.format(Locale.US,"Indexing %s  ·  %,d of %,d\nChecking headers only. Progress saves automatically.%s",display,start-1,m.total,Engine.pace(started,start-origin,m.total-origin+1)));
            Match.Range page=new Match.Range(start,m.total,1000);
            String fields=index.collectNames?FIELDS:FIELDS.replace(" X-SMSSYNC-TYPE X-ARCHIVE-NAMES FROM TO","");
            Response[] replies=p.fetch(page.a,page.b,fields);
            completePage(replies);
            int count=0;
            long first=0,last=mark.uid;
            List<Match.Stamp> rows=new ArrayList<>();
            for(Response r:replies)if(r instanceof FetchResponse){
                FetchResponse f=(FetchResponse)r;
                UID u=f.getItem(UID.class);
                if(f.getNumber()!=page.a+count||f.getItemCount()!=2||u==null||u.uid<=last)
                    throw new Match.Stop("Gmail returned out-of-order data. Scan stopped.");
                last=u.uid;
                if(count++==0)first=last;
                Match.Stamp s=read(f);
                if(s!=null)rows.add(s);
            }
            page.verify(count,first,mark.uid,last,m.uidnext);
            mark.recognized+=rows.size();
            index.page(folder,m.uidvalidity,last,page.b,mark.recognized,rows,display.equals("Spam")||display.equals("Trash"));
            mark.uid=last;
            start=page.b+1;
        }
        return mark.recognized;
    }
    private void complete(Response[] responses) throws Exception {
        if(responses==null||responses.length==0)throw new Retry("Empty Gmail response. Please resume.");
        for(Response r:responses)if(r==null)throw new Retry("Incomplete Gmail response. Please resume.");
        Response end=responses[responses.length-1];
        p.handleResult(end);
        if(!end.isOK()||!end.isTagged())throw new Match.Stop("Gmail did not confirm the full request.");
        for(int i=0;i<responses.length;i++){
            Response r=responses[i];
            if(r.isBYE()||r.isNO()||r.isBAD()||
                    (r instanceof IMAPResponse&&(((IMAPResponse)r).keyEquals("EXPUNGE")||((IMAPResponse)r).keyEquals("VANISHED"))))
                throw new Retry("Gmail changed or interrupted the scan. Resume to recheck.");
        }
    }
    static Match.Stamp read(FetchResponse f) throws Exception{
        BODY b=f.getItem(BODY.class);
        if(b==null||!b.isHeader()||b.getOrigin()!=-1||b.getByteArray()==null||b.getByteArray().getCount()<2)
            throw new Match.Stop("Incomplete Gmail headers. Uploads blocked.");
        return Match.parse(b.getByteArrayInputStream(),-1);
    }
    void select(String label) throws Exception{
        if(!label.equals(selected)){
            selected="";selectedEpoch=0;
            MailboxInfo info=p.examine(label);
            if(info==null||info.uidNotSticky||info.uidvalidity<=0||info.uidvalidity>0xffffffffL)
                throw new Match.Stop("Cannot verify destination label.");
            selectedEpoch=info.uidvalidity;
            selected=label;
        }
    }
    /** An APPENDUID is provisional until the same worker reads the matching headers. */
    static final class Receipt {
        final Match.Stamp stamp;
        private final Mailbox owner;
        private final long epoch,uid;
        private android.graphics.Bitmap frame;
        private String gmailId;
        void stage(File source){
            try{
                if("MMS".equals(stamp.kind)&&owner.previews!=null&&owner.previews.enabled())
                    frame=LocalMedia.staged(source,stamp);
            }catch(RuntimeException ignored){frame=null;}
        }
        // Called after the reservation becomes a confirmed database row.
        void publish(){
            try{
                if(frame!=null&&gmailId!=null&&owner.previews.enabled())
                    owner.previews.put(gmailId,History.PHOTO,frame);
            }catch(RuntimeException ignored){/* This is a disposable cache. */}
            finally{frame=null;}
        }
        private Receipt(Mailbox owner,Match.Stamp stamp,AppendUID ack){
            this.owner=owner;this.stamp=stamp;this.epoch=ack.uidvalidity;this.uid=ack.uid;
        }
    }
    static final class Refusal extends IOException {
        final boolean temporary,tooBig;
        private Refusal(boolean temporary,boolean tooBig){
            super(temporary?"Gmail is temporarily limiting uploads.":"Gmail declined this upload.");
            this.temporary=temporary;this.tooBig=tooBig;
        }
    }
    private static String destination(Match.Stamp s){return "CALLLOG".equals(s.kind)?"Call log":"SMS";}
    int prepare(Match.Stamp s,File file)throws Exception{
        if(s.key==null||s.key.isEmpty())throw new Match.Stop("Missing message identity.");
        select(destination(s));
        long length=file.length();
        if(length<=0||length>24L*1024*1024)throw new Match.Stop("Unexpected attachment size.");
        beforeWrite.check();
        return (int)length;
    }
    private static boolean definitive(CommandFailedException e){
        Response r=e.getResponse();
        return r!=null&&r.isTagged()&&r.isNO()&&!r.isSynthetic();
    }
    // The coordinator owns all reservations. A failure during EXAMINE or FETCH
    // can never be mistaken for an explicit refusal of this particular APPEND.
    Receipt append(Match.Stamp s,File file)throws Exception{
        return appendPrepared(s,file,prepare(s,file));
    }
    // Preparation must finish before reserving. Once committed, hand the
    // already-approved payload directly to APPEND, with no second stop gate.
    Receipt appendPrepared(Match.Stamp s,File file,int length)throws Exception{
        try{return send(s,file,length);}
        catch(CommandFailedException e){
            if(definitive(e)){
                String line=e.getResponse().toString();
                boolean size=line.matches("(?i)^\\S+\\s+NO\\s+\\[TOOBIG\\](?:\\s.*)?$");
                throw new Refusal(busy(e),size);
            }
            throw e;
        }
    }
    private Receipt send(Match.Stamp s,File file,int length)throws Exception{
        AppendUID ack=p.appenduid(destination(s),new Flags(Flags.Flag.SEEN),new Date(s.ms),new Literal(){
            @Override public int size(){return length;}
            @Override public void writeTo(OutputStream out) throws IOException{
                try(InputStream in=new BufferedInputStream(new FileInputStream(file))){
                    byte[] buf=new byte[65536];int n,written=0;
                    while((n=in.read(buf))!=-1){out.write(buf,0,n);written+=n;}
                    if(written!=length)throw new IOException("Length changed");
                }
            }
        });
        if(ack==null)throw new MissingReceipt();
        if(ack.uid<=0||ack.uid>0xffffffffL||ack.uidvalidity!=selectedEpoch)throw uncertain();
        return new Receipt(this,s,ack);
    }
    // Only the three identity fields are needed. One UID FETCH per batch, no
    // ordering assumption, no range compression across other workers' UIDs.
    void verify(List<Receipt> receipts)throws Exception{
        if(receipts==null||receipts.isEmpty())throw uncertain();
        Map<Long,Match.Stamp> pending=new HashMap<>();
        Set<Long> slots=new HashSet<>();
        StringBuilder ids=new StringBuilder();
        for(Receipt r:receipts){
            if(r==null||r.owner!=this||r.epoch!=selectedEpoch||!selected.equals(destination(r.stamp))||
                !slots.add(r.stamp.slot)||pending.put(r.uid,r.stamp)!=null)throw uncertain();
            if(ids.length()!=0)ids.append(',');
            ids.append(r.uid);
        }
        boolean withId=p instanceof InventoryWire.Session&&receipts.stream().anyMatch(r->r.frame!=null);
        for(Receipt r:receipts)r.gmailId=null;
        Set<String> seen=new HashSet<>();
        Response[] replies=p.command("UID FETCH "+ids+" ("+VERIFY_FIELDS+(withId?" X-GM-MSGID":"")+")",null);
        complete(replies);
        Set<Integer> sequences=new HashSet<>();
        for(int i=0;i<replies.length;i++){
            Response r=replies[i];
            if((i!=replies.length-1&&r.isTagged())||r.isContinuation())throw uncertain();
            if(!(r instanceof FetchResponse)){
                if((r instanceof IMAPResponse&&((IMAPResponse)r).keyEquals("FETCH"))||
                    (r.isOK()&&r.toString().toUpperCase(Locale.ROOT).contains("[UIDVALIDITY ")))throw uncertain();
                continue;
            }
            FetchResponse f=(FetchResponse)r;
            UID u=f.getItem(UID.class);
            BODY body=f.getItem(BODY.class);
            // JavaMail reports -1 for a complete section and >= 0 for a partial response.
            if(f.getItemCount()!=2||u==null||body==null||!body.isHeader()||body.getOrigin()!=-1||
                f.getNumber()<=0||!sequences.add(f.getNumber()))throw uncertain();
            Match.Stamp expected=pending.remove(u.uid);
            if(expected==null)throw uncertain();
            Match.Stamp stored;
            try{stored=read(f);}catch(Exception malformed){throw uncertain();}
            if(stored==null||!expected.key.equals(stored.key)||expected.ms!=stored.ms||
                !expected.kind.equals(stored.kind))throw uncertain();
            if(withId&&f.getExtensionItems()!=null&&f.getExtensionItems().containsKey("X-GM-MSGID")){
                String id=HistoryMail.id(f);
                if(!seen.add(id))throw uncertain();
                for(Receipt receipt:receipts)if(receipt.uid==u.uid)receipt.gmailId=id;
            }
        }
        // A tagged OK that omitted a requested UID differs from a corrupt response.
        if(!pending.isEmpty())throw new MissingReceipt();
    }
    // Single-item test uploads retain their original journal boundary.
    boolean write(Match.Stamp s,File file) throws Exception{
        int length=prepare(s,file);
        if(!index.reserve(s))return false;
        inFlight=true;
        Receipt receipt;
        try{receipt=send(s,file,length);}
        catch(CommandFailedException rejected){
            // A tagged NO to APPEND is definitive. Never clear on I/O loss,
            // missing APPENDUID, BAD, a failed readback or a lost connection.
            if(definitive(rejected)){
                index.refused(s); inFlight=false;
            }
            throw rejected;
        }
        receipt.stage(file);
        verify(Collections.singletonList(receipt));
        index.confirm(s);inFlight=false;
        index.rememberLabel(destination(s));
        receipt.publish();
        return true;
    }
    static final class MissingReceipt extends Uncertain {}
    static class Uncertain extends Match.Stop {
        Uncertain(){super("Gmail hasn’t confirmed this item. Check Gmail before trying again.");}
    }
    static Match.Stop uncertain(){return new Uncertain();}
}
