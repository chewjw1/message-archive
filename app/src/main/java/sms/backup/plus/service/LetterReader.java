// SMS Backup+ Private 3.10. Read-only presentation of a selected Gmail item. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.content.SharedPreferences;
import com.sun.mail.iap.ByteArray;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.protocol.*;
import java.util.*;

/**
 * One worker and one TLS connection per open reader. A selected message might
 * move after the local coverage snapshot. Re-resolve its immutable, account-
 * scoped Gmail ID in All Mail, then verify that ID on every chunk. No labels,
 * Seen flags, writer checkpoints, local file caches or database edits.
 */
final class LetterReader implements AutoCloseable {
    private static final String MAX_ID="18446744073709551615";
    static final int CHUNK=512*1024;
    private final Context ctx;
    private final String email,login;
    private final JobSockets sockets=new JobSockets();
    private volatile boolean closed;
    private IMAPProtocol imap;

    // One read-only selection per reader. Hints contain IDs only. No attachment
    // bytes are fetched until this row passes its local lookup and policy checks.
    private final Map<String,FetchResponse> parts=new LinkedHashMap<>();
    private final Set<String> wanted=new LinkedHashSet<>();
    private final Set<String> messages=new LinkedHashSet<>();
    private final Map<String,HistoryMail.TextRow> page=new LinkedHashMap<>();
    void messages(Collection<Threads.Item> rows){
        messages.clear();page.clear();
        for(Threads.Item item:rows){
            if(messages.size()>=HistoryMail.BATCH)break;
            if(item.id!=null&&(item.bits==History.TEXT||"SMS".equals(item.kind)))messages.add(item.id);
        }
    }
    private byte[] bytes(String id)throws Exception{
        if(messages.size()>1&&messages.contains(id)){
            List<String> ids=new ArrayList<>(messages);
            messages.clear();page.putAll(browse().texts(ids));
            if(!page.containsKey(id))throw new Match.Stop("This message is no longer in All Mail.");
        }
        HistoryMail.TextRow row=page.remove(id);
        if(row==null)return download(imap,id,this::guard);
        return row.complete!=null?row.complete:ranges(imap,id,this::guard,row.uid);
    }
    Map<String,MediaInfo> identifyPhotos(List<String> ids)throws Exception{
        return identifyPhotos(browse(),ids,parts);
    }
    static Map<String,MediaInfo> identifyPhotos(HistoryMail mail,List<String> ids,Map<String,FetchResponse> saved)throws Exception{
        Map<String,MediaInfo> results=new LinkedHashMap<>();
        for(FetchResponse f:mail.attachments(ids)){
            MediaInfo info=MediaInfo.from(f.getItem(BODYSTRUCTURE.class));
            if(info.bits==0)continue;
            String id=HistoryMail.id(f);
            results.put(id,info);
            BODY header=f.getItem(BODY.class);
            if((info.bits&History.PHOTO)!=0&&header!=null&&header.getByteArray()!=null&&header.getByteArray().getCount()<=65536){
                if(saved.size()>=16)saved.remove(saved.keySet().iterator().next());
                saved.put(id,f);
            }
        }
        return results;
    }
    void hint(Collection<Threads.Item> rows){
        wanted.clear();
        for(Threads.Item r:rows){
            if(wanted.size()==7)break;
            if("MMS".equals(r.kind)&&r.id!=null&&!parts.containsKey(r.id))wanted.add(r.id);
        }
    }
    private Mailbox.Guard constraints=()->{};
    void bind(android.net.Network network,Mailbox.Guard guard)throws Exception{
        constraints=guard;guard.check();sockets.forJob(ctx,network,true);
    }
    Letter.File local(Threads.Item row,int bit)throws Exception{
        guard();validate(row.id);
        Letter.File f=LocalMedia.find(ctx,email,row,bit);
        guard();return f;
    }
    Letter.File attachment(Threads.Item row,int index)throws Exception{
        guard();validate(row.id);
        Letter message=LocalMedia.snapshot(ctx,email,row);
        guard();
        if(message==null)message=read(row.id);
        if(!ConversationActivity.corresponds(row,message))throw changed();
        return message.files.get(index);
    }
    MailPart part(Threads.Item row,int bit)throws Exception{
        HistoryMail mail=browse();
        FetchResponse hit=parts.remove(row.id);
        if(hit==null){
            Set<String> ids=new LinkedHashSet<>();ids.add(row.id);ids.addAll(wanted);wanted.clear();
            if(ids.size()==1)return MailPart.open(mail,row,bit);
            for(FetchResponse f:mail.attachments(new ArrayList<>(ids))){
                if(parts.size()>=16)parts.remove(parts.keySet().iterator().next());
                parts.put(HistoryMail.id(f),f);
            }
            hit=parts.remove(row.id);
            if(hit==null)throw changed();
        }
        return MailPart.from(mail,row,bit,hit);
    }
    Letter.File photo(Threads.Item row)throws Exception{
        Letter.File local=local(row,History.PHOTO);
        return local!=null?local:part(row,History.PHOTO).photo(Device.MAX);
    }
    LetterReader(Context c,String email){
        this.ctx=c.getApplicationContext();
        this.email=email;
        login=Backfill.login(Vault.prefs(ctx));
    }
    @Override public void close(){
        closed=true;
        sockets.cancel(); // No network calls or waiting for the worker on the UI thread.
    }
    private void guard()throws Match.Stop{
        constraints.check();
        if(closed||Thread.currentThread().isInterrupted())throw new Match.Stop("Reading stopped.");
        SharedPreferences p=Vault.prefs(ctx);
        if(email==null||email.isEmpty()||!email.equals(p.getString("account",""))||
                !p.contains("sealed")||!login.equals(Backfill.login(p)))
            throw new Match.Stop("Open this conversation from its original account.");
    }
    static final class ConnectionIssue extends Match.Stop {
        ConnectionIssue(){super("Can’t reach Gmail. Check your connection and try again.");}
    }
    private void connect()throws Exception{
        guard();
            if(imap==null){
                IMAPProtocol candidate=InventoryWire.connect(email,Vault.open(ctx,email),sockets);
                try{
                    guard();
                    select(candidate);
                    imap=candidate;
                }finally{if(imap==null)candidate.disconnect();}
            }
    }
    HistoryMail browse()throws Exception{connect();return new HistoryMail(imap,this::guard);}
    Letter read(String id)throws Exception{
        guard();validate(id);
        try{
            connect();
            Letter result=Letter.parse(id,bytes(id));
            guard();
            return result;
        }catch(Match.Stop e){guard();if(imap==null)throw new ConnectionIssue();throw e;}
        catch(Exception e){
            if(imap!=null)imap.disconnect();
            imap=null;parts.clear();wanted.clear();page.clear();messages.clear();
            guard();
            // Do not propagate transcript fragments, file names or account details.
            throw new ConnectionIssue();
        }
    }
    static void validate(String id)throws Match.Stop{
        if(id==null||id.length()>MAX_ID.length()||!id.matches("[1-9][0-9]*")||
                id.length()==MAX_ID.length()&&id.compareTo(MAX_ID)>0)
            throw new Match.Stop("This item has no valid Gmail ID.");
    }
    static void select(IMAPProtocol p)throws Exception{
        ListInfo[] rows=p.list("","*");
        String found=null,fallback=null;
        if(rows!=null)for(ListInfo row:rows){
            if(row==null||!row.canOpen||row.name==null)continue;
            if(row.attrs!=null)for(String flag:row.attrs)if("\\All".equalsIgnoreCase(flag)){
                if(found!=null&&!found.equals(row.name))throw changed();
                found=row.name;
            }
            if(row.name.equals("[Gmail]/All Mail")||row.name.equals("[Google Mail]/All Mail"))fallback=row.name;
        }
        if(found==null)found=fallback;
        if(found==null)throw new Match.Stop("All Mail is unavailable in Gmail.");
        new InventoryWire(p).select(found); // EXAMINE, including for localized folder names.
    }
    private static Match.Stop changed(){
        return new Match.Stop("Gmail didn’t return the complete message. Try again.");
    }
    private static Response[] command(IMAPProtocol p,String text)throws Exception{
        Response[] replies=p.command(text,null);
        if(replies==null||replies.length==0)throw changed();
        for(int i=0;i<replies.length;i++){
            Response r=replies[i];
            if(r==null||r.isBYE())throw new java.io.IOException("Gmail connection closed.");
            if(r.isBAD()||r.isNO()||r.isContinuation()||
                r.isTagged()!=(i+1==replies.length)||r.isTagged()&&!r.isOK())throw changed();
            if(r instanceof IMAPResponse){
                IMAPResponse info=(IMAPResponse)r;
                if(info.keyEquals("EXPUNGE")||info.keyEquals("VANISHED")||
                    info.keyEquals("FETCH")&&!(r instanceof FetchResponse))throw changed();
            }
            if(r.isOK()&&r.toString().toUpperCase(Locale.ROOT).contains("[UIDVALIDITY "))throw changed();
        }
        return replies;
    }
    static byte[] download(IMAPProtocol p,String id,Mailbox.Guard guard)throws Exception{
        validate(id);
        guard.check();
        List<Long> hits=Coverage.search(command(p,"UID SEARCH X-GM-MSGID "+id));
        if(hits.isEmpty())throw new Match.Stop("This message is no longer in All Mail.");
        if(hits.size()!=1||hits.get(0)>0xffffffffL)throw changed();
        return ranges(p,id,guard,hits.get(0));
    }
    static byte[] ranges(IMAPProtocol p,String id,Mailbox.Guard guard,long uid)throws Exception{
        validate(id);
        if(uid<=0||uid>0xffffffffL)throw changed();
        int pos=0;
        byte[] message=null;
        ReadWindow window=new ReadWindow();
        do{
            guard.check();
            int count=window.next();long start=System.nanoTime();
            String query="UID FETCH "+uid+" (UID X-GM-MSGID RFC822.SIZE BODY.PEEK[]<"+pos+"."+count+">)";
            FetchResponse f=Coverage.one(command(p,query),uid);
            Map<String,Object> ext=f.getExtensionItems();
            RFC822SIZE size=f.getItem(RFC822SIZE.class);
            BODY body=f.getItem(BODY.class);
            if(f.getItemCount()!=3||ext==null||!id.equals(ext.get("X-GM-MSGID"))||
                    size==null||size.size<=0||body==null||body.getOrigin()!=pos||
                    !"".equals(body.getSection()))throw changed();
            if(size.size>Device.MAX)throw new Match.Stop("This backup exceeds the 24 MB preview limit.");
            if(message!=null&&message.length!=size.size)throw changed();
            ByteArray data=body.getByteArray();
            if(data==null||data.getCount()!=Math.min(count,size.size-pos))throw changed();
            if(message==null)message=new byte[(int)size.size];
            System.arraycopy(data.getBytes(),data.getStart(),message,pos,data.getCount());
            window.received(data.getCount(),System.nanoTime()-start);
            pos+=data.getCount();
        }while(pos<message.length);
        guard.check();
        return message;
    }
}
