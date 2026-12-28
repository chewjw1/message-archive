// SMS Backup+ Private 3.12. Apache-2.0.
package sms.backup.plus.service;

import android.content.SharedPreferences;
import java.text.DateFormat;
import java.util.Date;

/** Diagnostic only. A bounded log of controlled event codes and timestamps, never server replies. */
final class Interruptions {
    private Interruptions(){}
    static final int KEEP=24;
    static final String LOG="transfer.events.v1", OWNER="transfer.events.owner";
    enum Event {
        DELAYED("Gmail confirmation delayed. Other items can continue."),
        CHECK("Checking saved items again."),
        HELD("Some items still need confirmation. No copies were sent again."),
        VERIFIED("Gmail confirmed a delayed item."),
        NETWORK("Connection interrupted."),
        LIMITED("Gmail asked us to slow down."),
        STALLED("No progress for three minutes. Closed the connection."),
        RETURNED("Uploads resumed."),
        PAUSED("Paused on this phone."),
        RESUMED("Resume requested."),
        OS("Android interrupted the backup."),
        TIME("Android ended this run at its time limit."),
        POWER("Android restricted background work."),
        MEMORY("Android reclaimed memory."),
        EXIT("The previous run ended unexpectedly."),
        ORPHAN("Android no longer had the scheduled backup. Resume requested."),
        BLOCKED("Backup paused. Check the message on Backup."),
        UNSAFE("Gmail verification failed. Progress was saved."),
        WAIT("Waiting for Android to retry."),
        CANCELED("Backup canceled."),
        LARGE("Gmail rejected a large item. Other items can continue.");
        final String label;
        Event(String label){this.label=label;}
    }
    private static String owner(SharedPreferences p){
        String email=p.getString("account","");
        return email.isEmpty()?"":Match.sha(email);
    }
    static boolean available(SharedPreferences p){
        return p.contains(LOG)&&p.getString(OWNER,"-").equals(owner(p));
    }
    static SharedPreferences.Editor add(SharedPreferences p,SharedPreferences.Editor edit,Event event){
        String key=owner(p);
        if(key.isEmpty())return edit;
        String old=key.equals(p.getString(OWNER,""))?p.getString(LOG,""):"";
        StringBuilder out=new StringBuilder().append(System.currentTimeMillis()).append(' ').append(event.name());
        int n=1;
        for(String entry:old.split("\n")){
            if(n>=KEEP)break;
            if(!entry.matches("[0-9]{1,19} [A-Z_]{1,20}"))continue;
            out.append('\n').append(entry);n++;
        }
        return edit.putString(OWNER,key).putString(LOG,out.toString());
    }
    static void event(SharedPreferences p,String id,Event type){
        synchronized(Backfill.class){
            if(Backfill.active(p,id))add(p,p.edit(),type).apply();
        }
    }
    static String display(SharedPreferences p){
        StringBuilder out=new StringBuilder();
        if(available(p)){
            DateFormat fmt=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.MEDIUM);
            for(String line:p.getString(LOG,"").split("\n")){
                String[] fields=line.split(" ");
                if(fields.length!=2)continue;
                try{
                    Event type=Event.valueOf(fields[1]);
                    String time=fmt.format(new Date(Long.parseLong(fields[0])));
                    if(out.length()>0)out.append('\n');
                    out.append(time).append("  ·  ").append(type.label);
                }catch(IllegalArgumentException corrupt){/* Skip damaged entries. */}
            }
        }
        return out.length()==0?"No interruptions recorded.":out.toString();
    }
}
