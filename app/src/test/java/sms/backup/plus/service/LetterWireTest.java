// SMS Backup+ Private 3.10. Scripted Gmail only. Apache-2.0.
package sms.backup.plus.service;

import com.sun.mail.imap.protocol.IMAPProtocol;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class LetterWireTest {
    static final String ID="18446744073709551615";
    static final String NOTE="X-smssync-date: 1306782000000\r\nX-smssync-type: 1\r\n"+
        "X-smssync-datatype: SMS\r\nX-smssync-address: +12025550102\r\n\r\nHello from 2011";
    static final String SELECT=WireTest.flags()+WireTest.examine(1,120);
    static final String SEARCH="* SEARCH 78\r\nA2 OK search\r\n";
    private final ByteArrayOutputStream output=new ByteArrayOutputStream();
    private String sent(){return new String(output.toByteArray(),StandardCharsets.US_ASCII);}
    private IMAPProtocol imap(String script)throws Exception{
        output.reset();
        Properties props=new Properties();props.put("mail.imap.reusetagprefix","true");
        return new InventoryWire.Session(new ByteArrayInputStream(script.getBytes(StandardCharsets.US_ASCII)),
            new PrintStream(output),props);
    }
    static String fetch(int tag,int offset,long size,String part){
        return "* 19 FETCH (X-GM-MSGID "+ID+" RFC822.SIZE "+size+" UID 78 BODY[]<"+offset+"> {"+
            part.length()+"}\r\n"+part+")\r\nA"+tag+" OK done\r\n";
    }
    private byte[] download(String script)throws Exception{
        IMAPProtocol p=imap(SELECT+script);
        LetterReader.select(p);
        return LetterReader.download(p,ID,()->{});
    }
    @Test public void selectedUnsignedIdInLocalizedFolderReadOnly()throws Exception{
        byte[] raw=download(SEARCH+fetch(3,0,NOTE.length(),NOTE));
        assertEquals("Hello from 2011",Letter.parse(ID,raw).text);
        assertTrue(sent().contains("Alle Nachrichten"));
        String[] commands=sent().split("\r\n");
        assertEquals(4,commands.length);
        assertTrue(commands[0].startsWith("A0 LIST "));
        assertTrue(commands[1].startsWith("A1 EXAMINE "));
        assertEquals("A2 UID SEARCH X-GM-MSGID "+ID,commands[2]);
        assertEquals("A3 UID FETCH 78 (UID X-GM-MSGID RFC822.SIZE BODY.PEEK[]<0."+LetterReader.CHUNK+">)",commands[3]);
    }
    @Test public void invalidIdsNeverReachTheServer()throws Exception{
        for(String id:new String[]{"","0","-3","008","18446744073709551616","2\r\nSTORE 1 +FLAGS \\Seen","123 124"}){
            IMAPProtocol p=imap("");
            assertThrows(Match.Stop.class,()->LetterReader.download(p,id,()->{}));
            assertEquals("",sent());
        }
    }
    @Test public void missingOrAmbiguousSearchNeverFetchesBodies()throws Exception{
        for(String line:new String[]{"* SEARCH","* SEARCH 4 7","* SEARCH 0","* SEARCH 4294967296",
                "* SEARCH 78\r\n* SEARCH 78","* SEARCH 78\r\n* 1 EXPUNGE","* SEARCH 78\r\n* BYE closed"}){
            assertThrows(Exception.class,()->download(line+"\r\nA2 OK finished\r\n"));
            assertFalse(sent().contains("FETCH"));
        }
    }
    @Test public void protectsAgainstWrongIdentityOffsetLengthOrSize()throws Exception{
        String f=fetch(3,0,NOTE.length(),NOTE);
        for(String bad:new String[]{f.replace(ID,"35"),f.replace("UID 78","UID 79"),f.replace("[]<0>","[TEXT]<0>"),
            f.replace("[]<0>","[]<1>"),f.replace("[]<0>","[]"),f.replace("A3 OK","A3 NO"),
            f.replace("A3 OK","* OK [UIDVALIDITY 6] changed\r\nA3 OK"),
            fetch(3,0,NOTE.length()-1,NOTE),fetch(3,0,NOTE.length()+1,NOTE),fetch(3,0,Device.MAX+1,NOTE),
            f.replace("UID 78","UID 78 UID 78")}){
            assertThrows(Exception.class,()->download(SEARCH+bad));
        }
    }
    @Test public void readsPartialChunksAndChecksIdAfterFirst()throws Exception{
        String block="x".repeat(LetterReader.CHUNK),tail="yz";
        String first=SEARCH+fetch(3,0,block.length()+2,block);
        String second=fetch(4,block.length(),block.length()+2,tail);
        byte[] raw=download(first+second);
        assertEquals(block+tail,new String(raw,StandardCharsets.US_ASCII));
        assertThrows(Exception.class,()->download(first+second.replace(ID,"256")));
        assertThrows(Exception.class,()->download(first+second.replace("SIZE "+raw.length,"SIZE 3200")));
    }
    @Test public void cancellationBeforeSecondChunkDoesNotReturnPartialBytes()throws Exception{
        String block="X".repeat(LetterReader.CHUNK);
        IMAPProtocol p=imap(SELECT+SEARCH+fetch(3,0,block.length()+2,block));
        LetterReader.select(p);
        int[] checks={0};
        assertThrows(Match.Stop.class,()->LetterReader.download(p,ID,()->{
            if(++checks[0]==3)throw new Match.Stop("cancelled");
        }));
        assertEquals(3,checks[0]);
        assertFalse(sent().contains("A4 "));
    }
}
