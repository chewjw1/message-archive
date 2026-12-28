// SMS Backup+ Private 3.13. Apache-2.0.
package sms.backup.plus.service;
import android.database.Cursor;
import java.time.*;
import java.util.*;
import static sms.backup.plus.service.Catalog.args;

/** Consecutive turns, not delivery receipts. Unknown direction resets a turn. */
final class PeopleStats {
    final TreeMap<Integer,Integer> years=new TreeMap<>(),months=new TreeMap<>();
    int total,sent,received,sms,mms,rcs,photos,videos,unknown,legacy,days,streak,peakCount,replies;
    long first,last,peak,replyMs;
    String title="",address="";
    List<String> linked;
    static PeopleStats load(History h,String who,ZoneId zone){
        PeopleStats s=new PeopleStats();
        try(Cursor x=h.db.rawQuery("SELECT title,addr FROM names WHERE who=?",args(h.code(who)))){
            if(!x.moveToFirst())throw new IllegalStateException();
            s.title=h.fields.get("title",x.getString(0));s.address=h.fields.get("addr",x.getString(1));
        }
        s.linked=h.linked(who);
        long previous=0,day=Long.MIN_VALUE;int lastDir=0,run=0,onDay=0;
        try(Cursor r=h.db.rawQuery("SELECT a.ms,a.dir,a.t,b.photos,b.videos,a.older FROM routes a LEFT JOIN parts b ON a.id=b.id WHERE a.who=? ORDER BY a.ms,a.r",args(h.code(who)))){
            while(r.moveToNext()){
                if((s.total++%2048)==0)h.check();
                long ms=r.getLong(0);int dir=r.getInt(1);
                if(dir==1)s.sent++;else if(dir==2)s.received++;
                String kind=r.getString(2);
                if(kind.equals("SMS"))s.sms++;else if(kind.equals("MMS"))s.mms++;else if(kind.equals("RCS"))s.rcs++;
                if((kind.equals("MMS")||kind.equals("RCS"))&&r.isNull(3))s.unknown++;
                s.photos+=r.getInt(3);s.videos+=r.getInt(4);s.legacy+=r.getInt(5);
                if(ms<=0)continue;
                if(s.first==0)s.first=ms;s.last=ms;
                if(lastDir!=0&&dir!=0&&lastDir!=dir&&ms>previous&&ms-previous<=86400000){
                    s.replies++;s.replyMs+=ms-previous;
                }
                previous=ms;lastDir=dir;
                LocalDate date=Instant.ofEpochMilli(ms).atZone(zone).toLocalDate();
                long next=date.toEpochDay();
                if(day!=next){run=day+1==next?run+1:1;day=next;onDay=0;s.days++;s.streak=Math.max(s.streak,run);}
                if(++onDay>s.peakCount){s.peak=ms;s.peakCount=onDay;}
                s.years.merge(date.getYear(),1,Integer::sum);
                s.months.merge(date.getYear()*100+date.getMonthValue(),1,Integer::sum);
            }
        }
        h.check();return s;
    }
    String replyTime(){
        if(replies==0)return "—";
        long min=replyMs/replies/60000;
        return min<1?"<1 min":min<60?min+" min":min/60+" h "+min%60+" min";
    }
}
