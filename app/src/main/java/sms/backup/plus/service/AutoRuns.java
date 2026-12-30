// SMS Backup+ Private 3.18. Apache-2.0.
package sms.backup.plus.service;
import android.content.SharedPreferences;
import java.text.DateFormat;
import java.util.*;

/** Bounded local history of scheduled attempts only. No account, addresses,
 * filters, message identifiers, message bodies or server response strings. */
final class AutoRuns {
    static final String KEY="auto.history.318";
    static final int LIMIT=12;
    enum Outcome {
        START("Running"),OK("Complete"),RETRY("Retry queued"),STOP("Interrupted"),
        MORE("Batch limit reached"),CHECK("Some items skipped"),FAIL("Failed"),
        WAIT("Skipped · busy"),PAUSE("Skipped · paused");
        final String label;
        Outcome(String label){this.label=label;}
    }
    final long from,start;
    final SharedPreferences prefs;
    private AutoRuns(SharedPreferences p,long from,long start){
        this.from=from;this.start=start;this.prefs=p;
    }
    static AutoRuns begin(SharedPreferences p,long from,long now){
        AutoRuns run=new AutoRuns(p,from,now);
        synchronized(ArchiveWorker.class){
            if(!run.current())return run;
            String[] old=p.getString(KEY,"").split("\n");
            StringBuilder rows=new StringBuilder(run.row(0,0,Outcome.START));
            for(int i=0;i<Math.min(LIMIT-1,old.length);i++){
                if(!old[i].isEmpty())rows.append('\n').append(old[i]);
            }
            // Commit before the job touches Gmail. A killed process leaves
            // an unfinished attempt, never a fabricated completion.
            p.edit().putString(KEY,rows.toString()).commit();
        }
        return run;
    }
    private boolean current(){return from>0&&prefs.getLong("auto",0)==from&&prefs.contains("sealed");}
    private String row(long end,int n,Outcome state){
        return start+","+end+","+Math.max(0,n)+","+state.name();
    }
    void end(long time,int count,Outcome outcome){
        synchronized(ArchiveWorker.class){
            if(!current())return;
            String old=prefs.getString(KEY,"");
            String first=row(0,0,Outcome.START);
            if(!old.equals(first)&&!old.startsWith(first+"\n"))return;
            prefs.edit().putString(KEY,row(Math.max(start,time),count,outcome)+old.substring(first.length())).commit();
        }
    }
    /** Validate once for all views. Only the first row can be running. */
    static final class Entry {
        final long start,end;
        final int count;
        final Outcome outcome;
        private Entry(String[] fields,boolean running){
            start=Long.parseLong(fields[0]);
            end=Long.parseLong(fields[1]);
            count=Integer.parseInt(fields[2]);
            Outcome state=Outcome.valueOf(fields[3]);
            if(start<=0||count<0||(state==Outcome.START?end!=0||count!=0:end<start))
                throw new IllegalArgumentException();
            outcome=state==Outcome.START&&!running?Outcome.STOP:state;
        }
        static Entry parse(String raw,boolean first){
            String[] fields=raw.split(",",-1);
            if(fields.length!=4)return null;
            try{return new Entry(fields,first&&ArchiveWorker.inProgress);}
            catch(IllegalArgumentException invalid){return null;}
        }
    }
    static Entry latest(SharedPreferences p){
        long since=p.getLong("auto",0);
        String[] rows=p.getString(KEY,"").split("\n");
        for(int i=0;i<rows.length;i++){
            Entry run=Entry.parse(rows[i],i==0);
            if(run!=null&&run.start>=since&&run.outcome!=Outcome.START)return run;
        }
        return null;
    }

    // Summarize observed attempts only. Android may delay or skip a job.
    static String recent(SharedPreferences p,long now){
        int attempts=0,complete=0,failed=0,retries=0,interrupted=0,review=0;
        long confirmed=0;
        String[] rows=p.getString(KEY,"").split("\n");
        for(int i=0;i<rows.length;i++){
            Entry run=Entry.parse(rows[i],i==0);
            if(run==null||run.start<=now-8*3600000L||run.start>now||run.end>now)continue;
            attempts++;
            switch(run.outcome){
                case OK:complete++;break;
                case STOP:interrupted++;break;
                case RETRY:retries++;break;
                case CHECK:review++;break;
                case FAIL:failed++;break;
                default:break;
            }
            if(run.end>0)confirmed+=run.count;
        }
        String title="Last 8 hours"+(attempts==LIMIT?" · latest "+LIMIT+" attempts":"");
        if(attempts==0)return title+"\nNo scheduled attempts recorded.";
        return title+"\n"+complete+" of "+attempts+" completed  ·  "+confirmed+" uploads confirmed"+
            (failed==0?"":"\n"+failed+" failed")+
            (retries==0&&interrupted==0&&review==0?"":"\n"+retries+" retries queued  ·  "+
                interrupted+" interrupted  ·  "+review+" need review");
    }
    static String display(SharedPreferences p){
        StringBuilder report=new StringBuilder();
        DateFormat fmt=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT);
        String[] rows=p.getString(KEY,"").split("\n");
        for(int i=0;i<rows.length;i++){
            Entry run=Entry.parse(rows[i],i==0);
            if(run==null)continue;
            report.append('\n').append(fmt.format(new Date(run.start))).append("  ·  ").append(run.outcome.label);
            if(run.end>0&&(run.count>0||run.outcome==Outcome.OK)){
                long seconds=(run.end-run.start)/1000;
                report.append("\n").append(run.count).append(" confirmed  ·  ")
                    .append(seconds<60?seconds+" sec":seconds/60+" min");
            }
        }
        return report.length()==0?"":"\n\nScheduled attempts"+report;
    }
}
