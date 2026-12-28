// SMS Backup+ Private 3.10 / 3.11. Display and recovery evidence only. Apache-2.0.
package sms.backup.plus.service;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.mail.internet.*;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.StringReader;

/** Short-lived decoded backup, never a phone-write operation or a disk cache. */
final class Letter {
    static final class File {
        final String name,type;
        final byte[] bytes;
        File(String name,String type,byte[] bytes){this.name=name;this.type=type;this.bytes=bytes;}
    }
    final String id,text,issue,subject,digest;
    final ArchiveHeader header;
    final List<File> files;
    final List<String> participants;
    final boolean complete,bodyVerified,rolesVerified,sent,directionKnown;

    private Letter(String id,Parser p){
        this.id=id;header=p.header;digest=p.digest;
        files=Collections.unmodifiableList(p.files);
        participants=Collections.unmodifiableList(new ArrayList<>(p.participants));
        text=p.text.toString();issue=p.issue;complete=issue.isEmpty();subject=p.subject;
        sent=p.sent;directionKnown=p.directionKnown;
        bodyVerified=p.bodyVerified;rolesVerified=p.rolesVerified;
    }

    static Letter parse(String id,byte[] raw)throws Match.Stop{
        LetterReader.validate(id);
        return decode(id,raw);
    }
    static Letter staged(byte[] raw)throws Match.Stop{return decode("",raw);}
    private static Letter decode(String id,byte[] raw)throws Match.Stop{
        if(raw==null||raw.length<4||raw.length>Device.MAX)throw invalid();
        Parser p=new Parser(raw);
        try{
            p.part(0,raw.length,0,false);
            if(p.text.length()==0&&p.files.isEmpty())p.problem("This backup has no readable message.");
            if("SMS".equals(p.header.kind)&&(p.texts!=1||p.leaves!=1))
                p.problem("This SMS has unexpected content.");
            if("MMS".equals(p.header.kind))p.envelope();
            else if(!p.header.address.isEmpty())p.participants.add(p.header.address);
            return new Letter(id,p);
        }catch(Match.Stop e){throw e;}
        catch(Exception e){throw invalid();} // Never present MIME data in an exception.
    }
    private static Match.Stop invalid(){return new Match.Stop("This message is damaged or has an unsupported format.");}

    /**
     * Limit MIME fanout, nesting, headers and text before constructing objects.
     * Work with slices of a single wire buffer. Never dispatch an arbitrary
     * DataHandler, follow an embedded URL or execute HTML or embedded messages.
     */
    static List<String[]> roles(String encoded)throws Exception{
        return Parser.array(Parser.decodeMetadata(encoded),true);
    }
    private static final class Parser {
        static final int TEXT_MAX=256*1024;
        final byte[] raw;
        final StringBuilder text=new StringBuilder();
        final List<File> files=new ArrayList<>();
        final Set<String> participants=new LinkedHashSet<>();
        String issue="",subject="",digest="";
        int parts,leaves,texts;
        boolean sent,directionKnown,bodyVerified,rolesVerified;
        ArchiveHeader header;
        InternetHeaders root;
        Parser(byte[] raw){this.raw=raw;}
        void problem(String reason){if(issue.isEmpty())issue=reason;}

