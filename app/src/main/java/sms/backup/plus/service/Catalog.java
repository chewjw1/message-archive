// SMS Backup+ Private 3.9. Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.content.pm.PackageManager;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Independent read model. Neither the writer nor its duplicate guard reads this database. */
final class Catalog extends SQLiteOpenHelper {
    final SealedFields fields;
    final Context ctx;
    final String email;
    static final int PAGE=30;
    static final String[] TABLES={"source","folder","listing","totals"};
    Catalog(Context context,String account){
        super(context,"coverage39-"+Match.sha(account)+".db",null,1,db->{throw new IllegalStateException("Keep saved coverage for recovery.");});
        fields=new SealedFields(context,account,"coverage");
        if(account.isEmpty())throw new IllegalArgumentException("No account");
        ctx=context.getApplicationContext();email=account;
        setWriteAheadLoggingEnabled(true);
    }
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE meta(name TEXT PRIMARY KEY,value TEXT NOT NULL) WITHOUT ROWID");
        d.execSQL("CREATE TABLE folder(g INTEGER,f INTEGER,name TEXT,epoch INTEGER,bound INTEGER,n INTEGER,pos INTEGER,uid INTEGER,PRIMARY KEY(g,f)) WITHOUT ROWID");
        // src 0 = All Mail, 1 = Spam, 2 = Trash, 3 = removed, 4 = local.
        d.execSQL("CREATE TABLE source(r INTEGER PRIMARY KEY,g INTEGER,id TEXT,src INTEGER,t TEXT,ms INTEGER,k TEXT,addr TEXT,title TEXT,detail TEXT,base TEXT,UNIQUE(g,id))");
        d.execSQL("CREATE INDEX by_time ON source(g,ms)");
        d.execSQL("CREATE INDEX by_source ON source(g,src)");
        d.execSQL("CREATE TABLE listing(g INTEGER,r INTEGER,peer INTEGER,t TEXT,y INTEGER,m INTEGER,ms INTEGER,state TEXT,mail INTEGER,eligible INTEGER,needle TEXT)");
        d.execSQL("CREATE INDEX by_month ON listing(g,y,m,ms DESC,r DESC)");
        d.execSQL("CREATE TABLE totals(g INTEGER,y INTEGER,m INTEGER,t TEXT,state TEXT,mail INTEGER,eligible INTEGER,n INTEGER)");
    }
    @Override public void onOpen(SQLiteDatabase d){
        super.onOpen(d);
        if(!d.isReadOnly())SealedFields.migrate(d,()->{
            fields.convert(d,"source","rowid","addr","title");
            fields.convert(d,"listing","rowid","needle");
        });
    }
    @Override public void onUpgrade(SQLiteDatabase d,int from,int to){throw new IllegalStateException("Unsupported coverage version");}
    SQLiteDatabase db(){return getWritableDatabase();}
    static String[] args(Object... input){
        String[] out=new String[input.length];
        for(int i=0;i<out.length;i++)out[i]=String.valueOf(input[i]);
        return out;
    }
    String value(String name){
        try(Cursor c=db().rawQuery("SELECT value FROM meta WHERE name=?",args(name))){return c.moveToFirst()?c.getString(0):"";}
    }
    long number(String name){String v=value(name);return v.isEmpty()?0:Long.parseLong(v);}
    void put(String name,Object v){db().execSQL("INSERT OR REPLACE INTO meta VALUES(?,?)",new Object[]{name,String.valueOf(v)});}
    void discard(long gen){
        if(gen<=0||gen==number("active"))return;
        for(String t:TABLES)db().delete(t,"g=?",args(gen));
    }
    void clear(){
        SQLiteDatabase d=db();d.beginTransactionNonExclusive();
        try{
            for(String t:TABLES)d.delete(t,null,null);
            d.delete("meta",null,null);d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        d.execSQL("VACUUM");
        if(History.file(this).isFile())try(History history=new History(this)){
            new SavedText(history).erase();
            for(String table:new String[]{"snapshot","names","routes","parts","totals","links","rosters317","sweep3172"})history.db.delete(table,null,null);
        }
        PreviewCache.clear(ctx,email);
        InventoryRun.clearStatus(ctx,email);
    }
    long changeStamp(){
        // Compare file metadata only. Never open the writer's index to update coverage.
        String n="archive-"+Match.sha(email)+".db";
        return Math.max(ctx.getDatabasePath(n).lastModified(),ctx.getDatabasePath(n+"-wal").lastModified());
    }
    static final class Item {
        String kind="",address="",title="",detail="",state="",id="";
        long ms;
    }
    static final class Totals {
        long gmail,sms,mms,other,eligible,exact,time,ambiguous,gap,spam,trash,missing,filtered,held,only,extra;
        void add(Cursor c){
            long mail=c.getLong(4),count=c.getLong(6);
            gmail+=mail;eligible+=c.getLong(5);
            switch(c.getString(2)){case "SMS":sms+=mail;break;case "MMS":mms+=mail;break;default:other+=mail;}
            switch(c.getString(3)){
                case "exact":exact+=count;break; case "time":time+=count;break;
                case "ambiguous":ambiguous+=count;break; case "gap":gap+=count;break;
                case "spam":spam+=count;break; case "trash":trash+=count;break;
                case "missing":missing+=count;break; case "filtered":filtered+=count;break;
                case "held":held+=count;break; case "only":only+=count;break;case "extra":extra+=count;break;
                default:throw new IllegalStateException("Unknown record");
            }
        }
    }
    static final class Model {
        long completed,oldestSms,oldestMms,newestSms,newestMms,scanned,expected;
        boolean phone,stale,partial,more;
        String zone=ZoneId.systemDefault().getId();
        Totals total=new Totals();
        TreeMap<Integer,Totals> years=new TreeMap<>(),months=new TreeMap<>();
        List<Item> items=new ArrayList<>();
        SortedMap<Integer,Long> history=Collections.emptySortedMap();
    }
    static final Pattern PUNCT=Pattern.compile("[^0-9]");
    static String queryText(String input){
        String clean=NameBook.clean(input).toLowerCase(Locale.ROOT);
        if(NameBook.NUM.matcher(clean).matches()){
            String digits=PUNCT.matcher(clean).replaceAll("");
            if(!digits.isEmpty())return digits.length()==11&&digits.startsWith("1")?digits.substring(1):digits;
        }
        return clean;
    }
    Model read(String kind,String query,int year,int month,int page){
        // Check the generation before and after reading to avoid mixing totals with
        // a newly published month. Readers do not block staged page commits.
        SQLiteDatabase d=db();
        for(int tries=0;tries<3;tries++){
            long gen=number("active");
            Model result=load(d,gen,kind,query,year,month,page);
            if(number("active")==gen)return result;
        }
        throw new IllegalStateException("Inventory changed");
    }
    private Model load(SQLiteDatabase d,long g,String kind,String query,int year,int month,int page){
        Model model=new Model();
        long staging=number("draft");
        model.partial=staging>0;
        if(model.partial)try(Cursor c=d.rawQuery("SELECT SUM(pos),SUM(n) FROM folder WHERE g=?",args(staging))){
            if(c.moveToFirst()){model.scanned=c.getLong(0);model.expected=c.getLong(1);}
        }
        if(g==0)return model;
        model.completed=number("date");
        model.zone=value("zone");model.phone=number("phone")==1;
        model.oldestSms=number("oldestSMS");model.oldestMms=number("oldestMMS");
        model.newestSms=number("newestSMS");model.newestMms=number("newestMMS");
        long age=System.currentTimeMillis()-model.completed;
        model.stale=age<0||age>86400000L||number("changed")!=changeStamp()||
            !value("filter").equals(MessageFilter.revision(ctx))||!model.zone.equals(ZoneId.systemDefault().getId())||
            model.phone&&ctx.checkSelfPermission(android.Manifest.permission.READ_SMS)!=PackageManager.PERMISSION_GRANTED;
        String term=queryText(query);
        ArrayList<String> params=new ArrayList<>();params.add(""+g);
        String where="g=?";
        if("SMS".equals(kind)||"MMS".equals(kind)){where+=" AND t=?";params.add(kind);}
        else if("Other".equals(kind))where+=" AND t NOT IN ('SMS','MMS')";
        String sql="SELECT y,m,t,state,mail,eligible,n FROM totals WHERE "+where;
        if(!term.isEmpty()){
            where+=" AND needle IN "+fields.matching(d,"listing","needle",term);
            sql="SELECT y,m,t,state,sum(mail),sum(eligible),count(*) FROM listing WHERE "+where+" GROUP BY y,m,t,state";
        }
        try(Cursor c=d.rawQuery(sql,params.toArray(new String[0]))){
            while(c.moveToNext()){
                int y=c.getInt(0);model.total.add(c);
                model.years.computeIfAbsent(y,x->new Totals()).add(c);
                if(y==year)model.months.computeIfAbsent(c.getInt(1),x->new Totals()).add(c);
            }
        }
        if(month==0||year==0)return model;
        params.add(""+year);params.add(""+month);params.add(""+Math.max(0L,(long)page*PAGE));
        String list="SELECT t,ms,state,r,peer FROM listing WHERE "+where+
            " AND y=? AND m=? ORDER BY ms DESC,r DESC LIMIT 31 OFFSET ?";
        try(Cursor c=d.rawQuery("SELECT a.t,a.ms,a.state,s.addr,s.title,s.detail,b.addr,b.title,b.detail,CASE WHEN s.src=0 THEN s.id WHEN b.src=0 THEN b.id ELSE '' END FROM ("+list+
            ") a JOIN source s ON s.r=a.r LEFT JOIN source b ON b.r=a.peer ORDER BY a.ms DESC,a.r DESC",params.toArray(new String[0]))){
            while(c.moveToNext()){
                if(model.items.size()==PAGE){model.more=true;break;}
                Item item=new Item();item.kind=c.getString(0);item.ms=c.getLong(1);item.state=c.getString(2);
                item.address=fields.get("addr",first(c,3,6));item.title=fields.get("title",first(c,4,7));item.detail=first(c,5,8);
                item.id=c.getString(9);model.items.add(item);
            }
        }
        return model;
    }
    private static String first(Cursor c,int a,int b){return !c.isNull(a)&&!c.getString(a).isEmpty()?c.getString(a):c.isNull(b)?"":c.getString(b);}
}
