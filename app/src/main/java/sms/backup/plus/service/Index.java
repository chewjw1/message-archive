// Private edition of SMS Backup+, Apache 2.0.
package sms.backup.plus.service;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.*;
import java.util.*;

/** All state is scoped to the selected mailbox. Remote evidence is monotonic.
 * Optional name evidence stores a hashed number and name, never the message body or account secret. */
final class Index extends SQLiteOpenHelper {
    final SealedFields fields;
    Index(Context c,String email){
        super(c,"archive-"+Match.sha(email)+".db",null,3,db->{throw new IllegalStateException("Keep the index for recovery.");});
        fields=new SealedFields(c,email,"index");
    }
    private static void names(SQLiteDatabase db){
        db.execSQL("CREATE TABLE IF NOT EXISTS display_name(digest TEXT PRIMARY KEY,label TEXT,first_ms INTEGER,consistent INTEGER) WITHOUT ROWID");
    }
    @Override public void onCreate(SQLiteDatabase db){
        names(db);
        db.execSQL("CREATE TABLE legacy(digest TEXT PRIMARY KEY) WITHOUT ROWID");
        db.execSQL("CREATE TABLE seen(slot INTEGER PRIMARY KEY,kind TEXT,ms INTEGER,token TEXT,state TEXT)");
        db.execSQL("CREATE TABLE checkpoint(folder TEXT PRIMARY KEY,epoch INTEGER,uid INTEGER,pos INTEGER,recognized INTEGER)");
        db.execSQL("CREATE TABLE plan(slot INTEGER PRIMARY KEY,kind TEXT,ms INTEGER,token TEXT UNIQUE)");
        db.execSQL("CREATE TABLE review(ms INTEGER,kind TEXT,reason TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldV,int newV){
        if(oldV==1 && newV>=2){
            db.execSQL("CREATE TABLE legacy(digest TEXT PRIMARY KEY) WITHOUT ROWID");
            db.delete("checkpoint",null,null);
            db.delete("plan",null,null);
            oldV=2;
        }
        if(oldV==2 && newV==3)names(db);
        else if(oldV!=newV)throw new IllegalStateException("Unknown archive version");
    }
    // Optional derived data. Keep the portable v3 journal format and all old
    // checkpoints. This can also attach to an existing, populated v3 database.
    @Override public void onOpen(SQLiteDatabase d){
        super.onOpen(d);
        if(d.isReadOnly())return;
        SealedFields.migrate(d,()->fields.convert(d,"display_name","digest","label"));
        d.execSQL("CREATE TABLE IF NOT EXISTS plan_meta(slot INTEGER PRIMARY KEY,digest TEXT NOT NULL)");
        // Local guard against silently replacing a previously populated destination.
        d.execSQL("CREATE TABLE IF NOT EXISTS populated_label(name TEXT PRIMARY KEY)");
        d.execSQL("CREATE TABLE IF NOT EXISTS inspection(slot INTEGER PRIMARY KEY,checked INTEGER,outcome TEXT)");
        d.execSQL("CREATE TABLE IF NOT EXISTS preview_cache(slot INTEGER PRIMARY KEY,rowhash TEXT,token TEXT,legacy TEXT,meta TEXT,bytes INTEGER)");
        d.execSQL("CREATE TABLE IF NOT EXISTS draft(scope TEXT PRIMARY KEY,started INTEGER)");
        // A short prefix keeps the index compact. Always compare the complete identity as well.
        d.execSQL("CREATE INDEX IF NOT EXISTS receipt_keys317 ON seen(substr(token,1,16)) WHERE token<>''");
        d.execSQL("CREATE INDEX IF NOT EXISTS queue_order ON plan(kind,slot)");
        d.execSQL("CREATE INDEX IF NOT EXISTS open_writes ON seen(state,slot) WHERE state IN ('pending','outside','missing','conflict')");
    }
    SQLiteDatabase db(){return getWritableDatabase();}
    static ContentValues vals(Match.Stamp s){
        ContentValues v=new ContentValues();
        v.put("kind",s.kind); v.put("ms",s.ms); v.put("slot",s.slot); v.put("token",s.key);
        return v;
    }
    static final class Check {
        long uid,recognized; int pos; boolean present;
    }
    Check check(String folder,long epoch){
        Check k=new Check();
        try(Cursor c=db().rawQuery("SELECT uid,pos,recognized FROM checkpoint WHERE folder=? AND epoch=?",
                new String[]{folder,""+epoch})){
            if(c.moveToFirst()){k.present=true;k.uid=c.getLong(0);k.pos=c.getInt(1);k.recognized=c.getLong(2);}
        }
        return k;
    }
    boolean populated(String label){
        return DatabaseUtils.longForQuery(db(),"SELECT EXISTS(SELECT 1 FROM populated_label WHERE name=?)",
            new String[]{label})!=0;
    }
    void rememberLabel(String label){
        db().execSQL("INSERT OR IGNORE INTO populated_label VALUES(?)",new Object[]{label});
    }
    void page(String folder,long epoch,long uid,int pos,long count,List<Match.Stamp> rows){
        page(folder,epoch,uid,pos,count,rows,folder.endsWith("/Trash")||folder.endsWith("/Spam")||folder.equals("Trash")||folder.equals("Spam"));
    }
    void page(String folder,long epoch,long uid,int pos,long count,List<Match.Stamp> rows,boolean outside){
        SQLiteDatabase d=db();
        d.beginTransaction();
        try {
            for(Match.Stamp s:rows){
                observe(s,outside);
                if(s.kind.equals("?"))observe(new Match.Stamp("CALLLOG",s.ms,s.key),outside);
            }
            d.execSQL("INSERT OR REPLACE INTO checkpoint VALUES(?,?,?,?,?)",new Object[]{folder,epoch,uid,pos,count});
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    private void storeLegacy(Match.Stamp s){
        if(!s.legacy.isEmpty())db().execSQL("INSERT OR IGNORE INTO legacy VALUES(?)",new Object[]{s.legacy});
    }
    boolean legacyMatch(Match.Stamp s){
        return !s.legacy.isEmpty() && DatabaseUtils.longForQuery(db(),
            "SELECT EXISTS(SELECT 1 FROM legacy WHERE digest=?)",new String[]{s.legacy})!=0;
    }
    boolean collectNames=true;
    String lookupName(String hash){
        try(Cursor c=db().rawQuery("SELECT label FROM display_name WHERE digest=? AND consistent=1",new String[]{hash})){
            return c.moveToFirst()?fields.get("label",c.getString(0)):"";
        }
    }
    // Require two distinct SMS timestamps. Any conflicting name disables this hint permanently.
    void observeName(NameBook.Hint hint,long when){
        if(!collectNames||hint==null)return;
        try(Cursor c=db().rawQuery("SELECT label,first_ms,consistent FROM display_name WHERE digest=?",new String[]{hint.hash})){
            if(!c.moveToFirst()){
                db().execSQL("INSERT OR IGNORE INTO display_name VALUES (?,?,?,0)",
                    new Object[]{hint.hash,fields.put("label",hint.name),when});return;
            }
            if(c.getInt(2)<0)return;
            String old=fields.get("label",c.getString(0));
            int state=old.equalsIgnoreCase(hint.name)?(c.getLong(1)!=when?1:c.getInt(2)):-1;
            if(state!=c.getInt(2))db().execSQL("UPDATE display_name SET consistent=? WHERE digest=?",new Object[]{state,hint.hash});
        }
    }
    private void observe(Match.Stamp s,boolean outside){
        if(!outside)observeName(s.hint,s.ms);
        storeLegacy(s);
        db().execSQL("INSERT OR IGNORE INTO seen VALUES(?,?,?,?,'remote')",new Object[]{s.slot,s.kind,s.ms,s.key});
        // A folder change can hide a copy, but cannot settle a collision or a write in flight.
        if(!s.key.isEmpty()){
            db().execSQL("UPDATE seen SET state='conflict' WHERE slot=? AND token<>'' "+
                "AND (token<>? OR kind<>? OR ms<>?) AND state NOT IN ('pending','conflict')",
                new Object[]{s.slot,s.key,s.kind,s.ms});
        }
        if(outside){
            // Existence in Spam/Trash blocks a second write but is not live coverage.
            db().execSQL("UPDATE seen SET state='outside' WHERE slot=? AND state NOT IN ('pending','conflict')",new Object[]{s.slot});
        }else if(!s.key.isEmpty()){
            confirm(s);
            db().execSQL("UPDATE seen SET state='remote' WHERE slot=? AND token=? AND kind=? AND ms=? AND state IN ('outside','missing')",
                    new Object[]{s.slot,s.key,s.kind,s.ms});
        }
    }
    boolean has(long slot){
        return DatabaseUtils.longForQuery(db(),"SELECT EXISTS(SELECT 1 FROM seen WHERE slot=?)",new String[]{""+slot})!=0;
    }
    String existing(String kind,long ms){
        try(Cursor c=db().rawQuery("SELECT kind,ms,state FROM seen WHERE slot=?",
                new String[]{""+Match.slot(kind.equals("CALLLOG"),ms)})){
            if(!c.moveToFirst())return null;
            String issue=issue(c.getString(2));if(issue!=null)return issue;
            return kind.equals(c.getString(0)) && ms==c.getLong(1)?"matched":"Overlapping timestamp";
        }
    }
    static String issue(String state){
        if("pending".equals(state))return "Unconfirmed upload";
        if("outside".equals(state))return "In Spam or Trash";
        if("missing".equals(state))return "No current Gmail receipt";
        if("conflict".equals(state))return "Conflicting Gmail records";
        return "remote".equals(state)||"verified".equals(state)?null:"Unknown backup state";
    }
    // Only the writer that just inserted a unique reservation may roll it back,
    // after an explicit tagged refusal. The associated legacy guard was absent
    // on entry to reserve(), which also holds the sole writer lock.
    void refused(Match.Stamp s){
        SQLiteDatabase d=db(); d.beginTransaction();
        try{
            if(d.delete("seen","slot=? AND token=? AND state='pending'",new String[]{""+s.slot,s.key})!=1)
                throw new IllegalStateException("Reservation changed");
            if(!s.legacy.isEmpty())d.delete("legacy","digest=?",new String[]{s.legacy});
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    boolean approved(Match.Stamp stamp,String meta){
        if(!approved(stamp))return false;
        try(Cursor row=db().rawQuery("SELECT digest FROM plan_meta WHERE slot=?",new String[]{""+stamp.slot})){
            // Pre-3.8 plans have only the original identity and are still resumable.
            return !row.moveToFirst()||row.getString(0).equals(meta);
        }
    }
    void clearPlan(){db().delete("plan_meta",null,null);db().delete("plan",null,null); db().delete("review",null,null);}
    boolean propose(Match.Stamp s){
        return db().insertWithOnConflict("plan",null,vals(s),SQLiteDatabase.CONFLICT_IGNORE)!=-1;
    }
    boolean approved(Match.Stamp s){
        return DatabaseUtils.longForQuery(db(),"SELECT count(*) FROM plan WHERE slot=? AND token=? AND kind=? AND ms=?",new String[]{""+s.slot,s.key,s.kind,""+s.ms})==1;
    }
    long total(String table){return DatabaseUtils.queryNumEntries(db(),table);}
    long unknown(){return DatabaseUtils.queryNumEntries(db(),"seen","state='pending'");}
    void held(String kind,long ms,String why){
        db().execSQL("INSERT INTO review VALUES(?,?,?)",new Object[]{ms,kind,why});
    }
    String details(){
        StringBuilder b=new StringBuilder();
        try(Cursor c=db().rawQuery("SELECT kind,reason,count(*) FROM review GROUP BY 1,2",null)){
            while(c.moveToNext())b.append(c.getString(0)).append("  ·  ").append(c.getString(1)).append("  (").append(c.getLong(2)).append(")\n");
        }
        b.append("\nOldest 60 exceptions, UTC\n");
        try(Cursor c=db().rawQuery("SELECT kind,ms,reason FROM review ORDER BY ms LIMIT 60",null)){
            while(c.moveToNext())b.append(c.getString(0)).append("  ").append(Match.secondsAsDate(c.getLong(1))).append("\n").append(c.getString(2)).append("\n\n");
        }
        return b.toString();
    }
    // This reservation commits *before* the first APPEND byte. Never release an
    // uncertain reservation on timeout or process death, even after rescanning.
    boolean knownIdentity(Match.Stamp s){
        if(s.key==null||s.key.length()!=64)return false;
        return DatabaseUtils.longForQuery(db(),
                "SELECT EXISTS(SELECT 1 FROM seen WHERE token<>'' AND substr(token,1,16)=? AND token=?)",
                new String[]{s.key.substring(0,16),s.key})!=0;
    }
    boolean reserve(Match.Stamp s){
        if(db().inTransaction())throw new IllegalStateException("Uncommitted reservation");
        ContentValues v=vals(s);v.put("state","pending");
        SQLiteDatabase d=db();
        d.beginTransaction();
        try{
            if(legacyMatch(s)||knownIdentity(s)||d.insertWithOnConflict("seen",null,v,SQLiteDatabase.CONFLICT_IGNORE)==-1)return false;
            storeLegacy(s);
            d.setTransactionSuccessful();
            return true;
        }finally{d.endTransaction();}
    }
    // Batch readback is all-or-nothing. No queue checkpoint precedes this commit.
    void confirmBatch(List<Mailbox.Receipt> proofs)throws Match.Stop{
        SQLiteDatabase d=db();
        d.beginTransaction();
        try{
            ContentValues v=new ContentValues();v.put("state","verified");
            Set<String> labels=new HashSet<>();
            for(Mailbox.Receipt proof:proofs){
                Match.Stamp s=proof.stamp;
                labels.add("CALLLOG".equals(s.kind)?"Call log":"SMS");
                if(d.update("seen",v,"slot=? AND token=? AND state='pending' AND kind=? AND ms=?",
                    new String[]{""+s.slot,s.key,s.kind,""+s.ms})!=1)
                    throw new Match.Stop("Receipt changed during verification. Review Gmail coverage.");
            }
            for(String label:labels)rememberLabel(label);
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    void confirm(Match.Stamp s){
        db().execSQL("UPDATE seen SET state='verified' WHERE slot=? AND token=? AND state='pending' AND kind=? AND ms=?",
            new Object[]{s.slot,s.key,s.kind,s.ms});
    }
}