        int headerEnd(int start,int end,int limit)throws Match.Stop{
            int stop=Math.min(end,start+limit),lines=0,begin=start;
            for(int i=start;i<stop;i++){
                if(raw[i]==0||i-begin>16384)throw invalid();
                if(raw[i]!='\n')continue;
                if(i==begin||i==begin+1&&raw[begin]=='\r')return i+1;
                if(++lines>1000)throw invalid();
                begin=i+1;
            }
            throw invalid();
        }
        void identify(int offset)throws Exception{
            header=ArchiveHeader.parse(Arrays.copyOf(raw,offset));
            if(header==null)throw new Match.Stop("This Gmail item is not a recognized message backup.");
            String direction=Match.header(root,"X-smssync-type");
            boolean mms="MMS".equals(header.kind);
            sent="2".equals(direction)||mms&&"128".equals(direction);
            directionKnown=sent||"1".equals(direction)||mms&&"132".equals(direction);
            MessageDigest hash=Match.digest();
            hash.update(raw,offset,raw.length-offset);
            digest=Match.hex(hash.digest());
            String expected=Match.header(root,"X-Archive-Body-SHA256").replaceAll("\\s","");
            bodyVerified=digest.equalsIgnoreCase(expected);
            if(!bodyVerified&&!expected.isEmpty())problem("The message content differs from its saved checksum.");
            if(root.getHeader("X-Archive-Body-SHA256")!=null&&expected.isEmpty())problem("Missing body checksum.");
            if("SMS".equals(header.kind)&&!header.key.isEmpty()&&directionKnown&&bodyVerified){
                String addr=Match.header(root,"X-smssync-address");
                if(!Match.id(header.kind,header.ms,addr,direction,digest).equals(header.key))
                    problem("The SMS details differ from the saved message key.");
            }
        }

        void part(int start,int end,int depth,boolean alternative)throws Exception{
            if(depth>4||++parts>96||end<=start)throw invalid();
            if(Thread.currentThread().isInterrupted())throw new Match.Stop("Reading stopped.");
            int body=headerEnd(start,end,depth==0?192*1024:16*1024);
            InternetHeaders h=new InternetHeaders(new ByteArrayInputStream(raw,start,body-start));
            if(depth==0){root=h;identify(body);}
            String rawType=Match.header(h,"Content-Type");
            if(rawType.length()>8192)throw invalid();
            ContentType type=new ContentType(rawType.isEmpty()?"text/plain":rawType);
            String mime=type.getBaseType().toLowerCase(Locale.ROOT);
            if(!mime.matches("[a-z0-9!#$&^_.+-]{1,80}/[a-z0-9!#$&^_.+-]{1,100}"))throw invalid();
            String enc=Match.header(h,"Content-Transfer-Encoding").toLowerCase(Locale.ROOT);
            if(mime.startsWith("multipart/")){
                if(!enc.isEmpty()&&!enc.equals("7bit")&&!enc.equals("8bit")&&!enc.equals("binary"))throw invalid();
                if(!mime.equals("multipart/mixed")&&!mime.equals("multipart/related")&&!mime.equals("multipart/alternative"))
                    problem("Unsupported multipart format.");
                multipart(body,end,depth,type.getParameter("boundary"),mime.equals("multipart/alternative"));
                return;
            }
            leaves++;
            if(mime.equals("text/html")||mime.equals("application/xhtml+xml")||mime.equals("image/svg+xml")||
                    mime.startsWith("message/")||mime.equals("application/smil")){
                if(!alternative||!mime.equals("text/html"))problem("An embedded message or active content was skipped.");
                return;
            }
            String rawDisp=Match.header(h,"Content-Disposition");
            if(rawDisp.length()>8192)throw invalid();
            ContentDisposition disp=rawDisp.isEmpty()?null:new ContentDisposition(rawDisp);
            if(mime.equals("text/plain")&&(disp==null||!"attachment".equalsIgnoreCase(disp.getDisposition()))){
                if(end-body>TEXT_MAX*4)throw new Match.Stop("Message text exceeds the preview limit.");
                byte[] payload=decode(body,end,enc);
                if(payload.length==0)problem("This message contains an empty text part.");
                String item=string(payload,type.getParameter("charset"));
                if(item.indexOf('\0')>=0)throw invalid();
                if(item.length()+text.length()>TEXT_MAX)throw new Match.Stop("Message text exceeds the preview limit.");
                if(texts++>0)text.append('\n');
                text.append(item); // Keep leading/trailing whitespace for phone comparison.
            }else{
                String name=disp==null?null:disp.getParameter("filename");
                if(name==null)name=type.getParameter("name");
                name=name==null?"":NameBook.clean(MimeUtility.decodeText(name)).replace('/','_').replace('\\','_');
                if(name.length()>120)name=name.substring(0,120);
                if(name.isEmpty()||name.equals(".")||name.equals(".."))name="Attachment "+(files.size()+1);
                byte[] payload=decode(body,end,enc);
                if(payload.length==0)problem("An attachment is empty.");
                else files.add(new File(name,mime,payload));
            }
        }

