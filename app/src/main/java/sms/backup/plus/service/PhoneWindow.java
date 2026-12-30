// SMS Backup+ Private 3.8. Apache-2.0.
package sms.backup.plus.service;

import android.content.SharedPreferences;

/** An explicit quick check is separate from the owner's all-dates gap audit.
 * Automatic runs periodically reconcile everything since auto opt-in. */
final class PhoneWindow {
    static final long DAY=86400000L, OVERLAP=2*DAY;
    static final String FINISHED="phone.finished",AUTO_KEY="phone.auto.scope",AUTO_END="phone.auto.end",AUTO_FULL="phone.auto.full";
    static long recent(SharedPreferences p,String scope,long selectedFrom,long now){
        // A short overlap can omit older rows left out of a completed transfer.
        // The normal check honors the full range the user selected and only
        // proposes candidates. Receipt verification remains mandatory.
        String last=p.getString("last","");
        if(last.startsWith("Backfill finished")&&
           (!last.equals(p.getString("backfill.result.report",""))||
            p.getLong("backfill.result.held",-1)!=0||p.getLong("backfill.result.pending",-1)!=0))return 0;
        long end=p.getLong("until",0);
        if(p.getLong("previewUncertain",0)>0||end>now||end-OVERLAP<=selectedFrom||!scope.equals(p.getString(FINISHED,""))
            ||!scope.equals(p.getString("ready",""))||!p.contains("sealed")||p.contains("missingCheckpoint"))return 0;
        return end-OVERLAP;
    }
    static long automatic(SharedPreferences p,String scope,long start,long end){
        long full=p.getLong(AUTO_FULL,0),saved=p.getLong(AUTO_END,0);
        if(!scope.equals(p.getString(AUTO_KEY,""))||full<start||full>end||end-full>=7*DAY||
            saved<full||saved>end)return start;
        return Math.max(start,saved-OVERLAP);
    }
    static void mark(SharedPreferences p,String scope,long start,long low,long end,boolean incomplete){
        if(incomplete||end<=start||p.getLong("auto",0)!=start)return;
        SharedPreferences.Editor edit=p.edit().putString(AUTO_KEY,scope).putLong(AUTO_END,end);
        if(low==start)edit.putLong(AUTO_FULL,end);
        edit.apply();
    }
}
