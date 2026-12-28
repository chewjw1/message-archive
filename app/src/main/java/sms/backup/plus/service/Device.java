// Private edition of SMS Backup+, Apache 2.0.
package sms.backup.plus.service;

import android.content.*;
import android.database.Cursor;
import com.fsck.k9.mail.Message;
import com.fsck.k9.mail.internet.MimeMessage;
import sms.backup.plus.contacts.ContactAccessor;
import sms.backup.plus.mail.*;
import sms.backup.plus.preferences.Preferences;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

final class Device {
    static final int MAX=24*1024*1024;
    final ContentResolver resolver;
    final BackupQueryBuilder queries;
    final MessageConverter converter;
    final NameBook names;
    final SharedPreferences settings;
    private Map<String,Integer> threads;
    ChatMeta describe(Cursor c,MessageFilter.Row row){
        if(threads==null)threads=ChatMeta.threads(resolver);
        return new ChatMeta(c,row,names,threads,settings);
    }
    final File temp;
    Device(Context c,String email){this(c,email,new Preferences(c));}
    Device(Context c,String email,Preferences prefs){
        resolver=c.getContentResolver();
        names=new NameBook(c);
        settings=MessageFilter.settings(c);
        queries=new BackupQueryBuilder(prefs.getDataTypePreferences());
        converter=email.isEmpty()?null:new MessageConverter(c,prefs,email,names,new ContactAccessor());
        temp=new File(c.getCacheDir(),"append.tmp");
    }
    Cursor rows(DataType t,long from,long until) throws Match.Stop {
        return rows(t,from,until,null,null);
    }
    // Diagnostics share the actual eligibility rules while requesting a much smaller projection.
    Cursor rows(DataType t,long from,long until,String[] projection,android.os.CancellationSignal signal) throws Match.Stop {
        BackupQueryBuilder.Query q=queries.buildQueryForDataType(t,null,0);
        long scale=t==DataType.MMS?1000:1;
        String[] args=Arrays.copyOf(q.selectionArgs,q.selectionArgs.length+1);
        args[0]=""+(from/scale-1);
        args[args.length-1]=""+(until/scale);
        String selection=q.selection+" AND date <= ?";
        if(t==DataType.SMS)selection+=" AND type IN (1,2)";
        if(t==DataType.MMS)selection+=" AND msg_box IN (1,2)";
        Cursor c=signal==null ? resolver.query(q.uri,q.projection,selection,args,q.sortOrder)
            : resolver.query(q.uri,projection,selection,args,q.sortOrder,signal);
        if(c==null)throw new Match.Stop(t+" is unavailable on this phone. Check access or deselect this source.");
        return c;
    }
    String probe(DataType t,long from,long until) throws Match.Stop {
        int count;
        try(Cursor c=rows(t,from,until)){count=c.getCount();}
        BackupQueryBuilder.Query q=queries.buildMostRecentQueryForDataType(t);
        String latest="No dated records";
        Cursor c=resolver.query(q.uri,q.projection,q.selection,q.selectionArgs,q.sortOrder);
        if(c!=null)try(Cursor one=new LimitedCursor(c,1)){
            if(one.moveToFirst()){
                long ms=Match.millis(one.getLong(one.getColumnIndexOrThrow("date")));
                if(ms>0)latest="Latest visible  "+Match.secondsAsDate(ms).substring(0,10);
            }
        }
        return String.format(Locale.US,"%s  ·  %,d in range\n%s\n",t,count,latest);
    }
    static String str(Cursor c,String col){
        int i=c.getColumnIndex(col);return i<0||c.isNull(i)?"":c.getString(i);
    }
    static long sent(Cursor c){
        try{return Match.millis(Long.parseLong(str(c,"date_sent")));}catch(NumberFormatException e){return -1;}
    }
    static class Large extends IOException {}
    static final class Storage extends Match.Stop {
        Storage(){ super("Private storage unavailable. Check free space on this phone, then resume. Nothing was sent for this item."); }
    }
    // Distinguish exhausted local storage from missing provider media. A storage
    // failure must pause the entire run before the durable cursor advances.
    private static final class Stage extends OutputStream {
        final FileOutputStream file;
        int remaining=MAX;
        Stage(File target)throws Storage {
            try{file=new FileOutputStream(target);}catch(IOException e){throw new Storage();}
        }
        void seek(int position)throws Storage {
            try{file.getChannel().position(position);}catch(IOException e){throw new Storage();}
            remaining=MAX-position;
        }
        @Override public void write(int b)throws IOException{
            if(remaining==0)throw new Large();
            try{file.write(b);}catch(IOException e){throw new Storage();}
            remaining--;
        }
        @Override public void write(byte[] b,int off,int len)throws IOException{
            if(len>remaining)throw new Large();
            try{file.write(b,off,len);}catch(IOException e){throw new Storage();}
            remaining-=len;
        }
        @Override public void close()throws Storage {
            try{file.close();}catch(IOException e){throw new Storage();}
        }
    }
    // Only local, read-only preview requests use this bounded memory sink.
    static final class Capture extends OutputStream {
        private ByteArrayOutputStream body=new ByteArrayOutputStream();
        private byte[] header;
        @Override public void write(int b)throws IOException{
            if(body.size()>=LocalMedia.LIMIT)throw new Large();
            body.write(b);
        }
        @Override public void write(byte[] b,int off,int n)throws IOException{
            if(n>LocalMedia.LIMIT-body.size())throw new Large();
            body.write(b,off,n);
        }
        byte[] take()throws IOException{
            if(header==null||header.length>LocalMedia.LIMIT-body.size())throw new Large();
            ByteArrayOutputStream out=new ByteArrayOutputStream(header.length+body.size());
            out.write(header);body.writeTo(out);body=null;return out.toByteArray();
        }
    }
    Prepared capture(Cursor c,long ms,Capture capture)throws Exception{
        if(threads==null)threads=Collections.emptyMap();
        ChatMeta chat=describe(c,MessageFilter.read(resolver,c,DataType.MMS,ms));
        return prepare(c,DataType.MMS,ms,chat,false,capture);
    }
    static final class Sink extends OutputStream {
        final MessageDigest d=Match.digest();
        final Stage copy;
        Capture capture;
        int size;
        Sink(){this(null);}
        private Sink(Stage copy){this.copy=copy;}
        @Override public void write(int b)throws IOException{
            if(size==MAX)throw new Large();
            if(copy!=null)copy.write(b);
            if(capture!=null)capture.write(b);
            d.update((byte)b);
            size++;
        }
        @Override public void write(byte[] b,int off,int len)throws IOException{
            if(len>MAX-size)throw new Large();
            if(copy!=null)copy.write(b,off,len);
            if(capture!=null)capture.write(b,off,len);
            d.update(b,off,len);
            size+=len;
        }
    }
    static final class Prepared {
        final Message message;
        final Match.Stamp stamp;
        final String hash,metadata;
        final int encodedBytes;
        final File staged;
        Prepared(Message m,Match.Stamp s,String h,String metadata,int bytes,File staged){
            message=m;stamp=s;hash=h;this.metadata=metadata;encodedBytes=bytes;this.staged=staged;
        }
        void save(File f)throws Exception {
            boolean ok=false;
            try {
                if(staged==null){
                    try(OutputStream out=new BufferedOutputStream(new Stage(f),65536)){
                        message.writeTo(out);
                    }
                }else if(!staged.equals(f))throw new Storage();
                verify(f);
                ok=true;
            }finally{if(!ok && f.isFile())f.delete();}
        }
        private void verify(File f)throws Exception {
            if(f.length()>MAX)throw new Large();
            byte[] expected=headers(message);
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(f),65536))){
                byte[] actual=new byte[expected.length];in.readFully(actual);
                if(!Arrays.equals(expected,actual))throw new Storage();
                Match.Stamp serialized=Match.parse(new ByteArrayInputStream(actual),-1);
                if(serialized==null||!stamp.key.equals(serialized.key)||stamp.ms!=serialized.ms||!stamp.kind.equals(serialized.kind))
                    throw new Match.Stop("Generated message headers failed validation. No write attempted.");
                Sink body=new Sink();byte[] buf=new byte[65536];int n;
                while((n=in.read(buf))!=-1)body.write(buf,0,n);
                if(!hash.equals(Match.hex(body.d.digest()))){
                    if(staged!=null)throw new Storage();
                    throw new EOFException("Provider changed");
                }
            }catch(Match.Stop e){throw e;}
            catch(IOException e){throw new Storage();}
        }
    }
    private static byte[] headers(Message message)throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream(2048);
        ((MimeMessage)message).writeHeaderTo(out);
        out.write('\r');out.write('\n');
        if(out.size()>128*1024)throw new Large();
        return out.toByteArray();
    }
    private static void identify(Message msg,String key,String hash){
        msg.setHeader("X-smssync-key",key);
        msg.setHeader("Message-ID","<"+key+"@sms-backup-plus.local>");
        msg.setHeader("X-Archive-Body-SHA256",hash);
    }
    Prepared prepare(Cursor c, DataType type,long ms)throws Exception{
        ChatMeta chat=type==DataType.CALLLOG?null:describe(c,MessageFilter.read(resolver,c,type,ms));
        return prepare(c,type,ms,chat);
    }
    Prepared prepare(Cursor c,DataType type,long ms,ChatMeta chat)throws Exception{
        return prepare(c,type,ms,chat,false);
    }
    Prepared prepare(Cursor c, DataType type,long ms,ChatMeta chat,boolean upload)throws Exception{
        return prepare(c,type,ms,chat,upload,null);
    }
    private Prepared prepare(Cursor c,DataType type,long ms,ChatMeta chat,boolean upload,Capture capture)throws Exception{
        if(type==DataType.SMS && str(c,"body").isEmpty())return null;
        MmsSnapshot snapshot=chat==null?null:chat.mms;
        if(type==DataType.MMS && (snapshot==null||snapshot.id!=c.getLong(c.getColumnIndexOrThrow("_id"))))
            throw new IllegalStateException("Missing or changed MMS row");
        ConversionResult result=converter.convertMessages(c,type,snapshot);
        if(result.size()!=1)return null;
        Message msg=result.getMessages().get(0);
        if(chat!=null)chat.decorate(msg);
        String metadata=snapshot==null?"":MmsEnvelope.apply(msg,snapshot);
        String peer=type==DataType.CALLLOG?str(c,"number"):str(c,"address");
        if(type==DataType.MMS){
            // Include the entire envelope in approval, including group participants.
            peer=Arrays.toString(msg.getFrom())+"|"+Arrays.toString(msg.getRecipients(Message.RecipientType.TO));
        }
        String direction=str(c,type==DataType.MMS?"msg_box":"type");
        String legacy=Match.legacy(type.name(),str(c,"_id"),Headers.get(msg,"X-smssync-address"));
        boolean stage=upload&&type==DataType.MMS,complete=false;
        try {
            Prepared item;
            try(Stage file=stage?new Stage(temp):null){
                int space=0;
                if(stage){
                    // Reserve an exact header prefix, then stream the approved MIME
                    // snapshot once. The final keys have exactly the same length.
                    String blank=Match.sha("");
                    identify(msg,blank,blank);
                    space=headers(msg).length;
                    file.seek(space);
                }
                Sink body=new Sink(file);body.capture=capture;
                try(BufferedOutputStream out=new BufferedOutputStream(body,65536)){msg.getBody().writeTo(out);}
                if(body.size==0)return null;
                String hash=Match.hex(body.d.digest());
                String key=Match.id(type.name(),ms,peer,direction,hash);
                identify(msg,key,hash);
                byte[] bytes=headers(msg);
                if(capture!=null)capture.header=bytes;
                if(bytes.length>MAX-body.size)throw new Large();
                if(stage){
                    if(space!=bytes.length)throw new Match.Stop("MMS headers changed during staging. No write attempted.");
                    file.seek(0);file.write(bytes);
                }
                item=new Prepared(msg,new Match.Stamp(type.name(),ms,key,legacy),hash,metadata,body.size,stage?temp:null);
            }
            complete=true;
            return item;
        }finally{if(!complete && stage && temp.isFile())temp.delete();}
    }
}
