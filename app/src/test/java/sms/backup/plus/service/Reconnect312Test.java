// SMS Backup+ Private 3.12. Synthetic mail and scheduler fault injection.
package sms.backup.plus.service;

import android.os.SystemClock;
import android.app.job.JobParameters;
import com.sun.mail.iap.*;
import com.sun.mail.imap.AppendUID;
import com.sun.mail.imap.protocol.*;
import java.util.*;
import java.net.*;
import java.util.concurrent.atomic.*;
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
public class Reconnect312Test {
    final Backfill36Test f=new Backfill36Test();
    final AtomicLong waited=new AtomicLong();
    final AtomicInteger opens=new AtomicInteger();
    final List<String> messages=new ArrayList<>();
    final Recovery runner=new Recovery(waited::addAndGet);
    @Before public void setup(){f.setup();}
    @After public void reset(){Engine.stop=false;Engine.running.set(false);Engine.status="";}
    boolean run(Recovery.Login login){
        return runner.run(f.ctx,f.id,()->false,messages::add,login,1);
    }
    @Test public void firstSuccessResetsLocalDelayEvenAfterNineEarlierRetries()throws Exception{
        f.plan(5);
        f.p.edit().putInt(RETRIES,9).putInt(ATTEMPTS,10).apply();
        f.disconnectAt=2;
        assertFalse(run((a,b)->{
            if(opens.incrementAndGet()<=3)throw new SocketTimeoutException();
            return f.server();
        }));
        assertEquals(5,opens.get());assertEquals(24000,waited.get());
        assertEquals(5,f.sent.size());assertEquals(1,f.p.getLong("backfill.result.pending",-1));
        assertFalse(exists(f.p));assertTrue(f.p.getString("last","").contains("13 automatic retries"));
        assertTrue(Interruptions.display(f.p).contains("Uploads resumed"));
    }
    @Test public void offlineGivesBackToAndroidWithoutUnboundedReconnectLoop()throws Exception{
        f.plan(3);
        assertTrue(run((a,b)->{opens.incrementAndGet();throw new SocketTimeoutException("sensitive-server-text");}));
        assertEquals(4,opens.get());assertEquals(22000,waited.get());
        assertTrue(active(f.p,f.id));assertEquals(0,f.sent.size());
        assertEquals(4,f.p.getInt(RETRIES,-1));assertFalse(Interruptions.display(f.p).contains("sensitive"));
        assertTrue(Interruptions.display(f.p).contains("Waiting for Android"));
    }
    @Test public void pauseWhileWaitingCancelsAllNewAttempts()throws Exception{
        f.plan(2);
        Recovery r=new Recovery(delay->Backfill.stop(f.ctx,f.id,false));
        assertFalse(r.run(f.ctx,f.id,()->false,v->{},(a,s)->{
            opens.incrementAndGet();throw new SocketTimeoutException();
        },1));
        assertEquals(1,opens.get());assertFalse(active(f.p,f.id));assertTrue(exists(f.p));
        assertEquals(0,f.sent.size());assertTrue(Interruptions.display(f.p).contains("Paused on this phone"));
    }
    @Test public void networkWatchdogAbortsOnlyTheStaleSessionAndResumes()throws Exception{
        f.plan(6);
        AtomicReference<JobSockets> original=new AtomicReference<>();
        assertFalse(run((a,s)->{
            if(opens.incrementAndGet()==1){
                original.set(s);
                runner.inspect(SystemClock.elapsedRealtime()+Recovery.STALL+10);
                assertThrows(SocketException.class,s::createSocket);
                throw new SocketException("closed");
            }
            assertNotSame(s,original.get());return f.server();
        }));
        assertEquals(2,opens.get());assertEquals(2000,waited.get());assertEquals(6,f.sent.size());
        assertTrue(Interruptions.display(f.p).contains("No progress"));
        assertFalse(exists(f.p));
    }
    @Test public void stalledDuringAppendNeverReleasesOrSendsThatReservationAgain()throws Exception{
        f.plan(8);
        assertFalse(run((a,s)->{
            IMAPProtocol m=f.server();
            if(opens.incrementAndGet()==1){
                doAnswer(call->{
                    runner.inspect(SystemClock.elapsedRealtime()+Recovery.STALL+1);
                    throw new ConnectionException("read timed out");
                }).when(m).appenduid(anyString(),any(),any(),any());
            }
            return m;
        }));
        assertEquals(2,opens.get());
        assertEquals(7,f.sent.size());assertEquals(T+STEP,f.sent.get(0).ms);
        assertEquals(1,f.p.getLong("backfill.result.pending",-1));
        try(Index idx=new Index(f.ctx,EMAIL)){assertEquals(1,idx.unknown());assertTrue(idx.has(Match.slot(false,T)));}
    }
    @Test public void activityPreventsFalseWatchdogAndClosedWatchCannotFire()throws Exception{
        Recovery.Window w=new Recovery.Window(0);
        long start=SystemClock.elapsedRealtime();
        w.inspect(start+Recovery.STALL-1);assertFalse(w.stalled);
        SystemClock.sleep(10000);w.progress();
        w.inspect(start+Recovery.STALL);assertFalse(w.stalled);
        w.finish();w.inspect(Long.MAX_VALUE);assertFalse(w.stalled);w.sockets.close();
    }
    @Test public void limitAndPermissionChangesDoNotTriggerLocalReconnects()throws Exception{
        f.plan(2);
        assertTrue(run((a,s)->{throw new Mailbox.Limited();}));
        assertEquals(0,waited.get());assertTrue(active(f.p,f.id));
        assertTrue(f.p.getLong(UploadPool.cooldown(EMAIL),0)>0);
        assertFalse(run((a,s)->{throw new SecurityException("sensitive");}));
        assertEquals(0,waited.get());assertFalse(active(f.p,f.id));assertTrue(exists(f.p));
        assertTrue(Interruptions.display(f.p).contains("slow down"));
    }
    @Test public void badEpochPausesInsteadOfQuarantiningAndContinuing()throws Exception{
        f.plan(4);
        IMAPProtocol m=f.server();
        doReturn(new AppendUID(5000,100)).when(m).appenduid(anyString(),any(),any(),any());
        assertFalse(run((a,s)->m));assertFalse(active(f.p,f.id));assertTrue(exists(f.p));
        verify(m,times(1)).appenduid(anyString(),any(),any(),any());
        assertEquals(0,waited.get());assertTrue(Interruptions.display(f.p).contains("verification failed"));
        try(Index idx=new Index(f.ctx,EMAIL)){assertEquals(1,idx.unknown());}
    }
    @Test public void lateConfirmationOnSecondReadUsesOnlyTheNewHeader()throws Exception{
        f.plan(5);f.missingAt=2;
        IMAPProtocol m=f.server();
        when(m.examine(ALL)).thenReturn(info(COUNT),info(COUNT),info(COUNT+1));
        doAnswer(c->{
            Match.Stamp s=f.sent.get(1);
            return new Response[]{row(COUNT+1,610001,headers(s.kind,""+s.ms,s.key)),ok()};
        }).when(m).fetch(eq(COUNT+1),eq(COUNT+1),anyString());
        assertFalse(run((a,s)->m));
        verify(m,times(1)).fetch(anyInt(),anyInt(),anyString());
        verify(m,times(5)).appenduid(anyString(),any(),any(),any());
        assertEquals(5,f.p.getLong("backfill.result.verified",-1));assertEquals(0,f.p.getLong("backfill.result.pending",-1));
        assertTrue(Interruptions.display(f.p).contains("delayed item"));
    }
    @Test public void repeatedNoProofCannotRunThroughTheEntireQueue()throws Exception{
        f.plan(50);AtomicInteger sent=new AtomicInteger();
        assertFalse(run((a,s)->{
            IMAPProtocol m=f.server();opens.incrementAndGet();
            doAnswer(call->{sent.incrementAndGet();return null;}).when(m).appenduid(anyString(),any(),any(),any());
            return m;
        }));
        assertEquals(3,opens.get());assertEquals(9,sent.get());
        assertFalse(active(f.p,f.id));assertTrue(exists(f.p));
        try(Index idx=new Index(f.ctx,EMAIL)){assertEquals(9,idx.unknown());}
        assertTrue(f.p.getString(NOTE,"").contains("several"));
    }
    @Test public void historyIsBoundedPrivateAndFencedByAccountAndToken()throws Exception{
        f.plan(1);
        for(int i=0;i<40;i++)BackfillJob.interrupted(f.p,f.id,JobParameters.STOP_REASON_TIMEOUT);
        String shown=Interruptions.display(f.p);
        assertEquals(24,shown.split("\n").length);
        assertFalse(shown.contains(EMAIL));assertFalse(shown.contains(f.id));
        assertTrue(shown.contains("time limit"));
        Interruptions.event(f.p,"wrong-id",Interruptions.Event.STALLED);
        assertEquals(shown,Interruptions.display(f.p));
        f.p.edit().putString("account","another@example.test").commit();
        assertFalse(Interruptions.available(f.p));
        assertFalse(Interruptions.display(f.p).contains("time limit"));
    }
    @Test public void taggedItemTooBigSkipsOnlyThisMessage()throws Exception{
        f.plan(3);IMAPProtocol m=f.server();
        AtomicInteger calls=new AtomicInteger();
        doAnswer(call->{
            int n=calls.incrementAndGet();
            if(n==2)throw new CommandFailedException(new Response("A2 NO [TOOBIG] message too large"));
            return new AppendUID(5,710000+n);
        }).when(m).appenduid(anyString(),any(),any(),any());
        Resume382Test fixture=new Resume382Test();
        doAnswer(call->{
            int n=calls.get();Match.Stamp item=fixture.stamp(n-1);
            return new Response[]{row(1,710000+n,headers(item.kind,""+item.ms,item.key)),ok()};
        }).when(m).command(startsWith("UID FETCH "),isNull());
        assertFalse(run((a,s)->m));assertEquals(3,calls.get());assertFalse(exists(f.p));
        assertEquals(1,f.p.getLong("backfill.result.held",-1));assertEquals(2,f.p.getLong("backfill.result.verified",-1));
        try(Index idx=new Index(f.ctx,EMAIL)){
            assertTrue(idx.details().contains("Too large for Gmail"));assertEquals(0,idx.unknown());
        }
    }
    @Test public void mailboxQuotaIsNotMisreadAsItemRejection()throws Exception{
        f.plan(3);IMAPProtocol m=f.server();
        doThrow(new CommandFailedException(new Response("A2 NO [OVERQUOTA] not [TOOBIG]")))
            .when(m).appenduid(anyString(),any(),any(),any());
        assertFalse(run((a,s)->m));assertFalse(active(f.p,f.id));assertTrue(exists(f.p));
        verify(m,times(1)).appenduid(anyString(),any(),any(),any());
        assertEquals(0,f.p.getLong(DONE,-1));
    }
    @Test public void persistentReadbackGapDoesNotBlockFollowingMessages()throws Exception{
        f.plan(5);IMAPProtocol m=f.server();
        doAnswer(call->{
            int n=f.sent.size();
            if(n==3)return new Response[]{ok()};
            Match.Stamp item=f.sent.get(n-1);
            return new Response[]{row(1,710000+n,headers(item.kind,""+item.ms,item.key)),ok()};
        }).when(m).command(startsWith("UID FETCH "),isNull());
        assertFalse(run((a,s)->m));assertEquals(5,f.sent.size());assertFalse(exists(f.p));
        verify(m,times(2)).command(startsWith("UID FETCH 710003 "),isNull());
        assertEquals(1,f.p.getLong("backfill.result.pending",-1));
        assertEquals(4,f.p.getLong("backfill.result.verified",-1));
        try(Index idx=new Index(f.ctx,EMAIL)){assertEquals(1,idx.unknown());}
    }
    @Test public void systemLosingJobWithoutCallbackIsRecordedOnExplicitResume()throws Exception{
        f.plan(3);
        f.ctx.getSystemService(android.app.job.JobScheduler.class).cancel(JOB);
        assertFalse(pending(f.ctx,f.id));assertTrue(active(f.p,f.id));
        String old=f.id;
        assertEquals("",Backfill.start(f.ctx,f.scope,old,true));
        assertTrue(Interruptions.display(f.p).contains("no longer had"));
        assertFalse(f.attempt().run(a->{throw new AssertionError("obsolete callback gained ownership");}));
        f.id=f.p.getString(TOKEN,"");assertFalse(f.send());assertEquals(3,f.sent.size());
    }
    @Test public void cancelDuringReconnectDiscardsQueueButKeepsPendingReservation()throws Exception{
        f.plan(4);f.disconnectAt=1;
        Recovery r=new Recovery(delay->Backfill.stop(f.ctx,f.id,true));
        assertFalse(r.run(f.ctx,f.id,()->false,v->{},(a,s)->f.server(),1));
        assertFalse(exists(f.p));assertEquals(1,f.sent.size());
        assertTrue(Interruptions.display(f.p).contains("canceled"));
        try(Index idx=new Index(f.ctx,EMAIL)){
            assertEquals(1,idx.unknown());assertEquals(COUNT,idx.check(ALL,5).pos);
        }
        f.startNew();assertFalse(f.send());
        assertEquals(4,f.sent.size());assertEquals(1,f.p.getLong("backfill.result.pending",-1));
    }
}
