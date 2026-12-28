// Private 3.17. Apache-2.0.
package sms.backup.plus.service;
import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import java.io.File;
import java.util.Locale;

/** Count separately the phone selection at check time and the account ledger at read time. */
final class Audit317 {
    private long checked,matched,hints,filtered,held,added;
    void count(long rows,long exact,long historic,long skipped,long review,long proposed)throws Match.Stop{
        if(rows<0||exact<0||historic<0||skipped<0||review<0||proposed<0||rows!=exact+historic+skipped+review+proposed)
            throw new Match.Stop("The phone totals changed. No backup was approved.");
        checked+=rows;matched+=exact;hints+=historic;filtered+=skipped;held+=review;added+=proposed;
    }
    void verify(Index idx)throws Match.Stop{
        if(added!=idx.total("plan")||held!=idx.total("review"))
            throw new Match.Stop("The saved list differs from the phone check. No backup was approved.");
    }
    void save(SharedPreferences.Editor e,String scope){
        e.putString("audit317.scope",scope).putLong("audit317.checked",checked)
            .putLong("audit317.exact",matched).putLong("audit317.hints",hints)
            .putLong("audit317.filtered",filtered).putLong("audit317.review",held)
            .putLong("audit317.proposed",added);
    }
    private static void line(StringBuilder b,String label,long value){
        b.append(String.format(Locale.US,"%s   ·   %,d\n",label,value));
    }
    static String summary(Context ctx,String account){
        SharedPreferences p=Vault.prefs(ctx);
        if(account.isEmpty()||!p.contains("sealed")||!account.equals(p.getString("account","")))
            return "Connect Gmail to see your saved checks.";
        String current=Backfill.scope(ctx);
        StringBuilder text=new StringBuilder();
        if(current.equals(p.getString("ready",""))&&current.equals(p.getString("audit317.scope",""))){
            text.append("Last phone check\n");
            String[] fields={"checked","exact","hints","filtered","review","proposed"};
            String[] labels={"Checked","Content matched","Time only","Filtered out","To review","Proposed for backup"};
            for(int n=0;n<fields.length;n++)line(text,labels[n],p.getLong("audit317."+fields[n],0));
            text.append('\n');
        }
        File db=ctx.getDatabasePath("archive-"+Match.sha(account)+".db");
        if(db.isFile()){
            text.append("Saved Gmail index\n");
            // Never start a migration or create a new database to display this summary.
            try(SQLiteDatabase d=SQLiteDatabase.openDatabase(db.getPath(),null,SQLiteDatabase.OPEN_READONLY,
                    bad->{throw new IllegalStateException("Keep index");});
                Cursor r=d.rawQuery("SELECT state,CASE WHEN token IS NULL OR token='' THEN 0 ELSE 1 END,count(*) FROM seen GROUP BY 1,2",null)){
                long[] counts=new long[8];
                while(r.moveToNext()){
                    String state=r.getString(0);
                    int n="pending".equals(state)?3:"missing".equals(state)?4:"outside".equals(state)?5:
                        "conflict".equals(state)?6:Index.issue(state)!=null?7:r.getInt(1)==0?2:"verified".equals(state)?0:1;
                    counts[n]+=r.getLong(2);
                }
                String[] labels={"Verified receipts","Previously indexed","Time only","Waiting for Gmail",
                    "Last check found no copy","Spam or Trash","Conflicts","Other issues"};
                for(int n=0;n<counts.length;n++)if(n<4||counts[n]>0)line(text,labels[n],counts[n]);
            }
            text.append("\nPast receipts can outlive a Gmail copy. Use Check backups to verify an item. Uncertain items stay blocked from automatic resending.\n");
        }else text.append("No saved Gmail index for this account yet.\n");
        if((p.getInt("mask",7)&3)!=0){
            text.append("\nPhone texts   ·   ").append(RcsInspector.hasSms(ctx)?"Allowed":"Permission needed");
            text.append("\nRestricted messages   ·   ").append(RcsInspector.permission(ctx).label);
            text.append("\nSome RCS chats may be hidden.");
        }
        return text.toString().trim();
    }
}
