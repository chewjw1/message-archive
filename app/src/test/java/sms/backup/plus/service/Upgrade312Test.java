// SMS Backup+ Private 3.12. Synthetic late receipt and paused queue with a partially finished page.
package sms.backup.plus.service;

import android.database.sqlite.SQLiteDatabase;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.protocol.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.Backfill.*;
import static sms.backup.plus.service.Backfill36Test.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Upgrade312Test {
    @Test public void oldPartialPageLateReceiptAndCoverageSurviveLargeResume()throws Exception{
        resume(false);
    }
    @Test public void laterPartialPageResumesAcrossFourConnections()throws Exception{
        resume(true);
    }
    private void resume(boolean parallel)throws Exception{
        int size=11520,display=parallel?9488:6878,done=parallel?9408:6816,verified=parallel?9472:6867,old=590000,added=38;
        String original="old-session";
        Resume382Test seed=new Resume382Test();
        Pipeline382Test harness=new Pipeline382Test();
        if(parallel)harness.setup();else seed.setup();
        Backfill36Test f=parallel?harness.f:seed.f;
        f.sms.count=size;
        long until=T+size*STEP;
        f.p.edit().putLong("until",until).putString("nonce","old-nonce").commit();
        f.scope=Backfill.scope(f.ctx);
        try(Catalog c=new Catalog(f.ctx,EMAIL)){
            c.put("active",9);c.put("draft",10);c.put("resume.marker",7742);
            c.db().execSQL("INSERT INTO totals VALUES (9,2011,2,'SMS','only',11,0,11),"+
                "(9,2026,2,'MMS','exact',1200,1200,1200),(10,2009,1,'SMS','only',1,0,1)");
        }
        try(Index idx=new Index(f.ctx,EMAIL)){
            SQLiteDatabase db=idx.db();
            idx.page(ALL,5,610000,old,old,Collections.emptyList());
            db.beginTransaction();
            try{
                db.execSQL("WITH RECURSIVE r(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM r WHERE n<?) "+
                   "INSERT INTO seen SELECT (1400000000+n)*2,'SMS',(1400000000+n)*1000,'','remote' FROM r",new Object[]{old-display});
                for(int i=0;i<size;i++){
                    Match.Stamp s=seed.stamp(i);
                    db.execSQL("INSERT INTO plan VALUES(?,'SMS',?,?)",new Object[]{s.slot,s.ms,s.key});
                    if(i<display)db.execSQL("INSERT INTO seen VALUES(?,'SMS',?,?,?)",
                        new Object[]{s.slot,s.ms,s.key,i<verified?"verified":i==verified?"pending":"remote"});
                }
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
            assertEquals(old,idx.total("seen"));
            assertEquals(verified,new PlanPage.Totals(idx).verified);
        }
        // Keys are deliberately literal so that an incompatible rename fails the test.
        f.p.edit().putString("backfill.id",original).putBoolean("backfill.run",false)
            .putLong("proposed",size).putString("ready",f.scope)
            .putString("backfill.scope",f.scope).putString("backfill.login",Match.sha("old-nonce/test"))
            .putBoolean("backfill.unmetered",false).putLong("backfill.total",size)
            .putLong("backfill.slot",seed.stamp(done-1).slot).putLong("backfill.done",done)
            .putInt("backfill.kind",0).putLong("backfill.display",display)
            .putLong("backfill.verified",verified).putInt("backfill.attempts",10)
            .putInt("backfill.retries",9).putString("backfill.note","Missing Gmail confirmation.").commit();
        f.id=original;
        assertFalse(f.attempt().run(a->{throw new AssertionError("Paused backup started itself");}));
        assertEquals("",Backfill.start(f.ctx,f.scope,original,true));
        f.id=f.p.getString(TOKEN,"");
        assertFalse(f.p.getBoolean(UNMETERED,true));
        assertEquals(done,f.p.getLong(DONE,0));assertEquals(display,f.p.getLong(DISPLAY,0));
        assertEquals(9,f.p.getInt(RETRIES,0));
        IMAPProtocol mail=parallel?harness.sessions.get(0):f.server();
        when(mail.examine(ALL)).thenReturn(info(old+added));
        when(mail.fetchUID(old)).thenReturn(row(old,610000,"").getItem(UID.class));
        when(mail.fetchUID(old+added)).thenReturn(row(old+added,610000+added,"").getItem(UID.class));
        Response[] batch=new Response[added+1];
        for(int j=1;j<=added;j++){
            Match.Stamp s=seed.stamp(verified);
            String h=j==1?headers(s.kind,""+s.ms,s.key):"Subject: placeholder\r\n\r\n";
            batch[j-1]=row(old+j,610000+j,h);
        }
        batch[added]=ok();
        doReturn(batch).when(mail).fetch(eq(old+1),eq(old+added),anyString());
        if(parallel){
            assertFalse(f.attempt().run(a->harness.sessions.get(harness.opened.getAndIncrement()),4));
            assertEquals(4,harness.opened.get());assertEquals(size-display,harness.appends.get());
            assertEquals(size-display,harness.slots.size());harness.cleanup();
            f.sent.addAll(harness.delivered);
            f.sent.sort(Comparator.comparingLong(s->s.ms));
        }else assertFalse(f.attempt().run(a->mail));
        assertFalse(f.p.getString(NOTE,""),exists(f.p));
        verify(mail,times(1)).fetch(anyInt(),anyInt(),anyString());
        verify(mail,times(1)).fetch(eq(old+1),eq(old+added),anyString());
        assertEquals(size-display,f.sent.size());
        for(int i=0;i<f.sent.size();i++)assertEquals(T+(display+i)*STEP,f.sent.get(i).ms);
        assertEquals(T+display*STEP-RecentNotices.WINDOW-1,(long)f.sms.since.get(0));
        assertEquals(verified+1+size-display,f.p.getLong("backfill.result.verified",-1));
        assertEquals(display-verified-1,f.p.getLong("backfill.result.matched",-1));
        assertEquals(0,f.p.getLong("backfill.result.pending",-1));
        try(Index idx=new Index(f.ctx,EMAIL)){
            assertEquals(610000+added,idx.check(ALL,5).uid);assertEquals(old+added,idx.check(ALL,5).pos);
            assertEquals(size,idx.total("plan"));assertEquals(0,idx.unknown());
        }
        try(Catalog c=new Catalog(f.ctx,EMAIL)){
            assertEquals(9,c.number("active"));assertEquals(10,c.number("draft"));assertEquals(7742,c.number("resume.marker"));
            assertTrue(ArchiveHomeSummary.read(f.ctx,EMAIL).saved);
            assertTrue(ArchiveHomeSummary.read(f.ctx,EMAIL).caption.contains("2011"));
        }
    }
}
