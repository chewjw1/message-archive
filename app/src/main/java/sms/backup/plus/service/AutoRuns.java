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
        MORE("Batch limit reached"),CHECK("Needs review"),WAIT("Backup in progress"),PAUSE("Paused");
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
    static String display(SharedPreferences p){
        StringBuilder report=new StringBuilder();
        DateFormat fmt=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT);
        for(String raw:p.getString(KEY,"").split("\n")){
            String[] v=raw.split(",");
            if(v.length!=4)continue;
            try{
                long start=Long.parseLong(v[0]),end=Long.parseLong(v[1]);
                int count=Integer.parseInt(v[2]);Outcome result=Outcome.valueOf(v[3]);
                if(result==Outcome.START&&(report.length()>0||!ArchiveWorker.inProgress))result=Outcome.STOP;
                report.append('\n').append(fmt.format(new Date(start))).append("  ·  ").append(result.label);
                if(end>0&&(count>0||result==Outcome.OK)){
                    long seconds=(end-start)/1000;
                    report.append("\n").append(count).append(" confirmed  ·  ")
                        .append(seconds<60?seconds+" sec":seconds/60+" min");
                }
            }catch(IllegalArgumentException invalid){/* Ignore invalid entries. */}
        }
        return report.length()==0?"":"\n\nScheduled attempts"+report;
    }
}
