// SMS Backup+ Private 3.17.1. Apache-2.0.
package sms.backup.plus.service;

import android.database.*;
import android.database.sqlite.SQLiteDatabase;
import java.util.*;
import static sms.backup.plus.service.Catalog.args;

/** Read the missing recipient headers of isolated group messages only. The published
 * coverage rows, message evidence, original speaker and attachment IDs are immutable. */
final class GroupRepair {
    static final int LIMIT=4*HistoryMail.BATCH;
    private final History h;
    private final SQLiteDatabase d;
    GroupRepair(History history){h=history;d=h.db;}
    static boolean split(Threads.ThreadRow row){return row.count==1&&row.key.startsWith("g?/");}
    static boolean relevant(Threads.Page page){
        for(Threads.ThreadRow row:page.rows)if(split(row))return true;
        return false;
    }
    private static boolean matches(Threads.Item item,ArchiveHeader header){
        return item!=null&&GroupRoster.applicable(header)&&item.detail.startsWith("Sent · Group")==header.detail.startsWith("Sent · Group")&&
            item.ms==header.ms&&item.key.equals(header.key)&&item.kind.equals(header.kind)&&item.address.equals(header.address);
    }
    void consider(Map<String,Threads.Item> pending,String key){
        if(!key.startsWith("g?/")||pending.size()>=LIMIT)return;
        String id=key.substring(3);
        if(pending.containsKey(id))return;
        try{LetterReader.validate(id);}catch(Match.Stop invalid){return;}
        Threads.Item item=h.item(id,"",0);
        if(item!=null&&!item.key.isEmpty()&&GroupRoster.eligible(item.kind,item.detail,item.address))pending.put(id,item);
    }
    Map<String,Threads.Item> candidates(Threads.Page page,String query,int year){
        h.check();
        Map<String,Threads.Item> cards=new LinkedHashMap<>();
        for(Threads.ThreadRow row:page.rows)if(split(row))consider(cards,row.key);
        if(cards.isEmpty())return cards;
        // Fetch a few more pages for the selected people. Always prioritize the visible rows.
        String term=Catalog.queryText(query);
        String filter=term.isEmpty()?"":" AND who IN (SELECT who FROM names WHERE terms IN "+h.fields.matching(d,"names","terms",term)+")";
        try(Cursor x=d.rawQuery("SELECT who FROM totals WHERE y=? AND n=1"+filter+" ORDER BY last DESC,who LIMIT 384",args(year))){
            while(cards.size()<LIMIT&&x.moveToNext())consider(cards,h.fields.get("who",x.getString(0)));
        }
        // A name search only finds replies from that speaker in an older index.
        // Check nearby one-message groups too, so replies from the other participants
        // can join them. Time is used solely to bound the header lookup.
        if(!term.isEmpty()&&cards.size()<LIMIT){
            long newest=0;
            for(Threads.Item row:cards.values())newest=Math.max(newest,row.ms);
            try(Cursor x=d.rawQuery("SELECT who FROM totals WHERE y=? AND n=1 AND last BETWEEN ? AND ? ORDER BY last DESC,who LIMIT 384",
                    args(year,newest-86400000L,newest+86400000L))){
                while(cards.size()<LIMIT&&x.moveToNext())consider(cards,h.fields.get("who",x.getString(0)));
            }
        }
        h.check();return cards;
    }
    // Only consume existing exact comparisons. A date, sender, or even the
    // same Android thread number alone cannot support a match.
    Map<String,GroupRoster> cached(Map<String,Threads.Item> requested,Set<String> own){
        Map<String,GroupRoster> out=new LinkedHashMap<>();
        if(requested.isEmpty()||h.c.number("phone")!=1)return out;
        NameBook names=new NameBook(h.c.ctx);
        long gen=h.c.number("active");
        for(Threads.Item item:requested.values()){
            if(!"MMS".equals(item.kind)||item.ms<=0||!item.key.matches("[0-9a-f]{64}"))continue;
            if(DatabaseUtils.longForQuery(d,"SELECT EXISTS(SELECT 1 FROM routes WHERE id=? AND state='exact')",args(item.id))==0)continue;
            try(Cursor r=h.c.db().rawQuery("SELECT addr,detail FROM source INDEXED BY by_time "+
                "WHERE g=? AND ms=? AND src=4 AND t='MMS' AND k=? AND base='eligible' LIMIT 2",
                args(gen,item.ms,item.key))){
                if(!r.moveToFirst()||r.getCount()!=1)continue;
                String direction=item.detail.startsWith("Received")?"Received":"Sent";
                if(!r.getString(1).startsWith(direction+" · Group"))continue;
                GroupRoster group=GroupRoster.compared(item,h.c.fields.get("addr",r.getString(0)),own,names);
                if(group!=null)out.put(item.id,group);
            }
        }
        h.check();
        return out;
    }
    Map<String,GroupRoster> verify(Map<String,Threads.Item> requested,Map<String,byte[]> replies,Set<String> self)throws Match.Stop{
        Map<String,GroupRoster> good=new LinkedHashMap<>();
        for(Map.Entry<String,byte[]> e:replies.entrySet()){
            if(!requested.containsKey(e.getKey()))throw new Match.Stop("Group headers changed.");
            ArchiveHeader header;
            try{header=ArchiveHeader.parse(e.getValue());}catch(Match.Stop invalid){continue;}
            if(!matches(requested.get(e.getKey()),header))continue;
            GroupRoster group=GroupRoster.forBrowse(e.getValue(),header,self);
            if(group!=null)good.put(e.getKey(),group);
        }
        return good;
    }
    private void addTerms(Set<String> terms,String token){
        try(Cursor r=d.rawQuery("SELECT terms FROM names WHERE who=?",args(token))){
            if(r.moveToFirst())terms.add(h.fields.get("terms",r.getString(0)));
        }
    }
    int apply(Map<String,GroupRoster> groups,Mailbox.Guard guard)throws Match.Stop{
        if(groups.isEmpty())return 0;
        return apply(groups,guard,()->{});
    }
    int apply(Map<String,GroupRoster> groups,Mailbox.Guard guard,Runnable checkpoint)throws Match.Stop{
        int moved=0;
        Map<String,String> targets=new HashMap<>();
        guard.check();h.check();
        d.beginTransactionNonExclusive();
        try{
            h.check();
            if(!h.published())throw new Match.Stop("Open the updated conversation list.");
            h.syncCodes();
            Map<String,GroupRoster> newNames=new LinkedHashMap<>();
            Map<String,Set<String>> aliases=new HashMap<>();
            for(Map.Entry<String,GroupRoster> pair:groups.entrySet()){
                String id=pair.getKey(),old;
                try(Cursor r=d.rawQuery("SELECT who FROM routes WHERE id=? AND dir IN (1,2) AND t IN ('MMS','RCS')",args(id))){
                    if(!r.moveToFirst())continue;
                    old=r.getString(0);
                }
                if(!("g?/"+id).equals(h.fields.get("who",old)))continue;
                if(DatabaseUtils.longForQuery(d,"SELECT count(*) FROM routes WHERE who=?",args(old))!=1)continue;
                GroupRoster roster=pair.getValue();
                String target=targets.computeIfAbsent(roster.key,k->{
                    String code=h.code(k);return code.equals("!absent!")?h.fields.put("who",k):code;
                });
                Set<String> terms=aliases.computeIfAbsent(target,k->new LinkedHashSet<>());
                // Read the existing terms of a shared group just once per batch.
                if(!newNames.containsKey(target))addTerms(terms,target);
                addTerms(terms,old);
                d.execSQL("UPDATE routes SET who=?,original=? WHERE id=? AND who=?",new Object[]{target,target,id,old});
                d.delete("names","who=?",args(old));d.delete("totals","who=?",args(old));
                d.execSQL("INSERT OR REPLACE INTO rosters317 VALUES(?,?)",new Object[]{id,h.fields.put("roster/"+id,roster.pack())});
                newNames.putIfAbsent(target,roster);moved++;
            }
            for(Map.Entry<String,GroupRoster> e:newNames.entrySet()){
                String token=e.getKey();GroupRoster group=e.getValue();
                String terms=String.join(" ",aliases.get(token));
                String title=Catalog.queryText(group.title);
                if(!terms.contains(group.address))terms=group.address+" "+terms;
                if(!terms.contains(title))terms=title+" "+terms;
                if(terms.length()>8192)terms=terms.substring(0,8192);
                d.execSQL("INSERT OR REPLACE INTO names VALUES(?,?,?,?)",new Object[]{token,h.fields.put("title",group.title),
                        h.fields.put("addr",group.address),h.fields.put("terms",terms)});
                d.delete("totals","who=?",args(token));
                d.execSQL("INSERT INTO totals SELECT who,y,count(*),min(ms),max(ms) FROM routes WHERE who=? GROUP BY who,y",new Object[]{token});
                d.execSQL("INSERT INTO totals SELECT who,0,sum(n),min(first),max(last) FROM totals WHERE who=? GROUP BY who",new Object[]{token});
            }
            checkpoint.run();
            if(moved>0){h.advanceCodes();h.markOwner();}
            h.check();guard.check();d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        if(moved>0)h.merged(targets,groups.keySet());
        return moved;
    }
}