        // A delimiter is a complete line. Its preceding CRLF belongs to the
        // delimiter; preserve any earlier CRLF that actually belongs to the text.
        void multipart(int body,int end,int depth,String boundary,boolean alternative)throws Exception{
            if(boundary==null||!boundary.matches("[\\x20-\\x7e]{1,120}"))throw invalid();
            byte[] marker=("--"+boundary).getBytes(StandardCharsets.US_ASCII);
            int start=-1;
            for(int i=body;i<end;){
                int line=i;
                while(i<end&&raw[i]!='\n')i++;
                int next=i<end?i+1:end;
                int last=i;
                i=next;
                while(last>line&&(raw[last-1]=='\r'||raw[last-1]==' '||raw[last-1]=='\t'))last--;
                int n=last-line;
                if(n!=marker.length&&n!=marker.length+2)continue;
                int k=0;while(k<marker.length&&raw[line+k]==marker[k])k++;
                if(k!=marker.length)continue;
                boolean close=n==marker.length+2;
                if(close&&(raw[last-2]!='-'||raw[last-1]!='-'))continue;
                if(start>=0){
                    int finish=line;
                    if(finish>start&&raw[finish-1]=='\n')finish--;
                    if(finish>start&&raw[finish-1]=='\r')finish--;
                    part(start,finish,depth+1,alternative);
                }
                if(close){if(start<0)throw invalid();return;}
                start=next;
            }
            throw new Match.Stop("The attachment list is incomplete.");
        }

        byte[] decode(int from,int end,String enc)throws Exception{
            switch(enc){
                case "":case "binary":case "7bit":case "8bit":return Arrays.copyOfRange(raw,from,end);
                case "quoted-printable":{
                    byte[] out=new byte[end-from];
                    int n=0;
                    for(int i=from;i<end;i++){
                        if(raw[i]!='='){out[n++]=raw[i];continue;}
                        if(i+1<end&&raw[i+1]=='\n'){i++;continue;}
                        if(i+2>=end)throw invalid();
                        if(raw[i+1]=='\r'&&raw[i+2]=='\n'){i+=2;continue;}
                        int hi=Character.digit((char)raw[++i],16),lo=Character.digit((char)raw[++i],16);
                        if(hi<0||lo<0)throw invalid();
                        out[n++]=(byte)(hi*16+lo);
                    }
                    return n==out.length?out:Arrays.copyOf(out,n);
                }
                case "base64":{
                    // MIME decoder otherwise accepts arbitrary garbage and missing padding.
                    int n=0,pad=0;
                    for(int i=from;i<end;i++){
                        int v=raw[i];
                        if(v=='\r'||v=='\n'||v==' '||v=='\t')continue;
                        if(v=='='){if(++pad>2)throw invalid();}
                        else if(pad!=0||!(v>='0'&&v<='9'||v>='A'&&v<='Z'||v>='a'&&v<='z'||v=='+'||v=='/'))throw invalid();
                        n++;
                    }
                    if(n%4!=0)throw invalid();
                    byte[] out=new byte[n/4*3-pad];
                    try(java.io.InputStream in=Base64.getMimeDecoder().wrap(new ByteArrayInputStream(raw,from,end-from))){
                        int done=0;
                        while(done<out.length){
                            int read=in.read(out,done,out.length-done);
                            if(read<=0)throw invalid();
                            done+=read;
                        }
                        if(in.read()!=-1)throw invalid();
                    }
                    return out;
                }
                default:throw new Match.Stop("Unsupported message encoding.");
            }
        }

        static String string(byte[] bytes,String charset)throws Exception{
            Charset cs=charset==null||charset.isEmpty()?StandardCharsets.UTF_8:Charset.forName(charset);
            return cs.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }

