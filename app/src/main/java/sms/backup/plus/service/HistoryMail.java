// SMS Backup+ Private 3.13. Apache-2.0.
package sms.backup.plus.service;

import com.sun.mail.iap.*;
import com.sun.mail.imap.protocol.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** EXAMINE / SEARCH / FETCH only. Every UID is scoped to a single selection.
 * Never use a search hit, label, or sequence number as a local message identity. */
final class HistoryMail {
    static final int BATCH=24;
    final IMAPProtocol p;
    final Mailbox.Guard guard;
    HistoryMail(IMAPProtocol p,Mailbox.Guard guard){this.p=p;this.guard=guard;}
    private static Match.Stop invalid(){return new Match.Stop("Gmail changed. Try opening this page again.");}
    private static final class SearchRejected extends Exception{}
    Response[] request(String cmd,Argument a)throws Exception{
        guard.check();
        Response[] rr=p.command(cmd,a);
        guard.check();
        if(rr==null||rr.length==0)throw invalid();
        for(int i=0;i<rr.length;i++){
            Response r=rr[i];
            if(i==0&&rr.length==1&&r!=null&&r.isTagged()&&r.isBAD()&&cmd.startsWith("UID SEARCH OR "))
                throw new SearchRejected();
            if(r==null||r.isBYE()||r.isNO()||r.isBAD()||r.isContinuation()||r.isTagged()!=(i+1==rr.length)||
              r.isTagged()&&!r.isOK()||r.isOK()&&r.toString().toUpperCase(Locale.ROOT).contains("[UIDVALIDITY "))throw invalid();
            if(r instanceof IMAPResponse){
                IMAPResponse m=(IMAPResponse)r;
                if(m.keyEquals("EXPUNGE")||m.keyEquals("VANISHED")||m.keyEquals("FETCH")&&!(r instanceof FetchResponse))throw invalid();
            }
        }
        return rr;
    }
    static String phrase(String term)throws Match.Stop{
        String s=term.trim();
        if(s.length()<2||s.length()>96||s.matches("(?s).*[\\p{Cntrl}\"\\\\].*"))
            throw new Match.Stop("Enter 2–96 characters without quotes or backslashes.");
        return "\""+s+"\"";
    }
    long[] raw(String query)throws Exception{
        Argument a=new Argument();a.writeString(query,StandardCharsets.UTF_8);
        return search(request("UID SEARCH X-GM-RAW",a));
    }
    static long[] search(Response[] result)throws Exception{
        long[] values=null;
        for(Response r:result)if(r instanceof IMAPResponse&&((IMAPResponse)r).keyEquals("SEARCH")){
            if(values!=null)throw invalid();
            String s=r.toString().trim();
            if(s.length()>9_000_000||!s.regionMatches(true,0,"* SEARCH",0,8))throw invalid();
            String tail=s.substring(8);
            if(!tail.isEmpty()&&!tail.startsWith(" "))throw invalid();
            long[] data=new long[Math.min(1_000_000,tail.length()/2+1)];
            int n=0;long v=0;
            for(int i=0;i<=tail.length();i++){
                char ch=i==tail.length()?' ':tail.charAt(i);
                if(ch==' '){
                    if(i==0)continue;
                    if(v==0||n>=data.length)throw invalid();
                    data[n++]=v;v=0;
                }else if(ch>='0'&&ch<='9'){
                    v=10*v+ch-'0';if(v>4294967295L)throw invalid();
                }else throw invalid();
            }
            values=Arrays.copyOf(data,n);Arrays.sort(values);
            for(int i=1;i<n;i++)if(values[i]==values[i-1])throw invalid();
        }
        if(values==null)throw invalid();return values;
    }
    static String id(FetchResponse r)throws Exception{
        Map<String,Object> ext=r.getExtensionItems();
        if(ext==null||!(ext.get("X-GM-MSGID") instanceof String))throw invalid();
        String id=(String)ext.get("X-GM-MSGID");LetterReader.validate(id);return id;
    }
    List<FetchResponse> page(long[] ids,int end,int size,String fields)throws Exception{
        int start=Math.max(0,end-size);
        if(end>ids.length||start>=end||size>256)throw invalid();
        StringJoiner uids=new StringJoiner(",");
        Set<Long> wanted=new HashSet<>();
        for(int j=start;j<end;j++){
            if(ids[j]<=0||ids[j]>0xffffffffL||!wanted.add(ids[j]))throw invalid();
            uids.add(Long.toString(ids[j]));
        }
        Set<String> seen=new HashSet<>();List<FetchResponse> out=new ArrayList<>();
        for(Response r:request("UID FETCH "+uids+" (UID X-GM-MSGID"+fields+")",null)){
            if(!(r instanceof FetchResponse))continue;
            FetchResponse f=(FetchResponse)r;
            UID u=f.getItem(UID.class);
            if(u==null||!wanted.remove(u.uid)||!seen.add(id(f)))throw invalid();
            out.add(f);
        }
        if(!wanted.isEmpty())throw invalid();
        out.sort((a,b)->Long.compare(b.getItem(UID.class).uid,a.getItem(UID.class).uid));return out;
    }
    private List<FetchResponse> selected(List<String> ids,String fields)throws Exception{
        return selected(ids,fields,2);
    }
    static final int TEXT_LIMIT=16*1024;
    static final class TextRow {
        final long uid;
        final byte[] complete;
        TextRow(long uid,byte[] complete){this.uid=uid;this.complete=complete;}
    }
    // Fetch at most one bounded prefix for each requested text. Large messages still
    // use the range reader and only a complete literal can enter the text parser.
    Map<String,TextRow> texts(List<String> ids)throws Exception{
        Map<String,TextRow> page=new LinkedHashMap<>();
        for(FetchResponse f:selected(ids," RFC822.SIZE BODY.PEEK[]<0."+TEXT_LIMIT+">",3)){
            RFC822SIZE size=f.getItem(RFC822SIZE.class);
            BODY body=f.getItem(BODY.class);
            if(size==null||size.size<=0||body==null||body.getOrigin()!=0||!"".equals(body.getSection())||
                body.getByteArray()==null||body.getByteArray().getCount()!=Math.min(TEXT_LIMIT,size.size))throw invalid();
            page.put(id(f),new TextRow(f.getItem(UID.class).uid,size.size<=TEXT_LIMIT?body.getByteArray().getNewBytes():null));
        }
        return page;
    }
    Map<String,Long> resolve(List<String> ids)throws Exception{
        Map<String,Long> uids=new LinkedHashMap<>();
        for(FetchResponse f:selected(ids,"",1))uids.put(id(f),f.getItem(UID.class).uid);
        return uids;
    }
    List<FetchResponse> attachments(List<String> ids)throws Exception{
        return selected(ids," BODYSTRUCTURE"+InventoryWire.FIELDS,3);
    }
    private List<FetchResponse> selected(List<String> ids,String fields,int items)throws Exception{
        if(ids.isEmpty())return Collections.emptyList();
        Set<String> wanted=new HashSet<>(ids);
        if(ids.size()>BATCH||wanted.size()!=ids.size())throw invalid();
        StringBuilder query=new StringBuilder("UID SEARCH ");
        for(int j=0;j<ids.size();j++){
            String id=ids.get(j);LetterReader.validate(id);
            if(j>0)query.append(' ');
            if(j+1<ids.size())query.append("OR ");
            query.append("X-GM-MSGID ").append(id);
        }
        long[] found=search(request(query.toString(),null));
        if(found.length>ids.size())throw invalid();
        if(found.length==0)return Collections.emptyList();
        List<FetchResponse> batch=page(found,found.length,BATCH,fields);
        for(FetchResponse f:batch)if(!wanted.remove(id(f))||f.getItemCount()!=items)throw invalid();
        return batch;
    }
    // Ask for thread references only for already identified group messages.
    // Do not add References to the initial whole-mailbox scan.
    private static final String GROUP_FIELDS=InventoryWire.FIELDS.replace(" FROM TO ",
        " FROM TO CC BCC X-SMSSYNC-THREAD REFERENCES ");
    Map<String,byte[]> groupHeaders(List<String> ids)throws Exception{
        if(ids.size()>BATCH||new HashSet<>(ids).size()!=ids.size())throw invalid();
        for(String id:ids)LetterReader.validate(id);
        Map<String,byte[]> out=new LinkedHashMap<>();
        // Bound the depth of nested IMAP OR searches on large groups. The server
        // can reject a deep expression even when the individual IDs are valid.
        for(int i=0;i<ids.size();i+=6){
            List<String> part=ids.subList(i,Math.min(ids.size(),i+6));
            List<FetchResponse> data;
            try{data=selected(part,GROUP_FIELDS);}
            catch(SearchRejected rejected){
                if(part.size()==1)throw rejected;
                data=new ArrayList<>();
                for(String id:part)data.addAll(selected(Collections.singletonList(id),GROUP_FIELDS));
            }
            for(FetchResponse f:data){
                BODY body=f.getItem(BODY.class);
                if(body==null||!body.isHeader()||body.getOrigin()!=-1||
                    !body.getSection().toUpperCase(Locale.ROOT).startsWith("HEADER.FIELDS (")||
                    body.getByteArray()==null)throw invalid();
                // The protocol and exact message ID are already verified. An unreadable
                // individual header remains isolated and cannot block older conversations.
                if(body.getByteArray().getCount()>32768)continue;
                byte[] header=body.getByteArray().getNewBytes();
                if(header.length<2||header[header.length-2]!=13||header[header.length-1]!=10)continue;
                out.put(id(f),header);
            }
        }
        return out;
    }
    Map<String,MediaInfo> media(List<String> ids)throws Exception{
        Map<String,MediaInfo> result=new HashMap<>();
        for(FetchResponse f:selected(ids," BODYSTRUCTURE")){
            String id=id(f);
            if(f.getItem(BODYSTRUCTURE.class)==null)throw invalid();
            MediaInfo m=MediaInfo.from(f.getItem(BODYSTRUCTURE.class));
            if(m.bits!=0)result.put(id,m);
        }
        return result;
    }
}
