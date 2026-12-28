// SMS Archive 4.0. Synthetic IMAP transcripts and local Android databases only.
package sms.backup.plus.service;

import android.content.Context;
import android.content.SharedPreferences;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.protocol.IMAPProtocol;
import java.io.*;
import java.nio.file.Files;
import java.time.Duration;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import sms.backup.plus.mail.DataType;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.Backfill36Test.ALL;
import static sms.backup.plus.service.WireTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class SmallArchiveTest {
    private Context ctx;
    private Index idx;
    private Session wire;
    private static final String ONE=headers("SMS",""+T,item().key);

    @Before public void open(){
        ctx=RuntimeEnvironment.getApplication();
        idx=new Index(ctx,EMAIL);
        Engine.stop=false;Engine.running.set(false);
    }
    @After public void close(){idx.close();Engine.stop=false;Engine.running.set(false);}
    private void reopen(){idx.close();idx=new Index(ctx,EMAIL);}
    private Mailbox server(String replies)throws Exception{
        wire=new Session();
        return new Mailbox(wire.protocol(replies),idx,msg->{});
    }
    private void noWrite(){
        for(String word:new String[]{"CREATE ","APPEND ","STORE ","EXPUNGE","DELETE ","RENAME "})
            assertFalse(wire.sent(),wire.sent().contains(word));
    }
    static String empty(){
        return flags()+examine(1,0)+examine(2,0)+examine(3,0)+examine(4,0);
    }
    static String one(){
        return flags()+examine(1,1)+examine(2,1)+fetch(3,1,8,ONE)+examine(4,0)+examine(5,0);
    }

    @Test public void blankGmailNeedsExplicitScanThenCanWriteOnceAndMatchAfterRestart()throws Exception{
        try(Mailbox b=server(empty())){
            assertThrows(Mailbox.MissingIndex.class,()->b.scan(true,false));
            assertFalse(idx.check(ALL,5).present);noWrite();
        }
        try(Mailbox b=server(empty())){
            b.scan(true,false,true);
            assertTrue(idx.check(ALL,5).present);assertEquals(0,idx.check(ALL,5).uid);
            assertFalse(wire.sent().contains("FETCH"));noWrite();
        }
        reopen();
        String replies=empty()+examine(5,0)+"+ Ready\r\nA6 OK [APPENDUID 5 8] appended\r\n"+fetch(7,1,8,ONE);
        try(Mailbox b=server(replies)){
            b.scan(true,false);noWrite();
            File f=new File(ctx.getCacheDir(),"first.eml");
            Files.write(f.toPath(),ONE.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            assertTrue(b.write(item(),f));assertFalse(b.write(item(),f));
            assertEquals(1,wire.sent().split("APPEND ",-1).length-1);
            assertTrue(wire.sent().contains("UID FETCH 8"));
            assertTrue(f.delete());
        }
        reopen();
        try(Mailbox b=server(one())){
            b.scan(true,false);
            assertEquals(8,idx.check(ALL,5).uid);assertEquals(0,idx.unknown());
            assertEquals("matched",idx.existing("SMS",T));assertFalse(idx.reserve(item()));noWrite();
        }
    }
    @Test public void emptyAllDoesNotSkipJunkOrDeletedEvidence()throws Exception{
        String replies=flags()+examine(1,0)+examine(2,0)+examine(3,1)+fetch(4,1,8,ONE)+examine(5,0);
        try(Mailbox b=server(replies)){
            b.scan(true,false,true);
            assertEquals("In Spam or Trash",idx.existing("SMS",T));assertFalse(idx.reserve(item()));noWrite();
        }
    }
    @Test public void emptyAllCheckpointRequiresBothOtherFoldersAndCorrectGeneration()throws Exception{
        try(Mailbox b=server(empty().replace(examine(4,0),examine(4,0).replace("UIDNEXT 20005","UIDNEXT 0")))){
            assertThrows(Match.Stop.class,()->b.scan(true,false,true));
            assertFalse(idx.check(ALL,5).present);noWrite();
        }
        try(Mailbox b=server(empty())){b.scan(true,false,true);}
        reopen();
        try(Mailbox b=server(empty().replace("UIDVALIDITY 5","UIDVALIDITY 8"))){
            assertThrows(Mailbox.MissingIndex.class,()->b.scan(true,false));
            assertFalse(idx.check(ALL,8).present);assertTrue(idx.check(ALL,5).present);noWrite();
        }
    }
    @Test public void tinyExistingArchiveDoesNotOfferItsMessagesTwice()throws Exception{
        try(Mailbox b=server(one())){
            b.scan(true,false,true);noWrite();
            assertTrue(idx.knownIdentity(item()));assertFalse(idx.reserve(item()));
            assertTrue(idx.populated("SMS"));
        }
        reopen();
        String same=flags()+examine(1,1)+examine(2,1)+"* 1 FETCH (UID 8)\r\nA3 OK uid\r\n"+examine(4,0)+examine(5,0);
        try(Mailbox b=server(same)){
            b.scan(true,false);assertFalse(idx.reserve(item()));
            assertEquals(1,idx.total("seen"));assertFalse(wire.sent().contains("BODY.PEEK"));noWrite();
        }
        try(Mailbox b=server(empty())){
            assertThrows(Match.Stop.class,()->b.scan(true,false,true));
            assertEquals(8,idx.check(ALL,5).uid);assertFalse(idx.reserve(item()));noWrite();
        }
    }
    @Test public void emptyCallsAndMixedSourcesAreUsable()throws Exception{
        try(Mailbox b=server(empty())){
            b.scan(false,true,true);
            assertTrue(wire.sent().contains("Call log"));assertFalse(wire.sent().contains("EXAMINE SMS"));noWrite();
        }
        String mixed=flags()+examine(1,1)+examine(2,0)+examine(3,1)+fetch(4,1,8,ONE)+examine(5,0)+examine(6,0);
        try(Mailbox b=server(mixed)){
            b.scan(true,true);assertTrue(idx.populated("SMS"));assertFalse(idx.populated("Call log"));noWrite();
        }
    }
    @Test public void allFourPossibleImapLimitsStopBothChecksBeforeMailWrites()throws Exception{
        for(int cap:new int[]{1000,2000,5000,10000}){
            try(Mailbox b=server(flags()+examine(1,1)+examine(2,cap))){
                Match.Stop stop=assertThrows(Match.Stop.class,()->b.scan(true,false,true));
                assertTrue(stop.getMessage().contains("folder size"));assertFalse(wire.sent().contains("FETCH"));noWrite();
            }
            for(int i=0;i<3;i++){
                InventoryWire.Folder[] fs=new InventoryScan39Test.Fake().folders();
                fs[i]=new InventoryWire.Folder(""+i,5,cap+74,cap);
                assertThrows(Match.Stop.class,()->InventoryRun.validate(fs));
            }
            for(int n:new int[]{cap-1,cap+1})GmailFolders.checkLimit(n,n);
        }
        for(int field:new int[]{3,4}){
            try(Mailbox b=server(empty().replace(examine(field,0),examine(field,2000)))){
                assertThrows(Match.Stop.class,()->b.scan(true,false,true));
                assertFalse(idx.check(ALL,5).present);noWrite();
            }
        }
    }
    @Test public void exactlyTenThousandUnderSmsIsFineWhenAllMailIsLarger()throws Exception{
        idx.page(ALL,5,13200,11000,10000,Collections.emptyList());
        String replies=flags()+examine(1,10000)+examine(2,11000)+
            "* 11000 FETCH (UID 13200)\r\nA3 OK UID\r\n"+examine(4,0)+examine(5,0);
        try(Mailbox b=server(replies)){b.scan(true,false);assertTrue(idx.populated("SMS"));noWrite();}
    }
    @Test public void hiddenOrAmbiguousFoldersAndMissingCountsAreNeverEmpty()throws Exception{
        for(String bad:new String[]{empty().replace("\\Trash","\\Other"),
                empty().replace("\\Junk","\\All \\Junk"),empty().replace("* 0 EXISTS\r\n",""),
                empty().replace("UIDVALIDITY 5","UIDVALIDITY 0"),empty().replace("UIDNEXT 20005","UIDNEXT 0"),
                flags()+examine(1,2)+examine(2,1)}){
            try(Mailbox b=server(bad)){
                assertThrows(Match.Stop.class,()->b.scan(true,false,true));noWrite();
                assertEquals(0,idx.total("checkpoint"));
            }
        }
    }
    @Test public void anEmptyResponseCannotEraseAnEarlierNonemptyAllMail()throws Exception{
        idx.page(ALL,5,8,1,1,Collections.singletonList(item()));
        try(Mailbox b=server(empty())){
            assertThrows(Match.Stop.class,()->b.scan(true,false,true));
            assertEquals(8,idx.check(ALL,5).uid);assertTrue(idx.knownIdentity(item()));noWrite();
        }
    }
    @Test public void lostFirstReceiptRecoversOnAnEmptyArchiveAfterAnEightHourInterruption()throws Exception{
        Backfill36Test f=new Backfill36Test();f.setup();f.sms.count=12;
        try(Mailbox b=server(empty())){
            b.scan(true,false,true);
            new Engine(ctx,Engine.PREVIEW,()->false,x->{}).inspect(DataType.SMS,new Device(ctx,EMAIL),idx,null);
            assertEquals(12,idx.total("plan"));noWrite();
        }
        f.p.edit().putLong("proposed",12).putString("ready",f.scope).putString("approved",f.scope).commit();
        f.startNew();
        IMAPProtocol first=f.server();
        doReturn(info(0)).when(first).examine(ALL);doReturn(info(0)).when(first).examine("SMS");
        f.crashAt=1;
        assertThrows(Backfill36Test.Death.class,()->f.attempt().run(a->first));
        assertEquals(1,f.sent.size());
        Match.Stamp pending=f.sent.get(0);
        ShadowSystemClock.advanceBy(Duration.ofHours(8));
        reopen();
        assertEquals(1,idx.unknown());assertFalse(idx.reserve(pending));
        assertTrue(f.attempt().run(a->{throw new java.net.SocketTimeoutException();}));
        assertEquals(1,f.sent.size());
        IMAPProtocol back=f.server();
        doReturn(info(1)).when(back).examine(ALL);doReturn(info(1)).when(back).examine("SMS");
        doReturn(new Response[]{row(1,13,headers(pending.kind,""+pending.ms,pending.key)),ok()})
                .when(back).fetch(eq(1),eq(1),anyString());
        assertFalse(f.attempt().run(a->back));
        assertFalse(f.p.getString(Backfill.NOTE,""),Backfill.exists(f.p));
        assertEquals(12,f.sent.size());assertEquals(12,f.sent.stream().map(x->x.slot).distinct().count());
        assertEquals(0,idx.unknown());assertEquals(12,idx.total("seen"));
        for(Match.Stamp record:f.sent)assertFalse(idx.reserve(record));
    }
    @Test public void partialOrChangedHeadersMustNotAdvanceEvenOneMessage()throws Exception{
        for(String replies:new String[]{one().replace("] {","]<0> {"),one().replace("A3 OK","* VANISHED 1\r\nA3 OK"),
                one().replace("A3 OK","* OK [UIDVALIDITY 12] changed\r\nA3 OK"),
                one().replace("UID 8 BODY","UID 8 UID 9 BODY")}){
            try(Mailbox b=server(replies)){
                assertThrows(Match.Stop.class,()->b.scan(true,false,true));
                assertFalse(idx.check(ALL,5).present);assertFalse(idx.has(item().slot));noWrite();
            }
        }
    }
    @Test public void eightHourSummarySeparatesAttemptsFromConfirmedUploads()throws Exception{
        SharedPreferences p=Vault.prefs(ctx);
        p.edit().putLong("auto",T-1).putString("sealed","synthetic").commit();
        assertTrue(AutoRuns.recent(p,T).contains("No scheduled attempts"));
        AutoRuns.begin(p,T-1,T).end(T+1,77,AutoRuns.Outcome.OK);
        AutoRuns.begin(p,T-1,T+2).end(T+3,4,AutoRuns.Outcome.OK);
        AutoRuns.begin(p,T-1,T+4).end(T+5,2,AutoRuns.Outcome.RETRY);
        AutoRuns.begin(p,T-1,T+6);
        AutoRuns.begin(p,T-1,T+8).end(T+9,0,AutoRuns.Outcome.CHECK);
        String summary=AutoRuns.recent(p,T+8*3600000L);
        assertTrue(summary,summary.contains("1 of 4 completed"));assertTrue(summary.contains("6 uploads confirmed"));
        assertTrue(summary.contains("1 interrupted"));assertTrue(summary.contains("1 need review"));
        assertFalse(summary.contains(EMAIL));assertFalse(summary.contains("synthetic"));
        for(int i=0;i<20;i++)AutoRuns.begin(p,T-1,T+100+i).end(T+200+i,1,AutoRuns.Outcome.OK);
        assertTrue(AutoRuns.recent(p,T+300).contains("latest 12 attempts"));
    }
    @Test public void previouslyPopulatedDatabaseAddsGuardWithoutLosingPendingOrPlan()throws Exception{
        idx.page(ALL,5,42,6,1,Collections.singletonList(item()));
        Match.Stamp pending=new Match.Stamp("SMS",T+5000,Match.sha("test pending"));
        assertTrue(idx.propose(pending));assertTrue(idx.reserve(pending));
        idx.db().execSQL("DROP TABLE populated_label");
        reopen();
        assertEquals(42,idx.check(ALL,5).uid);assertEquals(1,idx.total("plan"));
        assertEquals(1,idx.unknown());assertFalse(idx.reserve(item()));assertFalse(idx.reserve(pending));
        assertFalse(idx.populated("Call log"));idx.rememberLabel("Call log");
        reopen();assertTrue(idx.populated("Call log"));assertEquals(1,idx.unknown());
    }
}