        // Reassemble the bounded, numbered metadata generated by MmsEnvelope.
        String encoded(String key)throws Exception{
            StringBuilder all=new StringBuilder();
            for(int i=1;i<=192;i++){
                String s=Match.header(root,key+(i==1?"":"-"+i)).replaceAll("\\s","");
                if(s.isEmpty())break;
                if(s.length()>720)throw invalid();
                all.append(s);
                if(s.length()!=720)break;
            }
            return all.toString();
        }
        static String decodeMetadata(String s)throws Exception{
            return string(Base64.getDecoder().decode(s),"UTF-8");
        }
        // Stream only the writer's exact array shape. Never build a recursive
        // object graph for arbitrary archived JSON, even with a valid checksum.
        static List<String[]> array(String s,boolean pairs)throws Exception{
            List<String[]> out=new ArrayList<>();
            try(JsonReader in=new JsonReader(new StringReader(s))){
                in.beginArray();
                while(in.hasNext()){
                    if(out.size()>=256)throw invalid();
                    if(pairs)in.beginArray();
                    String[] entry=new String[pairs?2:1];
                    for(int i=0;i<entry.length;i++){
                        if(in.peek()!=JsonToken.STRING)throw invalid();
                        entry[i]=in.nextString();
                        if(entry[i].length()>256)throw invalid();
                    }
                    if(pairs)in.endArray();
                    out.add(entry);
                }
                in.endArray();
                if(in.peek()!=JsonToken.END_DOCUMENT)throw invalid();
            }
            return out;
        }
        void envelope()throws Exception{
            String expected=Match.header(root,"X-Archive-MMS-Metadata-SHA256").replaceAll("\\s","");
            if(expected.isEmpty())return; // Legacy records remain readable without a verified envelope.
            String sub=encoded("X-Archive-MMS-Subject-B64"),recipients=encoded("X-Archive-MMS-Roles-B64"),
                seq=encoded("X-Archive-MMS-Sequence-B64"),skipped=Match.header(root,"X-Archive-MMS-SMIL-Skipped");
            if(skipped.isEmpty())skipped="0";
            if(!skipped.matches("[0-9]{1,5}")||
               !expected.equalsIgnoreCase(Match.sha("mms-v1\n"+sub+"\n"+recipients+"\n"+seq+"\n"+skipped))){
                problem("The MMS details differ from the saved checksum.");return;
            }
            String original=decodeMetadata(sub);
            List<String[]> roles=array(decodeMetadata(recipients),true),order=array(decodeMetadata(seq),false);
            if(order.size()!=leaves)throw invalid();
            boolean ordered=true;
            Set<Integer> seen=new HashSet<>();
            for(String[] field:order){
                String seqNo=field[0];
                if(!seqNo.matches("[0-9]{1,9}")||!seen.add(Integer.parseInt(seqNo)))ordered=false;
            }
            int senders=0,others=0;
            boolean valid=true;
            Set<String> to=new HashSet<>();
            for(String[] pair:roles){
                String role=pair[0],addr=NameBook.number(pair[1]);
                if("insert-address-token".equals(addr)&&"137".equals(role)&&sent)continue;
                if(!addr.matches("\\+?[0-9]{3,20}")){valid=false;continue;}
                if("137".equals(role))senders++;
                else if("151".equals(role)||"130".equals(role)||"129".equals(role)){
                    if(!to.add(addr))valid=false;
                    others++;
                }else valid=false;
                participants.add(addr);
            }
            subject=original;
            boolean group=header.detail.contains(" · Group")||header.detail.contains("Multiple recipients");
            // In an inbound group, one TO address may be the owner. Require
            // at least two distinct recipients plus a separate originator.
            rolesVerified=valid&&ordered&&directionKnown&&
                (sent?senders<=1&&others>=(group?2:1):senders==1&&(!group||others>=2))&&
                participants.size()==senders+others;
        }
    }
}
