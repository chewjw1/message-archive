package sms.backup.plus.service;

import android.content.Context;
import android.database.MatrixCursor;
import com.sun.mail.iap.*;
import com.sun.mail.imap.AppendUID;
import com.sun.mail.imap.protocol.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import sms.backup.plus.mail.DataType;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.mail.Flags;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
public class ArchiveSafetyTest {
    static final long T=1780000000123L;
    static final String EMAIL="owner@example.test";
    Context context;
    Index index;
    IMAPProtocol p;
    Mailbox box;
    @Before public void setup()throws Exception{
        context=RuntimeEnvironment.getApplication();
        index=new Index(context,EMAIL);
        p=mock(IMAPProtocol.class);
        box=new Mailbox(p,index,s->{});
    }
    @After public void after(){index.close();}
    static String headers(String type,String date,String key){
        return "X-smssync-version: 1576\r\nX-smssync-date: "+date+"\r\nX-smssync-datatype: "+type+"\r\n"+
            (key==null?"":"X-smssync-key: "+key+"\r\n")+"Message-ID: <legacy@sms-backup-plus.local>\r\n\r\n";
    }
    static Match.Stamp parse(String s)throws Exception{return Match.parse(new ByteArrayInputStream(s.getBytes(StandardCharsets.US_ASCII)),-1);}
    static FetchResponse row(int seq,long uid,String body)throws Exception{
        return new FetchResponse(new IMAPResponse("* "+seq+" FETCH (UID "+uid+" BODY[HEADER.FIELDS (X-SMSSYNC-DATE X-SMSSYNC-DATATYPE X-SMSSYNC-KEY MESSAGE-ID)] {"+body.length()+"}\r\n"+body+")"));
    }
    static MailboxInfo info(int n)throws Exception{
        MailboxInfo info=new MailboxInfo(new Response[0]);info.total=n;info.uidvalidity=5;info.uidnext=3000000;return info;
    }
    static Response ok(){return new Response("A9 OK complete");}
    static Match.Stamp item(){return new Match.Stamp("SMS",T,Match.sha("a"));}
    @Test public void legacySecondsAndMillisecondsShareTimeButCallsAreIndependent()throws Exception{
        Match.Stamp sms=parse(headers("SMS",""+T,null)),mms=parse(headers("MMS",""+(T/1000),null));
        assertEquals(sms.slot,mms.slot);
        assertNotEquals(sms.slot,parse(headers("CALLLOG",""+T,null)).slot);
        assertEquals(sms.slot,parse(headers("rcs",""+T,null)).slot);
        assertNull(parse("Message-ID: <id@other.test>\r\n\r\n"));
        assertThrows(Match.Stop.class,()->parse(headers("SMS","bad",null)));
        assertThrows(Match.Stop.class,()->parse("X-smssync-date: "+T+"\r\n"+headers("SMS",""+(T+1),null)));
    }
    @Test public void contentKeyIgnoresLocalIdAndNormalizesPhones(){
        String a=Match.id("SMS",T,"+1(503) 555-1234","1","abc");
        assertEquals(a,Match.id("SMS",T,"5035551234","1","abc"));
        assertNotEquals(a,Match.id("SMS",T,"5035551234","1","xyz"));
    }
    @Test public void completePagesOnlyAndDurableCheckpoints()throws Exception{
        Response r1=row(1,23,headers("SMS",""+T,null)),r2=row(2,40,"Message-ID: <unrelated@test>\r\n\r\n");
        when(p.fetch(1,2,Mailbox.FIELDS)).thenReturn(new Response[]{r1,ok()},new Response[]{r1,r2,ok()});
        assertThrows(Match.Stop.class,()->box.folder("All","All",info(2)));
        assertEquals(0,index.total("seen"));
        assertEquals(0,index.check("All",5).uid);
        assertEquals(1,box.folder("All","All",info(2)));
        assertEquals(40,index.check("All",5).uid);
        assertEquals(0,index.check("All",6).uid);
        assertTrue(index.has(item().slot));
        assertFalse(index.reserve(item()));
        assertEquals("Overlapping timestamp",index.existing("MMS",T-123));
        assertNull(index.existing("CALLLOG",T));
        verify(p,never()).appenduid(anyString(),any(),any(),any());
    }
    @Test public void overlappingPagesDoNotAdvance()throws Exception{
        when(p.fetch(1,2,Mailbox.FIELDS)).thenReturn(new Response[]{row(1,7,headers("SMS",""+T,null)),row(2,7,"\r\n"),ok()});
        assertThrows(Match.Stop.class,()->box.folder("All","All",info(2)));
        assertEquals(0,index.check("All",5).uid);
    }
    @Test public void retryAfterCrashStaysHeldEvenAcrossReopen()throws Exception{
        assertTrue(index.reserve(item()));
        index.close();index=new Index(context,EMAIL);
        assertEquals(1,index.unknown());
        assertFalse(index.reserve(item()));
        assertEquals("Unconfirmed upload",index.existing("SMS",T));
        index.page("All",5,10,1,1,Collections.singletonList(item()));
        assertEquals(0,index.unknown());
        assertFalse(index.reserve(item()));
        try(Index other=new Index(context,"other@example.test")){assertFalse(other.has(item().slot));}
    }
    @Test public void previewApprovalIsPerExactContent()throws Exception{
        assertTrue(index.propose(item()));
        assertFalse(index.propose(new Match.Stamp("MMS",T-123,"b")));
        assertTrue(index.approved(item()));
        assertFalse(index.approved(new Match.Stamp("SMS",T,"wrong")));
        index.clearPlan();
        assertFalse(index.approved(item()));
    }
    @Test public void movedDateWithSameRowAndNumberIsHeld()throws Exception{
        Match.Stamp old=parse("X-smssync-id: 77\r\nX-smssync-address: +1 503-555-1234\r\n"+headers("SMS",""+T,null));
        index.page("All",5,1,1,1,Collections.singletonList(old));
        Match.Stamp later=new Match.Stamp("SMS",T+3600000,"other",Match.legacy("SMS","77","5035551234"));
        assertTrue(index.legacyMatch(later));
        assertFalse(index.reserve(later));
        assertFalse(index.legacyMatch(new Match.Stamp("SMS",T+3600000,"other",Match.legacy("SMS","77","5035551235"))));
    }
    @Test public void unknownKindProtectsBothFamilies()throws Exception{
        index.page("All",5,2,1,1,Collections.singletonList(parse(headers("OLD",""+T,null))));
        assertTrue(index.has(Match.slot(true,T)));assertTrue(index.has(Match.slot(false,T)));
    }
    @Test public void simulatedLostAckCannotAppendTwice()throws Exception{
        File f=wire();
        when(p.examine("SMS")).thenReturn(info(1));
        when(p.appenduid(eq("SMS"),any(Flags.class),any(Date.class),any(Literal.class))).thenReturn(null);
        assertThrows(Match.Stop.class,()->box.write(item(),f));
        assertFalse(box.write(item(),f));
        assertEquals(1,index.unknown());
        verify(p,times(1)).appenduid(eq("SMS"),any(),any(),any());
    }
    @Test public void verifiedUploadIsIdempotent()throws Exception{
        File f=wire();
        when(p.examine("SMS")).thenReturn(info(1));
        when(p.appenduid(eq("SMS"),any(),any(),any())).thenReturn(new AppendUID(5,22));
        when(p.command(startsWith("UID FETCH 22"),isNull())).thenReturn(new Response[]{row(4,22,headers("SMS",""+T,item().key)),ok()});
        assertTrue(box.write(item(),f));
        assertFalse(box.write(item(),f));
        assertEquals(0,index.unknown());
        verify(p,times(1)).appenduid(eq("SMS"),any(),any(),any());
    }
    @Test public void mismatchedReceiptIsHeld()throws Exception{
        File f=wire();
        when(p.examine("SMS")).thenReturn(info(1));
        when(p.appenduid(eq("SMS"),any(),any(),any())).thenReturn(new AppendUID(5,22));
        when(p.command(startsWith("UID FETCH 22"),isNull())).thenReturn(new Response[]{row(4,22,headers("SMS",""+T,"wrong")),ok()});
        assertThrows(Match.Stop.class,()->box.write(item(),f));
        assertEquals(1,index.unknown());
        assertFalse(box.write(item(),f));
    }
    File wire()throws Exception{
        File f=new File(context.getCacheDir(),"test.eml");
        try(FileOutputStream out=new FileOutputStream(f)){out.write(1);}return f;
    }
    @Test public void realBeta9SmsMimeRoundTrip()throws Exception{
        Device phone=new Device(context,EMAIL);
        MatrixCursor c=new MatrixCursor(new String[]{"_id","address","date","type","body","thread_id","read","status","protocol","service_center"});
        c.addRow(new Object[]{17,"+15035550126",T,1,"Hello test ✓\nsecond line","13",1,0,0,"+15551234"});c.moveToFirst();
        Device.Prepared q=phone.prepare(c,DataType.SMS,T);
        assertNotNull(q);
        q.save(phone.temp);
        String data=new String(java.nio.file.Files.readAllBytes(phone.temp.toPath()),StandardCharsets.US_ASCII);
        assertTrue(data.contains("sms-backup-plus.local"));
        assertTrue(data.contains("Hello"));
        assertEquals(q.stamp.key,parse(data).key);
    }
    @Test public void realBeta9CallMimeRoundTrip()throws Exception{
        Device phone=new Device(context,EMAIL);
        MatrixCursor c=new MatrixCursor(new String[]{"_id","number","duration","date","type"});
        c.addRow(new Object[]{11,"+15035550127",72,T,2});c.moveToFirst();
        Device.Prepared q=phone.prepare(c,DataType.CALLLOG,T);
        q.save(phone.temp);
        assertEquals("CALLLOG",q.stamp.kind);
    }
}
