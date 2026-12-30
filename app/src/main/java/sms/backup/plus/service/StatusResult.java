// SMS Archive. Apache-2.0.
package sms.backup.plus.service;

import android.content.SharedPreferences;
import static sms.backup.plus.service.ArchiveUi.num;

/** A completed upload, the preceding check and an automatic run are different
 * sets. A timestamp hint is neither a confirmed delivery nor an upload failure. */
final class StatusResult {
    final String last;
    final boolean finished,typed;
    final long verified,matched,held,pending,when,skipped,historical;
    final String legacySummary,legacyNote;

    StatusResult(SharedPreferences p,boolean current,PreviewLedger ledger){
        last=p.getString("last","");
        finished=last.startsWith("Backfill finished");
        String prefix="backfill.result.";
        boolean recorded=finished&&last.equals(p.getString(prefix+"report",""));
        verified=recorded?p.getLong(prefix+"verified",-1):0;
        matched=recorded?p.getLong(prefix+"matched",-1):0;
        held=recorded?p.getLong(prefix+"held",-1):0;
        pending=recorded?p.getLong(prefix+"pending",-1):0;
        when=recorded?p.getLong(prefix+"when",0):0;
        typed=recorded&&verified>=0&&matched>=0&&held>=0&&pending>=0&&verified<=Long.MAX_VALUE-matched
            &&held<=Long.MAX_VALUE-pending&&verified+matched<=Long.MAX_VALUE-(held+pending);
        String[] lines=finished&&!typed?last.split("\n",4):new String[0];
        legacySummary=lines.length>1?lines[1]:"See Details for the last backup report.";
        legacyNote=lines.length>2?lines[2]:"";
        long saved=current&&ledger!=null&&ledger.complete&&!ledger.local&&!ledger.stale?ledger.sums[3]:0;
        skipped=current?Math.max(saved,Math.max(0,p.getLong("previewUncertain",0))):0;
        historical=current?Math.max(0,p.getLong("previewHistorical",0)):0;
    }

    long left(){return typed?pending+held:0;}
    boolean exceptions(){return left()>0||skipped>0||finished&&!typed&&!legacyNote.startsWith("0 held  ·  0 awaiting");}
    String confirmed(){
        long count=verified+matched;
        return num(count)+" of "+num(count+left())+" confirmed in Gmail";
    }
    String link(){
        if((left()>0&&skipped>0)||(finished&&!typed))return "See what wasn’t confirmed";
        long count=Math.max(left(),skipped);
        return "See "+num(count)+" unconfirmed "+(count==1?"item":"items");
    }
    String summary(){
        String text="";
        if(left()>0)text=skipped>0?num(left())+" unconfirmed":
            held==0?num(pending)+" awaiting Gmail. The app won’t resend unconfirmed uploads.":
            pending==0?num(held)+" skipped. The next check looks for them again.":
            num(held)+" skipped  ·  "+num(pending)+" awaiting Gmail";
        if(skipped>0)text+=(text.isEmpty()?"":"  ·  ")+num(skipped)+(finished?" skipped before backup":" skipped during the check");
        return text;
    }
    String details(){
        String text=typed?confirmed():finished?legacyNote:"";
        if(typed)text+="\n"+num(verified)+" saved  ·  "+num(matched)+" already in Gmail";
        if(left()>0)text+="\n"+num(held)+" skipped  ·  "+num(pending)+" awaiting Gmail";
        if(skipped>0)text+=(text.isEmpty()?"":"\n")+num(skipped)+" skipped during the check";
        if(historical>0)text+=(text.isEmpty()?"":"\n")+num(historical)+" matched by time only";
        return text;
    }
}
