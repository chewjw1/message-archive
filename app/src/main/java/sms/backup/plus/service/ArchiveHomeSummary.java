// SMS Backup+ Private. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import static sms.backup.plus.service.ArchiveUi.num;

/** An optional caption from the last published totals. No writer, phone or network access. */
final class ArchiveHomeSummary {
    static final String FALLBACK="See older backups and phone coverage";
    final String caption;
    final boolean saved;
    private ArchiveHomeSummary(String caption,boolean saved){this.caption=caption;this.saved=saved;}
    static ArchiveHomeSummary read(Context context,String email){
        ArchiveHomeSummary fallback=new ArchiveHomeSummary(FALLBACK,false);
        if(email.isEmpty())return fallback;
        File file=context.getDatabasePath("coverage39-"+Match.sha(email)+".db");
        if(!file.isFile())return fallback;
        // One read transaction. A partial refresh never replaces a complete snapshot here.
        String sql="SELECT MIN(CASE WHEN y>0 THEN y END), MAX(y), SUM(mail) FROM totals "+
            "WHERE g=CAST((SELECT value FROM meta WHERE name='active') AS INTEGER) AND mail>0";
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(file.getPath(),null,
                SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS,ignored->{});
            Cursor c=db.rawQuery(sql,null)){
            if(c.moveToFirst()&&c.getLong(2)>0){
                int first=c.getInt(0),last=c.getInt(1);
                String range=first==0?"":first+(last==first?"":"–"+last)+"  ·  ";
                long count=c.getLong(2);
                return new ArchiveHomeSummary(range+num(count)+(count==1?" saved email":" saved emails"),true);
            }
        }catch(RuntimeException unavailable){/* Navigation remains available. */}
        return fallback;
    }
}
