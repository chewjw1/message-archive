// SMS Backup+ Private 3.14, Apache-2.0.
package sms.backup.plus.service;
import com.sun.mail.iap.*;
import com.sun.mail.imap.protocol.*;
import java.io.*;
import java.util.*;

/** Fetch only the requested MIME part. Resolve the immutable Gmail ID within
 * the current read-only selection and recheck it with every byte range. */
final class MailPart implements RangeVideo.Source {
    static final class Absent extends IOException {}
    static final int PHOTO_LIMIT=6*1024*1024;
    private final HistoryMail mail;
    private final long uid;
    private final String id,section,type;
    private final int size;
    private final boolean base64;
    private MailPart(HistoryMail m,long u,String i,String path,BODYSTRUCTURE body)throws IOException{
        mail=m;uid=u;id=i;section=path;type=(body.type+"/"+body.subtype).toLowerCase(Locale.ROOT);
        long n=body.size;
        if(n<=0||n>64L*1024*1024)throw new IOException();
        size=(int)n;
        base64="base64".equalsIgnoreCase(body.encoding);
        if(!base64&&!"binary".equalsIgnoreCase(body.encoding)&&!"8bit".equalsIgnoreCase(body.encoding))throw new IOException();
    }
    static MailPart open(HistoryMail mail,Threads.Item row,int kind)throws Exception{
        LetterReader.validate(row.id);
        long[] hits=HistoryMail.search(mail.request("UID SEARCH X-GM-MSGID "+row.id,null));
        if(hits.length!=1)throw new IOException();
        FetchResponse f=mail.page(hits,1,1," BODYSTRUCTURE"+InventoryWire.FIELDS).get(0);
        return from(mail,row,kind,f);
    }
    static MailPart from(HistoryMail mail,Threads.Item row,int kind,FetchResponse f)throws Exception{
        UID uid=f.getItem(UID.class);
        if(uid==null||uid.uid<=0||f.getItemCount()!=3)throw new IOException();
        BODY hdr=f.getItem(BODY.class);
        if(!HistoryMail.id(f).equals(row.id)||hdr==null||!hdr.isHeader()||hdr.getOrigin()!=-1||
           hdr.getByteArray()==null||hdr.getByteArray().getCount()>64*1024)throw new IOException();
        ByteArray header=hdr.getByteArray();
        ArchiveHeader h=ArchiveHeader.parse(Arrays.copyOfRange(header.getBytes(),header.getStart(),header.getStart()+header.getCount()));
        if(h==null||h.ms!=row.ms||!h.kind.equals(row.kind)||!h.address.equals(row.address)||!h.key.equals(row.key))throw new IOException();
        MailPart part=locate(mail,uid.uid,row.id,kind,f.getItem(BODYSTRUCTURE.class),"",0);
        if(part==null)throw new Absent();
        return part;
    }
    private static MailPart locate(HistoryMail m,long uid,String id,int kind,BODYSTRUCTURE body,String path,int depth)throws Exception{
        if(body==null||depth>8)throw new IOException();
        if(body.isMulti()){
            if(body.bodies==null||body.bodies.length>128)throw new IOException();
            for(int i=0;i<body.bodies.length;i++){
                String next=(path.isEmpty()?"":path+".")+(i+1);
                MailPart part=locate(m,uid,id,kind,body.bodies[i],next,depth+1);
                if(part!=null)return part;
            }
            return null;
        }
        return MediaInfo.kind(body.type+"/"+body.subtype)==kind?new MailPart(m,uid,id,path.isEmpty()?"1":path,body):null;
    }
    @Override public int length(){return size;}
    @Override public boolean encoded(){return base64;}
    @Override public byte[] read(int start,int n)throws IOException{
        if(start<0||n<=0||n>ReadWindow.MAX||start>size-n)throw new IOException();
        try{
            FetchResponse f=mail.page(new long[]{uid},1,1," BODY.PEEK["+section+"]<"+start+"."+n+">").get(0);
            BODY body=f.getItem(BODY.class);
            if(!id.equals(HistoryMail.id(f))||body==null||!section.equals(body.getSection())||
                body.getOrigin()!=start||body.getByteArray()==null||body.getByteArray().getCount()!=n)throw new IOException();
            ByteArray data=body.getByteArray();
            return Arrays.copyOfRange(data.getBytes(),data.getStart(),data.getStart()+n);
        }catch(Exception bad){throw new IOException("Attachment unavailable.");}
    }
    Letter.File photo(int limit)throws Exception{
        if(size>limit||size>Device.MAX||!type.startsWith("image/"))throw new IOException();
        byte[] wire=new byte[size];
        ReadWindow window=new ReadWindow();
        for(int pos=0;pos<size;){
            long start=System.nanoTime();
            byte[] chunk=read(pos,Math.min(window.next(),size-pos));
            window.received(chunk.length,System.nanoTime()-start);
            System.arraycopy(chunk,0,wire,pos,chunk.length);pos+=chunk.length;
        }
        return new Letter.File("Photo",type,base64?Base64.getMimeDecoder().decode(wire):wire);
    }
}
