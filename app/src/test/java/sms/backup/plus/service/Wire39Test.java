// SMS Backup+ Private 3.9. Session-level IMAP parser tests. Apache-2.0.
package sms.backup.plus.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static sms.backup.plus.service.WireTest.examine;
import static sms.backup.plus.service.WireTest.flags;

public class Wire39Test {
    private static final String HEAD="X-SMSSYNC-DATE: 1699111156000\r\nX-SMSSYNC-DATATYPE: MMS\r\nX-Archive-Conversation: GROUP\r\n\r\n";
    private static final String MAX="18446744073709551615";
    private final ByteArrayOutputStream out=new ByteArrayOutputStream();
    private InventoryWire wire(String transcript)throws Exception{
        out.reset();
        Properties props=new Properties();props.put("mail.imap.reusetagprefix","true");
        return new InventoryWire(new InventoryWire.Session(
            new ByteArrayInputStream(transcript.getBytes(StandardCharsets.US_ASCII)),new PrintStream(out),props));
    }
    private String sent(){return new String(out.toByteArray(),StandardCharsets.US_ASCII);}
    private static String line(int n,long uid,String id,String headers){
        return "* "+n+" FETCH (X-GM-MSGID "+id+" UID "+uid+(headers==null?"":
            " BODY[HEADER.FIELDS (X-SMSSYNC-DATE X-SMSSYNC-DATATYPE X-ARCHIVE-CONVERSATION)] {"+
            headers.length()+"}\r\n"+headers)+")\r\n";
    }
    private InventoryWire read(String transcript)throws Exception{
        InventoryWire w=wire(examine(0,3)+transcript+"A1 OK complete\r\n");
        w.select("SMS");
        return w;
    }
    @Test public void localizedFoldersOnlyReadHeadersInSequenceOrder()throws Exception{
        InventoryWire w=wire(flags()+examine(1,3)+examine(2,0)+examine(3,2)+examine(4,3)+
            line(2,24,"901","\r\n")+line(1,19,MAX,HEAD)+"* 4 EXISTS\r\nA5 OK end\r\n");
        InventoryWire.Folder[] set=w.folders();
        assertEquals("[Gmail]/Alle Nachrichten",set[0].name);
        assertEquals("[Gmail]/Junk",set[1].name);
        assertEquals("[Gmail]/Bin",set[2].name);
        assertEquals(0,set[1].count);assertEquals(5,set[0].epoch);assertEquals(20005,set[0].next);
        w.select(set[0].name);
        List<InventoryWire.Row> rows=w.page(1,2,true);
        assertEquals(2,rows.size());
        assertEquals(MAX,rows.get(0).id);assertEquals(19,rows.get(0).uid);assertEquals(1,rows.get(0).seq);
        assertArrayEquals(HEAD.getBytes(StandardCharsets.US_ASCII),rows.get(0).headers);
        assertEquals("901",rows.get(1).id);
        String commands=sent();
        assertTrue(commands.contains("FETCH 1:2 (UID X-GM-MSGID BODY.PEEK[HEADER.FIELDS ("));
        assertTrue(commands.contains("X-ARCHIVE-CONVERSATION"));assertTrue(commands.contains("X-ARCHIVE-TRANSPORT"));
        for(String cmd:commands.trim().split("\r\n"))
            assertTrue(cmd,cmd.matches("A[0-9]+ (LIST|EXAMINE|FETCH) .*"));
        assertFalse(commands.contains("BODY.PEEK[TEXT]"));assertFalse(commands.contains("BODY.PEEK[]"));
    }
    @Test public void oldRowsUseOnlyIdsAndSubsetFetchesOnlyNewHeaders()throws Exception{
        InventoryWire w=wire(examine(0,3)+line(1,9,"101",null)+
            "* 2 FETCH (UID 11 X-GM-MSGID 9223372036854775808)\r\n"+line(3,27,"103",null)+
            "A1 OK ids\r\n"+line(1,9,"101",HEAD)+line(3,27,"103",HEAD)+"A2 OK headers\r\n");
        w.select("All");
        List<InventoryWire.Row> rows=w.page(1,3,false);
        assertEquals("9223372036854775808",rows.get(1).id);assertNull(rows.get(1).headers);
        assertTrue(sent().contains("FETCH 1:3 (UID X-GM-MSGID)"));assertFalse(sent().contains("BODY"));
        List<InventoryWire.Row> extras=w.subset(Arrays.asList(3,1));
        assertEquals(2,extras.size());assertEquals("101",extras.get(0).id);assertEquals("103",extras.get(1).id);
        assertTrue(sent().contains("FETCH 1,3 ("));assertFalse(sent().contains("FETCH 1:3 (UID X-GM-MSGID BODY"));
        int before=out.size();
        assertTrue(w.subset(Collections.emptyList()).isEmpty());assertEquals(before,out.size());
    }
    @Test public void rejectInvalidIdsAtWireBoundary()throws Exception{
        for(String id:new String[]{"-5","+4","0001","0","12x","18446744073709551616","123 X-GM-MSGID 456","NIL"}){
            InventoryWire w=read(line(1,1,id,null));
            assertThrows(id,Exception.class,()->w.page(1,1,false));
        }
    }
    @Test public void rejectCorruptOrShiftedPages()throws Exception{
        String a=line(1,10,"71",null),b=line(2,20,"72",null);
        for(String data:new String[]{a,a+a,a+b+a,a+line(2,21,"71",null),a+line(2,10,"72",null),
            a+line(2,6,"72",null),a+line(2,20005,"72",null),a+line(3,11,"75",null),
            a+"* 2 FETCH (UID 11)\r\n",a+"* 2 EXPUNGE\r\n"+b,a+b+"* VANISHED 1\r\n",
            a+b+"* 1 EXISTS\r\n",a+b+"* OK [UIDVALIDITY 6] changed\r\n",a+b+"* NO busy\r\n"}){
            InventoryWire w=read(data);
            assertThrows(Match.Stop.class,()->w.page(1,2,false));
        }
    }
    @Test public void partialHeadersAndFailedCommandAreNeverPublished()throws Exception{
        String a=line(1,10,"71",HEAD);
        for(String data:new String[]{line(1,10,"71",null),a.replace("] {","]<0> {"),
            a.replace("HEADER.FIELDS","TEXT"),a.replace("UID 10","UID 10 UID 10"),a+"A1 NO unavailable\r\n"}){
            InventoryWire w=read(data);
            assertThrows(Exception.class,()->w.page(1,1,true));
        }
    }
    @Test public void rejectWrongSubsetBeforeAdvancing()throws Exception{
        InventoryWire w=read(line(1,10,"71",HEAD)+line(2,11,"72",HEAD));
        assertThrows(Match.Stop.class,()->w.page(0,2,true));
        assertThrows(Match.Stop.class,()->w.page(1,4,true));
        assertThrows(Match.Stop.class,()->w.subset(Arrays.asList(1,1)));
        assertFalse(sent().contains("FETCH"));
        assertThrows(Match.Stop.class,()->w.subset(Arrays.asList(1,3)));
    }
    @Test public void absentFolderOrInvalidGenerationBlocksTheRead()throws Exception{
        assertThrows(Match.Stop.class,()->wire(flags().replace("\\Trash","\\Other")).folders());
        assertThrows(Match.Stop.class,()->wire(examine(0,5).replace("UIDVALIDITY 5","UIDVALIDITY 0")).select("All"));
        assertThrows(Match.Stop.class,()->wire(examine(0,5).replace("UIDNEXT 20005","UIDNEXT 4")).select("All"));
    }
}
