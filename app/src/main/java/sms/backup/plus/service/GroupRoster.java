// SMS Backup+ Private 3.17.1. Apache-2.0.
package sms.backup.plus.service;

import java.io.ByteArrayInputStream;
import java.util.*;
import javax.mail.internet.*;

/** Additional display metadata only. Never replace the original sender or the message fingerprint. */
final class GroupRoster {
    final String address,title,key;
    private GroupRoster(String a,String t){
        address=a;title=t;key=Threads.identity(a,"Received · Group","MMS","");
        if(!key.startsWith("g/")||!key.substring(2).equals(a.replace(", ",","))||t.length()>1024)
            throw new IllegalArgumentException();
    }
    String pack(){return address+"\n"+title;}
    static GroupRoster unpack(String s){
        if(s==null||s.isEmpty())return null;
        int sep=s.indexOf('\n');
        if(sep<1)throw new IllegalArgumentException();
        return new GroupRoster(s.substring(0,sep),s.substring(sep+1));
    }
    static boolean applicable(ArchiveHeader h){
        return h!=null&&"MMS".equals(h.kind)&&h.ms>0&&!h.key.isEmpty()&&
            h.detail.startsWith("Received · Group")&&phone(h.address);
    }
    static boolean phone(String n){return n!=null&&n.matches("\\+?[0-9]{7,15}");}
    static String alias(String title,String n){
        String s=NameBook.clean(title);
        int pos=s.lastIndexOf(" (");
        if(pos>0&&s.endsWith(")")&&n.equals(NameBook.number(s.substring(pos+2,s.length()-1))))s=s.substring(0,pos);
        if(s.length()>70||s.isEmpty()||s.matches("(?i)unknown( number)?|me|myself|you|null")||
            s.matches(".*[@<>\\[\\]{}=/\\uFFFD].*")||n.equals(NameBook.number(s)))return n;
        return s;
    }
    private static String one(InternetHeaders h,String name)throws Exception{
        String[] hdr=h.getHeader(name);
        if(hdr==null||hdr.length!=1||hdr[0].length()>4096)throw new IllegalArgumentException();
        return MimeUtility.unfold(hdr[0]);
    }
    private static String number(InternetAddress m){
        String a=m.getAddress();
        if(m.isGroup()||a==null||!a.toLowerCase(Locale.ROOT).endsWith("@unknown.email"))return "";
        String n=NameBook.number(a.substring(0,a.lastIndexOf('@')).replace("\"",""));
        return phone(n)?n:"";
    }
    // The Android provider may repeat its one FROM participant in CC.
    // Cross-check the complete TO list against the saved MMS roles before using it.
    static GroupRoster parse(byte[] raw,ArchiveHeader h,Set<String> own){
        if(!applicable(h))return null;
        try{
            InternetHeaders in=new InternetHeaders(new ByteArrayInputStream(raw));
            if(!"GROUP".equalsIgnoreCase(one(in,"X-Archive-Conversation").trim()))return null;
            InternetAddress[] from=InternetAddress.parseHeader(one(in,"From"),true);
            if(from.length!=1||!h.address.equals(number(from[0]))||own.contains(h.address))return null;
            String data=one(in,"X-Archive-MMS-Roles-B64").replaceAll("\\s","");
            if(data.length()==0||data.length()>=720||in.getHeader("X-Archive-MMS-Roles-B64-2")!=null)return null;
            Map<String,String> dest=new TreeMap<>();String origin="";
            for(String[] entry:Letter.roles(data)){
                String name=entry[0],n=NameBook.number(entry[1]);
                if(!phone(n))return null;
                if(name.equals("137")){
                    if(!origin.isEmpty())return null;
                    origin=n;
                }else if(!name.equals("130")&&!name.equals("151")||dest.put(n,name)!=null)return null;
            }
            if(!h.address.equals(origin))return null;
            boolean repeated="130".equals(dest.get(origin));
            dest.remove(origin);
            Map<String,String> labels=new TreeMap<>();
            labels.put(origin,alias(from[0].getPersonal(),origin));
            String owner="";
            int toCount=Collections.frequency(dest.values(),"151");
            for(InternetAddress recipient:InternetAddress.parseHeader(one(in,"To"),true)){
                String n=number(recipient);
                String role=dest.remove(n);
                if(n.isEmpty()||role==null)return null;
                String label=NameBook.clean(recipient.getPersonal());
                if(!own.isEmpty()&&!own.contains(n)&&"Me".equalsIgnoreCase(label))return null;
                // A display name on its own does not establish who owns a phone.
                if(own.contains(n)||(own.isEmpty()&&repeated&&toCount==1&&role.equals("151")&&"Me".equalsIgnoreCase(label))){
                    if(!owner.isEmpty())return null;
                    owner=n;
                }else labels.put(n,alias(label,n));
            }
            if(!dest.isEmpty()||owner.isEmpty()||labels.size()<2||labels.size()>=8)return null;
            return new GroupRoster(String.join(", ",labels.keySet()),String.join(", ",labels.values()));
        }catch(Exception malformed){return null;}
    }
}
