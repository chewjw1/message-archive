// SMS Backup+ Private. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.util.*;

/** Read only. Old per-second guard evidence is kept separate from actual mail counts. */
final class SavedYears {
    static SortedMap<Integer,Long> read(Context context,String account){
        SortedMap<Integer,Long> years=new TreeMap<>();
        File file=context.getDatabasePath("archive-"+Match.sha(account)+".db");
        if(account.isEmpty()||!file.isFile())return years;
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(file.getPath(),null,SQLiteDatabase.OPEN_READONLY,d->{});
            Cursor c=db.rawQuery("SELECT CAST(strftime('%Y',ms/1000,'unixepoch','localtime') AS INTEGER),COUNT(*) FROM seen "+
                "WHERE (slot & 1)=0 AND kind IN ('SMS','MMS','RCS','?') AND state IN ('remote','verified') "+
                "AND ms>=315532800000 AND ms<7258118400000 GROUP BY 1 ORDER BY 1",null)){
            while(c.moveToNext())if(!c.isNull(0))years.put(c.getInt(0),c.getLong(1));
        }catch(RuntimeException offline){years.clear();}
        return years;
    }
    private SavedYears(){}
}
