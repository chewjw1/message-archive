// SMS Backup+ Private 3.9. No phone data or network access. Apache-2.0.
package sms.backup.plus.service;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class Header39Test {
    private static final String KEY=Match.sha("fixture");
    private static final String BASE="X-smssync-date: 1670000000123\r\nX-Smssync-Address: +1 (503) 555-0126\r\n";
    private static final String SMS="X-smssync-datatype: SMS\r\n";
    private static final String MMS="X-smssync-datatype: MMS\r\n";
    private static final String SENDER="From: =?UTF-8?Q?Ana_L=C3=B3pez?= <+15035550126@unknown.email>\r\n";
    private static ArchiveHeader read(String text)throws Match.Stop{
        return ArchiveHeader.parse((text+"\r\n").getBytes(StandardCharsets.US_ASCII));
    }
    @Test public void plainMailNonMessageArchivesAndMessageIdAloneAreIgnored()throws Exception{
        assertNull(read("Message-ID: <"+KEY+"@sms-backup-plus.local>\r\nFrom: Owner <self@example.test>\r\n"));
        assertNull(read("From: Mary <mary@example.test>\r\nSubject: X-smssync-date: 1670000000\r\n"));
        assertNull(read("X-smssync-datatype: calllog\r\n"+BASE));
        assertNull(read("X-smssync-datatype: WhatsApp\r\n"+BASE));
        assertNull(read(""));
    }
    @Test public void legacySmsUsesMillisecondDateAndMimePeerName()throws Exception{
        ArchiveHeader a=read(SMS+BASE+"X-smssync-type: 1\r\n"+SENDER+"To: Account Owner <owner@example.test>\r\n");
        assertEquals(1670000000123L,a.ms);assertEquals("SMS",a.kind);
        assertEquals("5035550126",a.address);assertEquals("Ana López",a.title);assertEquals("",a.key);
        assertTrue(a.detail.contains("Received"));
    }
    @Test public void outboundSmsNeverTakesTheOwnersNameOrAnUnrelatedMailbox()throws Exception{
        String sent=SMS+BASE+"X-smssync-type: 2\r\nFrom: Owner <owner@example.test>\r\n";
        ArchiveHeader x=read(sent+"To: \"Alex (5035550126)\" <5035550126@unknown.email>\r\n");
        assertEquals("Alex",x.title);assertTrue(x.detail.contains("Sent"));
        assertEquals("",read(sent+"To: Other <5035550137@unknown.email>\r\n").title);
        assertEquals("",read(sent+"To: Other <5035550126@example.test>\r\n").title);
        assertEquals("",read(sent+"To: Me <5035550126@unknown.email>\r\n").title);
    }
    @Test public void legacyMmsSecondsAndActualPduDirectionArePreserved()throws Exception{
        ArchiveHeader a=read(MMS+"X-smssync-date: 1670000000\r\nX-smssync-type: 132\r\n"+
            "X-smssync-address: insert-address-token\r\n"+SENDER+"To: Account Owner <owner@example.test>\r\n");
        assertEquals(1670000000000L,a.ms);assertEquals("MMS",a.kind);
        assertTrue(a.detail.contains("Received"));assertTrue(a.detail.contains("RCS unconfirmed"));
        assertEquals("5035550126",a.address);assertEquals("Ana López",a.title);
    }
    @Test public void sentGroupAndPossibleRcsKeepTheOriginalMatchingKeyAndType()throws Exception{
        String folded=KEY.substring(0,30)+"\r\n "+KEY.substring(30);
        ArchiveHeader x=read(MMS+BASE+"X-smssync-type: 128\r\nX-smssync-key: "+folded+
            "\r\nX-Archive-Conversation: GROUP\r\nX-Archive-Transport: POSSIBLE_RCS\r\n"+
            "To: Alex <5035550126@unknown.email>, Sam <5035550198@unknown.email>\r\n");
        assertEquals("MMS",x.kind);assertEquals(KEY,x.key);assertEquals("",x.title);
        assertEquals("5035550126, 5035550198",x.address);
        assertEquals("Sent · Group · Possible RCS",x.detail);
    }
    @Test public void untrustedOrUndatedRecordsNeverAssertExactCoverage()throws Exception{
        String token="X-smssync-key: "+KEY+"\r\n";
        for(String value:new String[]{"","oops","0","615871", "99999999999999999999"}){
            ArchiveHeader x=read(SMS+"X-smssync-date: "+value+"\r\n"+token);
            assertEquals(0,x.ms);assertEquals("",x.key);
        }
        ArchiveHeader y=read(BASE+token);
        assertEquals("Unknown",y.kind);assertEquals("",y.key);
        assertEquals("",read(SMS+BASE+"X-smssync-key: not-a-key\r\n").key);
        assertEquals(KEY,read("X-smssync-datatype: RCS\r\n"+BASE+token).key);
    }
    @Test public void conflictingIdentityFieldsBlockWithoutPrintingData()throws Exception{
        String original=SMS+BASE+"X-smssync-key: "+KEY+"\r\n";
        for(String extra:new String[]{MMS,"X-smssync-date: 1000000000\r\n","X-smssync-key: another\r\n","X-smssync-address: secret\r\n"}){
            Match.Stop stop=assertThrows(Match.Stop.class,()->read(original+extra));
            assertFalse(stop.getMessage().contains(KEY));assertFalse(stop.getMessage().contains("secret"));
        }
        assertEquals(KEY,read(original+SMS).key);
    }
    @Test public void bodySubjectAndOversizeOrUnsafeLabelsStayOutOfTheCatalog()throws Exception{
        StringBuilder large=new StringBuilder();
        for(int i=0;i<200;i++)large.append('a');
        ArchiveHeader h=read(SMS+"X-smssync-type: 1\r\nX-smssync-address: "+large+
            "\r\nFrom: "+large+" <5035550126@unknown.email>\r\nX-Archive-Transport: secret\r\n"+
            "Subject: secret\r\n\r\nX-smssync-date: 1670000000123\r\nsecret");
        assertEquals(0,h.ms);assertEquals("",h.title);assertEquals("5035550126",h.address);
        assertFalse(h.detail.contains("secret"));
    }
}
