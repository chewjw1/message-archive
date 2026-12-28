// Private 3.8.2. Batch verification against an in-memory IMAP stream. Apache-2.0.
package sms.backup.plus.service;

import com.sun.mail.iap.CommandFailedException;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.AppendUID;
import com.sun.mail.imap.protocol.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
public class Mailbox382Test {
    @Rule public TemporaryFolder dir=new TemporaryFolder();
    private File file;
    private IMAPProtocol server;
    private Mailbox box;
    private final Match.Stamp first=item(), second=new Match.Stamp("MMS",T+1000,Match.sha("b"));

    @Before public void prepare()throws Exception{
        file=dir.newFile("synthetic.eml");
        Files.write(file.toPath(),new byte[]{97,98,99});
        server=mock(IMAPProtocol.class);
        when(server.examine("SMS")).thenReturn(info(20));
        when(server.examine("Call log")).thenReturn(info(10));
        box=new Mailbox(server,null,x->{});
    }
    @After public void close(){box.close();}
    private List<Mailbox.Receipt> pair()throws Exception{
        when(server.appenduid(eq("SMS"),any(),any(),any())).thenReturn(new AppendUID(5,40),new AppendUID(5,45));
        return Arrays.asList(box.append(first,file),box.append(second,file));
    }
    private static String identity(Match.Stamp s){return headers(s.kind,""+s.ms,s.key);}
    private static String fetchLine(int pos,int uid,Match.Stamp s){
        String body=identity(s);
        return "* "+pos+" FETCH (UID "+uid+" BODY[HEADER.FIELDS (X-SMSSYNC-DATE X-SMSSYNC-DATATYPE X-SMSSYNC-KEY)] {"+
            body.length()+"}\r\n"+body+")\r\n";
    }
    @Test public void twoUploadsVerifyOnceEvenOutOfOrderAndAcrossUidGaps()throws Exception{
        WireTest.Session session=new WireTest.Session();
        String replies=WireTest.examine(0,20)+
            "+ Ready\r\nA1 OK [APPENDUID 5 40] appended\r\n"+
            "+ Ready\r\nA2 OK [APPENDUID 5 45] appended\r\n"+
            "* 25 EXISTS\r\n"+fetchLine(25,45,second)+fetchLine(21,40,first)+"A3 OK finished\r\n";
        try(Mailbox worker=new Mailbox(session.protocol(replies),null,x->{})){
            List<Mailbox.Receipt> batch=Arrays.asList(worker.append(first,file),worker.append(second,file));
            assertSame(first,batch.get(0).stamp);
            assertFalse(session.sent().contains("UID FETCH"));
            worker.verify(batch);
            assertFalse(worker.inFlight);
            assertEquals(2,session.sent().split(" APPEND ",-1).length-1);
            assertEquals(1,session.sent().split(" UID FETCH ",-1).length-1);
            assertTrue(session.sent().contains("UID FETCH 40,45 (UID BODY.PEEK[HEADER.FIELDS"));
            assertFalse(session.sent().contains("X-SMSSYNC-ADDRESS"));
        }
    }
    @Test public void entireBatchRejectedForMissingExtraDuplicatedOrWrongHeaders()throws Exception{
        List<Mailbox.Receipt> batch=pair();
        Response a=row(1,40,identity(first)),b=row(2,45,identity(second));
        Response[][] invalid={
            {a,ok()},{a,b,row(3,46,identity(second)),ok()},
            {a,b,b,ok()},{a,row(2,40,identity(first)),ok()},
            {a,row(1,45,identity(second)),ok()},
            {a,row(2,45,identity(first)),ok()},
            {a,row(2,45,headers("SMS",""+second.ms,second.key)),ok()},
            {a,row(2,45,headers("MMS",""+first.ms,second.key)),ok()},
            {a,row(2,45,headers("MMS",""+second.ms,null)),ok()},
            {a,row(2,45,"X-smssync-key: conflicting\r\n"+identity(second)),ok()},
            {a,b,new Response("* OK [UIDVALIDITY 7] changed"),ok()},
            {a,b,ok(),ok()},{a,b,new Response("A2 NO could not fetch")},{a,b}
        };
        for(Response[] replies:invalid){
            when(server.command(startsWith("UID FETCH "),isNull())).thenReturn(replies);
            assertThrows(Match.Stop.class,()->box.verify(batch));
        }
        verify(server,times(2)).appenduid(eq("SMS"),any(),any(),any());
    }
    @Test public void rejectDuplicateMailboxUidAndRepeatedSlotsBeforeFetching()throws Exception{
        when(server.appenduid(eq("SMS"),any(),any(),any())).thenReturn(
            new AppendUID(5,40),new AppendUID(5,40),new AppendUID(5,41));
        Mailbox.Receipt a=box.append(first,file),b=box.append(second,file),c=box.append(first,file);
        assertThrows(Mailbox.Uncertain.class,()->box.verify(Arrays.asList(a,b)));
        assertThrows(Mailbox.Uncertain.class,()->box.verify(Arrays.asList(a,c)));
        assertThrows(Mailbox.Uncertain.class,()->box.verify(Collections.emptyList()));
        verify(server,never()).command(anyString(),any());
    }
    @Test public void rejectsCrossWorkerCrossFolderAndStaleEpochReceipts()throws Exception{
        List<Mailbox.Receipt> batch=pair();
        Mailbox other=new Mailbox(server,null,x->{});
        other.select("SMS");
        assertThrows(Mailbox.Uncertain.class,()->other.verify(batch));
        box.select("Call log");
        assertThrows(Mailbox.Uncertain.class,()->box.verify(batch));
        MailboxInfo reset=info(30);reset.uidvalidity=6;
        when(server.examine("SMS")).thenReturn(reset);
        box.select("SMS");
        assertThrows(Mailbox.Uncertain.class,()->box.verify(batch));
        verify(server,never()).command(anyString(),any());
    }
    @Test public void missingInvalidOrDifferentEpochAppendUidIsNotRefusal()throws Exception{
        when(server.appenduid(eq("SMS"),any(),any(),any())).thenReturn(null,
            new AppendUID(5,0),new AppendUID(5,0x100000000L),new AppendUID(6,48));
        for(int i=0;i<4;i++)assertThrows(Mailbox.Uncertain.class,()->box.append(first,file));
    }
    @Test public void onlyExplicitAppendNoCanReleaseAReservation()throws Exception{
        when(server.appenduid(eq("SMS"),any(),any(),any()))
            .thenThrow(new CommandFailedException(new Response("A2 NO [UNAVAILABLE] rate limit with private detail")))
            .thenThrow(new CommandFailedException(new Response("A3 NO [OVERQUOTA] storage with private detail")))
            .thenThrow(new CommandFailedException(new Response("* NO temporary failure")))
            .thenThrow(new CommandFailedException(new Response("A5 BAD syntax")))
            .thenThrow(new CommandFailedException("NO could not confirm"));
        Mailbox.Refusal limit=assertThrows(Mailbox.Refusal.class,()->box.append(first,file));
        assertTrue(limit.temporary);
        assertFalse(limit.getMessage().contains("private"));
        assertNull(limit.getCause());
        Mailbox.Refusal quota=assertThrows(Mailbox.Refusal.class,()->box.append(first,file));
        assertFalse(quota.temporary);
        assertFalse(quota.getMessage().contains("private"));
        for(int i=0;i<3;i++)assertThrows(CommandFailedException.class,()->box.append(first,file));
    }
    @Test public void noFromExamineOrFetchIsNeverAnAppendRefusal()throws Exception{
        CommandFailedException error=new CommandFailedException(new Response("A9 NO busy"));
        when(server.examine("SMS")).thenThrow(error).thenReturn(info(20));
        assertThrows(CommandFailedException.class,()->box.append(first,file));
        verify(server,never()).appenduid(anyString(),any(),any(),any());
        List<Mailbox.Receipt> batch=pair();
        Response negative=new Response("A10 NO busy");
        when(server.command(startsWith("UID FETCH "),isNull())).thenReturn(new Response[]{negative});
        doThrow(new CommandFailedException(negative)).when(server).handleResult(negative);
        assertThrows(CommandFailedException.class,()->box.verify(batch));
    }
    @Test public void unstableIdsOrCanceledWorkerCannotAppend()throws Exception{
        MailboxInfo unstable=info(20);unstable.uidNotSticky=true;
        when(server.examine("SMS")).thenReturn(unstable,info(20));
        assertThrows(Match.Stop.class,()->box.append(first,file));
        box.beforeWrite=()->{throw new Match.Stop("Paused");};
        assertThrows(Match.Stop.class,()->box.append(first,file));
        verify(server,never()).appenduid(anyString(),any(),any(),any());
    }
}
