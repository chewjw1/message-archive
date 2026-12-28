// SMS Backup+ Private 3.12.1. Synthetic IMAP, no network. Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.os.Looper;
import android.os.SystemClock;
import com.sun.mail.iap.*;
import com.sun.mail.imap.protocol.*;
import java.net.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.WireTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
public class GmailCheck3121Test {
    final Backfill36Test f=new Backfill36Test();
    final GmailCheck job=new GmailCheck(()->{});
    Index idx;
    List<Coverage.Record> records;
    @Before public void setup(){
        f.setup();idx=new Index(f.ctx,EMAIL);
        for(int i=0;i<12;i++)
            assertTrue(idx.reserve(new Match.Stamp(i%2==0?"MMS":"SMS",T+i*1000,Match.sha("example-"+i))));
        records=Coverage.list(idx,0,0,0,0);
        assertEquals(12,records.size());
    }
    @After public void finish(){job.stop();idx.close();Engine.running.set(false);}
    String head(int n){
        Match.Stamp s=records.get(n).stamp;
        return headers(s.kind,""+s.ms,s.key).replace("legacy@",s.key+"@");
    }
    static Response[] found(String ids)throws Exception{
        return new Response[]{new IMAPResponse("* SEARCH"+ids),ok()};
    }
    String replies(){
        StringBuilder search=new StringBuilder("* SEARCH"),rows=new StringBuilder();
        for(int i=0;i<12;i++){
            search.append(" ").append(70+i);
            String one=fetch(3,i+1,70+i,head(i));
            rows.insert(0,one.substring(0,one.indexOf("A3 OK")));
        }
        return flags()+examine(1,590000)+search+"\r\nA2 OK search\r\n"+rows+"A3 OK headers\r\n"+
            examine(4,1200)+"* SEARCH\r\nA5 OK search\r\n"+examine(6,52)+"* SEARCH\r\nA7 OK search\r\n";
    }
    @Test public void fullPageUsesThreeIndexedSearchesOneReadOnlyFetchAndNoScan()throws Exception{
        Session s=new Session();
        String result=job.run(idx,records,null,group->s.protocol(replies()));
        assertEquals("12 of 12 confirmed in Gmail.",result);
        assertEquals(0,idx.unknown());assertEquals(0,idx.total("checkpoint"));
        assertEquals(12,idx.total("inspection"));
        assertEquals(3,s.sent().split("UID SEARCH X-GM-RAW",-1).length-1);
        assertEquals(1,s.sent().split("UID FETCH",-1).length-1);
        assertTrue(s.sent().contains("BODY.PEEK[HEADER.FIELDS"));
        for(Coverage.Record r:records){
            assertTrue(s.sent().contains("rfc822msgid:"+r.stamp.key+"@sms-backup-plus.local"));
            assertFalse(idx.reserve(r.stamp));
        }
        for(String v:new String[]{"SEARCH HEADER","APPEND ","STORE ","EXPUNGE ","SELECT ","BODY[TEXT]"})
            assertFalse(s.sent(),s.sent().contains(v));
    }
    @Test public void matchingHeaderDoesNotClearExistingConflictOrCountAsConfirmed()throws Exception{
        idx.db().execSQL("UPDATE seen SET state='conflict' WHERE slot=?",new Object[]{records.get(0).stamp.slot});
        String result=job.run(idx,Coverage.list(idx,0,0,0,0),null,g->new Session().protocol(replies()));
        assertEquals("11 of 12 confirmed in Gmail.",result);
        assertEquals("conflict",Coverage.list(idx,0,0,0,0).get(0).state);
        assertFalse(idx.reserve(records.get(0).stamp));
    }
    @Test public void changedMailboxEpochDoesNotAcceptMatchingReadback()throws Exception{
        String changed=replies().replace("A3 OK headers","* OK [UIDVALIDITY 6] changed\r\nA3 OK headers");
        assertThrows(Match.Stop.class,()->job.run(idx,records,null,g->new Session().protocol(changed)));
        assertEquals(0,idx.total("inspection"));assertEquals(12,idx.unknown());
    }
    @Test public void missKeepsVerifiedEvidenceAndPendingReservations()throws Exception{
        idx.confirm(records.get(0).stamp);
        IMAPProtocol p=f.server();
        doReturn(found("")).when(p).command(startsWith("UID SEARCH "),isNull());
        job.run(idx,Coverage.list(idx,1,0,0,0),null,group->p);
        assertEquals(0,job.found);assertEquals(11,idx.unknown());
        assertEquals("verified",Coverage.list(idx,1,0,0,0).get(0).state);
        for(Coverage.Record r:records)assertFalse(idx.reserve(r.stamp));
    }
    @Test public void duplicateWrongTimeOutsideAndWrongKeyStayHeld()throws Exception{
        IMAPProtocol p=f.server();
        doReturn(found(" 8 9 10 11 12"),found(" 22 23"),found("")).when(p).command(startsWith("UID SEARCH "),isNull());
        Response[] first={row(1,8,head(0)),row(2,9,head(0)),
            row(3,10,head(1).replace(""+records.get(1).stamp.ms,""+T)),
            row(4,11,head(2).replace("key: "+records.get(2).stamp.key,"key: "+Match.sha("changed"))),
            row(5,12,head(3)),ok()};
        Response[] second={row(1,22,head(3)),row(2,23,head(4)),ok()};
        doReturn(first).doReturn(second).when(p).command(startsWith("UID FETCH "),isNull());
        job.run(idx,records,null,group->p);
        assertEquals(12,idx.unknown());assertEquals(0,job.found);
        List<Coverage.Record> rows=Coverage.list(idx,0,0,0,0);
        for(int n=0;n<4;n++)assertEquals(Coverage.Outcome.MULTIPLE.text,rows.get(n).last);
        assertEquals(Coverage.Outcome.OUTSIDE.text,rows.get(4).last);
    }
    @Test public void partialReadbackOrConflictingIdDoesNotConfirmAnyRow()throws Exception{
        for(int n=0;n<2;n++){
            IMAPProtocol p=f.server();
            doReturn(found(" 2 3")).when(p).command(startsWith("UID SEARCH "),isNull());
            Response[] response=n==0?new Response[]{row(1,2,head(0)),ok()}:
                new Response[]{row(1,2,head(0)),row(2,3,head(1).replace("@sms-backup-plus.local","@wrong.local")),ok()};
            doReturn(response).when(p).command(startsWith("UID FETCH "),isNull());
            assertThrows(Match.Stop.class,()->new GmailCheck(()->{}).run(idx,records,null,group->p));
            assertEquals(12,idx.unknown());assertEquals(0,idx.total("inspection"));
        }
    }
    @Test public void stalledFirstSearchClosesSocketAndRetriesOnceInSmallerGroups()throws Exception{
        AtomicInteger connects=new AtomicInteger(),calls=new AtomicInteger();
        IMAPProtocol slow=f.server(),ready=f.server();
        doAnswer(inv->{
            assertTrue(job.display(2).contains("Searching All Mail (1/3)"));
            job.watch(SystemClock.elapsedRealtime()+GmailCheck.WAIT+10);
            throw new ConnectionException("synthetic closed socket");
        }).when(slow).command(startsWith("UID SEARCH "),isNull());
        doAnswer(inv->{
            String cmd=inv.getArgument(0);
            assertEquals(3,cmd.split("rfc822msgid:",-1).length-1);
            calls.incrementAndGet();return found("");
        }).when(ready).command(startsWith("UID SEARCH "),isNull());
        List<Socket> sockets=new ArrayList<>();
        job.run(idx,records,null,group->{
            sockets.add(group.createSocket());
            return connects.incrementAndGet()==1?slow:ready;
        });
        assertEquals(2,connects.get());assertEquals(12,calls.get());assertEquals(12,job.checked);
        assertEquals(12,idx.unknown());
        for(Socket s:sockets){for(int i=0;i<50&&!s.isClosed();i++)Thread.sleep(5);assertTrue(s.isClosed());}
    }
    @Test public void secondTimeoutStopsWithoutFalseMissingOrInfiniteReconnect()throws Exception{
        AtomicInteger opens=new AtomicInteger();
        Match.Stop err=assertThrows(Match.Stop.class,()->job.run(idx,records,null,g->{
            opens.incrementAndGet();throw new SocketTimeoutException();
        }));
        assertTrue(err.getMessage().contains("didn’t respond"));assertEquals(2,opens.get());
        assertEquals(12,idx.unknown());assertEquals(0,idx.total("inspection"));
    }
    @Test public void rateLimitAndAccountChangeDoNotRetryOrCommit()throws Exception{
        AtomicInteger opens=new AtomicInteger();
        assertThrows(Match.Stop.class,()->job.run(idx,records,null,g->{
            opens.incrementAndGet();throw new Mailbox.Limited();
        }));
        assertEquals(1,opens.get());
        AtomicBoolean changed=new AtomicBoolean();
        GmailCheck monitor=new GmailCheck(()->{if(changed.get())throw new Match.Stop("changed");});
        IMAPProtocol p=f.server();
        doAnswer(inv->{changed.set(true);return found("");}).when(p).command(startsWith("UID SEARCH "),isNull());
        assertThrows(Match.Stop.class,()->monitor.run(idx,records,null,g->p));
        assertEquals(0,idx.total("inspection"));assertEquals(12,idx.unknown());
    }
    @Test public void legacySearchUsesNarrowDatesWithoutDestroyingOldEvidence()throws Exception{
        Match.Stamp old=new Match.Stamp("MMS",T+200000,"");
        idx.page("All",5,10,1,1,Collections.singletonList(old));
        Coverage.Record record=Coverage.list(idx,2,old.ms,old.ms,0).get(0);
        Session s=new Session();
        String empty=flags()+examine(1,300000)+"* SEARCH\r\nA2 OK done\r\n"+
            examine(3,50)+"* SEARCH\r\nA4 OK done\r\n"+examine(5,23)+"* SEARCH\r\nA6 OK done\r\n";
        job.run(idx,Collections.singletonList(record),null,g->s.protocol(empty));
        assertTrue(s.sent().contains(" SINCE "));assertTrue(s.sent().contains(" BEFORE "));
        assertEquals(record.state,Coverage.list(idx,2,old.ms,old.ms,0).get(0).state);
        assertTrue(idx.has(old.slot));
    }
    void press(Design37Test ui,CoverageActivity a){
        ui.click(a,"Check 12 messages");
        AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void checkButtonCanStopBlockedReadThenCheckAllTwelveOnSameScreen()throws Exception{
        Design37Test ui=new Design37Test();ui.init();
        CountDownLatch waiting=new CountDownLatch(1);
        try(ActivityController<CoverageActivity> controller=Robolectric.buildActivity(CoverageActivity.class).setup()){
            CoverageActivity screen=controller.get();ui.await(screen,"Check 12 messages");
            screen.connect=group->{
                Socket socket=group.createSocket();waiting.countDown();
                for(int i=0;i<400&&!socket.isClosed();i++)Thread.sleep(5);
                assertTrue(socket.isClosed());throw new SocketException();
            };
            press(ui,screen);assertTrue(waiting.await(5,TimeUnit.SECONDS));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertNotNull(ui.find(screen,"Stop checking"));assertTrue(Engine.running.get());
            ui.click(screen,"Stop checking");ui.await(screen,"Check 12 messages");
            assertFalse(Engine.running.get());
            assertNotNull(ui.find(screen,"Check stopped.\n0 results saved."));
            screen.connect=group->new Session().protocol(replies());
            press(ui,screen);ui.await(screen,"12 of 12 confirmed in Gmail.");
            assertFalse(Engine.running.get());assertEquals(0,idx.unknown());
        }finally{ui.reset();}
    }
}
