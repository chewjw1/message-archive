// SMS Backup+ Private 3.9. Apache-2.0.
package sms.backup.plus.service;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.time.ZoneId;
import java.util.*;
import static sms.backup.plus.service.InventoryWire.*;
import static sms.backup.plus.service.Catalog.args;

/** Each published generation is immutable. Checkpoints belong to the draft
 * alone. Only the publication transaction can replace the visible snapshot. */
final class InventoryScan {
    static final int STEP=384;
    final Catalog c;
    final SQLiteDatabase db;
    final InventoryJoin.Guard guard;
    final Mailbox.Progress progress;
    final long old;
    long gen;
    boolean carried;
    final NameBook names;
    final ZoneId zone=ZoneId.systemDefault();
    final String revision;
    final long changed;
    final long started=System.currentTimeMillis();
    InventoryScan(Catalog c,InventoryJoin.Guard guard,Mailbox.Progress progress){
        this.c=c;db=c.db();this.guard=guard;this.progress=progress;
        old=c.number("active");names=new NameBook(c.ctx);
        changed=c.changeStamp();revision=MessageFilter.revision(c.ctx);
    }
    static class Position {
        String name;
        long epoch,bound,last;
        int n,pos;
        boolean same(Folder f){return epoch==f.epoch&&f.name.equals(name);}
        boolean fits(Folder f){return same(f)&&f.count>=n&&f.next>=bound;}
    }
    Position position(long g,int folder){
        Position a=new Position();
        try(Cursor r=db.rawQuery("SELECT name,epoch,bound,n,pos,uid FROM folder WHERE g=? AND f=?",args(g,folder))){
            if(r.moveToFirst()){
                a.name=r.getString(0);a.epoch=r.getLong(1);a.bound=r.getLong(2);a.n=r.getInt(3);
                a.pos=r.getInt(4);a.last=r.getLong(5);
            }
        }
        return a;
    }
    private void init(Folder[] folders)throws Match.Stop{
        guard.check();
        gen=c.number("draft");
        if(gen>0){
            boolean fits=true;
            for(int f=0;f<3;f++)fits&=position(gen,f).fits(folders[f]);
            if(fits)return;
        }
        db.beginTransactionNonExclusive();
        try{
            c.discard(gen);
            gen=c.number("serial")+1;
            c.put("serial",gen);c.put("draft",gen);c.put("began",started);
            for(int f=0;f<3;f++){
                Folder b=folders[f];
                db.execSQL("INSERT INTO folder VALUES(?,?,?,?,?,?,0,0)",new Object[]{gen,f,b.name,b.epoch,b.next,b.count});
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    private Match.Stop changed() {
        // Sequence numbers may have shifted. Keep the last published catalog,
        // discard only this incomplete read so a fresh estimate is possible.
        db.beginTransactionNonExclusive();
        try{c.discard(gen);c.put("draft",0);db.setTransactionSuccessful();}
        finally{db.endTransaction();}
        return new Match.Stop("Gmail changed. Check the scan size again. Your last results are saved.");
    }
    private void select(InventoryWire w,Position a)throws Exception{
        guard.check();
        Folder now=w.select(a.name);
        if(!a.fits(now))throw changed();
        if(a.pos>0&&w.page(a.pos,a.pos,false).get(0).uid!=a.last)throw changed();
    }
    // UIDs increase within a mailbox generation. If the prior last UID is
    // still at the same sequence number, none of that prefix was expunged.
    // Require this for all folders before reusing any old folder, including
    // overlapping labels. A weekly ID sweep handles older snapshots as well.
    boolean prefixSafe(InventoryWire wire,Folder[] folders)throws Exception{
        long since=started-c.number("sweep");
        if(old<=0||since<0||since>=7L*86400000||position(old,0).n<STEP)return false;
        for(int i=0;i<3;i++){
            Position p=position(old,i);
            if(!p.fits(folders[i])||p.n!=p.pos)return false;
            if(p.n==0)continue;
            guard.check();
            if(!p.fits(wire.select(p.name))||wire.page(p.n,p.n,false).get(0).uid!=p.last)return false;
        }
        return true;
    }
    private void carry(Position prev,Position cur,int folder)throws Match.Stop{
        guard.check();
        db.beginTransactionNonExclusive();
        try{
            db.execSQL("INSERT OR REPLACE INTO source(g,id,src,t,ms,k,addr,title,detail,base) "+
                "SELECT ?,id,src,t,ms,k,addr,title,detail,base FROM source WHERE g=? AND src=?",
                new Object[]{gen,old,folder});
            db.execSQL("UPDATE folder SET pos=?,uid=? WHERE g=? AND f=?",new Object[]{prev.n,prev.last,gen,folder});
            guard.check();db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        cur.pos=prev.n;cur.last=prev.last;
    }
    void headers(InventoryWire w,Folder[] folders)throws Exception{
        init(folders);
        boolean fast=prefixSafe(w,folders);
        carried=c.number("carry")==gen;
        long n=0,done=0;
        for(int i=0;i<3;i++)n+=position(gen,i).n;
        for(int f=0;f<3;f++){
            Position prev=position(old,f),cur=position(gen,f);
            select(w,cur);
            if(fast&&cur.pos==0&&prev.pos>0&&cur.n>=prev.n&&cur.bound>=prev.bound){
                carried=true;c.put("carry",gen);
                progress.say("Loading saved results…");
                carry(prev,cur,f);
            }
            done+=cur.pos;
            boolean reuse=old!=0&&prev.same(folders[f])&&prev.bound<=cur.bound;
            while(cur.pos<cur.n){
                guard.check();
                progress.say(String.format(Locale.US,"Checking Gmail  ·  %,d of %,d\n%s",done,n,
                    reuse?"Looking for changes":"Reading headers only"));
                int last=Math.min(cur.n,cur.pos+STEP);
                List<Row> rows=w.page(cur.pos+1,last,!reuse);
                if(rows.size()!=last-cur.pos)throw changed();
                ArrayList<Integer> fresh=new ArrayList<>();
                List<String> known=new ArrayList<>();
                long uid=cur.last;
                for(Row row:rows){
                    if(row.uid<=uid||row.uid>=cur.bound)throw changed();
                    uid=row.uid;
                    if(reuse){
                        if(row.uid>=prev.bound)fresh.add(row.seq);
                        else known.add(row.id);
                    }
                }
                List<Row> data=reuse?(fresh.isEmpty()?Collections.emptyList():w.subset(fresh)):rows;
                if(reuse&&data.size()!=fresh.size())throw changed();
                List<Object[]> parsed=new ArrayList<>();
                for(int j=0;j<data.size();j++){
                    if((j&31)==0)guard.check();
                    Row row=data.get(j);
                    if(reuse){
                        if(row.seq!=fresh.get(j))throw changed();
                        Row before=rows.get(row.seq-cur.pos-1);
                        if(before.uid!=row.uid||!before.id.equals(row.id))throw changed();
                    }
                    if(row.headers==null)throw new Match.Stop("Missing Gmail headers. The page will be retried.");
                    ArchiveHeader h=ArchiveHeader.parse(row.headers);
                    if(h==null)continue;
                    String title=h.title;
                    if(!h.address.isEmpty()){
                        String label=names.label(h.address).text;
                        if(!label.isEmpty())title=label;
                    }
                    // Phone rows use base for eligibility. Gmail rows can carry an encrypted roster.
                    GroupRoster roster=GroupRoster.forBrowse(row.headers,h,names.self);
                    String members=roster==null?"":c.fields.put("roster/"+row.id,roster.pack());
                    parsed.add(new Object[]{gen,row.id,f,h.kind,Math.max(0,h.ms),h.key,c.fields.put("addr",h.address),c.fields.put("title",title),h.detail,members});
                }
                guard.check();
                db.beginTransactionNonExclusive();
                try{
                    if(!known.isEmpty()){
                        String ids=String.join(",",Collections.nCopies(known.size(),"?"));
                        db.execSQL("INSERT OR REPLACE INTO source(g,id,src,t,ms,k,addr,title,detail,base) SELECT "+
                            gen+",id,"+f+",t,ms,k,addr,title,detail,base FROM source WHERE g="+old+" AND id IN ("+ids+")",known.toArray());
                    }
                    for(Object[] row:parsed)db.execSQL("INSERT OR REPLACE INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(?,?,?,?,?,?,?,?,?,?)",row);
                    db.execSQL("UPDATE folder SET pos=?,uid=? WHERE g=? AND f=?",new Object[]{last,uid,gen,f});
                    guard.check();
                    db.setTransactionSuccessful();
                }finally{db.endTransaction();}
                cur.pos=last;cur.last=uid;done+=rows.size();
            }
        }
        // Verify all three boundaries after any possible expunge or label move.
        // Newly appended messages are beyond our snapshot's upper UID.
        for(int f=0;f<3;f++)select(w,position(gen,f));
        guard.check();
        if(old>0)db.execSQL("INSERT OR IGNORE INTO source(g,id,src,t,ms,k,addr,title,detail,base) "+
            "SELECT ?,id,3,t,ms,k,addr,title,detail,base FROM source WHERE g=? AND src<>4 AND id IS NOT NULL",new Object[]{gen,old});
    }
    final class Sink implements PhoneInventory.Sink {
        final List<Object[]> pending=new ArrayList<>();
        public void check()throws Match.Stop{guard.check();}
        public void progress(String text)throws Match.Stop{progress.say(text);}
        public void item(String kind,long ms,String key,String address,String title,String detail,String base)throws Match.Stop{
            pending.add(new Object[]{gen,kind,Math.max(0,ms),key,c.fields.put("addr",address),c.fields.put("title",title),detail,base});
            if(pending.size()>=256)flush();
        }
        void flush()throws Match.Stop{
            guard.check();
            db.beginTransactionNonExclusive();
            try{
                for(Object[] row:pending)db.execSQL("INSERT INTO source(g,src,t,ms,k,addr,title,detail,base) VALUES(?,4,?,?,?,?,?,?,?)",row);
                db.setTransactionSuccessful();pending.clear();
            }finally{db.endTransaction();}
        }
    }
    boolean phone(boolean allowed)throws Exception{
        guard.check();
        db.delete("source","g=? AND src=4",args(gen));
        if(!allowed)return false;
        Sink sink=new Sink();
        try{
            PhoneInventory.scan(c.ctx,c.email,sink);sink.flush();
            return true;
        }catch(SecurityException denied){
            db.delete("source","g=? AND src=4",args(gen));
            return false;
        }
    }
    void publish(boolean phone)throws Exception{
        guard.check();
        if(gen<=0||gen!=c.number("draft")||gen==old)throw new Match.Stop("The archive changed. Tap Refresh.");
        for(int i=0;i<3;i++){
            Position p=position(gen,i);
            if(p.epoch==0||p.pos!=p.n)throw new Match.Stop("Gmail check incomplete. Resume the scan.");
        }
        progress.say("Comparing the archive with this phone…");
        new InventoryJoin(c,gen,zone,guard).build(progress);
        guard.check();
        db.beginTransactionNonExclusive();
        try{
            for(String kind:new String[]{"SMS","MMS"}){
                try(Cursor r=db.rawQuery("SELECT min(ms),max(ms) FROM source WHERE g=? AND src=4 AND ms>0 AND t=?",args(gen,kind))){
                    r.moveToFirst();c.put("oldest"+kind,r.getLong(0));c.put("newest"+kind,r.getLong(1));
                }
            }
            c.put("zone",zone.getId());c.put("phone",phone?1:0);c.put("filter",revision);
            c.put("changed",changed);c.put("date",c.number("began"));
            if(!carried)c.put("sweep",started);
            c.put("active",gen);c.put("draft",0);
            guard.check();db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        // A power loss here may leave obsolete data, never a mixed snapshot.
        cleanup();
    }
    void cleanup(){
        for(String table:Catalog.TABLES)
            db.delete(table,"g<>? AND g<>?",args(c.number("active"),c.number("draft")));
    }
}
