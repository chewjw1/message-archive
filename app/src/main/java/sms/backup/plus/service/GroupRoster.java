// SMS Archive. Apache-2.0.
package sms.backup.plus.service;

import java.io.ByteArrayInputStream;
import java.util.*;
import javax.mail.internet.*;

/** Browse-only participant evidence. Never replace the original sender or the message fingerprint. */
final class GroupRoster {
    static final int MAX_PEERS=32;
    final String address,title,key;
    // A complete inbound envelope can include the user's number even when we
    // cannot identify it. Keep it in a different namespace from outbound peers.
    private final String[] includingOwner;
    private GroupRoster(String a,String t,String[] labels){
        String[] peers=a.split(", ",-1);
        if(peers.length<2||peers.length>MAX_PEERS+1||labels==null&&peers.length>MAX_PEERS||
            labels!=null&&(labels.length!=peers.length||peers.length<3)||t.length()>3072)
            throw new IllegalArgumentException();
        for(int i=0;i<peers.length;i++)if(!phone(peers[i])||i>0&&peers[i-1].compareTo(peers[i])>=0)
            throw new IllegalArgumentException();
        address=a;title=t;includingOwner=labels;
        key=(labels==null?"g/":"ga/")+String.join(",",peers);
    }
    private static GroupRoster sorted(Map<String,String> labels,boolean all){
        return new GroupRoster(String.join(", ",labels.keySet()),String.join(", ",labels.values()),
            all?labels.values().toArray(new String[0]):null);
    }
    // Original resolved rosters are still readable. Keep unknown-owner labels
    // individually so a saved number can be removed offline even for "Last, First".
    String pack(){
        return includingOwner==null?address+"\n"+title:"*"+address+"\n"+String.join("\n",includingOwner);
    }
    static GroupRoster unpack(String s){
        if(s==null||s.isEmpty())return null;
        int sep=s.indexOf('\n');
        if(sep<1)throw new IllegalArgumentException();
        if(s.charAt(0)!='*')return new GroupRoster(s.substring(0,sep),s.substring(sep+1),null);
        String[] labels=s.substring(sep+1).split("\n",-1);
        return new GroupRoster(s.substring(1,sep),String.join(", ",labels),labels);
    }
    GroupRoster resolve(Set<String> own,String sender){
        if(includingOwner==null||own.isEmpty())return this;
        if(own.contains(sender))return null;
        String[] peers=address.split(", ");
        Map<String,String> other=new TreeMap<>();
        for(int i=0;i<peers.length;i++)if(!own.contains(peers[i]))other.put(peers[i],includingOwner[i]);
        if(other.size()==peers.length)return this;
        return other.size()==peers.length-1?sorted(other,false):null;
    }
    // A published, exact phone comparison already has the complete audience from
    // Android. It can repair the saved list without a network round trip. The
    // truncated display name in that comparison is never used as an identity.
    static GroupRoster compared(Threads.Item item,String audience,Set<String> own,NameBook names){
        if(audience==null||audience.length()>1024)return null;
        boolean incoming=item.detail.startsWith("Received");
        if(incoming&&(own.isEmpty()||own.contains(item.address)))return null;
        Map<String,String> members=new TreeMap<>();
        int owners=0;
        for(String peer:audience.split(", ",-1)){
            if(!phone(peer)||members.containsKey(peer))return null;
            if(own.contains(peer)){if(++owners>1)return null;continue;}
            String label=incoming&&peer.equals(item.address)?item.title:names.display(peer);
            members.put(peer,alias(label,peer));
        }
        if(members.size()<2||members.size()>MAX_PEERS)return null;
        for(String peer:item.address.split(", ",-1))
            if(!own.contains(peer)&&!members.containsKey(peer))return null;
        return sorted(members,false);
    }
    static boolean eligible(String kind,String detail,String address){
        if(!"MMS".equals(kind)&&!"RCS".equals(kind))return false;
        if(detail.startsWith("Received · Group"))return phone(address);
        // Eight saved recipients might be a truncated list. Recover the whole
        // roster from the original header instead of trusting the stored prefix.
        return detail.startsWith("Sent · Group")&&Threads.identity(address,detail,kind,"").startsWith("g?/");
    }
    static boolean applicable(ArchiveHeader h){
        return h!=null&&h.ms>0&&!h.key.isEmpty()&&eligible(h.kind,h.detail,h.address);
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
        if(hdr==null||hdr.length!=1||hdr[0].length()>8192)throw new IllegalArgumentException();
        return MimeUtility.unfold(hdr[0]);
    }
    private static String number(InternetAddress m){
        String a=m.getAddress();
        if(m.isGroup()||a==null||!a.toLowerCase(Locale.ROOT).endsWith("@unknown.email"))return "";
        String n=NameBook.number(a.substring(0,a.lastIndexOf('@')).replace("\"",""));
        return phone(n)?n:"";
    }
    private static String roles(InternetHeaders h)throws Exception{
        StringBuilder result=new StringBuilder();
        int previous=720;
        for(int i=1;i<=4;i++){
            String field="X-Archive-MMS-Roles-B64"+(i==1?"":"-"+i);
            if(h.getHeader(field)==null){previous=0;continue;}
            String part=one(h,field).replaceAll("\\s","");
            if(previous!=720||part.isEmpty()||part.length()>720)throw new IllegalArgumentException();
            previous=part.length();result.append(part);
        }
        // Never treat a potentially incomplete prefix as a complete roster.
        if(previous==720||result.length()==0||h.getHeader("X-Archive-MMS-Roles-B64-5")!=null)
            throw new IllegalArgumentException();
        return result.toString();
    }
    // This writer uses a random installation reference, then the Android thread
    // number. A bare thread number can repeat on another phone. Check both fields.
    private static boolean linked(InternetHeaders h){
        try{
            String id=one(h,"X-smssync-thread").trim();
            String ref=one(h,"References").trim();
            return id.matches("[1-9][0-9]{0,18}")&&
                ref.matches("<[a-z0-9]{24}\\."+id+"@sms-backup-plus\\.local>");
        }catch(Exception missing){return false;}
    }
    // Some older group backups have From/To and the paired thread headers,
    // without separate Android address roles. A full canonical participant set
    // is still required. Never fold in a sender-only or a one-to-one message.
    private static GroupRoster envelope(InternetHeaders h,ArchiveHeader item,Set<String> own)throws Exception{
        if(!linked(h)||h.getHeader("Cc")!=null||h.getHeader("Bcc")!=null)return null;
        for(int n=2;n<=5;n++)if(h.getHeader("X-Archive-MMS-Roles-B64-"+n)!=null)return null;
        Map<String,String> members=new TreeMap<>();
        boolean sent=item.detail.startsWith("Sent"),owner=false;
        if(!sent){
            InternetAddress[] from=InternetAddress.parseHeader(one(h,"From"),true);
            if(from.length!=1||!item.address.equals(number(from[0]))||own.contains(item.address))return null;
            members.put(item.address,alias(from[0].getPersonal(),item.address));
        }
        for(InternetAddress r:InternetAddress.parseHeader(one(h,"To"),true)){
            String peer=number(r);
            if(peer.isEmpty()||members.containsKey(peer))return null;
            if(own.contains(peer)){
                if(owner)return null;
                owner=true;
            }else members.put(peer,alias(r.getPersonal(),peer));
        }
        if(!sent&&!own.isEmpty()&&!owner)return null;
        return sorted(members,!sent&&!owner);
    }
    /** A resolved, owner-excluded roster is required by callers asking for a peer set. */
    static GroupRoster parse(byte[] raw,ArchiveHeader h,Set<String> own){
        GroupRoster roster=forBrowse(raw,h,own);
        return roster!=null&&roster.includingOwner==null?roster:null;
    }
    static GroupRoster forBrowse(byte[] raw,ArchiveHeader h,Set<String> own){
        if(!applicable(h)||raw==null||raw.length>32768)return null;
        try{
            InternetHeaders in=new InternetHeaders(new ByteArrayInputStream(raw));
            String tag=in.getHeader("X-Archive-Conversation")==null?"X-Archive-Chat":"X-Archive-Conversation";
            if(!"GROUP".equalsIgnoreCase(one(in,tag).trim()))return null;
            if(in.getHeader("X-Archive-MMS-Roles-B64")==null)return envelope(in,h,own);
            boolean sent=h.detail.startsWith("Sent");
            Map<String,Integer> dest=new HashMap<>();
            Set<String> to=new HashSet<>(),cc=new HashSet<>();
            String origin="";
            for(String[] entry:Letter.roles(roles(in))){
                String role=entry[0],n=NameBook.number(entry[1]);
                if(sent&&role.equals("137")&&n.equals("insert-address-token"))continue;
                if(!phone(n))return null;
                if(role.equals("137")){
                    if(!origin.isEmpty())return null;
                    origin=n;
                }else{
                    if(!role.equals("130")&&!role.equals("151"))return null;
                    dest.merge(n,1,Integer::sum);
                    (role.equals("151")?to:cc).add(n);
                }
            }
            Map<String,String> labels=new TreeMap<>();
            if(!sent){
                InternetAddress[] from=InternetAddress.parseHeader(one(in,"From"),true);
                if(from.length!=1||!h.address.equals(number(from[0]))||own.contains(h.address)||!h.address.equals(origin))
                    return null;
                labels.put(origin,alias(from[0].getPersonal(),origin));
            }
            // Some providers repeat FROM among recipients. Our writer strips it
            // from To when possible. Accept either wire form, checking all others.
            boolean echo=dest.remove(origin)!=null;
            to.remove(origin);cc.remove(origin);
            boolean uniqueTo=to.size()==1&&Collections.disjoint(to,cc);
            // Android may put the entire group (including the sender) in CC and
            // the sole receiving device in TO. Require a matching scoped thread
            // and an exact CC/TO cross-check before trusting that layout.
            boolean deliveredHere=!sent&&own.isEmpty()&&uniqueTo&&echo&&cc.size()>=2&&linked(in);
            String owner="";
            Set<String> seen=new HashSet<>();
            for(InternetAddress recipient:InternetAddress.parseHeader(one(in,"To"),true)){
                String n=number(recipient);
                if(n.isEmpty())return null;
                if(n.equals(origin)&&echo)continue;
                // MmsSupport emits a To entry per non-sender role. Accept
                // repeated normalized numbers only with that same multiplicity.
                Integer left=dest.remove(n);
                if(left==null)return null;
                if(left>1)dest.put(n,left-1);
                String label=NameBook.clean(recipient.getPersonal());
                if(label.endsWith(")")&&label.lastIndexOf(" (")>0&&
                   n.equals(NameBook.number(label.substring(label.lastIndexOf(" (")+2,label.length()-1))))
                    label=label.substring(0,label.lastIndexOf(" ("));
                boolean me="Me".equalsIgnoreCase(label);
                if(!own.isEmpty()&&!own.contains(n)&&me)return null;
                if(!seen.add(n))continue;
                // Never guess from recipient order or a display name alone.
                if(own.contains(n)||(!sent&&own.isEmpty()&&uniqueTo&&to.contains(n)&&(me||deliveredHere))){
                    if(!owner.isEmpty())return null;
                    owner=n;
                }else labels.put(n,alias(label,n));
            }
            if(!dest.isEmpty())return null;
            return sorted(labels,!sent&&owner.isEmpty());
        }catch(Exception malformed){return null;}
    }
}
