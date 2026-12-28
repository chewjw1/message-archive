// SMS Backup+ Private 3.8, Apache-2.0.
package sms.backup.plus.service;
import android.database.*;
import android.database.sqlite.*;
import com.sun.mail.iap.*;
import com.sun.mail.imap.protocol.*;
import java.util.*;
import java.io.*;
import java.security.MessageDigest;
import sms.backup.plus.mail.DataType;

/** Read-only remote reconciliation. Never remove a duplicate guard on a search miss. */
final class Coverage {
    static final int PAGE=12;
    static final class Record {
        final Match.Stamp stamp;
        final String state,last;
        final long when;
        Record(Cursor c){
            stamp=new Match.Stamp(c.getString(0),c.getLong(1),c.getString(2));
            state=c.getString(3);when=c.getLong(4);last=c.getString(5);
        }
        boolean keyed(){return stamp.key!=null&&stamp.key.matches("[a-fA-F0-9]{64}");}
        String label(){
            String issue=Index.issue(state);
            if(issue!=null)return issue;
            if(!keyed())return "Time only";
            return "verified".equals(state)?"Saved in Gmail":"Found in Gmail";
        }
    }
    enum Outcome {
        UNCONFIRMED("No match yet • previous status kept"),
        BODY("Content matches phone"), HEADER("Gmail header matches"), WEAK("Time only • content unverified"),
        ABSENT("Not found in Gmail • skipped"), OUTSIDE("In Spam or Trash • skipped"),
        DIFFERENT("Content differs • skipped"), MULTIPLE("Conflicting records • skipped");
        final String text; Outcome(String s){text=s;}
    }
    static List<Record> list(Index index,int mode,long low,long high,int page){
        String condition=mode==0?"s.state IN ('pending','outside','conflict','missing')":
            mode==1?"s.token<>''":"s.slot BETWEEN ? AND ? AND s.ms BETWEEN ? AND ?";
        String[] args=mode==2?new String[]{""+Match.slot(false,low),""+Match.slot(true,high),""+low,""+high}:new String[0];
        ArrayList<Record> records=new ArrayList<>();
        try(Cursor c=index.db().rawQuery("SELECT s.kind,s.ms,s.token,s.state,i.checked,i.outcome "+
            "FROM seen s LEFT JOIN inspection i ON s.slot=i.slot WHERE "+condition+" ORDER BY s.slot DESC LIMIT "+(PAGE+1)+" OFFSET "+(PAGE*page),args)){
            while(c.moveToNext())records.add(new Record(c));
        }
        return records;
    }
    static String localHash(Device d,Match.Stamp stamp)throws Exception{
        DataType t=DataType.valueOf(stamp.kind);
        try(Cursor c=d.rows(t,stamp.ms,stamp.ms)){
            String hash=null;
            while(c.moveToNext()){
                if(Match.millis(c.getLong(c.getColumnIndexOrThrow("date")))!=stamp.ms)continue;
                Device.Prepared item=d.prepare(c,t,stamp.ms);
                if(item==null||!stamp.key.equals(item.stamp.key))continue;
                if(hash!=null)throw new Match.Stop("Multiple identical phone records. No changes made.");
                hash=item.hash;
            }
            if(hash==null)throw new Match.Stop("No matching phone content. Check phone access and the original record.");
            return hash;
        }
    }
    static void record(Index idx,Record r,Outcome result,long now)throws Match.Stop{
        String state=r.state;
        switch(result){
            case BODY:case HEADER:
                if(!r.keyed())throw new Match.Stop("Missing identity. No changes made.");
                if(!"conflict".equals(state)||result==Outcome.BODY)state="verified";
                break;
            case OUTSIDE:if(!state.equals("pending")&&!state.equals("conflict"))state="outside";break;
            case ABSENT:if(!state.equals("pending")&&!state.equals("conflict"))state="missing";break;
            case MULTIPLE:case DIFFERENT:if(!state.equals("pending"))state="conflict";break;
            case UNCONFIRMED:case WEAK:break;
        }
        SQLiteDatabase db=idx.db();db.beginTransaction();
        try{
            Match.Stamp s=r.stamp;
            String[] args={""+s.slot,s.kind,""+s.ms,s.key,r.state};
            if(DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM seen WHERE slot=? AND kind=? AND ms=? AND token=? AND state=?",args)!=1)
                throw new Match.Stop("Backup changed. Reload this list.");
            db.execSQL("UPDATE seen SET state=? WHERE slot=?",new Object[]{state,s.slot});
            db.execSQL("INSERT OR REPLACE INTO inspection VALUES(?,?,?)",new Object[]{s.slot,now,result.text});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    private static Match.Stop incomplete(){return new Match.Stop("Gmail returned an incomplete result. No changes made.");}
    static List<Long> search(Response[] replies)throws Exception{
        List<Long> ids=new ArrayList<>();boolean found=false;
        for(Response r:replies){
            if(!(r instanceof IMAPResponse)||!((IMAPResponse)r).keyEquals("SEARCH"))continue;
            if(found)throw incomplete();
            found=true;
            String line=r.toString().trim();
            if(line.length()>400)throw incomplete();
            if(!line.matches("(?i)\\* SEARCH( [0-9]+)*"))throw incomplete();
            String[] fields=line.split(" ");
            if(fields.length>34)throw new Match.Stop("Too many items at this time. Check the conversation in Gmail.");
            for(int i=2;i<fields.length;i++){
                long uid=Long.parseLong(fields[i]);
                if(uid<=0||uid>0xffffffffL||ids.contains(uid))throw incomplete();
                ids.add(uid);
            }
        }
        if(!found)throw incomplete();
        return ids;
    }
    static FetchResponse one(Response[] replies,long uid)throws Exception{
        FetchResponse row=null;
        for(Response r:replies)if(r instanceof FetchResponse){
            FetchResponse f=(FetchResponse)r;
            UID u=f.getItem(UID.class);
            if(row!=null||u==null||u.uid!=uid)throw incomplete();
            row=f;
        }
        if(row==null)throw incomplete();
        return row;
    }
    static Outcome check(Mailbox m,Record rec,String localHash)throws Exception{
        Match.Stamp s=rec.stamp;
        if(s.ms!=Match.millis(s.ms))throw incomplete();
        // Only validated numeric epochs or hex keys can enter a protocol command.
        String needle=rec.keyed()?"X-SMSSYNC-KEY \""+s.key+"\"":"X-SMSSYNC-DATE \""+(s.ms/1000)+"\"";
        java.time.LocalDate day=java.time.Instant.ofEpochMilli(s.ms).atZone(java.time.ZoneOffset.UTC).toLocalDate();
        java.time.format.DateTimeFormatter fmt=java.time.format.DateTimeFormatter.ofPattern("dd-MMM-yyyy",Locale.US);
        String dates=" SINCE "+fmt.format(day.minusDays(2))+" BEFORE "+fmt.format(day.plusDays(3));
        m.checkStep("Finding Gmail folders");
        String[] folders=m.coverageFolders();
        boolean outside=false,different=false;
        int hits=0;long candidate=0,epoch=0;
        for(int i=0;i<folders.length;i++){
            String folder=new String[]{"All Mail","Spam","Trash"}[i];
            m.checkStep("Opening "+folder);
            m.select(folders[i]);
            if(i==0)epoch=m.epoch();
            m.checkStep("Searching "+folder);
            for(long uid:search(m.request("UID SEARCH HEADER "+needle+dates))){
                m.checkStep("Reading headers in "+folder);
                Match.Stamp got=Mailbox.read(one(m.request("UID FETCH "+uid+" ("+Mailbox.FIELDS+")"),uid));
                if(got==null||got.ms!=s.ms||!got.kind.equals(s.kind)||rec.keyed()&&!s.key.equals(got.key)){
                    if(rec.keyed())different=true;
                    continue;
                }
                if(i>0)outside=true;
                else{hits++;candidate=uid;}
            }
        }
        if(different||hits>1||outside&&hits>0)return Outcome.MULTIPLE;
        if(outside)return Outcome.OUTSIDE;
        if(hits==0)return Outcome.ABSENT;
        if(!rec.keyed())return Outcome.WEAK;
        if(localHash==null)return Outcome.HEADER;
        m.checkStep("Opening All Mail");
        m.select(folders[0]);
        if(m.epoch()!=epoch)throw incomplete();
        MessageDigest digest=Match.digest();
        final int chunk=256*1024;
        int offset=0;
        while(offset<=Device.MAX){
            m.checkStep("Comparing "+(offset/1024)+" KB");
            FetchResponse block=one(m.request("UID FETCH "+candidate+" (UID BODY.PEEK[TEXT]<"+offset+"."+chunk+">)"),candidate);
            BODY part=block.getItem(BODY.class);
            if(part==null||part.getByteArray()==null||part.getOrigin()!=offset)throw incomplete();
            int length=part.getByteArray().getCount();
            if(length>chunk||length>Device.MAX-offset)throw incomplete();
            digest.update(part.getByteArray().getBytes(),part.getByteArray().getStart(),length);
            offset+=length;
            if(length<chunk)break;
        }
        if(offset==0)throw incomplete();
        return localHash.equals(Match.hex(digest.digest()))?Outcome.BODY:Outcome.DIFFERENT;
    }
}
