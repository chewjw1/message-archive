// SMS Backup+ Private 3, Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import java.util.*;
import sms.backup.plus.mail.DataType;
import sms.backup.plus.mail.MmsSnapshot;
import sms.backup.plus.Consts;

final class MessageFilter {
    static final String MANUAL="manual", BACKGROUND="scheduled";
    static SharedPreferences settings(Context c){return c.getSharedPreferences("local_filters_v3",Context.MODE_PRIVATE);}
    // Keep the v3.1 preference file, SQL index and record fingerprints stable. Only
    // the manual upload grant and disposable views depend on the rule revision.
    static final int VERSION=35;
    static String revision(Context c){return "filters"+VERSION+"/"+settings(c).getString("rev","initial");}
    static int mask(SharedPreferences p){
        if(!p.contains("mask"))return FilterRules.DEFAULT;
        int current=p.getInt("mask",0)&FilterRules.ALL;
        // Respect a prior opt-out of marketing. Neither optional rule turns on implicitly.
        if(!p.contains("maskVersion")&&(current&FilterRules.Reason.PROMO.bit())!=0)
            current|=FilterRules.Reason.BULLETIN.bit();
        // Preserve every previous bit and any explicit decision to disable sales filters.
        if(p.getInt("maskVersion",0)<33&&current!=0){
            current|=FilterRules.Reason.BLANK.bit();
            if((current&FilterRules.Reason.PROMO.bit())!=0)current|=FilterRules.NEW_33;
        }
        if(p.getInt("maskVersion",0)<34&&current!=0){
            current|=FilterRules.Reason.REPEAT.bit();
            if((current&FilterRules.Reason.PROMO.bit())!=0)
                current|=FilterRules.Reason.DISCOUNT.bit()|FilterRules.Reason.ACTIVITY.bit();
            // Only an explicit save from 3.4 onward may turn travel filtering on.
            current&=~FilterRules.Reason.TRAVEL.bit();
        }
        // A saved opt-out from general marketing also opts out of the new sales rule.
        if(p.getInt("maskVersion",0)<35&&(current&FilterRules.Reason.PROMO.bit())!=0)
            current|=FilterRules.Reason.SAVE_REPLY.bit();
        return current;
    }
    static void retireOldPreview(Context c){
        SharedPreferences v=Vault.prefs(c);
        if(!v.contains("ready")&&!v.contains("approved"))return;
        String saved=settings(c).getString("rev","initial");
        for(String previous:new String[]{saved,"filters32/"+saved,"filters33/"+saved,"filters34/"+saved}){
            String old=scope(v.getString("account",""),v.getInt("mask",7),v.getLong("from",Match.FIRST),
                v.getLong("until",0),previous);
            if(old.equals(v.getString("ready",""))||old.equals(v.getString("approved",""))){
                v.edit().remove("approved").remove("ready").remove("summary").remove("proposed")
                    .putString("last","Filters updated. Check for new items using your saved Gmail index.").apply();
                break;
            }
        }
    }
    static String scope(String email,int mask,long from,long until,String rev){
        return Match.sha("private3/"+email+"/"+mask+"/"+from+"/"+until+"/"+rev);
    }
    static boolean save(Context c,SharedPreferences.Editor edit){
        if(Engine.running.get()||Backfill.exists(Vault.prefs(c)))return false;
        synchronized(Privacy315.class){if(!edit.putString("rev",UUID.randomUUID().toString()).commit())return false;}
        Vault.prefs(c).edit().remove("ready").remove("approved").remove("summary").remove("proposed")
            .putString("last","Filters changed. Check for new items again.").apply();
        return true;
    }
    static Set<String> exceptions(Context c){
        return new HashSet<>(settings(c).getStringSet("exceptions",Collections.emptySet()));
    }
    static final class Row {
        final DataType kind;
        final long id,ms;
        final boolean sent,media;
        final String body;
        final MmsSnapshot mms;
        final Set<String> peers;
        final Set<String> audience=new LinkedHashSet<>();
        Row(DataType t,long id,long ms,boolean sent,boolean media,String body,Set<String> peers){
            this(t,id,ms,sent,media,body,peers,null);
        }
        Row(DataType t,long id,long ms,boolean sent,boolean media,String body,Set<String> peers,MmsSnapshot mms){
            this.mms=mms;
            this.kind=t;this.id=id;this.ms=ms;this.sent=sent;this.media=media;this.body=body;this.peers=peers;
        }
        String fingerprint(){
            return Match.sha(kind.name()+"/"+id+"/"+ms+"/"+sent+"/"+media+"/"+new TreeSet<>(peers)+"/"+body);
        }
    }
    final Context context;
    final String revision;
    final FilterRules rules;
    final Set<String> except;
    final RecentNotices notices;
    final EnumMap<FilterRules.Reason,Integer> counts=new EnumMap<>(FilterRules.Reason.class);
    private final Map<String,Boolean> replies=new HashMap<>();
    MessageFilter(Context c){
        context=c;
        revision=revision(c);
        SharedPreferences p=settings(c);
        rules=new FilterRules(mask(p),Privacy315.option(c,p,"trusted"),Privacy315.option(c,p,"blocked"),Privacy315.option(c,p,"phrases"));
        except=exceptions(c);
        notices=new RecentNotices(rules);
    }
    static Row read(ContentResolver resolver,Cursor c,DataType t,long ms){
        if(t==DataType.CALLLOG)throw new IllegalArgumentException();
        long id=c.getLong(c.getColumnIndexOrThrow("_id"));
        boolean sent=c.getInt(c.getColumnIndexOrThrow(t==DataType.SMS?"type":"msg_box"))==2;
        Set<String> peer=new LinkedHashSet<>();
        if(t==DataType.SMS){
            String a=Device.str(c,"address");
            if(!a.isEmpty())peer.add(a);
            return new Row(t,id,ms,sent,false,Device.str(c,"body"),peer);
        }
        Set<String> to=new LinkedHashSet<>();
        MmsSnapshot snapshot=new MmsSnapshot(resolver,id,Device.str(c,"sub"));
        for(MmsSnapshot.Recipient recipient:snapshot.recipients){
            String a=recipient.address,kind=recipient.role;
            if(a.isEmpty()||"insert-address-token".equalsIgnoreCase(a))continue;
            if("151".equals(kind)||"130".equals(kind))to.add(a);
            if(sent?("151".equals(kind)||"130".equals(kind)):"137".equals(kind))peer.add(a);
        }
        String subject=snapshot.subject;
        StringBuilder b=new StringBuilder("(no subject)".equalsIgnoreCase(subject)?"":subject);
        boolean media=false;
        for(MmsSnapshot.Part part:snapshot.parts){
            if(part.inlineText()){
                if(b.length()>0)b.append('\n');
                b.append(part.text);
            }else if(!part.layout())media=true;
        }
        Row row=new Row(t,id,ms,sent,media,b.toString(),peer,snapshot);
        row.audience.addAll(to);
        return row;
    }
    // A bare "stop" in an ordinary conversation must not become an opt-out by itself.
    private boolean automated(ContentResolver resolver,Row row){
        if(!row.sent||row.peers.size()!=1||!FilterRules.isOptOut(row.body))return false;
        String peer=row.peers.iterator().next();
        String cacheKey=peer+"@"+row.ms;
        if(replies.containsKey(cacheKey))return replies.get(cacheKey);
        boolean result=false;
        long start=row.ms-30L*86400000;
        try(Cursor sms=resolver.query(Consts.SMS_PROVIDER,new String[]{"body","type","date","address"},
                "address = ? AND date >= ? AND date <= ?",new String[]{peer,""+start,""+row.ms}, "date DESC")){
            if(sms!=null)while(sms.moveToNext()){
                if(!peer.equals(Device.str(sms,"address")))continue;
                long when=sms.getLong(sms.getColumnIndexOrThrow("date"));
                if(when<start||when>row.ms)continue;
                String text=Device.str(sms,"body");
                if("1".equals(Device.str(sms,"type"))&&FilterRules.footer(text)){result=true;break;}
            }
        }catch(RuntimeException unavailable){return false;}
        replies.put(cacheKey,result);
        return result;
    }
    FilterRules.Reason classify(ContentResolver resolver,Row row){
        FilterRules.Reason r=rules.decide(row.peers,row.body,row.sent,row.media,automated(resolver,row),row.audience.size()>1);
        if(r==null&&notices.repeated(resolver,row))r=FilterRules.Reason.REPEAT;
        if(r!=null&&!except.isEmpty()&&except.contains(row.fingerprint()))return null;
        return r;
    }
    boolean exclude(Row row,ContentResolver resolver,FilterLog log){
        FilterRules.Reason why=classify(resolver,row);
        if(why==null)return false;
        counts.put(why,counts.getOrDefault(why,0)+1);
        if(log!=null)log.add(row,why);
        return true;
    }
    String summary(){
        int total=0;
        StringBuilder details=new StringBuilder();
        for(Map.Entry<FilterRules.Reason,Integer> e:counts.entrySet()){
            total+=e.getValue();
            details.append("\n").append(e.getKey().label).append("  ·  ").append(e.getValue());
        }
        return String.format(Locale.US,"\nFiltered out  ·  %,d",total)+details+"\n";
    }
    static Row reopen(Context c,FilterLog.Entry e){
        Uri u=ContentUris.withAppendedId(e.type==DataType.SMS?Consts.SMS_PROVIDER:Consts.MMS_PROVIDER,e.id);
        try(Cursor data=c.getContentResolver().query(u,null,null,null,"date")){
            if(data!=null&&data.moveToFirst()){
                Row row=read(c.getContentResolver(),data,e.type,Match.millis(data.getLong(data.getColumnIndexOrThrow("date"))));
                if(row.fingerprint().equals(e.fingerprint))return row;
            }
        }catch(RuntimeException unavailable){return null;}
        return null;
    }
}
