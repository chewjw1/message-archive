// SMS Backup+ Private 3.8, Apache-2.0.
package sms.backup.plus.service;
import android.database.*;
import android.database.sqlite.*;
import java.util.*;
import sms.backup.plus.mail.DataType;

/** The writer runs only for a preview. No network or content provider calls inside
 * a database transaction. Re-read the phone and rules on resume. A fingerprint
 * cache may save a media pass, but never grants permission or confirms delivery. */
final class PreviewBatch {
    static final int SIZE=256;
    static final long MAX_AGE=24L*3600000;
    static final class Hit {
        final String state,key,kind; final long ms;
        Hit(Cursor c){kind=c.getString(1);ms=c.getLong(2);key=c.getString(3);state=c.getString(4);}
        String reason(String type,long time){
            String why=Index.issue(state);if(why!=null)return why;
            return kind.equals(type)&&ms==time?null:"Overlapping timestamp";
        }
    }
    static final class Candidate {
        final Match.Stamp stamp;
        final String metadata,hash;
        final long bytes;
        Candidate(Match.Stamp s,String meta,String fingerprint,long size){
            stamp=s; metadata=meta;hash=fingerprint;bytes=size;
        }
    }
    static void begin(Index idx,String scope){
        SQLiteDatabase db=idx.db();
        db.beginTransaction();
        try{
            long now=System.currentTimeMillis();
            if(DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM draft WHERE scope=? AND started BETWEEN ? AND ?",
                    new String[]{scope,""+(now-MAX_AGE),""+now})==0){
                db.delete("preview_cache",null,null);db.delete("draft",null,null);
                db.execSQL("INSERT INTO draft VALUES(?,?)",new Object[]{scope,now});
            }
            idx.clearPlan();
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    static void finish(Index idx){
        SQLiteDatabase db=idx.db();db.beginTransaction();
        try{db.delete("draft",null,null);db.delete("preview_cache",null,null);db.setTransactionSuccessful();}
        finally{db.endTransaction();}
    }
    final Index idx;
    final boolean plan,draft;
    final Map<Long,Hit> seen=new HashMap<>();
    final Set<Long> reserved=new HashSet<>();
    final ArrayList<Candidate> proposals=new ArrayList<>();
    final ArrayList<Object[]> held=new ArrayList<>();
    final Map<Long,Candidate> saved=new HashMap<>();
    PreviewBatch(Index i,boolean preview,boolean staged){
        idx=i;plan=preview;draft=staged;
    }
    void fill(Cursor c,int date,DataType type)throws Match.Stop{
        flush();
        seen.clear();reserved.clear();saved.clear();
        int pos=c.getPosition(),n=Math.min(SIZE,c.getCount()-pos);
        String[] slots=new String[n];
        for(int i=0;i<n;i++){
            if(i>0&&!c.moveToNext())throw new Match.Stop("Phone records changed during preview.");
            slots[i]=Long.toString(Match.slot(type==DataType.CALLLOG,Match.millis(c.getLong(date))));
        }
        if(!c.moveToPosition(pos))throw new Match.Stop("Cannot return to phone records. Preview again.");
        String where=" WHERE slot IN ("+String.join(",",Collections.nCopies(n,"?"))+")";
        SQLiteDatabase db=idx.db();
        try(Cursor r=db.rawQuery("SELECT slot,kind,ms,token,state FROM seen"+where,slots)){
            while(r.moveToNext())seen.put(r.getLong(0),new Hit(r));
        }
        if(plan)try(Cursor r=db.rawQuery("SELECT slot FROM plan"+where,slots)){
            while(r.moveToNext())reserved.add(r.getLong(0));
        }
        if(draft&&type==DataType.MMS)try(Cursor r=db.rawQuery("SELECT slot,rowhash,token,legacy,meta,bytes FROM preview_cache"+where,slots)){
            while(r.moveToNext()){
                long slot=r.getLong(0);
                saved.put(slot,new Candidate(new Match.Stamp("MMS",slot/2*1000,r.getString(2),r.getString(3)),r.getString(4),r.getString(1),r.getLong(5)));
            }
        }
    }
    static String fingerprint(MessageFilter.Row row,ChatMeta chat){
        StringBuilder b=new StringBuilder(chat.identity);
        for(sms.backup.plus.mail.MmsSnapshot.Part p:row.mms.parts)
            b.append(Arrays.asList(p.id,p.type,p.filename,p.sequence,p.text));
        for(sms.backup.plus.mail.MmsSnapshot.Recipient r:row.mms.recipients)b.append(Arrays.asList(r.role,r.address));
        return Match.sha(b.toString());
    }
    Candidate cached(long slot,String hash){
        Candidate a=saved.get(slot);
        return !hash.isEmpty()&&a!=null&&a.hash.equals(hash)?a:null;
    }
    boolean propose(Candidate candidate){
        if(!reserved.add(candidate.stamp.slot))return false;
        proposals.add(candidate);return true;
    }
    void hold(String kind,long ms,String why){held.add(new Object[]{ms,kind,why});}
    void flush(){
        if(held.isEmpty()&&proposals.isEmpty())return;
        SQLiteDatabase db=idx.db();db.beginTransaction();
        try{
            for(Candidate a:proposals){
                Match.Stamp s=a.stamp;
                db.execSQL("INSERT INTO plan(slot,kind,ms,token) VALUES(?,?,?,?)",new Object[]{s.slot,s.kind,s.ms,s.key});
                if(!a.metadata.isEmpty())db.execSQL("INSERT INTO plan_meta VALUES(?,?)",new Object[]{s.slot,a.metadata});
                if(draft&&!a.hash.isEmpty())db.execSQL("INSERT OR REPLACE INTO preview_cache VALUES(?,?,?,?,?,?)",
                        new Object[]{s.slot,a.hash,s.key,s.legacy,a.metadata,a.bytes});
            }
            for(Object[] row:held)db.execSQL("INSERT INTO review VALUES(?,?,?)",row);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        proposals.clear();held.clear();
    }
}
