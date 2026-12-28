// SMS Backup+ Private 3.9. Read-only Gmail inventory. Apache-2.0.
package sms.backup.plus.service;

import com.sun.mail.iap.ByteArray;
import com.sun.mail.iap.ParsingException;
import com.sun.mail.iap.ProtocolException;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.protocol.*;
import com.sun.mail.util.MailLogger;
import java.io.*;
import java.util.*;
import javax.net.SocketFactory;

/** A session for the optional coverage catalog. No writer, index or phone data. */
class InventoryWire {
    private static final String GM="X-GM-MSGID";
    static final String FIELDS=" BODY.PEEK[HEADER.FIELDS (X-SMSSYNC-DATE X-SMSSYNC-DATATYPE "+
        "X-SMSSYNC-KEY X-SMSSYNC-ID X-SMSSYNC-ADDRESS X-SMSSYNC-TYPE MESSAGE-ID FROM TO "+
        "X-ARCHIVE-NAMES X-ARCHIVE-TRANSPORT X-ARCHIVE-CONVERSATION X-ARCHIVE-EVIDENCE "+
        "X-ARCHIVE-CHAT X-ARCHIVE-FORMAT X-ARCHIVE-MMS-ROLES-B64 X-ARCHIVE-MMS-ROLES-B64-2)]";
    private static final String MAX_ID="18446744073709551615";
    private static final long MAX_UID=0xffffffffL;
    private static final String[] SPECIAL={"\\All","\\Junk","\\Trash"};
    private static final String[] ENGLISH={"All Mail","Spam","Trash"};

    static final class Row {
        final int seq;
        final long uid;
        final String id;
        final byte[] headers;
        Row(int seq,long uid,String id,byte[] headers){
            this.seq=seq;this.uid=uid;this.id=id;this.headers=headers;
        }
    }
    static final class Folder {
        final String name;
        final long epoch,next;
        final int count;
        Folder(String name,long epoch,long next,int count){
            this.name=name;this.epoch=epoch;this.next=next;this.count=count;
        }
    }
    private final IMAPProtocol p;
    private Folder selected;
    InventoryWire(IMAPProtocol p){this.p=p;}

    // The JavaMail default parser does not know Gmail FETCH extensions.
    // Keep the unsigned 64-bit ID in canonical decimal form throughout.
    static final class Session extends IMAPProtocol {
        private static final FetchItem[] ITEMS={new FetchItem(GM,null){
            @Override public Object parseItem(FetchResponse f)throws ParsingException{
                if(f.peekByte()!=' '||f.getExtensionItems().containsKey(GM))
                    throw new ParsingException("Duplicate or malformed Gmail ID.");
                f.skipSpaces();
                String value=f.readAtom();
                if(!valid(value))throw new ParsingException("Invalid Gmail ID.");
                return value;
            }
        }};
        Session(Properties props)throws Exception{
            super("imaps","imap.gmail.com",993,props,true,new MailLogger(InventoryWire.class,"",false,System.out));
        }
        Session(InputStream in,PrintStream out,Properties props)throws IOException{
            super(in,out,props,false);
        }
        @Override public FetchItem[] getFetchItems(){return ITEMS;}
        @Override public Response readResponse()throws IOException{
            // Protocol.command can silently ignore ParsingException. A malformed
            // response must abort the entire page before a checkpoint can move.
            try{return super.readResponse();}
            catch(ProtocolException|RuntimeException e){throw new IOException("Invalid IMAP response.");}
        }
    }
    private static boolean valid(String id){
        if(id==null||id.isEmpty()||id.charAt(0)=='0'||id.length()>MAX_ID.length()||
            id.length()==MAX_ID.length()&&id.compareTo(MAX_ID)>0)return false;
        for(int i=0;i<id.length();i++)if(id.charAt(i)<'0'||id.charAt(i)>'9')return false;
        return true;
    }
    static IMAPProtocol connect(String email,String password,SocketFactory sockets)throws Exception{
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
        Session session=new Session(props);
        try{
            try{session.login(email,password);}
            catch(com.sun.mail.iap.CommandFailedException e){
                if(Mailbox.busy(e))throw new Mailbox.Limited();
                throw new Match.Stop("Gmail sign-in failed. Check the connected account.");
            }
            session.capability();
            if(!session.hasCapability("X-GM-EXT-1"))throw new Match.Stop("Gmail message identifiers are unavailable.");
            return session;
        }catch(Exception e){session.disconnect();throw e;}
    }
    private static Match.Stop changed(){
        return new Match.Stop("Gmail changed during the check. Resume the scan.");
    }
    private static Match.Stop visibility(){
        return new Match.Stop("Show All Mail, Spam and Trash in Gmail’s IMAP settings.");
    }
    Folder[] folders()throws Exception{
        selected=null;
        String[] names=new String[3],alternates=new String[3];
        ListInfo[] items=p.list("","*");
        if(items==null)throw visibility();
        for(ListInfo item:items){
            if(item==null||!item.canOpen||item.name==null)continue;
            for(int i=0;i<SPECIAL.length;i++){
                if(item.attrs!=null)for(String attr:item.attrs)if(SPECIAL[i].equalsIgnoreCase(attr)){
                    if(names[i]!=null&&!names[i].equals(item.name))throw visibility();
                    names[i]=item.name;
                }
                if(item.name.equals("[Gmail]/"+ENGLISH[i])||item.name.equals("[Google Mail]/"+ENGLISH[i]))
                    alternates[i]=item.name;
            }
        }
        for(int i=0;i<names.length;i++){
            if(names[i]==null)names[i]=alternates[i];
            if(names[i]==null)throw visibility();
        }
        if(new HashSet<>(Arrays.asList(names)).size()!=3)throw visibility();
        return new Folder[]{select(names[0]),select(names[1]),select(names[2])};
    }
    Folder select(String name)throws Exception{
        selected=null;
        if(name==null||name.isEmpty()||name.indexOf('\r')!=-1||name.indexOf('\n')!=-1)throw visibility();
        MailboxInfo info=p.examine(name);
        if(info==null||info.uidNotSticky||info.uidvalidity<=0||info.uidvalidity>MAX_UID||
            info.uidnext<=0||info.uidnext>MAX_UID||info.total<0||info.uidnext<=info.total)
            throw changed();
        return selected=new Folder(name,info.uidvalidity,info.uidnext,info.total);
    }

