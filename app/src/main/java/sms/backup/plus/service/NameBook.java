// Private 3.1. Name lookup stays on the device. Raw phone numbers are never cache keys in SQLite.
package sms.backup.plus.service;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract.PhoneLookup;
import sms.backup.plus.mail.*;
import java.util.*;
import java.util.regex.Pattern;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.InternetHeaders;

final class NameBook extends PersonLookup {
    static final Pattern CLEAN=Pattern.compile("[\\p{Cc}\\p{Cf}]+"), SPACE=Pattern.compile("\\s+");
    static final Pattern NUM=Pattern.compile("[+()0-9 .-]+"), STRIP=Pattern.compile("[^0-9]");
    static String clean(String value){
        if(value==null)return "";
        return SPACE.matcher(CLEAN.matcher(value).replaceAll(" ")).replaceAll(" ").trim();
    }
    static String number(String s){
        s=clean(s).toLowerCase(Locale.ROOT);
        if(s.startsWith("tel:")||s.startsWith("sip:"))s=s.substring(4);
        if(s.endsWith("/type=plmn"))s=s.substring(0,s.length()-10);
        int at=s.indexOf('@');
        if(at>0&&NUM.matcher(s.substring(0,at)).matches()&&s.substring(0,at).startsWith("+"))s=s.substring(0,at);
        if(!NUM.matcher(s).matches())return s;
        if("-1".equals(s)||"-2".equals(s)||"-3".equals(s))return "";
        String n=STRIP.matcher(s).replaceAll("");
        if(n.length()==11&&n.startsWith("1"))return n.substring(1);
        if(s.startsWith("+")&&!n.startsWith("1"))return "+"+n;
        return n;
    }
    static String digest(String n){return Match.sha("local-display-v1/"+n);}
    static Map<String,String> aliases(String raw){
        Map<String,String> m=new LinkedHashMap<>();
        for(String line:raw.split("\\r?\\n")){
            if(line.trim().isEmpty())continue;
            int i=line.indexOf('=');
            if(i<1)throw new IllegalArgumentException("Use one number = name per line.");
            String k=number(line.substring(0,i)), v=clean(line.substring(i+1));
            if(k.isEmpty()||k.length()>100||v.isEmpty()||v.length()>70)
                throw new IllegalArgumentException("Check the number and use a name up to 70 characters.");
            if(m.put(k,v)!=null)throw new IllegalArgumentException("List each number only once.");
        }
        return m;
    }
    static final class Hint {
        final String hash,name;
        Hint(String hash,String name){this.hash=hash;this.name=name;}
    }
    // Require a single remote SMS party. Do not infer personal names from message text,
    // the owner's address, calls, or recipients on a group email.
    static Hint fromArchive(InternetHeaders h,String address){
        try{
            String n=number(address);
            if(!n.matches("[+]?[0-9]{10,15}"))return null;
            String dir=Match.header(h,"X-smssync-type");
            String peer="1".equals(dir)?"From":"2".equals(dir)?"To":"";
            if(peer.isEmpty()||!Match.header(h,"X-Archive-Names").isEmpty())return null;
            String[] fields=h.getHeader(peer);
            if(fields==null||fields.length!=1||fields[0].length()>512)return null;
            InternetAddress[] a=InternetAddress.parseHeader(fields[0],true);
            if(a.length!=1||a[0].isGroup())return null;
            String mail=a[0].getAddress();
            if(mail==null||!mail.toLowerCase(Locale.ROOT).endsWith("@unknown.email"))return null;
            // A match needs the same number in the SMS header and the synthetic mail address.
            if(!n.equals(number(mail.substring(0,mail.lastIndexOf('@')).replace("\"",""))))return null;
            String name=clean(a[0].getPersonal());
            int cut=name.indexOf(" (");
            if(cut>0&&name.endsWith(")")&&number(name.substring(cut+2,name.length()-1)).equals(n))name=name.substring(0,cut);
            name=clean(name);
            if(name.length()<2||name.length()>70||!name.matches(".*\\p{L}.*")||
               name.matches(".*[@<>\\[\\]{}=/].*")||name.matches("(?i)(unknown|unknown number|me|myself|you|none|null|private|spam|blocked)"))return null;
            return new Hint(digest(n),name);
        }catch(Exception ignored){return null;}
    }
    final ContentResolver resolver;
    final Set<String> self;
    final Map<String,String> overrides;
    final boolean history,contacts;
    Index index;
    java.util.function.Function<String,String> inventoryHint;
    static final class Label {
        final String text,source;
        final long id;
        Label(String value,String src,long contact){text=value;source=src;id=contact;}
    }
    private final Map<String,Label> cache=new LinkedHashMap<String,Label>(64,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,Label> e){return size()>8192;}
    };
    static Set<String> ownNumbers(Context c){
        String raw=Privacy315.option(c,MessageFilter.settings(c),"self");
        Set<String> result=new HashSet<>();
        for(String a:raw.split("[\n,;]")){
            String n=number(a);
            if(!n.isEmpty())result.add(n);
        }
        return result;
    }
    NameBook(Context c){
        super(c.getContentResolver());
        resolver=c.getContentResolver();
        SharedPreferences p=MessageFilter.settings(c);
        overrides=aliases(Privacy315.option(c,p,"aliases"));
        self=ownNumbers(c);
        history=p.getBoolean("history",true);
        contacts=c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    void bind(Index idx){if(index!=idx){cache.clear();index=idx;}}
    private Label contact(String n){
        if(!contacts||n.isEmpty())return null;
        String lookup=n.matches("[0-9]{10}")?"+1"+n:n;
        Uri u=Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI,Uri.encode(lookup));
        try(Cursor c=resolver.query(u,new String[]{PhoneLookup._ID,PhoneLookup.DISPLAY_NAME,PhoneLookup.NUMBER,PhoneLookup.NORMALIZED_NUMBER},null,null,null)){
            if(c==null)return null;
            Label match=null;
            while(c.moveToNext()){
                if(!number(c.getString(2)).equals(n)&&!number(c.getString(3)).equals(n))continue;
                String v=clean(c.getString(1));
                if(v.isEmpty()||number(v).equals(n))continue;
                if(match!=null&&!match.text.equalsIgnoreCase(v))return new Label("","Multiple contacts",0);
                match=new Label(v,"Contacts",c.getLong(0));
            }
            return match;
        }catch(RuntimeException ex){return null;}
    }
    Label label(String raw){
        String n=number(raw);
        Label hit=cache.get(n);
        if(hit!=null)return hit;
        if(self.contains(n))hit=new Label("Me","My number",0);
        else if(overrides.containsKey(n))hit=new Label(overrides.get(n),"Your label",0);
        else {
            hit=contact(n);
            if(hit==null&&history&&(index!=null||inventoryHint!=null)&&n.length()>=10){
                String previous=index==null?inventoryHint.apply(digest(n)):index.lookupName(digest(n));
                if(!previous.isEmpty())hit=new Label(previous,"Prior SMS backups",0);
            }
            if(hit==null)hit=new Label("","Number only",0);
        }
        cache.put(n,hit);return hit;
    }
    String display(String raw){String v=label(raw).text;return v.isEmpty()?clean(raw):v;}
    @Override public PersonRecord lookupPerson(String address){
        Label r=label(address);
        return new PersonRecord(r.id,r.text.isEmpty()?null:r.text,null,address);
    }
}
