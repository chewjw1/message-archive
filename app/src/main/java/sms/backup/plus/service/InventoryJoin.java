// SMS Backup+ Private 3.9. Apache-2.0.
package sms.backup.plus.service;

import android.database.Cursor;
import android.database.sqlite.*;
import java.time.*;
import java.util.*;

/** Bounded merge of phone rows and distinct Gmail emails by original message time.
 * Exact coverage requires a one-to-one type, timestamp and content identity.
 * An entry with several candidate matches cannot count as verified. */
final class InventoryJoin {
    interface Guard{void check()throws Match.Stop;}
    final SQLiteDatabase db;
    final long gen;
    private final SealedFields fields;
    final ZoneId zone;
    final Guard guard;
    private long monthEnd=-1;
    private int y,m;
    private SQLiteStatement insert;
    InventoryJoin(Catalog c,long gen,ZoneId z,Guard guard){
        fields=c.fields;db=c.db();this.gen=gen;zone=z;this.guard=guard;
    }
    static final class Row {
        final long r,ms;
        final int src;
        final String kind,key,needle,base;
        boolean used,duplicate;
        Row(Cursor c,SealedFields fields){
            r=c.getLong(0);ms=c.getLong(1);src=c.getInt(2);kind=c.getString(3);
            key=c.getString(4);base=c.getString(5);
            String addr=fields.get("addr",c.getString(6));
            needle=(fields.get("title",c.getString(7))+" "+addr+" "+Catalog.PUNCT.matcher(addr).replaceAll("")).toLowerCase(Locale.ROOT).trim();
        }
        boolean eligible(){return src==4&&"eligible".equals(base);}
    }
    private void emit(Row a,Row b,String state){
        if(a.ms<=0){y=m=-1;}
        else if(a.ms>=monthEnd){
            ZonedDateTime date=Instant.ofEpochMilli(a.ms).atZone(zone);
            y=date.getYear();m=date.getMonthValue();
            monthEnd=date.toLocalDate().withDayOfMonth(1).plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli();
        }
        insert.bindLong(1,gen);insert.bindLong(2,a.r);insert.bindLong(3,b==null?0:b.r);
        insert.bindString(4,a.kind);insert.bindLong(5,y);insert.bindLong(6,m);insert.bindLong(7,a.ms);
        insert.bindString(8,state);
        insert.bindLong(9,a.src==0||b!=null&&b.src==0?1:0);insert.bindLong(10,a.eligible()?1:0);
        insert.bindString(11,fields.put("needle",b==null||a.needle.equals(b.needle)?a.needle:a.needle+" "+b.needle));
        insert.executeInsert();a.used=true;if(b!=null)b.used=true;
    }
    private static String outside(int src){
        return src==1?"spam":src==2?"trash":src==3?"missing":"only";
    }
    private void join(List<Row> rows)throws Match.Stop{
        if(rows.isEmpty())return;
        if(rows.size()==1){
            Row a=rows.get(0);
            emit(a,null,a.src==4?(a.eligible()?"gap":a.base):outside(a.src));return;
        }
        // Exact keys are independent even when two legitimate messages share a second.
        HashMap<String,Integer> local=new HashMap<>(),active=new HashMap<>(),other=new HashMap<>();
        HashMap<String,Row> first=new HashMap<>();
        for(Row r:rows){
            if(r.src==4&&!r.eligible()){emit(r,null,r.base);continue;}
            if(r.key.isEmpty())continue;
            String k=r.kind+"/"+r.ms+"/"+r.key;
            Map<String,Integer> map=r.src==0?active:r.src==4?local:other;
            map.put(k,map.getOrDefault(k,0)+1);
            if(r.src==0&&first.putIfAbsent(k,r)!=null)r.duplicate=true;
        }
        for(Row a:rows)if(a.eligible()&&!a.key.isEmpty()){
            String k=a.kind+"/"+a.ms+"/"+a.key;
            Row b=first.get(k);
            if(b==null||b.used)continue;
            boolean exact=active.get(k)==1&&local.get(k)==1&&!other.containsKey(k);
            emit(a,b,exact?"exact":"ambiguous");
        }
        for(Row a:rows)if(a.eligible()&&!a.used){
            Row weak=null;int alternatives=0,peers=0;
            for(Row b:rows){
                if(b.src==4){if(b.eligible()&&a.kind.equals(b.kind))peers++;continue;}
                if(!a.kind.equals(b.kind)&&!"Unknown".equals(b.kind))continue;
                alternatives++;
                if(b.used||b.duplicate||!a.kind.equals(b.kind)||a.ms!=b.ms)continue;
                if(!b.key.isEmpty()&&!a.key.equals(b.key))continue;
                if(weak==null||b.src<weak.src)weak=b;
            }
            if(weak!=null&&alternatives==1&&peers==1)
                emit(a,weak,weak.src==0?"time":outside(weak.src));
            else emit(a,null,alternatives>0?"ambiguous":"gap");
        }
        for(Row b:rows)if(!b.used)emit(b,null,b.duplicate?"extra":outside(b.src));
    }
    void build(Mailbox.Progress progress)throws Exception{
        db.delete("listing","g=?",Catalog.args(gen));db.delete("totals","g=?",Catalog.args(gen));
        long last=0,id=0,seen=0;
        List<Row> group=new ArrayList<>();
        try(SQLiteStatement stmt=db.compileStatement("INSERT INTO listing VALUES(?,?,?,?,?,?,?,?,?,?,?)")){
            insert=stmt;
            for(;;){
                guard.check();
                List<Row> batch=new ArrayList<>(2048);
                try(Cursor c=db.rawQuery("SELECT r,ms,src,t,k,base,addr,title FROM source INDEXED BY by_time "+
                    "WHERE g=? AND ms>=? AND (ms>? OR r>?) ORDER BY ms,r LIMIT 2048",Catalog.args(gen,last,last,id))){
                    while(c.moveToNext())batch.add(new Row(c,fields));
                }
                db.beginTransactionNonExclusive();
                try{
                    for(Row a:batch){
                        if(a.ms==0||a.ms/1000!=last/1000){join(group);group.clear();}
                        if(group.size()>=1024)throw new Match.Stop("Unusually many records at one time. The previous inventory is intact.");
                        group.add(a);id=a.r;last=a.ms;
                    }
                    if(batch.isEmpty())join(group);
                    db.setTransactionSuccessful();
                }finally{db.endTransaction();}
                if(batch.isEmpty())break;
                seen+=batch.size();
                if(seen%16384==0)progress.say(String.format(Locale.US,"Comparing messages  ·  %,d records",seen));
            }
        }
        guard.check();
        db.execSQL("INSERT INTO totals SELECT g,y,m,t,state,SUM(mail),SUM(eligible),count(*) FROM listing WHERE g=? GROUP BY g,y,m,t,state",new Object[]{gen});
    }
}