    List<Row> page(int first,int last,boolean headers)throws Exception{
        if(selected==null||first<1||first>last||last>selected.count)throw changed();
        return fetch(first+":"+last,first,last-first+1,null,headers);
    }
    List<Row> subset(List<Integer> sequence)throws Exception{
        if(sequence.isEmpty())return Collections.emptyList();
        List<Integer> ordered=new ArrayList<>(sequence);
        if(ordered.contains(null))throw changed();
        Collections.sort(ordered);
        StringBuilder command=new StringBuilder();
        int previous=0;
        for(int n:ordered){
            if(selected==null||n<=previous||n>selected.count)throw changed();
            if(previous!=0)command.append(',');
            command.append(n);previous=n;
        }
        return fetch(command.toString(),0,ordered.size(),ordered,true);
    }
    private List<Row> fetch(String sequence,int first,int count,List<Integer> subset,boolean headers)throws Exception{
        Response[] replies=p.command("FETCH "+sequence+" (UID "+GM+(headers?FIELDS:"")+")",null);
        if(replies==null||replies.length==0||replies[replies.length-1]==null)throw changed();
        Response end=replies[replies.length-1];
        p.handleResult(end);
        if(!end.isTagged()||!end.isOK())throw changed();
        List<Row> rows=new ArrayList<>();
        Set<String> ids=new HashSet<>();
        for(int i=0;i<replies.length;i++){
            Response r=replies[i];
            if(r==null||r.isContinuation()||r.isBYE()||r.isBAD()||r.isNO()||r.isTagged()&&i+1!=replies.length)
                throw changed();
            if(!(r instanceof FetchResponse)){
                if(r instanceof IMAPResponse){
                    IMAPResponse info=(IMAPResponse)r;
                    // New deliveries at the end do not renumber earlier messages.
                    if(info.keyEquals("EXPUNGE")||info.keyEquals("VANISHED")||info.keyEquals("FETCH")||
                        info.keyEquals("EXISTS")&&info.getNumber()<selected.count)throw changed();
                }
                if(r.isOK()&&r.toString().toUpperCase(Locale.ROOT).contains("[UIDVALIDITY "))throw changed();
                continue;
            }
            FetchResponse f=(FetchResponse)r;
            UID uid=f.getItem(UID.class);
            Map<String,Object> ext=f.getExtensionItems();
            if(uid==null||uid.uid<=0||uid.uid>=selected.next||ext==null||!(ext.get(GM) instanceof String)
                ||f.getItemCount()!=(headers?2:1))throw changed();
            String id=(String)ext.get(GM);
            if(!valid(id)||!ids.add(id))throw changed();
            byte[] data=null;
            if(headers){
                BODY body=f.getItem(BODY.class);
                if(body==null||!body.isHeader()||body.getOrigin()!=-1||
                    !body.getSection().toUpperCase(Locale.ROOT).startsWith("HEADER.FIELDS ("))throw changed();
                ByteArray bytes=body.getByteArray();
                if(bytes==null||bytes.getCount()<2)throw changed();
                data=bytes.getNewBytes();
                if(data[data.length-2]!='\r'||data[data.length-1]!='\n')throw changed();
            }
            rows.add(new Row(f.getNumber(),uid.uid,id,data));
        }
        if(rows.size()!=count)throw changed();
        rows.sort(Comparator.comparingInt(r->r.seq));
        long previous=0;
        for(int j=0;j<rows.size();j++){
            Row r=rows.get(j);
            if(r.seq!=(subset==null?first+j:subset.get(j))||r.uid<=previous)throw changed();
            previous=r.uid;
        }
        return rows;
    }
}
