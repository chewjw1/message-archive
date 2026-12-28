// SMS Backup+ Private 3.8.2. Synthetic network only. Apache-2.0.
package sms.backup.plus.service;

import com.sun.mail.iap.*;
import com.sun.mail.imap.AppendUID;
import com.sun.mail.imap.protocol.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.Backfill36Test.ALL;
import static sms.backup.plus.service.Backfill36Test.COUNT;
import static sms.backup.plus.service.Backfill.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Pipeline382Test {
    final Backfill36Test f=new Backfill36Test();
    final AtomicInteger opened=new AtomicInteger(),concurrent=new AtomicInteger(),peak=new AtomicInteger();
    final AtomicInteger fetches=new AtomicInteger(),largest=new AtomicInteger(),appends=new AtomicInteger();
    final List<Match.Stamp> delivered=Collections.synchronizedList(new ArrayList<>());
    final Set<Long> slots=ConcurrentHashMap.newKeySet();
    final List<IMAPProtocol> sessions=new ArrayList<>();
    final AtomicBoolean deny=new AtomicBoolean(),lose=new AtomicBoolean(),broken=new AtomicBoolean();
    CountDownLatch overlap,third;
    int blockExtra=-1,pauseAt=-1;
    boolean reconcile,dropConnection,dropRead;
    @Before public void setup()throws Exception{
        f.setup();
        for(int i=0;i<4;i++)sessions.add(stub());
    }
    @After public void cleanup(){
        assertNull(Transfer.live);
        for(int i=0;i<4;i++)assertFalse(new File(f.ctx.getCacheDir(),"archive-part-"+i+".tmp").exists());
        assertFalse(new File(f.ctx.getCacheDir(),"append.tmp").exists());
    }
    private IMAPProtocol stub()throws Exception{
        IMAPProtocol session=f.server();
        Map<Long,Match.Stamp> owned=new HashMap<>();
        AtomicBoolean inUse=new AtomicBoolean();
        doAnswer(call->{
            assertTrue("parallel actions shared one connection",inUse.compareAndSet(false,true));
            int active=concurrent.incrementAndGet();
            peak.accumulateAndGet(active,Math::max);
            try{
                int n=appends.incrementAndGet();
                if(overlap!=null&&n<=2){
                    overlap.countDown();
                    assertTrue("no overlap on first two messages",overlap.await(5,TimeUnit.SECONDS));
                }
                if(third!=null){
                    if(n==1)assertTrue("blocked behind one slow transfer",third.await(5,TimeUnit.SECONDS));
                    if(n==3)third.countDown();
                }
                if(deny.compareAndSet(true,false))
                    throw new CommandFailedException(new Response("A7 NO [UNAVAILABLE] rate limit"));
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                Literal literal=call.getArgument(3);
                literal.writeTo(bytes);
                assertEquals(literal.size(),bytes.size());
                ByteArrayInputStream in=new ByteArrayInputStream(bytes.toByteArray());
                Match.Stamp s=Match.parse(in,-1);
                assertNotNull(s);
                assertTrue("a different lane's payload was reused",slots.add(s.slot));
                long uid=700000+n;
                owned.put(uid,s);delivered.add(s);
                if(n==pauseAt)Backfill.stop(f.ctx,f.id,false);
                if(lose.compareAndSet(true,false)){
                    if(dropConnection)throw new ConnectionException("lost during APPEND");
                    return null;
                }
                Thread.sleep(5);
                return new AppendUID(5,uid);
            }finally{concurrent.decrementAndGet();inUse.set(false);}
        }).when(session).appenduid(anyString(),any(),any(),any());
        doAnswer(call->{
            assertTrue(inUse.compareAndSet(false,true));
            try{
                fetches.incrementAndGet();
                String command=call.getArgument(0);
                String[] ids=command.split(" ")[2].split(",");
                largest.accumulateAndGet(ids.length,Math::max);
                List<Response> result=new ArrayList<>();
                for(String id:ids){
                    long uid=Long.parseLong(id);
                    Match.Stamp s=owned.get(uid);
                    assertNotNull("wrong session receipt",s);
                    if(broken.compareAndSet(true,false)){
                        if(dropRead)throw new ConnectionException("lost during verification");
                        continue;
                    }
                    result.add(0,row((int)uid,uid,headers(s.kind,""+s.ms,s.key)));
                }
                result.add(ok());Thread.sleep(2);
                return result.toArray(new Response[0]);
            }finally{inUse.set(false);}
        }).when(session).command(startsWith("UID FETCH "),isNull());
        return session;
    }
    private boolean run(int count)throws Exception{
        opened.set(0);
        int prev=delivered.size();
        if(reconcile&&prev>0){
            IMAPProtocol first=sessions.get(0);
            doReturn(info(COUNT+prev)).when(first).examine(ALL);
            doAnswer(call->{
                int end=call.getArgument(1);
                assertEquals(COUNT+1,(int)call.getArgument(0));assertEquals(COUNT+prev,end);
                Response[] records=new Response[prev+1];
                for(int j=0;j<prev;j++){
                    Match.Stamp s=delivered.get(j);
                    records[j]=row(COUNT+j+1,610001+j,headers(s.kind,""+s.ms,s.key));
                }
                records[prev]=ok();
                return records;
            }).when(first).fetch(anyInt(),anyInt(),anyString());
        }
        return f.attempt().run(email->{
            int i=opened.incrementAndGet();
            if(i==blockExtra)throw new Mailbox.Limited();
            return sessions.get(i-1);
        },count);
    }
    void done(int n){
        assertFalse(f.p.getString(NOTE,""),exists(f.p));
        assertEquals(n,delivered.size());assertEquals(n,slots.size());
        assertEquals(n,f.p.getLong("backfill.result.verified",-1));
        try(Index idx=new Index(f.ctx,EMAIL)){
            assertEquals(0,idx.unknown());assertEquals(n,new PlanPage.Totals(idx).verified);
        }
    }
    @Test public void twoToFourLanesVerifyUnorderedUidsAndCrossAPage()throws Exception{
        f.plan(112);
        overlap=new CountDownLatch(2);
        assertFalse(run(4));done(112);
        assertEquals(4,opened.get());assertTrue(peak.get()>=2&&peak.get()<=4);
        assertTrue(fetches.get()<=36);assertEquals(4,largest.get());
        for(IMAPProtocol m:sessions)verify(m).disconnect();
        System.out.println("112 synthetic messages, "+fetches+" readbacks, "+peak+" simultaneous APPENDs");
    }
    @Test public void twoSessionsStayWithinCapAndFlushTail()throws Exception{
        f.plan(25);overlap=new CountDownLatch(2);
        assertFalse(run(2));done(25);
        assertEquals(2,peak.get());assertEquals(2,opened.get());assertTrue(fetches.get()<=8);
    }
    @Test public void extraSessionFailureUsesPrimaryOnly()throws Exception{
        f.plan(13);blockExtra=2;
        assertFalse(run(4));done(13);
        assertEquals(2,opened.get());assertEquals(1,peak.get());
        assertTrue(f.p.getLong(UploadPool.cooldown(EMAIL),0)>System.currentTimeMillis());
    }
    @Test public void taggedThrottleRetriesOnlyProvenRejectionAtSingleWidth()throws Exception{
        f.plan(21);deny.set(true);
        assertTrue(run(4));assertTrue(active(f.p,f.id));assertEquals(0,f.p.getLong(DONE,-1));
        assertTrue(f.p.getLong(UploadPool.cooldown(EMAIL),0)>System.currentTimeMillis());
        reconcile=true;assertFalse(run(4));done(21);
        assertEquals(1,opened.get());assertEquals(22,appends.get());
    }
    @Test public void missingAckDoesNotReappendAfterColdReconciliation()throws Exception{
        f.plan(20);lose.set(true);dropConnection=true;
        assertTrue(run(4));assertEquals(0,f.p.getLong(DONE,-1));
        try(Index idx=new Index(f.ctx,EMAIL)){assertTrue(idx.unknown()>0);}
        reconcile=true;assertFalse(run(4));done(20);
        assertEquals(20,appends.get());
    }
    @Test public void incompleteBatchCannotAdvanceCursorOrAuthorizeASingleReplay()throws Exception{
        f.plan(29);broken.set(true);dropRead=true;
        assertTrue(run(4));assertEquals(0,f.p.getLong(DONE,-1));
        try(Index idx=new Index(f.ctx,EMAIL)){assertTrue(idx.unknown()>=4);}
        reconcile=true;assertFalse(run(4));done(29);
        assertEquals(29,appends.get());
    }
    @Test public void isolatedMissingAppendUidLetsAllOtherWorkersFinish()throws Exception{
        f.plan(110);lose.set(true);
        assertFalse(run(4));assertFalse(exists(f.p));
        assertEquals(110,appends.get());assertEquals(110,slots.size());
        assertEquals(109,f.p.getLong("backfill.result.verified",-1));
        assertEquals(1,f.p.getLong("backfill.result.pending",-1));
        assertTrue(Interruptions.display(f.p).contains("Other items can continue"));
        f.startNew();reconcile=true;
        assertFalse(run(4));done(110);assertEquals(110,appends.get());
    }
    @Test public void incompleteGroupRechecksEachUidWithoutReappending()throws Exception{
        f.plan(29);broken.set(true);
        assertFalse(run(4));done(29);
        assertEquals(29,appends.get());assertEquals(4,largest.get());
        assertTrue(fetches.get()>=12);
        assertTrue(f.p.getString("last","").contains("0 automatic retries"));
    }
    @Test public void pauseWithOtherWorkersInFlightReplaysOnlyUnsent()throws Exception{
        f.plan(31);pauseAt=9;
        assertFalse(run(4));assertTrue(exists(f.p));assertFalse(active(f.p,f.id));
        assertEquals("",Backfill.start(f.ctx,f.scope,f.id,true));f.id=f.p.getString(TOKEN,"");
        reconcile=true;assertFalse(run(4));done(31);
        assertEquals(31,appends.get());
    }

    @Test public void availableSessionCanProceedPastOneSlowUpload()throws Exception{
        f.plan(12);third=new CountDownLatch(1);
        assertFalse(run(2));done(12);assertEquals(2,peak.get());
    }
    @Test public void preflightPauseLeavesNoFalsePendingReservation()throws Exception{
        f.plan(11);
        IMAPProtocol one=sessions.get(0);
        doReturn(info(10002)).doAnswer(x->{
            Backfill.stop(f.ctx,f.id,false);return info(10002);
        }).when(one).examine("SMS");
        assertFalse(run(4));assertEquals(0,appends.get());
        try(Index idx=new Index(f.ctx,EMAIL)){
            assertEquals(0,idx.unknown());assertEquals(11,idx.total("plan"));
        }
        assertTrue(exists(f.p));assertFalse(active(f.p,f.id));
    }
    @Test public void acceleratedUpgradeUsesExistingCheckpointAndPartialPage()throws Exception{
        Resume382Test old=new Resume382Test();
        old.setup();old.restoreFixture(false,COUNT);
        assertEquals("",Backfill.start(f.ctx,Backfill.scope(f.ctx),Resume382Test.PREVIOUS,true));
        f.id=f.p.getString(TOKEN,"");
        for(Match.Stamp s:old.f.sent){delivered.add(s);slots.add(s.slot);}
        Match.Stamp last=old.f.sent.get(Resume382Test.ACKED);
        IMAPProtocol m=sessions.get(0);
        doReturn(info(COUNT+1)).when(m).examine(ALL);
        doReturn(new Response[]{row(COUNT+1,610001,headers(last.kind,""+last.ms,last.key)),ok()})
            .when(m).fetch(eq(COUNT+1),eq(COUNT+1),anyString());
        doReturn(info(4)).when(m).examine("[Gmail]/Junk");
        doReturn(info(3)).when(m).examine("[Gmail]/Bin");
        doReturn(row(4,80,"\r\n").getItem(UID.class)).when(m).fetchUID(4);
        doReturn(row(3,72,"\r\n").getItem(UID.class)).when(m).fetchUID(3);
        assertFalse(run(4));done(Resume382Test.TOTAL);
        assertEquals(3,appends.get());assertEquals(2,opened.get());
        verify(m,times(1)).fetch(anyInt(),anyInt(),anyString());
        try(Index idx=new Index(f.ctx,EMAIL)){
            assertEquals(COUNT+Resume382Test.TOTAL,idx.total("seen"));
            assertEquals(610001,idx.check(ALL,5).uid);
            assertEquals(3,idx.total("checkpoint"));
        }
    }
    @Test public void allFourSocketsCloseOnNetworkLoss()throws Exception{
        JobSockets sockets=new JobSockets();
        java.net.Socket[] raw=new java.net.Socket[4];
        for(int i=0;i<4;i++)raw[i]=sockets.createSocket();
        assertThrows(java.net.SocketException.class,sockets::createSocket);
        sockets.cancel();
        for(int k=0;k<100&&!raw[3].isClosed();k++)Thread.sleep(5);
        for(java.net.Socket s:raw)assertTrue(s.isClosed());
        assertThrows(java.net.SocketException.class,sockets::createSocket);
    }
}
