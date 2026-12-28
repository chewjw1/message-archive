// SMS Backup+ Private 3.19. Scripted IMAP only.
package sms.backup.plus.service;
import java.util.*;
import org.junit.Test;
import com.sun.mail.imap.protocol.*;
import static org.junit.Assert.*;
import static sms.backup.plus.service.History.*;

public class Ranges319Test {
    @Test public void timeWindowStepsUpAndShrinksAfterSlowRanges(){
        ReadWindow w=new ReadWindow();int unit=512*1024;
        assertEquals(unit,w.next());w.received(unit-1,100);assertEquals(unit,w.next());
        w.received(unit,500000000);assertEquals(2*unit,w.next());
        w.received(2*unit,500000000);assertEquals(4*unit,w.next());
        w.received(4*unit,300000000);assertEquals(2097152,w.next());
        w.received(4*unit,1800000000L);assertEquals(2*unit,w.next());
        w.received(2*unit,1600000000L);assertEquals(unit,w.next());
    }
    @Test public void largeMessageUsesFewerRoundTripsWithIdentityAtEveryRange()throws Exception{
        int n=LetterReader.CHUNK;
        String a="a".repeat(n),b="b".repeat(2*n),c="c".repeat(4*n),d="tail";
        int total=n*7+4;
        HistoryWire313Test wire=new HistoryWire313Test();
        String script="* SEARCH 78\r\nA0 OK found\r\n"+LetterWireTest.fetch(1,0,total,a)+
            LetterWireTest.fetch(2,n,total,b)+LetterWireTest.fetch(3,3*n,total,c)+LetterWireTest.fetch(4,7*n,total,d);
        assertArrayEquals((a+b+c+d).getBytes("US-ASCII"),LetterReader.download(wire.script(script).p,LetterWireTest.ID,()->{}));
        String commands=wire.sent.toString("US-ASCII");
        assertTrue(commands.contains("<524288.1048576>"));assertTrue(commands.contains("<1572864.2097152>"));
        assertEquals(4,commands.split("UID FETCH",-1).length-1);
        assertThrows(Exception.class,()->LetterReader.download(new HistoryWire313Test().script(
            script.replace("UID 78 BODY[]<1572864","UID 79 BODY[]<1572864")).p,LetterWireTest.ID,()->{}));
    }
    static String pair(){
        String old=RangeVideo314Test.message();
        String one=old.substring(old.indexOf("* 3 FETCH"),old.indexOf("A1 OK"));
        return "* SEARCH 3 4\r\nA0 OK found\r\n"+one.replace("UID 3","UID 4").replace("* 3 FETCH","* 4 FETCH").replace("432 BODYSTRUCTURE","433 BODYSTRUCTURE")+
            one+old.substring(old.indexOf("A1 OK"));
    }
    @Test public void reversedDescriptorsUseOneSearchOneFetchAndNoOtherPayload()throws Exception{
        HistoryWire313Test wire=new HistoryWire313Test();
        HistoryMail mail=wire.script(pair());
        List<FetchResponse> hits=mail.attachments(Arrays.asList("432","433"));
        assertEquals(2,hits.size());assertEquals("433",HistoryMail.id(hits.get(0)));
        Threads.Item row=RangeVideo314Test.row();
        assertThrows(Exception.class,()->MailPart.from(mail,row,PHOTO,hits.get(0)));
        MailPart p=MailPart.from(mail,row,PHOTO,hits.get(1));
        assertEquals("abcde",new String(p.photo(8).bytes,"US-ASCII"));
        String commands=wire.sent.toString("US-ASCII");
        assertEquals(1,commands.split("UID SEARCH",-1).length-1);assertTrue(commands.contains("UID FETCH 3,4"));
        assertEquals(1,commands.split("BODYSTRUCTURE",-1).length-1);assertFalse(commands.contains("BODY.PEEK[]"));
        assertThrows(Exception.class,()->new HistoryWire313Test().script(pair().replace("433 BODYSTRUCTURE","432 BODYSTRUCTURE")).attachments(Arrays.asList("432","433")));
        row.ms++;
        assertThrows(Exception.class,()->MailPart.from(mail,row,PHOTO,hits.get(1)));
    }
    @Test public void reusedUidRequiresCurrentImmutableIdOnEveryMessage()throws Exception{
        String out="* SEARCH 77 78 79\r\nA0 OK found\r\n* 3 FETCH (UID 79 X-GM-MSGID 22)\r\n"+
            "* 2 FETCH (UID 78 X-GM-MSGID "+LetterWireTest.ID+")\r\n* 1 FETCH (UID 77 X-GM-MSGID 21)\r\nA1 OK resolved\r\n"+
            LetterWireTest.fetch(2,0,4,"body");
        HistoryWire313Test wire=new HistoryWire313Test();HistoryMail mail=wire.script(out);
        Map<String,Long> found=mail.resolve(Arrays.asList("21","22",LetterWireTest.ID));
        assertEquals(78L,(long)found.get(LetterWireTest.ID));
        assertEquals("body",new String(LetterReader.ranges(mail.p,LetterWireTest.ID,()->{},78),"US-ASCII"));
        assertEquals(1,wire.sent.toString("US-ASCII").split("UID SEARCH",-1).length-1);
        assertThrows(Exception.class,()->LetterReader.ranges(new HistoryWire313Test().script(
            LetterWireTest.fetch(0,0,4,"body")).p,"21",()->{},78));
    }
}
