// SMS Backup+ Private 3.13. Apache-2.0.
package sms.backup.plus.service;

import android.database.*;
import android.database.sqlite.*;
import java.io.File;
import java.util.*;
import static sms.backup.plus.service.Catalog.args;

/** Disposable, account-scoped browse index. Only the published snapshot can supply
 * rows. Nothing here can confirm a write, release a reservation or advance a scan. */
final class History implements AutoCloseable {
    final Catalog c;
    final SQLiteDatabase db;
    private final Threads source;
    final SealedFields fields;
    private Map<String,String> codes;
    String code(String key){
        if(key==null||key.isEmpty())return "";
        if(codes==null){
            Map<String,String> fresh=new HashMap<>();
            try(Cursor rows=db.rawQuery("SELECT who FROM names",null)){
                while(rows.moveToNext()){
                    String box=rows.getString(0);fresh.put(fields.get("who",box),box);
                }
            }
            codes=fresh;
        }
        return codes.getOrDefault(key,"!absent!");
    }
    private Map<String,String> connections(){
        Map<String,String> result=new HashMap<>();
        try(Cursor x=db.rawQuery("SELECT a,b FROM links",null)){
            while(x.moveToNext())result.put(fields.get("a",x.getString(0)),fields.get("b",x.getString(1)));
        }
        return result;
    }
    private long gen,stamp;
    private String zone;
    private boolean compared;
    private static final java.util.regex.Pattern PHONE=java.util.regex.Pattern.compile("\\+?[0-9]{7,15}");
    static final int PAGE=Threads.PAGE;
    static final int TEXT=1,PHOTO=2,VIDEO=4,AUDIO=8,FILE=16;
    static File file(Catalog c){return new File(c.ctx.getNoBackupFilesDir(),"browse313-"+Match.sha(c.email)+".db");}
    History(Catalog catalog){
        c=catalog;source=new Threads(c);fields=new SealedFields(c.ctx,c.email,"browse");
        db=SQLiteDatabase.openOrCreateDatabase(file(c).getAbsolutePath(),null,bad->{throw new IllegalStateException("Keep conversation data for recovery.");});
        db.enableWriteAheadLogging();
        db.execSQL("CREATE TABLE IF NOT EXISTS snapshot(g INTEGER,d INTEGER,layout INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS routes(r INTEGER PRIMARY KEY,id TEXT UNIQUE,who TEXT,original TEXT,ms INTEGER,y INTEGER,m INTEGER,dir INTEGER,t TEXT,state TEXT,older INTEGER)");
        db.execSQL("CREATE INDEX IF NOT EXISTS timeline ON routes(who,ms DESC,r DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS annual ON routes(who,y,ms DESC,r DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS attachments ON routes(who,r) WHERE t IN ('MMS','RCS')");
        db.execSQL("CREATE INDEX IF NOT EXISTS by_date ON routes(ms DESC,r DESC)");
        db.execSQL("CREATE TABLE IF NOT EXISTS names(who TEXT,title TEXT,addr TEXT,terms TEXT,PRIMARY KEY(who)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE IF NOT EXISTS totals(who TEXT,y INTEGER,n INTEGER,first INTEGER,last INTEGER,PRIMARY KEY(who,y)) WITHOUT ROWID");
        db.execSQL("CREATE INDEX IF NOT EXISTS recent ON totals(y,last DESC,who)");
        db.execSQL("CREATE TABLE IF NOT EXISTS links(a TEXT PRIMARY KEY,b TEXT) WITHOUT ROWID");
        db.execSQL("CREATE TABLE IF NOT EXISTS parts(id TEXT PRIMARY KEY,bits INTEGER,photos INTEGER,videos INTEGER) WITHOUT ROWID");
        db.execSQL("CREATE TABLE IF NOT EXISTS sweep3172(slot INTEGER PRIMARY KEY,scope TEXT NOT NULL,next_r INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS rosters317(id TEXT PRIMARY KEY,data TEXT NOT NULL) WITHOUT ROWID");
        db.execSQL("CREATE TABLE IF NOT EXISTS offline(id TEXT PRIMARY KEY,encoded BLOB,whenRead INTEGER)");
        SealedFields.migrate(db,()->{
            // Only derived tables are rebuilt, using the existing published coverage.
            // Keep manual links, media classifications and encrypted offline content.
            for(String t:new String[]{"snapshot","names","totals","routes"})db.delete(t,null,null);
            Map<String,String> old=connections();
            db.delete("links",null,null);
            for(Map.Entry<String,String> link:old.entrySet())db.execSQL("INSERT INTO links VALUES(?,?)",
                new Object[]{fields.put("a",link.getKey()),fields.put("b",link.getValue())});
        });
    }
    @Override public void close(){source.close();db.close();}
    interface Progress {void update(long n);}
    private static final class Person {
        String title="",addr="";
        long latest=-1;
        final Set<String> terms=new LinkedHashSet<>();
        void add(String label,String address,long ms,boolean primary){
            if(!label.isEmpty()&&(title.isEmpty()||primary&&ms>=latest)){title=label;if(primary)latest=ms;}
            if(primary||addr.isEmpty())addr=address;
            if(terms.size()<64){
                if(!label.isEmpty())terms.add(Catalog.queryText(label));
                terms.add(address.toLowerCase(Locale.ROOT));terms.add(Catalog.PUNCT.matcher(address).replaceAll(""));
            }
        }
    }
    boolean current(){return c.number("active")==gen&&c.number("date")==stamp;}
    void check(){
        if(!current()||Thread.currentThread().isInterrupted())throw new IllegalStateException("Snapshot changed");
    }
    void forgetCodes(){codes=null;}
    // SQLite connections can be pooled. Track committed route revisions explicitly
    // so other readers refresh once, without decrypting every name on every batch.
    private long codesVersion=-1;
    void syncCodes(){
        long n=DatabaseUtils.longForQuery(db,"SELECT coalesce(max(next_r),0) FROM sweep3172 WHERE slot=2",null);
        if(n!=codesVersion){codes=null;codesVersion=n;}
    }
    void advanceCodes(){
        db.execSQL("INSERT OR IGNORE INTO sweep3172 VALUES(2,'',0)");
        db.execSQL("UPDATE sweep3172 SET next_r=next_r+1 WHERE slot=2");
    }
    void merged(Map<String,String> targets,Set<String> oldIds){
        codesVersion++;
        if(codes!=null){
            for(String id:oldIds)codes.remove("g?/"+id);
            codes.putAll(targets);
        }
    }
    // An owner setting can disambiguate an existing recipient list. Invalidate
    // just this display index, including across processes, without a Gmail scan.
    void markOwner(){
        db.execSQL("INSERT OR REPLACE INTO sweep3172 VALUES(3,?,0)",new Object[]{ownerStamp});
    }
    private static final String NO_OWNER=Match.sha("");
    private String ownerStamp=NO_OWNER;
    boolean published(){
        return DatabaseUtils.longForQuery(db,"SELECT count(*) FROM snapshot WHERE g=? AND d=? AND layout=1 "+
            "AND COALESCE((SELECT scope FROM sweep3172 WHERE slot=3),?)=?",args(gen,stamp,NO_OWNER,ownerStamp))==1;
    }
    private GroupRoster roster(String id,String current){
        if(SealedFields.protectedValue(current))return GroupRoster.unpack(c.fields.get("roster/"+id,current));
        try(Cursor x=db.rawQuery("SELECT data FROM rosters317 WHERE id=?",args(id))){
            return x.moveToFirst()?GroupRoster.unpack(fields.get("roster/"+id,x.getString(0))):null;
        }
    }
    void prepare(Progress progress){
        gen=c.number("active");stamp=c.number("date");zone=c.value("zone");
        compared=c.number("phone")==1;
        if(gen==0)throw new IllegalStateException("No saved coverage");
        ownerStamp=GroupWorker.owner(c.ctx);
        syncCodes();
        if(published())return;
        progress.update(0);codes=null;
        db.beginTransactionNonExclusive();
        try{
            check();syncCodes();
            if(published()){db.setTransactionSuccessful();return;}
            advanceCodes();
            db.delete("snapshot",null,null);db.delete("routes",null,null);db.delete("names",null,null);db.delete("totals",null,null);
            Set<String> own=NameBook.ownNumbers(c.ctx);
            boolean cachedGroups=DatabaseUtils.longForQuery(db,"SELECT EXISTS(SELECT 1 FROM rosters317)",null)!=0;
            Map<String,String> links=connections();
            Map<String,String> tokens=new HashMap<>();
            Map<String,Person> people=new HashMap<>();
            long after=0,n=0;
            try(SQLiteStatement insert=db.compileStatement("INSERT INTO routes VALUES(?,?,?,?,?,?,?,?,?,?,?)")){
                for(;;){
                    check();int rows=0;
                    try(Cursor x=c.db().rawQuery("SELECT a.rowid,s.r,s.id,s.addr,s.title,s.ms,a.y,a.m,s.t,s.detail,a.state,s.base "+
                        "FROM listing a NOT INDEXED CROSS JOIN source s ON s.r=CASE WHEN a.peer>0 THEN a.peer ELSE a.r END "+
                        "WHERE a.rowid>? AND a.g=? AND a.mail=1 AND s.g=a.g AND s.src=0 ORDER BY a.rowid LIMIT 2048",args(after,gen))){
                        while(x.moveToNext()){
                            rows++;after=x.getLong(0);
                            String id=x.getString(2),addr=c.fields.get("addr",x.getString(3)),title=c.fields.get("title",x.getString(4)),kind=x.getString(8),detail=x.getString(9);
                            String base=Threads.identity(addr,detail,kind,id);
                            // Some providers include the sending device in its own To
                            // list. Remove only an explicitly configured number, and
                            // only from a complete list with at least two peers left.
                            if(!own.isEmpty()&&base.startsWith("g/")&&detail.startsWith("Sent · Group")){
                                List<String> peers=new ArrayList<>(Arrays.asList(base.substring(2).split(",")));
                                if(peers.removeAll(own)&&peers.size()>=2){
                                    base="g/"+String.join(",",peers);
                                    addr=String.join(", ",peers);
                                }
                            }
                            GroupRoster group=base.startsWith("g?/")
                                &&(cachedGroups||SealedFields.protectedValue(x.getString(11)))?roster(id,x.getString(11)):null;
                            if(group!=null)group=group.resolve(own,addr);
                            String speaker=title;
                            if(group!=null){base=group.key;addr=group.address;title=group.title;}
                            boolean legacy=base.startsWith("u/")&&("MMS".equals(kind)||"RCS".equals(kind))&&PHONE.matcher(addr).matches();
                            // Only a display association. Keep the exact original row and mark uncertain recipients.
                            if(legacy)base="d/"+addr;
                            String who=links.getOrDefault(base,base);
                            Person person=people.computeIfAbsent(who,k->new Person());
                            person.add(title,addr,x.getLong(5),who.equals(base));
                            if(group!=null&&!speaker.isEmpty()&&person.terms.size()<64)person.terms.add(Catalog.queryText(speaker));
                            insert.bindLong(1,x.getLong(1));insert.bindString(2,id);insert.bindString(3,tokens.computeIfAbsent(who,k->fields.put("who",k)));insert.bindString(4,tokens.computeIfAbsent(base,k->fields.put("who",k)));
                            insert.bindLong(5,x.getLong(5));insert.bindLong(6,x.getInt(6));insert.bindLong(7,x.getInt(7));
                            insert.bindLong(8,detail.startsWith("Sent")?1:detail.startsWith("Received")?2:0);
                            insert.bindString(9,transport(kind,detail));insert.bindString(10,x.getString(10));insert.bindLong(11,legacy?1:0);
                            insert.executeInsert();
                        }
                    }
                    n+=rows;if(n%16384==0)progress.update(n);
                    if(rows<2048)break;
                }
            }
            try(SQLiteStatement name=db.compileStatement("INSERT INTO names VALUES(?,?,?,?)")){
                for(Map.Entry<String,Person> pair:people.entrySet()){
                    Person p=pair.getValue();
                    name.bindString(1,tokens.get(pair.getKey()));name.bindString(2,fields.put("title",p.title));name.bindString(3,fields.put("addr",p.addr));
                    name.bindString(4,fields.put("terms",String.join(" ",p.terms)));name.executeInsert();
                }
            }
            db.execSQL("INSERT INTO totals SELECT who,y,count(*),min(ms),max(ms) FROM routes GROUP BY who,y");
            db.execSQL("INSERT INTO totals SELECT who,0,sum(n),min(first),max(last) FROM totals GROUP BY who");
            db.execSQL("DELETE FROM parts WHERE id NOT IN (SELECT id FROM routes)");
            db.execSQL("DELETE FROM rosters317 WHERE id NOT IN (SELECT id FROM routes)");
            db.execSQL("DELETE FROM offline WHERE id NOT IN (SELECT id FROM routes)");
            check();markOwner();db.execSQL("INSERT INTO snapshot VALUES(?,?,1)",new Object[]{gen,stamp});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    // Some archived MMS have an explicit RCS transport. Preserve the original
    // type in the saved inventory and in all comparisons with a downloaded letter.
    static String transport(String kind,String detail){
        if(kind.equals("MMS")&&(detail.contains(" · RCS (labeled)")||detail.contains(" · RCS (manual)")))return "RCS";
        return kind;
    }
    static String caption(Threads.Item item){
        String name=transport(item.kind,item.detail);
        if(item.kind.equals("SMS"))return name;
        if(item.bits==TEXT)return name+" · Text only";
        if(item.bits==0)return name;
        List<String> parts=new ArrayList<>();
        if((item.bits&PHOTO)!=0)parts.add("Photo");
        if((item.bits&VIDEO)!=0)parts.add("Video");
        if((item.bits&AUDIO)!=0)parts.add("Audio");
        if((item.bits&FILE)!=0)parts.add("File");
        return name+" · "+String.join(" + ",parts);
    }
    private Threads.ThreadRow summary(Cursor x){
        Threads.ThreadRow r=new Threads.ThreadRow();
        r.key=fields.get("who",x.getString(0));r.title=fields.get("title",x.getString(1));r.address=fields.get("addr",x.getString(2));r.count=x.getInt(3);r.first=x.getLong(4);r.last=x.getLong(5);
        r.group=r.key.startsWith("g");r.uncertain=!r.key.startsWith("d/")&&!r.key.startsWith("g/");return r;
    }
    private static final String CARD="SELECT a.who,b.title,b.addr,a.n,a.first,a.last FROM totals a JOIN names b ON a.who=b.who ";
    Threads.Page list(String query,int year,int page){
        Threads.Page p=new Threads.Page();p.page=Math.max(0,page);p.zone=zone;
        String term=Catalog.queryText(query);
        String match=term.isEmpty()?"":" AND a.who IN (SELECT who FROM names WHERE terms IN "+fields.matching(db,"names","terms",term)+")";
        String[] params=args(year);
        try(Cursor x=db.rawQuery(CARD+"WHERE a.y=?"+match+" ORDER BY a.last DESC,a.who LIMIT "+(PAGE+1)+" OFFSET "+(long)p.page*PAGE,params)){
            while(x.moveToNext()){if(p.rows.size()==PAGE){p.more=true;break;}p.rows.add(summary(x));}
        }
        try(Cursor x=db.rawQuery("SELECT DISTINCT y FROM totals a WHERE y<>0"+match+" ORDER BY y DESC",null)){
            while(x.moveToNext())p.years.add(x.getInt(0));
        }
        check();return p;
    }
    private final static String ITEM="SELECT a.r,a.id,a.y,a.state,a.older,COALESCE(b.bits,CASE WHEN a.t='SMS' THEN 1 ELSE 0 END) FROM routes a LEFT JOIN parts b ON b.id=a.id ";
    private Threads.Item resolve(Cursor x,boolean inspect){
        Threads.Item r=new Threads.Item();
        r.id=x.getString(1);r.year=x.getInt(2);r.state=x.getString(3);r.older=x.getInt(4)>0;r.bits=x.getInt(5);r.phoneCompared=compared;
        try(Cursor row=c.db().rawQuery("SELECT t,addr,title,detail,k,ms FROM source WHERE g=? AND src=0 AND r=? AND id=?",args(gen,x.getLong(0),r.id))){
            if(!row.moveToFirst())throw new IllegalStateException("Stale item");
            r.kind=row.getString(0);r.address=c.fields.get("addr",row.getString(1));r.title=c.fields.get("title",row.getString(2));
            r.detail=row.getString(3);r.key=row.getString(4);r.ms=row.getLong(5);
        }
        if(inspect)source.inspect(r,gen);
        return r;
    }
    // Intersect a block of Gmail IDs in one database lookup. Search may also
    // produce ordinary mail, whose subject and body we never request.
    List<String> matches(List<String> ids,String who,int year){
        if(ids.isEmpty())return Collections.emptyList();
        if(ids.size()>256)throw new IllegalArgumentException();
        String slots=String.join(",",Collections.nCopies(ids.size(),"?"));
        Set<String> hits=new HashSet<>();
        try(Cursor x=db.rawQuery("SELECT a.id FROM routes a"+scope(who,year)+" AND a.id IN ("+slots+")",bind(who,year,ids.toArray()))){
            while(x.moveToNext())hits.add(x.getString(0));
        }
        List<String> out=new ArrayList<>();
        for(String id:ids)if(hits.contains(id))out.add(id);
        check();return out;
    }
    Threads.Item item(String id,String who,int y){
        try(Cursor x=db.rawQuery(ITEM+"WHERE a.id=? AND (?='' OR a.who=?) AND (CAST(? AS INTEGER)=0 OR a.y=?)",args(id,who,code(who),y,y))){
            return x.moveToFirst()?resolve(x,false):null;
        }
    }
    Threads.View read(String key,int year,int page,String anchor){
        Threads.View v=new Threads.View();v.zone=zone;key=code(key);
        if(anchor!=null&&!anchor.isEmpty()){
            try(Cursor r=db.rawQuery("SELECT who,ms,r FROM routes WHERE id=? AND (CAST(? AS INTEGER)=0 OR y=?)",args(anchor,year,year))){
                if(!r.moveToFirst()||key!=null&&!key.isEmpty()&&!r.getString(0).equals(key))return v;
                key=r.getString(0);
                page=(int)(DatabaseUtils.longForQuery(db,"SELECT count(*) FROM routes WHERE who=? AND (CAST(? AS INTEGER)=0 OR y=?) AND (ms>? OR (ms=? AND r>?))",
                    args(key,year,year,r.getLong(1),r.getLong(1),r.getLong(2)))/PAGE);
            }
        }
        if(key==null||key.isEmpty())return v;
        try(Cursor x=db.rawQuery(CARD+"WHERE a.who=? AND a.y=?",args(key,year))){if(!x.moveToFirst())return v;v.row=summary(x);}
        try(Cursor x=db.rawQuery("SELECT y FROM totals WHERE who=? AND y<>0 ORDER BY y DESC",args(key))){while(x.moveToNext())v.years.add(x.getInt(0));}
        v.total=v.row.count;
        int oldest=(v.total-1)/PAGE;
        v.page=page<0?oldest:Math.min(oldest,page);v.more=v.page<oldest;
        try(Cursor x=db.rawQuery(ITEM+"WHERE a.who=?"+(year==0?"":" AND a.y=?")+" ORDER BY a.ms DESC,a.r DESC LIMIT "+PAGE+" OFFSET "+(v.page*PAGE),year==0?args(key):args(key,year))){
            while(x.moveToNext())v.items.add(resolve(x,true));
        }
        check();return v;
    }
    String jump(String key,long epoch){
        key=code(key);
        try(Cursor r=db.rawQuery("SELECT id FROM routes WHERE who=? AND ms>=? ORDER BY ms,r LIMIT 1",args(key,epoch))){
            if(r.moveToFirst())return r.getString(0);
        }
        try(Cursor r=db.rawQuery("SELECT id FROM routes WHERE who=? ORDER BY ms DESC,r DESC LIMIT 1",args(key))){return r.moveToFirst()?r.getString(0):"";}
    }
    List<String> linked(String key){
        List<String> ids=new ArrayList<>();
        for(Map.Entry<String,String> pair:connections().entrySet())if(pair.getValue().equals(key))ids.add(pair.getKey().substring(2));
        Collections.sort(ids);
        return ids;
    }
    void link(String key,String input,boolean add){
        String other="d/"+NameBook.number(input);
        if(!key.matches("d/\\+?[0-9]{7,15}")||!other.matches("d/\\+?[0-9]{7,15}")||other.equals(key))throw new IllegalArgumentException();
        db.beginTransactionNonExclusive();
        try{
            check();
            if(add){
                Map<String,String> prior=connections();
                if(DatabaseUtils.longForQuery(db,"SELECT count(*) FROM names WHERE who IN (?,?)",args(code(key),code(other)))!=2||
                   prior.containsKey(key)||prior.containsKey(other)||prior.containsValue(other))throw new IllegalArgumentException();
                db.execSQL("INSERT INTO links VALUES(?,?)",new Object[]{fields.put("a",other),fields.put("b",key)});
            }else{
                String match=null;
                try(Cursor rows=db.rawQuery("SELECT a,b FROM links",null)){
                    while(rows.moveToNext())if(other.equals(fields.get("a",rows.getString(0)))&&key.equals(fields.get("b",rows.getString(1))))match=rows.getString(0);
                }
                if(match!=null)db.delete("links","a=?",args(match));
            }
            codes=null;
            db.delete("snapshot",null,null);db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    // A missing BODYSTRUCTURE stays unknown. Never turn a failed fetch into a text-only result.
    void save(Map<String,MediaInfo> batch){
        db.beginTransactionNonExclusive();
        try{
            check();
            for(Map.Entry<String,MediaInfo> e:batch.entrySet()){
                MediaInfo v=e.getValue();
                if(v.bits>0)db.execSQL("INSERT OR REPLACE INTO parts SELECT id,?,?,? FROM routes WHERE id=?",
                    new Object[]{v.bits,v.photos,v.videos,e.getKey()});
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    // Direction belongs to the message, even in a merged conversation.
    // Unclassified legacy messages remain available in All only.
    enum Direction {
        ALL("All",""), RECEIVED("Received"," AND a.dir=2 "), SENT("Sent"," AND a.dir=1 ");
        final String label,sql;
        Direction(String label,String sql){this.label=label;this.sql=sql;}
    }
    private static String scope(String key,int year){
        return " WHERE 1"+(key.isEmpty()?"":" AND a.who=?")+(year==0?"":" AND a.y=?")+" ";
    }
    private String[] bind(String key,int year,Object... extra){
        List<Object> values=new ArrayList<>();
        if(!key.isEmpty())values.add(code(key));
        if(year!=0)values.add(year);
        Collections.addAll(values,extra);
        return args(values.toArray());
    }
    List<String> pending(String key,int y,long before,int limit){
        return pending(key,y,before,limit,Direction.ALL);
    }
    List<String> pending(String key,int y,long before,int limit,Direction side){
        List<String> out=new ArrayList<>();
        try(Cursor r=db.rawQuery("SELECT a.id FROM routes a LEFT JOIN parts b ON a.id=b.id "+scope(key,y)+side.sql+
              "AND a.t IN ('MMS','RCS') AND b.id IS NULL AND a.r<? ORDER BY a.r DESC LIMIT "+limit,bind(key,y,before))){
            while(r.moveToNext())out.add(r.getString(0));
        }
        return out;
    }
    long row(String id){return DatabaseUtils.longForQuery(db,"SELECT r FROM routes WHERE id=?",args(id));}
    int unknown(String key,int y){
        return unknown(key,y,Direction.ALL);
    }
    int unknown(String key,int y,Direction side){
        return (int)DatabaseUtils.longForQuery(db,"SELECT count(*) FROM routes a LEFT JOIN parts b ON a.id=b.id "+scope(key,y)+side.sql+
            "AND a.t IN ('MMS','RCS') AND b.id IS NULL",bind(key,y));
    }
    // Keep only row numbers for the selection. A stable order and keyed detail
    // reads avoid growing OFFSET scans and shifting pages during media checks.
    private String mediaTest(int bit){
        return bit==TEXT?"COALESCE(b.bits,CASE WHEN a.t='SMS' THEN 1 ELSE 0 END)=1":"(b.bits & "+bit+")<>0";
    }
    long[] mediaRows(String key,int y,int bit){
        return mediaRows(key,y,bit,Direction.ALL);
    }
    long[] mediaRows(String key,int y,int bit,Direction side){
        check();syncCodes();
        String sql="SELECT a.r FROM routes a LEFT JOIN parts b ON b.id=a.id "+scope(key,y)+side.sql+
            "AND "+mediaTest(bit)+" ORDER BY a.ms DESC,a.r DESC";
        try(Cursor rows=db.rawQuery(sql,bind(key,y))){
            long[] out=new long[rows.getCount()];
            int n=0;
            while(rows.moveToNext())out[n++]=rows.getLong(0);
            check();return out;
        }
    }
    List<Threads.Item> mediaPage(String key,int year,int bit,long[] order,int first,int size){
        return mediaPage(key,year,bit,order,first,size,Direction.ALL);
    }
    List<Threads.Item> mediaPage(String key,int year,int bit,long[] order,int first,int size,Direction side){
        check();syncCodes();
        if(first<0||first>order.length||size<1||size>96)throw new IllegalArgumentException();
        int count=Math.min(order.length-first,size);
        if(count==0)return Collections.emptyList();
        Object[] ids=new Object[count];
        for(int i=0;i<count;i++)ids[i]=order[first+i];
        String slots=String.join(",",Collections.nCopies(count,"?"));
        String sql=ITEM+scope(key,year)+side.sql+"AND a.r IN ("+slots+") AND "+mediaTest(bit)+" ORDER BY a.ms DESC,a.r DESC";
        List<Threads.Item> out=new ArrayList<>(count);
        try(Cursor r=db.rawQuery(sql,bind(key,year,ids))){
            while(r.moveToNext()){
                if(order[first+out.size()]!=r.getLong(0))throw new IllegalStateException("Media selection changed");
                out.add(resolve(r,false));
            }
        }
        if(out.size()!=count)throw new IllegalStateException("Media selection changed");
        check();return out;
    }
    List<Threads.Item> filtered(String key,int y,int bit,int offset,int limit){
        List<Threads.Item> out=new ArrayList<>();
        String test=mediaTest(bit);
        try(Cursor r=db.rawQuery(ITEM+scope(key,y)+" AND "+test+" ORDER BY a.ms DESC,a.r DESC LIMIT "+limit+" OFFSET "+offset,bind(key,y))){
            while(r.moveToNext())out.add(resolve(r,false));
        }
        check();return out;
    }
}
