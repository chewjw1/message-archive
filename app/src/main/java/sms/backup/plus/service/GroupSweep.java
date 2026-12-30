// SMS Backup+ Private 3.17.2. Apache-2.0.
package sms.backup.plus.service;

import android.database.*;
import java.util.*;
import static sms.backup.plus.service.Catalog.args;

/** Read only the active coverage generation. Repairs and their progress share one
 * transaction in the derived Browse DB. No phone scan, mailbox enumeration or write. */
final class GroupSweep {
    interface Fetch {Map<String,byte[]> headers(List<String> ids)throws Exception;}
    final History h;
    final GroupRepair repair;
    final String scope;
    final Set<String> owners;
    long before;
    int moved;
    static String scope(History h,String owner){
        return Match.sha("groups-3/"+h.c.number("active")+"/"+h.c.number("date")+"/"+owner);
    }
    static long checkpoint(History h,String scope){
        try(Cursor x=h.db.rawQuery("SELECT next_r FROM sweep3172 WHERE slot=1 AND scope=?",args(scope))){
            return x.moveToFirst()?x.getLong(0):Long.MAX_VALUE;
        }
    }
    GroupSweep(History history,Set<String> owners,String ownerStamp){
        h=history;repair=new GroupRepair(h);this.owners=owners;
        scope=scope(h,ownerStamp);before=checkpoint(h,scope);
    }
    // Indexed keyset walk. r is the immutable source row in this snapshot, including
    // records older than the first search page and messages sharing a timestamp.
    boolean step(Fetch source,Mailbox.Guard guard)throws Exception{
        guard.check();h.check();
        if(before==0)return false;
        if(!h.published())throw new Match.Stop("Archive is changing.");
        long cursor=before;
        int visited=0;
        Map<String,Threads.Item> batch=new LinkedHashMap<>();
        try(Cursor rows=h.c.db().rawQuery("SELECT r,id FROM source INDEXED BY by_source "+
            "WHERE g=? AND src=0 AND r<? AND t IN ('MMS','RCS') "+
            "AND (detail LIKE 'Received · Group%' OR detail LIKE 'Sent · Group%') "+
            "AND k<>'' AND (base='' OR base IS NULL) ORDER BY r DESC LIMIT 256",args(h.c.number("active"),before))){
            while(rows.moveToNext()){
                cursor=rows.getLong(0);visited++;
                String id=rows.getString(1);
                if(id!=null&&!id.isEmpty()&&DatabaseUtils.longForQuery(h.db,
                    "SELECT EXISTS(SELECT 1 FROM rosters317 WHERE id=?)",args(id))==0)
                    repair.consider(batch,"g?/"+id);
                if(batch.size()>=HistoryMail.BATCH)break;
            }
        }
        final long next=visited==0?0:cursor;
        guard.check();
        Map<String,GroupRoster> changes=repair.cached(batch,owners);
        batch.keySet().removeAll(changes.keySet());
        if(!batch.isEmpty()){
            Map<String,byte[]> headers=source.headers(new ArrayList<>(batch.keySet()));
            guard.check();
            changes.putAll(repair.verify(batch,headers,owners));
        }
        final long previous=before;
        moved+=repair.apply(changes,guard,()->{
            if(checkpoint(h,scope)!=previous)throw new IllegalStateException("Another grouping pass advanced.");
            h.db.execSQL("INSERT OR REPLACE INTO sweep3172 VALUES(1,?,?)",new Object[]{scope,next});
        });
        before=next;
        return before!=0;
    }
}
