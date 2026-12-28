// SMS Backup+ Private 3.4. No new persistent state or changes to archive identities.
package sms.backup.plus.service;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.database.Cursor;
import android.net.Uri;
import java.util.ArrayDeque;
import java.util.TreeSet;
import sms.backup.plus.Consts;
import sms.backup.plus.mail.DataType;
import sms.backup.plus.service.MessageFilter.Row;

/**
 * A five-minute window over one ascending provider cursor. Only rows kept by the
 * current run or already matched to the archive can stand in for a later notice.
 * Held, unreadable, filtered and failed rows never suppress another record.
 */
final class RecentNotices {
    static final long WINDOW=300_000L;
    private final FilterRules rules;
    private final boolean enabled;
    private final ArrayDeque<Entry> recent=new ArrayDeque<>();
    private DataType kind;
    private long last;
    private static final class Entry {
        final long id,ms;
        String digest;
        Entry(long id,long ms,String digest){this.id=id;this.ms=ms;this.digest=digest;}
    }
    RecentNotices(FilterRules rules){
        this.rules=rules;
        enabled=(rules.mask&FilterRules.Reason.REPEAT.bit())!=0;
    }
    private void advance(DataType t,long ms){
        if(t!=kind||ms<last)recent.clear();
        kind=t;last=ms;
        while(!recent.isEmpty()&&ms-recent.peekFirst().ms>WINDOW)recent.removeFirst();
    }
    private String sender(Row row){
        if(row==null||row.sent||row.media||row.peers.size()!=1||row.audience.size()>1||
            row.body==null||row.body.isEmpty())return "";
        String address=FilterRules.who(row.peers.iterator().next());
        return rules.trusted.contains(address)?"":address;
    }
    private String digest(Row row,String address){
        // Preserve every character, amount, link, line break and time in the actual body.
        String destination=row.audience.isEmpty()?"":new TreeSet<>(row.audience).toString();
        return Match.sha(address.length()+":"+address+destination.length()+":"+destination+row.body);
    }
    void retained(Row row){
        if(!enabled||row==null)return;
        advance(row.kind,row.ms);
        String address=sender(row);
        if(!address.isEmpty())recent.addLast(new Entry(row.id,row.ms,digest(row,address)));
    }
    void matched(ContentResolver resolver,Cursor c,DataType t,long ms){
        if(!enabled||t==DataType.CALLLOG)return;
        advance(t,ms);
        if(t==DataType.SMS){
            // All SMS columns are already in this cursor. No provider query or Gmail fetch.
            if(c.getInt(c.getColumnIndexOrThrow("type"))==1)retained(MessageFilter.read(resolver,c,t,ms));
        }else if(t==DataType.MMS&&c.getInt(c.getColumnIndexOrThrow("msg_box"))==1){
            // Most old MMS records are never revisited. Resolve an ID only if a later
            // candidate is an automated text within the window.
            recent.addLast(new Entry(c.getLong(c.getColumnIndexOrThrow("_id")),ms,null));
        }
    }
    private String matchedMms(ContentResolver resolver,Entry e){
        Uri uri=ContentUris.withAppendedId(Consts.MMS_PROVIDER,e.id);
        try(Cursor c=resolver.query(uri,null,null,null,"date")){
            if(c!=null&&c.moveToFirst()&&c.getLong(c.getColumnIndexOrThrow("_id"))==e.id&&
                    Match.millis(c.getLong(c.getColumnIndexOrThrow("date")))==e.ms){
                Row row=MessageFilter.read(resolver,c,DataType.MMS,e.ms);
                String address=sender(row);
                if(!address.isEmpty())return digest(row,address);
            }
        }catch(RuntimeException unavailable){/* A missing comparison must leave the new row eligible. */}
        return "";
    }
    boolean repeated(ContentResolver resolver,Row row){
        if(!enabled||row==null)return false;
        advance(row.kind,row.ms);
        if(recent.isEmpty())return false;
        String address=sender(row);
        if(address.isEmpty()||!NoticeRules.automated(address,FilterRules.normalize(row.body)))return false;
        String key=digest(row,address);
        for(Entry e:recent){
            if(e.id==row.id)continue;
            if(e.digest==null)e.digest=matchedMms(resolver,e);
            if(key.equals(e.digest))return true;
        }
        return false;
    }
}
