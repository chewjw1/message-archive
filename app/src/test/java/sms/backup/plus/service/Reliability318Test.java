// SMS Backup+ Private 3.18. Accelerated night and recovery, no live writes. Apache-2.0.
package sms.backup.plus.service;
import android.content.*;
import android.os.SystemClock;
import androidx.work.ListenableWorker.Result;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.protocol.IMAPProtocol;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.RecoveryCheck.Presence.*;
import static sms.backup.plus.service.Backfill36Test.*;
import static sms.backup.plus.service.Backfill.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
public class Reliability318Test {
    static final long HOUR=3600000L;
    final Backfill36Test f=new Backfill36Test();
    @Before public void init(){f.setup();}
    @After public void exit(){Engine.stop=false;Engine.running.set(false);ArchiveWorker.inProgress=false;}
    @Test public void overnightEightHourShiftNetworkLossProcessDeathReservationAndReopen()throws Exception{
        // Synthetic Android elapsed clock. Recreate every transfer and reopen the database
        // at each boundary. No sleeping, Android scheduling or hardware reboot.
        f.plan(48);
        long night=SystemClock.elapsedRealtime();
        assertTrue(f.attempt().run(account->{throw new java.net.SocketTimeoutException();}));
        assertTrue(f.sent.isEmpty());assertTrue(active(f.p,f.id));
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(1));
        f.crashAt=17;
        assertThrows(Death.class,f::send);
        assertEquals(17,f.sent.size());assertTrue(active(f.p,f.id));
        Match.Stamp pending=f.sent.get(16);
        for(int h=2;h<=7;h++){
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(1));
            try(Index index=new Index(f.ctx,EMAIL)){
                assertEquals(1,index.unknown());assertEquals(16,new PlanPage.Totals(index).verified);
                assertFalse(index.reserve(pending));
                assertEquals(610000,index.check(ALL,5).uid);
            }
        }
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(1));
        assertTrue(SystemClock.elapsedRealtime()>=night+8*HOUR);
        IMAPProtocol reconnected=f.server();
        when(reconnected.examine(ALL)).thenReturn(info(COUNT+1));
        when(reconnected.fetch(eq(COUNT+1),eq(COUNT+1),anyString())).thenReturn(new Response[]{
            row(COUNT+1,610001,headers(pending.kind,""+pending.ms,pending.key)),ok()});
        assertFalse(f.attempt().run(account->reconnected));
        assertFalse(f.p.getString(NOTE,""),exists(f.p));
        assertEquals(48,f.sent.size());assertEquals(48,f.sent.stream().map(s->s.slot).distinct().count());
        try(Index index=new Index(f.ctx,EMAIL)){
            assertEquals(0,index.unknown());assertEquals(610001,index.check(ALL,5).uid);
            for(Match.Stamp event:f.sent)assertFalse(index.reserve(event));
        }
    }
    @Test public void eightHoursOfAttemptHistoryInterruptionRetryLimitAndPrivacy()throws Exception{
        SharedPreferences p=f.p;
        p.edit().putLong("auto",T-1).putInt("autoMask",1).commit();
        for(int i=0;i<8;i++){
            long begin=T+i*HOUR;
            AutoRuns run=AutoRuns.begin(p,T-1,begin);
            if(i==3)continue;
            boolean retry=i==2||i==4;
            Result r=ArchiveWorker.finish(p,T-1,1,0,!retry,retry,false,false);
            assertEquals(retry?Result.retry():Result.success(),r);
            run.end(begin+90000,retry?0:10,retry?AutoRuns.Outcome.RETRY:AutoRuns.Outcome.OK);
        }
        String log=AutoRuns.display(p);
        assertTrue(log.contains("10 confirmed"));assertTrue(log.contains("Retry queued"));
        assertTrue(log.contains("Interrupted"));assertFalse(log.contains(EMAIL));assertFalse(log.contains("test"));
        assertEquals(8,p.getString(AutoRuns.KEY,"").split("\n").length);
        for(int i=8;i<40;i++)AutoRuns.begin(p,T-1,T+i*HOUR).end(T+i*HOUR+30,1,AutoRuns.Outcome.OK);
        assertEquals(12,p.getString(AutoRuns.KEY,"").split("\n").length);
        AutoRuns late=AutoRuns.begin(p,T-1,T+41*HOUR);
        p.edit().clear().commit();late.end(T+42*HOUR,3,AutoRuns.Outcome.OK);
        assertFalse(p.contains(AutoRuns.KEY));
    }
    @Test public void rosterAndTransportNeedIndependentEvidenceForRestore()throws Exception{
        Letter m=Recovery311Test.keyed(2,false);Threads.Item r=Recovery311Test.item(m);
        assertEquals(RecoveryCheck.Result.CANDIDATE,RecoveryCheck.decide(r,m,ABSENT));
        r.detail+=" · MMS or RCS";assertEquals(RecoveryCheck.Result.FORMAT,RecoveryCheck.decide(r,m,ABSENT));
        for(int i=0;i<64;i++){
            Letter good=Recovery311Test.keyed(i,false);Threads.Item item=Recovery311Test.item(good);
            assertEquals(RecoveryCheck.Result.CANDIDATE,RecoveryCheck.decide(item,good,ABSENT));
            assertEquals(RecoveryCheck.Result.PRESENT,RecoveryCheck.decide(item,good,SAME));
            assertEquals(RecoveryCheck.Result.DAMAGE,RecoveryCheck.decide(item,Recovery311Test.keyed(i,true),ABSENT));
            item.copies=2;assertEquals(RecoveryCheck.Result.COPIES,RecoveryCheck.decide(item,good,ABSENT));
        }
        assertFalse(f.p.contains("approved"));assertTrue(f.sent.isEmpty());
    }
    @Test public void interruptedRestoreLeavesNoPartialEvidenceAndSuccessfulRetryGrantsNothing()throws Exception{
        IndexCopyTest m=new IndexCopyTest();m.init();
        byte[] data=m.bytes.toByteArray();
        try(Index idx=new Index(m.ctx,EMAIL)){
            assertThrows(IOException.class,()->IndexCopy.restore(idx,EMAIL,m.pw,new ByteArrayInputStream(data),
                n->{if(n>500)throw new IOException("stopped");}));
            assertEquals(0,idx.total("seen"));assertEquals(0,idx.total("checkpoint"));
            IndexCopy.restore(idx,EMAIL,m.pw,new ByteArrayInputStream(data),n->{});
            assertEquals(1503,idx.total("seen"));assertEquals(1,idx.unknown());
            assertEquals(0,idx.total("plan"));assertFalse(f.p.contains("approved"));assertFalse(exists(f.p));
        }
    }
}
