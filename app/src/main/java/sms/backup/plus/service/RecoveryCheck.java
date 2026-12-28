// SMS Backup+ Private 3.11. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.database.Cursor;
import android.os.CancellationSignal;
import android.os.Build;
import android.provider.Telephony;
import java.util.*;

/**
 * A simulation, with no Android writes, writer access or changes to Gmail.
 * A fresh, narrow lookup also works on a Gmail-only snapshot. Never guess
 * that permission failure or a local filter means an item can be restored.
 */
final class RecoveryCheck {
    enum Presence { ABSENT, SAME, OVERLAP, UNKNOWN }
    enum Result {
        CANDIDATE("Likely recoverable"),
        PRESENT("Already on phone"),
        LEGACY("Readable, no original checksum"),
        COPIES("Possible duplicate in Gmail"),
        COLLISION("Possible match on phone"),
        ACCESS("Phone comparison unavailable"),
        DETAILS("Date, address or direction missing"),
        FORMAT("Original format uncertain"),
        GROUP("MMS participants or order incomplete"),
        MISMATCH("Message differs from the index"),
        DAMAGE("Incomplete or altered content"),
        OFFLINE("Couldn’t read from Gmail");
        final String label;
        Result(String label){this.label=label;}
    }
    static final class Report {
        final int total;
        int checked,parts,filesOk;
        long bytes;
        final EnumMap<Result,Integer> counts=new EnumMap<>(Result.class);
        final List<String> examples=new ArrayList<>();
        Report(int total){this.total=total;}
        int n(Result r){return counts.getOrDefault(r,0);}
        int review(){return checked-n(Result.CANDIDATE)-n(Result.PRESENT);}
        void add(Result result,Letter message,String date){
            checked++;counts.put(result,n(result)+1);
            if(result!=Result.PRESENT&&result!=Result.CANDIDATE&&examples.size()<8)examples.add(date+"  ·  "+result.label);
            if(message!=null&&result!=Result.MISMATCH){
                for(Letter.File file:message.files){
                    parts++;bytes+=file.bytes.length;
                    if(message.complete&&message.bodyVerified)filesOk++;
                }
            }
        }
    }
    private static boolean uncertain(String detail){
        return detail.contains("Possible RCS")||detail.contains(" · RCS (")||detail.contains("MMS or RCS");
    }
    static Result decide(Threads.Item row,Letter m,Presence phone){
        if(m==null)return Result.OFFLINE;
        if(!ConversationActivity.corresponds(row,m))return Result.MISMATCH;
        if(!m.complete)return Result.DAMAGE;
        if(row.ms<=0||!m.directionKnown||row.ms>System.currentTimeMillis()+86400000L)return Result.DETAILS;
        if(row.copies>1||"extra".equals(row.state))return Result.COPIES;
        boolean sms="SMS".equals(row.kind),mms="MMS".equals(row.kind);
        if(!sms&&!mms||uncertain(row.detail)||uncertain(m.header.detail))return Result.FORMAT;
        if(sms&&(!row.address.matches("[+]?[0-9]{3,20}")||m.text.isEmpty()))return Result.DETAILS;
        if(mms&&(!m.rolesVerified||m.participants.isEmpty()))return Result.GROUP;
        if(phone==Presence.SAME)return Result.PRESENT;
        if(phone==Presence.OVERLAP||row.phoneCollision||!"only".equals(row.state))return Result.COLLISION;
        if(phone==Presence.UNKNOWN)return Result.ACCESS;
        if(!m.bodyVerified||row.key.isEmpty())return Result.LEGACY;
        return Result.CANDIDATE;
    }
    static Presence probe(Context c,Threads.Item row,Letter m,CancellationSignal signal){
        if(!RcsInspector.hasSms(c)||row.ms<=0)return Presence.UNKNOWN;
        long sec=row.ms/1000;
        int count=0;boolean same=false;
        try{
            try(Cursor text=c.getContentResolver().query(Telephony.Sms.CONTENT_URI,new String[]{"date","address","type","body"},
                    "date>=? AND date<?",Catalog.args(sec*1000,(sec+1)*1000),null,signal)){
                if(text==null)return Presence.UNKNOWN;
                while(text.moveToNext()){
                    if(++count>1)return Presence.OVERLAP;
                    same="SMS".equals(row.kind)&&m.directionKnown&&text.getLong(0)==row.ms
                        &&row.address.equals(NameBook.number(text.getString(1)))&&text.getInt(2)==(m.sent?2:1)&&m.text.equals(text.getString(3));
                }
            }
            try(Cursor parts=c.getContentResolver().query(Telephony.Mms.CONTENT_URI,new String[]{"date","msg_box"},"date=?",Catalog.args(sec),null,signal)){
                if(parts==null)return Presence.UNKNOWN;
                while(parts.moveToNext()){
                    if(++count>1)return Presence.OVERLAP;
                    // A matching MMS date alone never qualifies. Also require an exact
                    // prior content-key match to recommend skipping this row.
                    same="MMS".equals(row.kind)&&row.phoneCompared&&row.phoneCollision&&"exact".equals(row.state)
                        &&m.bodyVerified&&!row.key.isEmpty()&&m.directionKnown&&parts.getLong(0)==sec&&parts.getInt(1)==(m.sent?2:1);
                }
            }
            if(!RcsInspector.hasSms(c))return Presence.UNKNOWN;
            if(count>0)return same?Presence.SAME:Presence.OVERLAP;
            if(Build.VERSION.SDK_INT>=36){
                RcsInspector.Access access=RcsInspector.permission(c);
                if(access!=RcsInspector.Access.ALLOWED&&access!=RcsInspector.Access.FOREGROUND)return Presence.UNKNOWN;
            }
            return Presence.ABSENT;
        }catch(RuntimeException e){return Presence.UNKNOWN;}
    }
    private RecoveryCheck(){}
}
