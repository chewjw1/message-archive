// SMS Backup+ Private 3.18. Apache-2.0.
package sms.backup.plus.service;

import android.os.*;
import java.util.*;

/** Only an explicit search can hand the phrase to the Gmail reader.
 * Keep it out of persisted state, task intents, logs and recent searches. */
final class BrowseSearch {
    final String text;
    final boolean local;
    private final String id=UUID.randomUUID().toString(),session;
    private final int year;
    private final long expires=SystemClock.elapsedRealtime()+30000;
    private static BrowseSearch pending;
    private BrowseSearch(String phrase,boolean local,String session,int year){
        text=phrase;this.local=local;this.session=session;this.year=year;
    }
    static synchronized String give(String value,boolean local,String session,int year){
        BrowseSearch next=new BrowseSearch(value,local,session,year);
        pending=next;
        String ticket=next.id;
        new Handler(Looper.getMainLooper()).postDelayed(()->discard(ticket),30000);
        return ticket;
    }
    private static synchronized void discard(String id){
        if(pending!=null&&pending.id.equals(id))pending=null;
    }
    static synchronized BrowseSearch take(String id,String session,int year){
        BrowseSearch q=pending;
        if(q==null||!q.id.equals(id))return null;
        pending=null;
        return !session.isEmpty()&&session.equals(q.session)&&year==q.year&&
            SystemClock.elapsedRealtime()<q.expires?q:null;
    }
    static final class Hit {
        final Threads.Item item;
        final String snippet;
        Hit(Threads.Item item,String snippet){this.item=item;this.snippet=snippet;}
    }
    static List<Hit> saved(History db,SavedText texts,String text,int year,Mailbox.Guard guard)throws Exception{
        List<Hit> out=new ArrayList<>();
        if(text.length()<2||!texts.enabled())return out;
        for(String id:texts.find(text,"",year,guard,4)){
            guard.check();
            Threads.Item row=db.item(id,"",year);
            String value=texts.get(id);
            if(row!=null&&value!=null)out.add(new Hit(row,HistoryActivity.snippet(value,text)));
        }
        db.check();return out;
    }
}
