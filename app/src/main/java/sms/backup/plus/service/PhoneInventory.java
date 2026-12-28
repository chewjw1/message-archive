// SMS Backup+ Private 3.9. Apache-2.0.
package sms.backup.plus.service;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.os.Looper;
import android.os.SystemClock;
import java.io.File;
import java.util.*;
import sms.backup.plus.mail.DataType;
import sms.backup.plus.preferences.Preferences;

/**
 * Read the full visible SMS and MMS history, independently of upload dates,
 * writer reservations and the approved plan. Provider rows are never merged.
 * The sink sees metadata only, never content, filenames or exception text.
 */
final class PhoneInventory {
    private PhoneInventory(){}
    interface Sink {
        void check() throws Match.Stop;
        void progress(String text) throws Match.Stop;
        void item(String kind,long ms,String key,String address,String title,String detail,String state) throws Match.Stop;
    }
    private static void permission(Context ctx){
        if(ctx.checkSelfPermission(Manifest.permission.READ_SMS)!=PackageManager.PERMISSION_GRANTED)
            throw new SecurityException("Phone comparison requires SMS access.");
    }
    private static void validate(Context ctx,MessageFilter filter,Sink sink)throws Match.Stop{
        sink.check();
        permission(ctx);
        if(!filter.revision.equals(MessageFilter.revision(ctx)))
            throw new Match.Stop("Message filters changed. Refresh coverage to compare again.");
    }
    // MMS identities include the displayed participants. Use the same names as
    // the uploader, without instantiating the writer, creating a new database,
    // upgrading any tables or invoking the default destructive corruption handler.
    private static SQLiteDatabase openHints(Context ctx,String email,NameBook names){
        if(!names.history)return null;
        File file=ctx.getDatabasePath("archive-"+Match.sha(email)+".db");
        if(!file.isFile())return null;
        return SQLiteDatabase.openDatabase(file.getAbsolutePath(),null,SQLiteDatabase.OPEN_READONLY,db->{});
    }
    private static String hint(SQLiteDatabase db,String digest){
        try(Cursor c=db.rawQuery("SELECT label FROM display_name WHERE digest=? AND consistent=1",
            new String[]{digest})){
            return c.moveToFirst()&&!c.isNull(0)?c.getString(0):"";
        }
    }
    static void scan(Context ctx,String email,Sink sink)throws Exception{
        permission(ctx);
        if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("Phone comparison requires a worker.");
        sink.check();
        long until=System.currentTimeMillis();
        MessageFilter filter=new MessageFilter(ctx);
        // The original converter normally persists a threading seed on first use.
        // It is not part of the identity. Keep that initialization in memory.
        Device phone=new Device(ctx,email,new Preferences(ctx){
            @Override public void setReferenceUid(String value){}
        });
        try(SQLiteDatabase hints=openHints(ctx,email,phone.names)){
            if(hints!=null&&hints.getVersion()>=3){
                SealedFields fields=new SealedFields(ctx,email,"index");
                phone.names.inventoryHint=digest->fields.get("label",hint(hints,digest));
            }
            for(DataType t:new DataType[]{DataType.SMS,DataType.MMS}){
                validate(ctx,filter,sink);
                sink.progress("Reading phone "+t.name()+"…");
                try(Cursor c=phone.rows(t,Match.FIRST,until)){
                    int date=c.getColumnIndexOrThrow("date"),total=c.getCount(),done=0;
                    long last=SystemClock.elapsedRealtime();
                    while(c.moveToNext()){
                        sink.check();
                        long ms=c.isNull(date)?-1:Match.millis(c.getLong(date));
                        inspect(ctx,phone,filter,sink,c,t,ms);
                        done++;
                        long now=SystemClock.elapsedRealtime();
                        if((done&255)==0||now-last>=1500||done==total){
                            validate(ctx,filter,sink);
                            if(now-last>=1500||done==total){
                                sink.progress(String.format(Locale.US,"Phone %s  ·  %,d of %,d",t.name(),done,total));
                                last=now;
                            }
                        }
                    }
                    if(done!=total)throw new Match.Stop("Phone history changed during comparison. Refresh coverage.");
                }
            }
            validate(ctx,filter,sink);
        }
    }
    private static String peers(MessageFilter.Row row,ChatMeta chat,NameBook names){
        Set<String> people=new LinkedHashSet<>();
        for(String value:row.peers){
            String n=NameBook.number(value);
            if(!n.isEmpty())people.add(n);
        }
        if(chat.chat==ChatMeta.Chat.GROUP)for(String value:row.audience){
            String n=NameBook.number(value);
            if(!n.isEmpty()&&!names.self.contains(n))people.add(n);
        }
        return String.join(", ",people);
    }
    private static void inspect(Context ctx,Device phone,MessageFilter filter,Sink sink,
                                Cursor c,DataType t,long ms)throws Match.Stop{
        String key="",address="",title="",detail="",state="held",issue="";
        if(ms<0)issue="Unavailable date";
        else try{
            String box=Device.str(c,t==DataType.SMS?"type":"msg_box");
            if(!"1".equals(box)&&!"2".equals(box))throw new IllegalStateException();
            detail="2".equals(box)?"Sent":"Received";
            if(t==DataType.SMS)address=NameBook.number(Device.str(c,"address"));
            MessageFilter.Row row=MessageFilter.read(phone.resolver,c,t,ms);
            ChatMeta chat=phone.describe(c,row);
            address=peers(row,chat,phone.names);
            title=chat.title;
            detail+=" · "+chat.chat.title+" · "+chat.tag.format.title+(row.media?" · Media":"");
            FilterRules.Reason filtered=filter.classify(phone.resolver,row);
            if(filtered!=null){
                state="filtered";issue=filtered.label;
            }else{
                // Same deterministic MIME and v3 key as a backfill, with no
                // staging file. Stream the bytes into Device.Sink and discard.
                Device.Prepared prepared=phone.prepare(c,t,ms,chat,false);
                if(prepared==null)issue="Content or address unavailable";
                else{
                    filter.notices.retained(row);
                    key=prepared.stamp.key;
                    state="eligible";
                }
            }
        }catch(SecurityException e){
            permission(ctx);
            issue="Restricted record";
        }catch(SQLiteException e){
            throw e;
        }catch(Device.Large e){
            issue="Over the 24 MiB limit";
        }catch(Exception e){
            issue="Unreadable record";
        }
        if(!issue.isEmpty())detail=detail.isEmpty()?issue:detail+" · "+issue;
        // A failed, interrupted or full sink must abort the snapshot, not be
        // treated as a held provider record.
        sink.item(t.name(),ms,key,address,title,detail,state);
    }
}
