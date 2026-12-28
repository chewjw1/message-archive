// SMS Backup+ Private 3.12.1. Apache-2.0. Synthetic connections and IMAP only.
package sms.backup.plus.service;

import android.os.SystemClock;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import com.sun.mail.imap.protocol.IMAPProtocol;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Adaptive3121Test {
    @Test public void healthyReceiptsRaiseWidthSlowSmallMessagesReduceItAndLargeMediaDoesNot(){
        UploadPace p=new UploadPace(20,0,0);
        assertEquals(2,p.desired(0));
        p.sample(16,0,-1,90,1);assertEquals(3,p.desired(1));p.opened();
        p.sample(32,0,-1,100,2);assertEquals(4,p.desired(2));p.opened();
        for(int i=0;i<48;i++)p.sample(1,0,-1,200,3);
        assertEquals(4,p.desired(3));
        p.sample(1,0,9200,100,4);assertEquals(4,p.desired(4));
        for(int i=0;i<7;i++)p.sample(1,0,6600,200,4);
        assertEquals(3,p.desired(4));
        p.sample(40,0,-1,120,5);assertEquals(3,p.desired(60003));
        assertEquals(3,p.desired(60004));
        p.sample(32,0,200,250,60005);assertEquals(4,p.desired(60005));
    }
    @Test public void repeatedSlowReadbackHoldsThenProbesOnlyAfterConfirmation(){
        UploadPace p=new UploadPace(4,0,0);
        for(int i=0;i<3;i++)p.sample(4,0,105,5100,100);
        assertEquals(1,p.desired(100));assertEquals(1,p.desired(60101));
        p.sample(1,0,240,140,60102);assertEquals(2,p.desired(60102));
        p.opened();p.sample(0,1,100,-1,60103);assertEquals(1,p.desired(60103));
    }
    @Test public void retryKeepsWorkingSessionsBacksOffIsCappedAndShowsCountdown(){
        UploadPace p=new UploadPace(4,0,0);
        long now=0;
        for(long delay:new long[]{30,60,120,240,300,300}){
            p.loginFailure(2,now,false,true);
            p.sample(32,0,200,100,now+1);
            assertEquals(2,p.desired(now+delay*1000-1));
            now+=delay*1000;
            assertEquals(3,p.desired(now));
        }
        p.opened();
        p.loginFailure(3,now,false,true);
        long start=now;
        TransferMeter m=new TransferMeter(()->start+2000);
        p.report(m,3);
        assertEquals("3 connections  ·  Retrying in 28s",m.snapshot().connections);
        p.loginFailure(3,now,false,false);p.sample(100,0,35,30,now+1);
        assertEquals(3,p.desired(now+99999999));
    }
    @Test public void transientLoginFailureRecoversToFourWithinOneJobWithoutDuplicate()throws Exception{
        Pipeline382Test harness=new Pipeline382Test();harness.setup();
        harness.f.plan(112);
        AtomicInteger calls=new AtomicInteger();
        AtomicBoolean expired=new AtomicBoolean();
        doAnswer(inv->{
            if(calls.get()>=2&&expired.compareAndSet(false,true))
                SystemClock.sleep(31000);
            return null;
        }).when(harness.sessions.get(0)).handleResult(any());
        assertFalse(harness.f.attempt().run(email->{
            int n=calls.incrementAndGet();
            if(n==2)throw new SocketTimeoutException("test");
            return harness.sessions.get(n==1?0:n-2);
        },4));
        assertTrue(expired.get());assertEquals(5,calls.get());harness.done(112);harness.cleanup();
        for(IMAPProtocol s:harness.sessions)verify(s).disconnect();
        assertFalse(harness.f.p.contains(UploadPool.cooldown(EMAIL)));
    }
    @Test public void limitWhileOpeningThirdConnectionDrainsClosesAndKeepsPrimary()throws Exception{
        Pipeline382Test harness=new Pipeline382Test();harness.setup();
        harness.f.plan(70);AtomicInteger calls=new AtomicInteger();
        AtomicBoolean retired=new AtomicBoolean();
        doAnswer(inv->{retired.set(true);return null;}).when(harness.sessions.get(1)).disconnect();
        assertFalse(harness.f.attempt().run(email->{
            int n=calls.incrementAndGet();
            if(n==3)throw new Mailbox.Limited();
            return harness.sessions.get(n-1);
        },4));
        assertTrue(retired.get());assertEquals(3,calls.get());harness.done(70);harness.cleanup();
        verify(harness.sessions.get(1),times(1)).disconnect();
        assertTrue(harness.f.p.getLong(UploadPool.cooldown(EMAIL),0)>System.currentTimeMillis());
    }
    @Test public void interruptedWriteCannotReduceGmailLimitAndReopensAfterOrdinaryLoss(){
        Backfill36Test f=new Backfill36Test();f.setup();
        String key=UploadPool.cooldown(EMAIL);
        UploadPool.recovery(f.p,EMAIL);
        assertTrue(f.p.getLong(key,0)<=System.currentTimeMillis()+UploadPace.PROBE);
        UploadPool.slow(f.p,EMAIL);
        long until=f.p.getLong(key,0);UploadPool.recovery(f.p,EMAIL);
        assertEquals(until,f.p.getLong(key,0));
        UploadPace p=new UploadPace(4,0,UploadPool.QUIET);
        p.sample(300,0,10,20,10);
        assertEquals(1,p.desired(UploadPool.QUIET-1));
        assertEquals(2,p.desired(UploadPool.QUIET));
    }
    @Test public void failedAndRetiredSocketSlotsAreReusableWithoutLosingCancellation()throws Exception{
        JobSockets j=new JobSockets();
        Socket primary=j.createSocket();
        for(int i=0;i<16;i++){
            List<Socket> live=j.beforeLogin();
            Socket abandoned=j.createSocket();j.failedLogin(live);
            assertTrue(abandoned.isClosed());assertFalse(primary.isClosed());
            j.createSocket().close();
        }
        Socket two=j.createSocket(),three=j.createSocket(),four=j.createSocket();
        assertThrows(SocketException.class,j::createSocket);
        j.close();
        for(Socket s:Arrays.asList(primary,two,three,four))assertTrue(s.isClosed());
        assertThrows(SocketException.class,j::createSocket);
    }
}
