// SMS Backup+ Private 3, Apache-2.0. Deliberately separate from the V2 archive.
package sms.backup.plus.service;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;
import sms.backup.plus.mail.DataType;

final class FilterLog extends SQLiteOpenHelper {
    static final int PAGE=25;
    private final String lane;
    private final ArrayList<Object[]> pending=new ArrayList<>();
    FilterLog(Context context,String lane){
        super(context,"local-filter-review.db",null,1);this.lane=lane;
    }
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE exclusions(lane TEXT, source TEXT, src_id INTEGER, ms INTEGER, why TEXT, digest TEXT, PRIMARY KEY(lane,source,src_id,ms)) WITHOUT ROWID");
        db.execSQL("CREATE INDEX filter_dates ON exclusions(lane,ms DESC)");
        db.execSQL("CREATE TABLE scan_info(lane TEXT PRIMARY KEY, rev TEXT, done INTEGER, title TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int from,int to){throw new IllegalStateException();}
    void begin(String revision,String title){
        SQLiteDatabase db=getWritableDatabase(); db.beginTransaction();
        try{
            if(lane.equals(MessageFilter.MANUAL))db.delete("exclusions","lane=?",new String[]{lane});
            db.execSQL("INSERT OR REPLACE INTO scan_info VALUES(?,?,0,?)",new Object[]{lane,revision,title});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    void add(MessageFilter.Row row,FilterRules.Reason reason){
        pending.add(new Object[]{lane,row.kind.name(),row.id,row.ms,reason.name(),row.fingerprint()});
        if(pending.size()>=200)flush();
    }
    void flush(){
        if(pending.isEmpty())return;
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            for(Object[] record:pending)db.execSQL("INSERT OR REPLACE INTO exclusions VALUES(?,?,?,?,?,?)",record);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        pending.clear();
    }
    void finish(){
        flush();
        getWritableDatabase().execSQL("UPDATE scan_info SET done=1 WHERE lane=?",new Object[]{lane});
    }
    String state(String rev){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT rev,done,title FROM scan_info WHERE lane=?",new String[]{lane})){
            if(!c.moveToFirst())return "No results available yet.";
            return c.getString(2)+(c.getInt(1)==0?"  ·  Incomplete":"")+
                (rev.equals(c.getString(0))?"":"  ·  Earlier rules");
        }
    }
    static final class Entry{
        final long id,ms;final String fingerprint;final DataType type;final FilterRules.Reason reason;
        Entry(Cursor c){
            type=DataType.valueOf(c.getString(0)); id=c.getLong(1);ms=c.getLong(2);
            reason=FilterRules.Reason.valueOf(c.getString(3));fingerprint=c.getString(4);
        }
    }
    EnumMap<FilterRules.Reason,Integer> totals(){
        EnumMap<FilterRules.Reason,Integer> map=new EnumMap<>(FilterRules.Reason.class);
        try(Cursor c=getReadableDatabase().rawQuery("SELECT why,COUNT(*) FROM exclusions WHERE lane=? GROUP BY why",new String[]{lane})){
            while(c.moveToNext())map.put(FilterRules.Reason.valueOf(c.getString(0)),c.getInt(1));
        }
        return map;
    }
    List<Entry> list(int page,FilterRules.Reason filter){
        ArrayList<Entry> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT source,src_id,ms,why,digest FROM exclusions WHERE lane=?"+
            (filter==null?"":" AND why=?")+" ORDER BY ms DESC,source,src_id LIMIT "+PAGE+" OFFSET "+page*PAGE,
             filter==null?new String[]{lane}:new String[]{lane,filter.name()})){
            while(c.moveToNext())out.add(new Entry(c));
        }
        return out;
    }
}
