// SMS Backup+ Private 3.9. Metadata from selected Gmail headers only. Apache-2.0.
package sms.backup.plus.service;

import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.regex.Pattern;
import javax.mail.MessagingException;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.InternetHeaders;
import javax.mail.internet.MimeUtility;

/** Catalog facts are intentionally independent of the writer's one-second guard. */
final class ArchiveHeader {
    final String kind,key,address,title,detail;
    final long ms;
    private static final String UNKNOWN="Unknown";
    private static final Pattern KEY=Pattern.compile("[A-Fa-f0-9]{64}");
    private static final Pattern FOLD=Pattern.compile("\\r?\\n[ \\t]+");
    private static final Pattern LETTER=Pattern.compile("\\p{L}");
    private static final Pattern UNSAFE=Pattern.compile("[@<>\\[\\]{}=/\\uFFFD]");
    private static final Pattern PLACEHOLDER=Pattern.compile("(?i)unknown( number)?|unknown\\.number|me|myself|you|none|null|private|spam|blocked|insert-address-token");

    private ArchiveHeader(String kind,long ms,String key,String address,String title,String detail){
        this.kind=kind;this.ms=ms;this.key=key;this.address=address;this.title=title;this.detail=detail;
    }
    static ArchiveHeader parse(byte[] headers)throws Match.Stop{
        if(headers==null||headers.length<2)throw new Match.Stop("An inventory header was incomplete.");
        InternetHeaders h;
        try{h=new InternetHeaders(new ByteArrayInputStream(headers));}
        catch(MessagingException e){throw new Match.Stop("Could not read a Gmail header.");}

        // A domain in Message-ID alone is not evidence of a phone backup.
        String type=Match.header(h,"X-smssync-datatype").toUpperCase(Locale.ROOT);
        if(type.equals("CALLLOG")||type.equals("CALL_LOG")||type.equals("CALL LOG")||type.equals("WHATSAPP"))return null;
        String date=Match.header(h,"X-smssync-date");
        String key=Match.header(h,"X-smssync-key");
        if(type.isEmpty()&&date.isEmpty()&&key.isEmpty())return null;
        String kind;
        switch(type){
            case "SMS":case "MMS":case "RCS":kind=type;break;
            default:kind=UNKNOWN;
        }
        long ms=0;
        if(!date.isEmpty()&&date.length()<=19)try{
            ms=Math.max(0,Match.millis(Long.parseLong(date)));
        }catch(NumberFormatException ignored){}
        if(key.indexOf('\n')!=-1)key=FOLD.matcher(key).replaceAll("");
        if(ms==0||UNKNOWN.equals(kind)||!KEY.matcher(key).matches())key="";
        else key=key.toLowerCase(Locale.ROOT);

        String typeCode=Match.header(h,"X-smssync-type");
        boolean mms="MMS".equals(kind);
        // Legacy MMS records store a PDU message type rather than the phone's msg_box.
        boolean sent="2".equals(typeCode)||mms&&"128".equals(typeCode);
        boolean received="1".equals(typeCode)||mms&&"132".equals(typeCode);
        if(UNKNOWN.equals(kind)){sent=false;received=false;}
        String direction=sent?"Sent":received?"Received":"Direction unknown";
        String chat=tag(h,"X-Archive-Conversation","X-Archive-Chat");
        String transport=tag(h,"X-Archive-Transport","X-Archive-Format");
        String evidence=Match.header(h,"X-Archive-Evidence");
        String detail=direction;
        if(chat.equals("GROUP"))detail+=" · Group";
        if(chat.equals("DIRECT"))detail+=" · One-to-one";
        // Keep the stored data type for joins. Format and chat are independent hints.
        String confidence;
        switch(transport){
            case "POSSIBLE_RCS":confidence="Possible RCS";break;
            case "LIKELY_MMS":confidence="Likely MMS";break;
            case "UNRESOLVED":confidence="MMS or RCS";break;
            case "SMS":case "MMS":case "RCS":
                confidence=transport+(evidence.equals("Set by you for this message")?" (manual)":" (labeled)");break;
            default:confidence=mms?"MMS · RCS unconfirmed":kind.equals(UNKNOWN)?"Type unknown":kind;
        }
        detail+=" · "+confidence;
        if(ms==0)detail+=" · Date unavailable";

        String address=number(Match.header(h,"X-smssync-address"));
        String title="";
        if(sent||received){
            // Legacy MMS sometimes put the owner's number or a placeholder in
            // the first address. Use synthetic phone mailboxes on the peer side.
            String peer=sent?"To":"From";
            String[] fields=h.getHeader(peer);
            if(fields!=null&&fields.length==1&&fields[0].length()<=4096){
                Map<String,String> peers=people(fields[0]);
                if(!peers.isEmpty()){
                    if(mms||address.isEmpty())address=String.join(", ",peers.keySet());
                    if(peers.size()==1&&peers.containsKey(address))title=peers.get(address);
                    if(mms&&sent&&peers.size()>1&&chat.isEmpty())detail+=" · Multiple recipients";
                }
            }
        }
        return new ArchiveHeader(kind,ms,key,address,title,detail);
    }
    private static String tag(InternetHeaders h,String primary,String secondary)throws Match.Stop{
        String first=Match.header(h,primary).toUpperCase(Locale.ROOT);
        String second=Match.header(h,secondary).toUpperCase(Locale.ROOT);
        if(!first.isEmpty()&&!second.isEmpty()&&!first.equals(second))return "";
        return first.isEmpty()?second:first;
    }
    private static String number(String raw){
        if(raw==null||raw.length()>128)return "";
        try{if(raw.contains("=?"))raw=MimeUtility.decodeText(raw);}
        catch(Exception malformed){return "";}
        String value=NameBook.number(raw);
        if(value.length()>96||value.contains("=?")||value.contains("<")||value.contains(">")||
            PLACEHOLDER.matcher(value).matches())return "";
        return value;
    }
    private static Map<String,String> people(String field){
        Map<String,String> peers=new LinkedHashMap<>();
        try{
            for(InternetAddress person:InternetAddress.parseHeader(MimeUtility.unfold(field),true)){
                String addr=person.getAddress();
                if(addr==null||person.isGroup()||!addr.toLowerCase(Locale.ROOT).endsWith("@unknown.email"))continue;
                String n=number(addr.substring(0,addr.lastIndexOf('@')).replace("\"",""));
                if(n.isEmpty())continue;
                String name=NameBook.clean(person.getPersonal());
                int cut=name.lastIndexOf(" (");
                if(cut>0&&name.endsWith(")")&&n.equals(number(name.substring(cut+2,name.length()-1))))
                    name=NameBook.clean(name.substring(0,cut));
                if(name.isEmpty()||name.length()>70||UNSAFE.matcher(name).find()||
                   !LETTER.matcher(name).find()||PLACEHOLDER.matcher(name).matches()||n.equalsIgnoreCase(name))name="";
                if(peers.containsKey(n)&&!peers.get(n).equals(name))name="";
                peers.put(n,name);
                if(peers.size()==8)break;
            }
        }catch(Exception malformed){return Collections.emptyMap();}
        return peers;
    }
}
