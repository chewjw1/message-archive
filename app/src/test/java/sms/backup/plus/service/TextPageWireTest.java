// Scripted, read-only synthetic exchanges. Apache-2.0.
package sms.backup.plus.service;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class TextPageWireTest {
    private static String row(int uid,String id,String body,int size){
        return "* "+uid+" FETCH (UID "+uid+" X-GM-MSGID "+id+
            " RFC822.SIZE "+size+" BODY[]<0> {"+body.length()+"}\r\n"+body+")\r\n";
    }
    @Test public void twelveTextsUseOneSearchAndOneBoundedRead()throws Exception{
        List<String> ids=new ArrayList<>();
        StringBuilder search=new StringBuilder("* SEARCH"),rows=new StringBuilder();
        for(int uid=1;uid<=Threads.PAGE;uid++){
            String id=uid==1?LetterWireTest.ID:Integer.toString(uid+100);
            ids.add(id);search.append(" ").append(uid);
            String body=LetterWireTest.NOTE+" "+uid;
            rows.insert(0,row(uid,id,body,body.length()));
        }
        HistoryWire313Test wire=new HistoryWire313Test();
        HistoryMail mail=wire.script(search+"\r\nA0 OK found\r\n"+rows+"A1 OK done\r\n");
        Map<String,HistoryMail.TextRow> data=mail.texts(ids);
        assertEquals(Threads.PAGE,data.size());
        int uid=0;
        for(String id:ids){
            HistoryMail.TextRow message=data.get(id);assertEquals(++uid,message.uid);
            assertEquals(LetterWireTest.NOTE+" "+uid,new String(message.complete,StandardCharsets.US_ASCII));
        }
        String[] commands=wire.sent.toString("US-ASCII").split("\r\n");
        assertEquals(2,commands.length);
        assertTrue(commands[0].startsWith("A0 UID SEARCH OR X-GM-MSGID "));
        assertTrue(commands[1].startsWith("A1 UID FETCH "));
        assertTrue(commands[1].endsWith("(UID X-GM-MSGID RFC822.SIZE BODY.PEEK[]<0.16384>)"));
    }
    @Test public void rejectsPartialOrChangedResponses()throws Exception{
        List<String> ids=Arrays.asList("44","99");
        String body="a".repeat(HistoryMail.TEXT_LIMIT);
        String input="* SEARCH 4 9\r\nA0 OK found\r\n"+row(4,"44","hello",5)+
            row(9,"99",body,body.length()+1)+"A1 OK done\r\n";
        Map<String,HistoryMail.TextRow> data=new HistoryWire313Test().script(input).texts(ids);
        assertEquals("hello",new String(data.get("44").complete,StandardCharsets.US_ASCII));
        assertNull(data.get("99").complete);assertEquals(9,data.get("99").uid);
        for(String bad:Arrays.asList(input.replace("SIZE 5","SIZE 4"),input.replace("SIZE 5","SIZE 6"),
                input.replace("BODY[]<0>","BODY[]<1>"),input.replace("BODY[]","BODY[TEXT]"),
                input.replace("MSGID 44","MSGID 99"),input.replace("MSGID 44","MSGID 45"),
                input.replace("UID 4 ","UID 7 "),input.replace("UID 4 ","UID 4 UID 4 "),
                input.replace("A1 OK","* 1 EXPUNGE\r\nA1 OK"),input.replace("A1 OK","A1 NO"))){
            assertThrows(Exception.class,()->new HistoryWire313Test().script(bad).texts(ids));
        }
    }
}
