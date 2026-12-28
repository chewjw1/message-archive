// Private 3.1. Transport, provider table and conversation size are independent.
package sms.backup.plus.service;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import com.fsck.k9.mail.Message;
import java.util.*;
import sms.backup.plus.mail.DataType;
import sms.backup.plus.mail.MmsSnapshot;

final class ChatMeta {
    enum Format {
        SMS("SMS"),MMS("MMS"),RCS("RCS"),POSSIBLE_RCS("Possible RCS"),LIKELY_MMS("Likely MMS"),UNRESOLVED("MMS or RCS");
        final String title;Format(String s){title=s;}
    }
    enum Chat {
        GROUP("Group"),DIRECT("One-to-one"),UNKNOWN("Size unknown");
        final String title;Chat(String s){title=s;}
    }
    static final class Tag {
        final Format format;
        final String basis;
        Tag(Format f,String b){format=f;basis=b;}
    }
    final MmsSnapshot mms;
    final Tag tag;
    final Chat chat;
    final String title,detail,identity;
    final boolean manuallySet;
    static boolean value(String v){
        return !v.isEmpty()&&!v.equals("0")&&!v.equals("-1")&&!v.equalsIgnoreCase("null");
    }
    static Tag detect(Cursor c,MessageFilter.Row r){
        boolean rcs=false,mms=false,restricted=false;
        for(String col:RcsInspector.FLAGS){
            int i=c.getColumnIndex(col);
            if(i<0||c.isNull(i)||c.getType(i)==Cursor.FIELD_TYPE_BLOB)continue;
            String v=c.getString(i);
            if(RcsInspector.marker(col,v))rcs=true;
            if(!col.contains("rcs")&&"mms".equalsIgnoreCase(v.trim()))mms=true;
        }
        if(rcs&&mms)return new Tag(Format.UNRESOLVED,"Conflicting Android protocol labels");
        if(rcs)return new Tag(Format.RCS,"Android supplied an RCS marker");
        if(mms)return new Tag(Format.MMS,"Android labeled the protocol MMS");
        if(r.kind==DataType.SMS)return new Tag(Format.SMS,"Stored in the SMS table");
        boolean carrier=value(Device.str(c,"m_id")),tx=value(Device.str(c,"tr_id")),location=value(Device.str(c,"ct_l"));
        if(carrier&&(tx||location))return new Tag(Format.LIKELY_MMS,"MMS message ID and transaction or location metadata");
        for(String col:RcsInspector.RESTRICTIONS)if(RcsInspector.positive(Device.str(c,col)))restricted=true;
        boolean noCarrier=!carrier&&!tx&&!location;
        boolean known=c.getColumnIndex("m_id")>=0&&c.getColumnIndex("tr_id")>=0&&c.getColumnIndex("ct_l")>=0;
        if(noCarrier&&!r.media&&!r.body.trim().isEmpty()&&(known||restricted))
            return new Tag(Format.POSSIBLE_RCS,restricted?"Restricted text in the MMS table without visible carrier IDs":"Text only in the MMS table without carrier IDs");
        return new Tag(Format.UNRESOLVED,"Android supplied no conclusive protocol label");
    }
    // Read Android's optional thread participant counts once. Never insert or create a thread.
    static Map<String,Integer> threads(ContentResolver cr){
        Map<String,Integer> counts=new HashMap<>();
        Uri uri=Uri.parse("content://mms-sms/conversations?simple=true");
        try(Cursor c=cr.query(uri,new String[]{"_id","recipient_ids"},null,null,null)){
            if(c==null)return counts;
            while(c.moveToNext()){
                String id=Device.str(c,"_id");
                if(id.isEmpty()||id.equals("0")||id.equals("-1"))continue;
                Set<String> ids=new HashSet<>();
                for(String token:Device.str(c,"recipient_ids").split("\\s+"))if(token.matches("[1-9][0-9]*"))ids.add(token);
                if(!ids.isEmpty())counts.put(id,ids.size());
            }
        }catch(RuntimeException ignored){counts.clear();}
        return counts;
    }
    private static void add(Map<String,String> peers,NameBook names,String raw){
        String n=NameBook.number(raw);
        if(!n.isEmpty()&&!names.self.contains(n))peers.putIfAbsent(n,raw);
    }
    static String identity(MessageFilter.Row r){
        return Match.sha("transport/"+r.fingerprint()+"/"+new TreeSet<>(r.audience));
    }
    ChatMeta(Cursor c,MessageFilter.Row r,NameBook names,Map<String,Integer> threads,SharedPreferences p){
        mms=r.mms;
        identity=identity(r);
        String override=p.getString("format."+identity,"");
        manuallySet="SMS".equals(override)||"MMS".equals(override)||"RCS".equals(override);
        tag=manuallySet?new Tag(Format.valueOf(override),"Set by you for this message"):detect(c,r);
        Map<String,String> people=new TreeMap<>();
        for(String a:r.peers)add(people,names,a);
        int count=threads.getOrDefault(Device.str(c,"thread_id"),0);
        boolean group=count>1||people.size()>1;
        boolean me=false;
        if(!r.sent&&r.kind==DataType.MMS){
            Map<String,String> extra=new TreeMap<>();
            for(String a:r.audience){
                if(names.self.contains(NameBook.number(a)))me=true;
                add(extra,names,a);
            }
            extra.keySet().removeAll(people.keySet());
            // One TO address on a received MMS often means the owner. Do not assume it is another party.
            if(extra.size()>=2||me&&!extra.isEmpty())group=true;
            if(group)people.putAll(extra);
        }
        if(group)chat=Chat.GROUP;
        else if(people.size()==1&&(count==1||r.sent||r.kind==DataType.SMS||me))chat=Chat.DIRECT;
        else chat=Chat.UNKNOWN;
        List<String> labels=new ArrayList<>(),sources=new ArrayList<>();
        for(Map.Entry<String,String> e:people.entrySet()){
            String raw=e.getValue(),name=names.display(raw);
            NameBook.Label match=names.label(raw);
            if(name.isEmpty())continue;
            String val=match.text.isEmpty()?NameBook.clean(raw):name+"  ·  "+NameBook.clean(raw);
            sources.add(val+"\n"+match.source);
            if(name.length()>48)name=name.substring(0,name.offsetByCodePoints(0,Math.min(name.codePointCount(0,name.length()),45)))+"…";
            labels.add(name);
        }
        labels.sort(String.CASE_INSENSITIVE_ORDER);
        String display=labels.isEmpty()?"Unknown number":String.join(", ",labels.subList(0,Math.min(5,labels.size())));
        if(labels.size()>5)display+=" +"+(labels.size()-5);
        if(chat==Chat.GROUP&&labels.size()<=1)display+=" and others";
        title=display;
        detail=String.join("\n\n",sources);
    }
    String subject(){
        return "["+tag.format.title+"] "+(chat==Chat.GROUP?"Group · ":"")+title;
    }
    void decorate(Message m)throws Exception{
        m.setSubject(subject());
        m.setHeader("X-Archive-Transport",tag.format.name());
        m.setHeader("X-Archive-Evidence",tag.basis);
        m.setHeader("X-Archive-Conversation",chat.name());
        m.setHeader("X-Archive-Names","local-v3");
    }
}
