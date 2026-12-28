// Private 3.13. No account, remote service or real message data.
package sms.backup.plus.service;

import com.sun.mail.iap.Response;
import com.sun.mail.imap.protocol.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static sms.backup.plus.service.History.*;

public class HistoryWire313Test {
    final ByteArrayOutputStream sent=new ByteArrayOutputStream();
    HistoryMail script(String s)throws Exception{
        Properties p=new Properties();p.put("mail.imap.reusetagprefix","true");
        return new HistoryMail(new InventoryWire.Session(new ByteArrayInputStream(s.getBytes(StandardCharsets.US_ASCII)),new PrintStream(sent),p),()->{});
    }
    static String shape(String t){
        String[] m=t.split("/");
        return "(\""+m[0]+"\" \""+m[1]+"\" NIL NIL NIL \"8BIT\" 45"+(t.startsWith("TEXT")?" 1":"")+")";
    }
    static String fetch(int uid,String id,String s){
        return "* "+uid+" FETCH (UID "+uid+" X-GM-MSGID "+id+" BODYSTRUCTURE "+s+")\r\n";
    }
    static String input(String s){return "* SEARCH 72\r\nA0 OK found\r\n"+fetch(72,"912",s)+"A1 OK done\r\n";}
    MediaInfo one(String s)throws Exception{return script(input(s)).media(Collections.singletonList("912")).get("912");}
    @Test public void textOnlyMmsWithSmilAndPhotoPlusCaptionAreIndependent()throws Exception{
        assertEquals(TEXT,one("("+shape("APPLICATION/SMIL")+shape("TEXT/PLAIN")+" \"MIXED\")").bits);
        assertEquals(PHOTO,one("("+shape("IMAGE/JPEG")+shape("TEXT/PLAIN")+" \"MIXED\")").bits);
        assertEquals(AUDIO,one(shape("AUDIO/AMR")).bits);
        assertEquals(FILE,one(shape("APPLICATION/PDF")).bits);
        assertNull(one(shape("APPLICATION/SMIL")));
        assertNull(one(shape("TEXT/PLAIN").replace("45 1","0 0")));
    }
    @Test public void nestedMixedUploadsClassifyEveryMediaTypeWithoutDownloads()throws Exception{
        String mixed="("+shape("IMAGE/PNG")+"("+shape("IMAGE/JPEG")+shape("VIDEO/MP4")+" \"MIXED\") \"MIXED\")";
        String script="* SEARCH 72 73\r\nA0 OK found\r\n"+fetch(73,"18446744073709551615",mixed)+fetch(72,"433",shape("TEXT/PLAIN"))+"A1 OK complete\r\n";
        Map<String,MediaInfo> result=script(script).media(Arrays.asList("433","18446744073709551615"));
        MediaInfo both=result.get("18446744073709551615");assertEquals(PHOTO|VIDEO,both.bits);
        assertEquals(2,both.photos);assertEquals(1,both.videos);assertEquals(TEXT,result.get("433").bits);
        String wire=sent.toString("UTF-8");assertTrue(wire.contains("OR X-GM-MSGID 433 X-GM-MSGID 18446744073709551615"));
        assertTrue(wire.contains("UID FETCH 72,73 (UID X-GM-MSGID BODYSTRUCTURE)"));
        for(String s:new String[]{"APPEND","STORE","BODY[","BODY.PEEK","EXPUNGE"})assertFalse(wire.contains(s));
    }
    @Test public void changedFolderMissingResponseOrMismatchedUnsignedIdsCannotProduceFacts()throws Exception{
        String reply=input(shape("IMAGE/JPEG"));
        for(String bad:Arrays.asList(reply.replace("912","913"),reply.replace("UID 72","UID 73"),
            reply.replace("A1 OK","* OK [UIDVALIDITY 777] changed\r\nA1 OK"),reply.replace("A1 OK","A1 NO"),
            reply.replace("A1 OK","* 14 EXPUNGE\r\nA1 OK"),reply.replace("SEARCH 72","SEARCH 72 72")))
            assertThrows(Exception.class,()->script(bad).media(Collections.singletonList("912")));
        assertTrue(script("* SEARCH\r\nA0 OK empty\r\n").media(Collections.singletonList("912")).isEmpty());
    }
    @Test public void searchSerializesOneQuotedPhraseAndNeverBuildsCommandsFromInput()throws Exception{
        String term=HistoryMail.phrase("trip to Rome");
        assertArrayEquals(new long[]{8,10,20},script("* SEARCH 8 20 10\r\nA0 OK done\r\n").raw(term));
        assertTrue(sent.toString("UTF-8").contains("UID SEARCH X-GM-RAW \"\\\"trip to Rome\\\"\""));
        for(String bad:Arrays.asList("abc\r\nA9 APPEND","\" in:trash","x","xy\\q"))
            assertThrows(Match.Stop.class,()->HistoryMail.phrase(bad));
    }
    @Test public void largeSearchNotSubjectToThirtyTwoReceiptLimit()throws Exception{
        StringBuilder line=new StringBuilder("* SEARCH");
        for(int i=1;i<=50000;i++)line.append(' ').append(i);
        long[] hits=HistoryMail.search(new Response[]{new IMAPResponse(line.toString())});
        assertEquals(50000,hits.length);assertEquals(50000,hits[49999]);
    }
}
