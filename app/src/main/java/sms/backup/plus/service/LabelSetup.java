// SMS Archive 4.0. Apache-2.0.
package sms.backup.plus.service;

import android.content.SharedPreferences;

/** Only a manual, separately confirmed setup action can create a missing label.
 * The saved offer can display a button. It carries no authorization to write. */
final class LabelSetup {
    static final int TEXT=1,CALLS=2;
    static final String EXTRA="createLabels", OFFER="labelOffer", MISSING="missingLabels";

    static final class Needed extends Match.Stop {
        final int labels;
        Needed(int labels){
            super("Show "+names(labels)+" in Gmail’s IMAP settings, or create the missing labels for a new archive.");
            this.labels=labels;
        }
    }

    static String names(int labels){
        return labels==TEXT?"SMS":labels==CALLS?"Call log":"SMS and Call log";
    }

    static int missing(GmailFolders folders,Index index,boolean sms,boolean calls)throws Match.Stop{
        int result=0;
        if(sms&&absent(folders,index,"SMS"))result|=TEXT;
        if(calls&&absent(folders,index,"Call log"))result|=CALLS;
        return result;
    }

    private static boolean absent(GmailFolders folders,Index index,String name)throws Match.Stop{
        if(folders.visible.contains(name))return false;
        if(folders.listed.contains(name)||index.populated(name))
            throw new Match.Stop("Check the original "+name+" label in Gmail. Verify its spelling and IMAP visibility.");
        return true;
    }

    static String binding(SharedPreferences prefs,int missing){
        int sources=prefs.getInt("mask",0);
        String session=GroupWorker.session(prefs);
        if(missing<1||missing>3||sources<1||sources>7||session.isEmpty()||
                ((missing&TEXT)!=0&&(sources&3)==0)||((missing&CALLS)!=0&&(sources&4)==0)||
                Backfill.exists(prefs)||prefs.getLong("auto",0)>0)return "";
        return Match.sha(session+"/"+sources+"/"+missing);
    }

    static int offered(SharedPreferences prefs){
        int missing=prefs.getInt(MISSING,0);
        String id=binding(prefs,missing);
        return !id.isEmpty()&&id.equals(prefs.getString(OFFER,""))?missing:0;
    }
}
