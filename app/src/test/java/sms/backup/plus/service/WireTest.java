package sms.backup.plus.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.sun.mail.imap.protocol.IMAPProtocol;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
public class WireTest {
    static class Session {
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        IMAPProtocol protocol(String lines)throws Exception{
            Properties props=new Properties();
            props.put("mail.imap.reusetagprefix","true");
            return new IMAPProtocol(new ByteArrayInputStream(lines.getBytes(StandardCharsets.US_ASCII)),new PrintStream(output),props,false);
        }
        String sent(){return new String(output.toByteArray(),StandardCharsets.US_ASCII);}
    }
    static String flags(){
        return "* LIST (\\HasNoChildren) \"/\" \"SMS\"\r\n"+
               "* LIST (\\HasNoChildren) \"/\" \"Call log\"\r\n"+
               "* LIST (\\All \\HasNoChildren) \"/\" \"[Gmail]/Alle Nachrichten\"\r\n"+
               "* LIST (\\Junk \\HasNoChildren) \"/\" \"[Gmail]/Junk\"\r\n"+
               "* LIST (\\Trash \\HasNoChildren) \"/\" \"[Gmail]/Bin\"\r\nA0 OK listed\r\n";
    }
    static String examine(int tag,int total){return "* FLAGS (\\Seen)\r\n* "+total+" EXISTS\r\n* 0 RECENT\r\n* OK [UIDVALIDITY 5] UIDs\r\n* OK [UIDNEXT 20005] Predicted\r\nA"+tag+" OK [READ-ONLY] selected\r\n";}
    static String fetch(int tag,int pos,int uid,String head){
        return "* "+pos+" FETCH (UID "+uid+" BODY[HEADER.FIELDS (X-SMSSYNC-DATE X-SMSSYNC-DATATYPE X-SMSSYNC-KEY MESSAGE-ID)] {"+
            head.length()+"}\r\n"+head+")\r\nA"+tag+" OK received\r\n";
    }
    @Test public void imapReadThenSingleVerifiedAppendWithLocalizedFolders()throws Exception{
        Session s=new Session();
        String replies=flags()+examine(1,10001)+examine(2,3)+examine(3,10003)+
            "* 10002 FETCH (UID 10890)\r\nA4 OK UID\r\n"+
            fetch(5,10003,10894,headers("MMS",""+(T/1000-40),null))+
            examine(6,0)+examine(7,0)+examine(8,10001)+
            "+ Ready\r\nA9 OK [APPENDUID 5 12125] appended\r\n"+
            fetch(10,10002,12125,headers("SMS",""+T,item().key));
        try(Index idx=new Index(RuntimeEnvironment.getApplication(),EMAIL);Mailbox b=new Mailbox(s.protocol(replies),idx,now->{})){
            idx.page("[Gmail]/Alle Nachrichten",5,10890,10002,10002,Collections.emptyList());
            b.scan(true,true);
            assertTrue(idx.has(Match.slot(false,T-40000)));
            assertFalse(idx.has(item().slot));
            assertFalse(s.sent().contains("APPEND"));
            File f=new File(RuntimeEnvironment.getApplication().getCacheDir(),"wire-test");
            try(FileOutputStream stream=new FileOutputStream(f)){stream.write(headers("SMS",""+T,item().key).getBytes(StandardCharsets.US_ASCII));}
            assertTrue(b.write(item(),f));
            assertFalse(b.write(item(),f));
            assertEquals(0,idx.unknown());
            assertTrue(s.sent().contains("BODY.PEEK[HEADER.FIELDS"));
            assertTrue(s.sent().contains("UID FETCH 12125"));
            assertEquals(1,s.sent().split("APPEND ",-1).length-1);
            assertFalse(s.sent().contains("EXPUNGE"));
            assertFalse(s.sent().contains("STORE "));
        }
    }
    @Test public void cappedSmsFolderBlocksUploads()throws Exception{
        Session s=new Session();
        try(Index idx=new Index(RuntimeEnvironment.getApplication(),EMAIL);Mailbox b=new Mailbox(s.protocol(flags()+examine(1,10000)+examine(2,10000)),idx,now->{})){
            Match.Stop stop=assertThrows(Match.Stop.class,()->b.scan(true,false));
            assertTrue(stop.getMessage().contains("folder size"));
            assertFalse(s.sent().contains("APPEND"));
        }
    }
    @Test public void smallOrEmptyLabelsStillNeedPermissionToScan()throws Exception{
        for(boolean calls:new boolean[]{false,true}){
            Session s=new Session();
            try(Index idx=new Index(RuntimeEnvironment.getApplication(),EMAIL);
                Mailbox b=new Mailbox(s.protocol(flags()+examine(1,calls?0:42)+examine(2,99)),idx,now->{})){
                Mailbox.MissingIndex stop=assertThrows(Mailbox.MissingIndex.class,()->b.scan(!calls,calls));
                assertTrue(stop.getMessage(),stop.getMessage().contains("99 emails"));
                assertFalse(s.sent().contains("APPEND"));
                assertFalse(s.sent().contains("FETCH"));
            }
        }
    }
    @Test public void appStartsWithAutomaticBackupOffAndNoCredentials(){
        try(org.robolectric.android.controller.ActivityController<ArchiveActivity> controller=Robolectric.buildActivity(ArchiveActivity.class).setup()){
        android.app.Activity a=controller.get();
        assertFalse(a.isFinishing());
        assertEquals(0,Vault.prefs(a).getLong("auto",0));
        assertFalse(Vault.prefs(a).contains("sealed"));
        }
    }

    @Test public void newOrChangedMailboxRequiresOptInBeforeAnyHeaderScan()throws Exception{
        for(boolean changed:new boolean[]{false,true}){
            Session s=new Session();
            String replies=flags()+examine(1,10001)+examine(2,15000);
            try(Index idx=new Index(RuntimeEnvironment.getApplication(),EMAIL);Mailbox b=new Mailbox(s.protocol(replies),idx,x->{})){
                String all="[Gmail]/Alle Nachrichten";
                if(changed)idx.page(all,4,19999,15000,14900,Collections.singletonList(item()));
                Mailbox.MissingIndex stop=assertThrows(Mailbox.MissingIndex.class,()->b.scan(true,false));
                assertTrue(stop.getMessage().contains("15,000"));
                assertFalse(s.sent().contains("FETCH"));
                assertFalse(s.sent().contains("APPEND"));
                assertEquals(0,idx.check(all,5).uid);
                if(changed){
                    assertEquals(19999,idx.check(all,4).uid);
                    assertTrue(idx.has(item().slot));
                }
            }
        }
    }
    @Test public void explicitPermissionCanStartAnIndexButNeverAcceptsPartialPage()throws Exception{
        Session s=new Session();
        String replies=flags()+examine(1,10001)+examine(2,15000)+fetch(3,1,3,headers("SMS",""+T,null));
        try(Index idx=new Index(RuntimeEnvironment.getApplication(),EMAIL);Mailbox b=new Mailbox(s.protocol(replies),idx,x->{})){
            assertThrows(Match.Stop.class,()->b.scan(true,false,true));
            assertTrue(s.sent().contains("FETCH 1:1000"));
            assertFalse(s.sent().contains("APPEND"));
            assertEquals(0,idx.total("checkpoint"));
        }
    }
}
