// SMS Backup+ Private 3.8.2. Apache-2.0.
package sms.backup.plus.service;

import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.function.LongSupplier;

/**
 * Aggregate measurements for one attempt. Nothing is persisted or identifies
 * an account or message. Appends count bytes, only verified receipts count
 * toward the home screen rate. All elapsed time, including idle time, counts.
 */
final class TransferMeter {
    private static final long MINUTE=60000, WARMUP=15000;
    private static final String[] STAGES={"Preparing messages","Gmail upload","Gmail confirmation","Checking for changes"};
    private final long[] ms=new long[STAGES.length], runs=new long[STAGES.length];
    private final LongSupplier clock;
    private final long started;
    private int lanes=1;
    private String adjustment="";
    private long retryAt;
    private long verified,bytes,mediaBytes;
    private final ArrayDeque<Event> minute=new ArrayDeque<>();

    private static final class Event {
        final long time;
        long receipts,bytes,media;
        Event(long time){this.time=time;}
    }
    TransferMeter(){this(SystemClock::elapsedRealtime);}
    TransferMeter(LongSupplier clock){this.clock=clock;started=clock.getAsLong();}
    private void expire(long now){
        while(!minute.isEmpty()&&now-minute.peekFirst().time>=MINUTE){
            Event e=minute.removeFirst();
            verified-=e.receipts;bytes-=e.bytes;mediaBytes-=e.media;
        }
    }
    private Event event(){
        long now=clock.getAsLong();
        expire(now);
        if(minute.isEmpty()||minute.peekLast().time!=now)minute.addLast(new Event(now));
        return minute.peekLast();
    }
    private void record(int stage,long duration){
        ms[stage]+=Math.max(0,duration);
        runs[stage]++;
    }
    synchronized void prepared(long elapsedMs){record(0,elapsedMs);}
    synchronized void refresh(long elapsedMs){record(3,elapsedMs);}
    synchronized void appended(long elapsedMs,long size,boolean media){
        record(1,elapsedMs);
        Event e=event();
        long n=Math.max(0,size);
        bytes+=n;e.bytes+=n;
        if(media){mediaBytes+=n;e.media+=n;}
    }
    synchronized void verified(long elapsedMs,int count){
        if(count<=0)return;
        record(2,elapsedMs);
        Event e=event();
        verified+=count;e.receipts+=count;
    }
    synchronized void lanes(int active,boolean limited){
        lanes(active,limited?"Slowing down":"",0);
    }
    synchronized void lanes(int active,String reason,long deadline){
        lanes=Math.max(0,active);adjustment=reason;retryAt=deadline;
    }
    private String note(){
        if(adjustment.isEmpty()||retryAt==Long.MAX_VALUE||retryAt<=0)return adjustment;
        long seconds=Math.max(0,retryAt-clock.getAsLong()+999)/1000;
        if(seconds==0)return "Checking speed";
        String time=seconds>=120?((seconds+59)/60)+" min":seconds+"s";
        return adjustment+(adjustment.equals("Retrying")?" in ":" · ")+time;
    }
    private long window(){
        long now=clock.getAsLong();expire(now);
        return Math.min(MINUTE,Math.max(0,now-started));
    }
    private String pace(long duration){
        if(duration<WARMUP||duration<MINUTE&&verified==0)return "—";
        return String.format(Locale.US,"%,d",Math.round(verified*60000.0/duration));
    }
    synchronized String rate(){return pace(window());}
    private static String speed(long size,long duration){
        if(duration<WARMUP)return "—";
        double perSecond=size*1000.0/duration;
        if(perSecond<1024)return Math.round(perSecond)+" B/s";
        if(perSecond<1024*1024)return String.format(Locale.US,"%.1f KiB/s",perSecond/1024);
        return String.format(Locale.US,"%.2f MiB/s",perSecond/(1024*1024));
    }
    private static String mean(long total,long count){
        if(count==0)return "—";
        double average=(double)total/count;
        if(average<1)return "<1 ms";
        return average<1000?Math.round(average)+" ms":String.format(Locale.US,"%.2f s",average/1000);
    }
    synchronized Snapshot snapshot(){
        long duration=window();
        return new Snapshot(pace(duration),duration,speed(bytes,duration),speed(mediaBytes,duration),
            lanes,note(),ms,runs);
    }
    String details(){return snapshot().summary();}

    static final class Snapshot {
        final String rate,period,payload,media,connections,largest;
        final String[] averages=new String[STAGES.length];
        final float[] weights=new float[STAGES.length];
        final boolean limited;
        final int longest;
        Snapshot(String rate,long duration,String payload,String media,int lanes,String note,
                 long[] ms,long[] runs){
            this.rate=rate;this.payload=payload;this.media=media;this.limited=!note.isEmpty();
            period=duration>=MINUTE?"Last 60 seconds":duration<WARMUP?"Measuring the first 15 seconds":
                "Estimated from "+duration/1000+" seconds";
            connections=lanes+(lanes==1?" connection":" connections")+(limited?"  ·  "+note:"");
            int peak=-1;
            for(int i=0;i<ms.length;i++){
                averages[i]=mean(ms[i],runs[i]);
                if(ms[i]>0&&(peak<0||ms[i]>ms[peak]))peak=i;
            }
            longest=peak;
            largest=peak<0?"Collecting timings":"Longest stage  ·  "+STAGES[peak];
            if(peak>=0)for(int i=0;i<ms.length;i++)weights[i]=(float)ms[i]/ms[peak];
        }
        String stage(int i){return STAGES[i];}
        String summary(){
            StringBuilder text=new StringBuilder(period+"  ·  "+rate+" confirmed/min\n"+connections+
                "\nUpload speed  "+payload+"  ·  With media  "+media+"\n"+largest);
            for(int i=0;i<averages.length;i++)text.append("\n").append(stage(i)).append("  ").append(averages[i]);
            return text.toString();
        }
    }
}
