// Private 3.1. A disposable view over the last completed preview. No names, numbers, or bodies here.
package sms.backup.plus.service;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.net.Uri;
import java.time.*;
import java.util.*;
import sms.backup.plus.Consts;
import sms.backup.plus.mail.DataType;

final class GapBook extends SQLiteOpenHelper {
    static final int GAP=0,MATCH=1,SKIP=2,HELD=3,PAGE=20;
    final Map<Integer,int[]> totals=new TreeMap<>();
    private final ZoneId zone=ZoneId.systemDefault();
    private final ArrayList<Object[]> batch=new ArrayList<>();
    GapBook(Context ctx){super(ctx,"conversation-review.db",null,1);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE history(y INTEGER PRIMARY KEY,gaps INTEGER,matched INTEGER,skips INTEGER,held INTEGER)");
        d.execSQL("CREATE TABLE entries(y INTEGER,ms INTEGER,src TEXT,srcId INTEGER,digest TEXT,fmt TEXT,chat TEXT)");
        d.execSQL("CREATE INDEX times ON entries(y,ms)");
        d.execSQL("CREATE INDEX alltimes ON entries(ms)");
        d.execSQL("CREATE TABLE run(local INTEGER,done INTEGER,revision TEXT,account TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int a,int b){throw new IllegalStateException();}
    void begin(boolean local,String rev,String email){
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            totals.clear();batch.clear();
            d.delete("history",null,null);d.delete("entries",null,null);d.delete("run",null,null);
            d.execSQL("INSERT INTO run VALUES(?,0,?,?)",new Object[]{local?1:0,rev,Match.sha(email)});
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    int count(long ms,int what){
        int year=ms<Match.FIRST?0:Instant.ofEpochMilli(ms).atZone(zone).getYear();
        totals.computeIfAbsent(year,k->new int[4])[what]++;
        return year;
    }
    void add(long ms,MessageFilter.Row row,ChatMeta chat){
        int year=count(ms,GAP);
        if(row==null||chat==null)return; // Calls count in year totals only.
        batch.add(new Object[]{year,ms,row.kind.name(),row.id,chat.identity,chat.tag.format.name(),chat.chat.name()});
        if(batch.size()>=500)flush();
    }
    private void flush(){
        if(batch.isEmpty())return;
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            for(Object[] args:batch)d.execSQL("INSERT INTO entries VALUES(?,?,?,?,?,?,?)",args);
            d.setTransactionSuccessful();batch.clear();
        }finally{d.endTransaction();}
    }
    void finish(){
        flush();
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            for(Map.Entry<Integer,int[]> row:totals.entrySet()){
                int[] a=row.getValue();
                d.execSQL("INSERT INTO history VALUES(?,?,?,?,?)",new Object[]{row.getKey(),a[0],a[1],a[2],a[3]});
            }
            d.execSQL("UPDATE run SET done=1");
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    static final class Entry{
        final long id,ms;
        final DataType src;
        final String digest;
        final ChatMeta.Format format;
        final ChatMeta.Chat size;
        Entry(Cursor c){
            ms=c.getLong(0);src=DataType.valueOf(c.getString(1));id=c.getLong(2);digest=c.getString(3);
            format=ChatMeta.Format.valueOf(c.getString(4));size=ChatMeta.Chat.valueOf(c.getString(5));
        }
        MessageFilter.Row row;
        ChatMeta meta;
        void resolve(Device d){
            Uri u=ContentUris.withAppendedId(src==DataType.SMS?Consts.SMS_PROVIDER:Consts.MMS_PROVIDER,id);
            try(Cursor c=d.resolver.query(u,null,null,null,"date")){
                if(c==null||!c.moveToFirst())return;
                if(c.getLong(c.getColumnIndexOrThrow("_id"))!=id||Match.millis(c.getLong(c.getColumnIndexOrThrow("date")))!=ms)return;
                MessageFilter.Row current=MessageFilter.read(d.resolver,c,src,ms);
                if(!digest.equals(ChatMeta.identity(current)))return;
                meta=d.describe(c,current);row=current;
            }catch(RuntimeException ex){row=null;meta=null;}
        }
    }
    static final class Page{
        boolean valid,local,changed;
        int count;
        final Map<Integer,int[]> years=new TreeMap<>();
        final Map<ChatMeta.Format,Integer> formats=new EnumMap<>(ChatMeta.Format.class);
        final Map<ChatMeta.Chat,Integer> sizes=new EnumMap<>(ChatMeta.Chat.class);
        final List<Entry> records=new ArrayList<>();
    }
    Page load(int year,ChatMeta.Format format,ChatMeta.Chat size,int page,String rev,String email){
        Page result=new Page();SQLiteDatabase d=getReadableDatabase();
        try(Cursor c=d.rawQuery("SELECT * FROM run",null)){
            if(!c.moveToFirst()||c.getInt(1)!=1)return result;
            result.local=c.getInt(0)!=0;
            if(!result.local&&!Match.sha(email).equals(c.getString(3)))return result;
            result.changed=!rev.equals(c.getString(2));
            result.valid=true;
        }
        try(Cursor c=d.rawQuery("SELECT * FROM history ORDER BY y",null)){
            while(c.moveToNext())result.years.put(c.getInt(0),new int[]{c.getInt(1),c.getInt(2),c.getInt(3),c.getInt(4)});
        }
        String where=year<0?"":" WHERE y="+year;
        try(Cursor c=d.rawQuery("SELECT fmt,chat,count(*) FROM entries"+where+" GROUP BY fmt,chat",null)){
            while(c.moveToNext()){
                ChatMeta.Format f=ChatMeta.Format.valueOf(c.getString(0));
                ChatMeta.Chat z=ChatMeta.Chat.valueOf(c.getString(1));
                int n=c.getInt(2);
                result.formats.merge(f,n,Integer::sum);result.sizes.merge(z,n,Integer::sum);
                if((format==null||format==f)&&(size==null||size==z))result.count+=n;
            }
        }
        where=where.isEmpty()?" WHERE 1=1":where;
        if(format!=null)where+=" AND fmt='"+format.name()+"'";
        if(size!=null)where+=" AND chat='"+size.name()+"'";
        try(Cursor c=d.rawQuery("SELECT ms,src,srcId,digest,fmt,chat FROM entries"+where+" ORDER BY ms,src,srcId LIMIT "+PAGE+" OFFSET "+page*PAGE,null)){
            while(c.moveToNext())result.records.add(new Entry(c));
        }
        return result;
    }
}
