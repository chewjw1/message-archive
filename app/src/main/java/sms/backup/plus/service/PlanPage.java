// SMS Backup+ Private 3.6. Apache-2.0.
package sms.backup.plus.service;

import android.database.Cursor;
import java.util.*;
import sms.backup.plus.mail.DataType;

/** A read-only window over the already-approved phone index. No new message store.
 * The durable ledger wins over the cursor after a crash within a window. */
final class PlanPage {
    static final int SIZE=96;
    final Set<Long> dates=new HashSet<>();
    long first=Long.MAX_VALUE,last=0,after;
    int size,accounted;
    PlanPage(Index index,DataType type,long cursor)throws Match.Stop{
        after=cursor;
        try(Cursor c=index.db().rawQuery("SELECT p.slot,p.ms,s.slot FROM plan p LEFT JOIN seen s ON p.slot=s.slot "+
            "WHERE p.kind=? AND p.slot>? ORDER BY p.slot LIMIT "+SIZE,new String[]{type.name(),""+cursor})){
            while(c.moveToNext()){
                long ms=c.getLong(1);
                // Don't span a whole year of unrelated phone records for two rare gaps.
                if(!dates.isEmpty()&&ms-first>14L*86400000)break;
                after=c.getLong(0);
                if(ms!=Match.millis(ms)||Match.slot(type==DataType.CALLLOG,ms)!=after)
                    throw new Match.Stop("Dates changed. Cancel this backup, then check for new items.");
                size++;
                if(!c.isNull(2)){accounted++;continue;}
                dates.add(ms);first=Math.min(first,ms);last=Math.max(last,ms);
            }
        }
    }
    static final class Totals {
        long total,verified,matched,pending,held;
        Totals(Index index){
            try(Cursor c=index.db().rawQuery("SELECT COUNT(*),"+
                "SUM(CASE WHEN s.state='verified' AND s.token=p.token AND s.kind=p.kind AND s.ms=p.ms THEN 1 ELSE 0 END),"+
                "SUM(CASE WHEN s.state='remote' AND s.token=p.token AND s.token<>'' AND s.kind=p.kind AND s.ms=p.ms THEN 1 ELSE 0 END),"+
                "SUM(CASE WHEN s.state='pending' THEN 1 ELSE 0 END) FROM plan p LEFT JOIN seen s ON p.slot=s.slot",null)){
                if(!c.moveToFirst())throw new IllegalStateException("Missing queue");
                total=c.getLong(0);verified=c.getLong(1);matched=c.getLong(2);pending=c.getLong(3);
                held=total-verified-matched-pending;
            }
        }
    }
}
