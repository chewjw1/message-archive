// SMS Backup+ Private. Apache 2.0
package sms.backup.plus.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Locale;
import javax.mail.internet.InternetHeaders;

/** Match the original device timestamp, not the Gmail insertion time or a recycled Android id.
 * A whole second is reserved across SMS and MMS: a re-import can change either precision or format.
 * A collision is intentionally held even if it could be a second distinct event. */
final class Match {
    static final long FIRST = 315532800000L, LAST = 7258118400000L;
    static class Stop extends IOException { Stop(String why) {super(why);} }
    static long millis(long v) {
        if(v>0 && v<10000000000L) v*=1000;
        else if(v>=100000000000000L && v<10000000000000000L) v/=1000;
        return v>=FIRST && v<LAST ? v : -1;
    }
    static long slot(boolean call,long ms) {return (ms/1000L)*2+(call?1:0);}
    static String hex(byte[] a) {
        char[] out=new char[a.length*2];
        char[] chars="0123456789abcdef".toCharArray();
        for(int i=0;i<a.length;i++){out[i*2]=chars[(a[i]>>>4)&15];out[i*2+1]=chars[a[i]&15];}
        return new String(out);
    }
    static MessageDigest digest(){
        try {return MessageDigest.getInstance("SHA-256");} catch(Exception impossible){throw new AssertionError(impossible);}
    }
    static String sha(String s){return hex(digest().digest(s.getBytes(StandardCharsets.UTF_8)));}
    static String canonical(String s){
        if(s==null)return "";
        s=s.toLowerCase(Locale.ROOT).replaceAll("[\\s().+\\-]","");
        return s.length()==11 && s.startsWith("1")?s.substring(1):s;
    }
    static String id(String kind,long ms,String other,String direction,String contentHash) {
        return sha("v3\n"+kind+"\n"+ms+"\n"+canonical(other)+"\n"+direction+"\n"+contentHash);
    }
    // A row ID alone is frequently recycled across phones. Use it only with a
    // non-placeholder address, and only as a reason to withhold a possible duplicate.
    static String legacy(String kind, String rowId, String address){
        if(rowId==null || rowId.isEmpty() || address==null || address.isEmpty())return "";
        if(address.equals("-1") || address.equals("-2") || address.equals("insert-address-token"))return "";
        String peer=canonical(address);
        if(peer.isEmpty())return "";
        try { if(Long.parseLong(rowId)<=0)return ""; }catch(NumberFormatException e){return "";}
        return sha(kind+"|"+rowId+"|"+peer);
    }
    static final class Stamp {
        final long slot,ms;
        final String key,kind,legacy;
        final NameBook.Hint hint;
        Stamp(String kind,long ms,String key){this(kind,ms,key,"");}
        Stamp(String kind,long ms,String key,String legacy){this(kind,ms,key,legacy,null);}
        Stamp(String kind,long ms,String key,String legacy,NameBook.Hint hint){
            this.hint=hint;
            this.legacy=legacy;
            this.kind=kind; this.ms=ms; this.key=key; this.slot=slot(kind.equals("CALLLOG"),ms);
        }
    }
    static String header(InternetHeaders h,String k) throws Stop {
        String[] a=h.getHeader(k);
        if(a==null)return "";
        String first=a[0].trim();
        for(String s:a) if(!s.trim().equals(first))throw new Stop("Conflicting backup headers. Scan stopped.");
        return first;
    }
    static Stamp parse(InputStream b, long fallback) throws Exception {
        if (b==null) throw new Stop("Gmail returned an incomplete header page. Scan again.");
        InternetHeaders h=new InternetHeaders(b);
        String t=header(h,"X-smssync-datatype").toUpperCase(Locale.ROOT);
        String d=header(h,"X-smssync-date");
        String k=header(h,"X-smssync-key").replaceAll("\\s","");
        String mid=h.getHeader("Message-ID",null);
        if(t.isEmpty() && d.isEmpty() && k.isEmpty()
            && (mid==null || !mid.toLowerCase(Locale.ROOT).contains("sms-backup-plus.local")))return null;
        if(t.equals("WHATSAPP"))return null;
        if(!t.equals("CALLLOG")&&!t.equals("MMS")&&!t.equals("SMS")&&!t.equals("RCS"))t="?";
        long ms=-1;
        if(!d.isEmpty()) try{ms=millis(Long.parseLong(d));}catch(NumberFormatException ignored){}
        if(ms<0) throw new Stop("A backup has no usable original timestamp. Write blocked to prevent duplicates.");
        String address=header(h,"X-smssync-address");
        return new Stamp(t,ms,k,legacy(t,header(h,"X-smssync-id"),address),
            "SMS".equals(t)?NameBook.fromArchive(h,address):null);
    }
    static final class Range {
        final int a,b;
        Range(int first,int end,int max){a=first;b=Math.min(first+max-1,end);}
        void verify(int count,long firstUid,long previous,long lastUid,long nextUid) throws Stop{
            if(count!=b-a+1||firstUid<=previous||lastUid<firstUid||lastUid>=nextUid)
                throw new Stop("Mailbox changed during the scan. Resume to recheck the last page.");
        }
    }
    // Used for the listing and MIME readback. Neither the body nor attachment bytes go into SQLite.
    static String secondsAsDate(long ms){return Instant.ofEpochMilli(ms).toString();}
}
