// SMS Backup+ Private 3.10 and 3.11. Synthetic archive fixtures. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.database.Cursor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import sms.backup.plus.mail.DataType;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class LetterMimeTest {
    private static String head(String kind){
        return "X-smssync-date: 1306782000000\r\nX-smssync-type: 2\r\n"+
            "X-smssync-datatype: "+kind+"\r\nX-smssync-address: +12025550102\r\n";
    }
    private static Letter parse(String s)throws Exception{return Letter.parse("2345",s.getBytes(StandardCharsets.UTF_8));}
    private static String part(String boundary,String mime,String data){
        return "--"+boundary+"\r\nContent-Type: "+mime+"\r\n\r\n"+data+"\r\n";
    }
    @Test public void originalMmsRoundTripWithImageSubjectAndRoles()throws Exception{
        Media38Test mms=new Media38Test();
        mms.init();
        Device.Prepared upload=mms.pass(true);
        upload.save(mms.phone.temp);
        byte[] bytes=Files.readAllBytes(mms.phone.temp.toPath());
        Letter l=Letter.parse("912",bytes);
        assertTrue(l.issue,l.complete);
        assertTrue(l.bodyVerified);
        assertEquals(upload.hash,l.digest);
        assertTrue(l.rolesVerified);
        assertTrue(l.directionKnown);
        assertFalse(l.sent);
        assertEquals("Example caption",l.text);
        assertEquals(mms.provider.subject,l.subject);
        assertEquals(Collections.singletonList("5035550126"),l.participants);
        assertEquals(1,l.files.size());
        Letter.File file=l.files.get(0);
        assertEquals("demo.jpg",file.name);
        assertEquals("image/jpeg",file.type);
        assertArrayEquals(Media38Test.PHOTO,file.bytes);
        String original=new String(bytes,StandardCharsets.ISO_8859_1);
        Letter altered=Letter.parse("912",original.replace("Example caption","Changed caption").getBytes(StandardCharsets.ISO_8859_1));
        assertFalse(altered.bodyVerified);assertFalse(altered.complete);
        Letter damaged=Letter.parse("912",original.replace("X-Archive-MMS-Roles-B64: ","X-Archive-MMS-Roles-B64: XXXX").getBytes(StandardCharsets.ISO_8859_1));
        assertFalse(damaged.complete);assertFalse(damaged.rolesVerified);
    }
    @Test public void writerSmsRoundTripWithWhitespaceUnicodeAndChecksum()throws Exception{
        ArchiveFlowTest sms=new ArchiveFlowTest();
        sms.setup();
        sms.sms.body="   preserve whitespace, ö, 照片 and 🍃  ";
        try(Cursor c=sms.device.rows(DataType.SMS,Match.FIRST,T)){
            assertTrue(c.moveToFirst());
            Device.Prepared upload=sms.device.prepare(c,DataType.SMS,T-10000);
            upload.save(sms.device.temp);
            byte[] bytes=Files.readAllBytes(sms.device.temp.toPath());
            Letter l=Letter.parse("123",bytes);
            assertTrue(l.issue,l.complete);
            assertTrue(l.bodyVerified);
            assertFalse(l.sent);assertTrue(l.directionKnown);
            assertEquals(upload.hash,l.digest);
            assertEquals(sms.sms.body,l.text);
            assertEquals(upload.stamp.key,l.header.key);
            String modified=new String(bytes,StandardCharsets.ISO_8859_1).replace("X-smssync-type: 1","X-smssync-type: 2");
            Letter wrong=Letter.parse("912",modified.getBytes(StandardCharsets.ISO_8859_1));
            assertFalse(wrong.complete);
        }
    }
    @Test public void parse2011LegacyTextWithoutInventingDigestOrRoles()throws Exception{
        String head=head("SMS")+"Content-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\n";
        Letter l=parse(head+"=20Hello=20=\r\nfrom=20=E2=98=83=20");
        assertEquals(" Hello from ☃ ",l.text);
        assertTrue(l.complete);assertTrue(l.sent);assertTrue(l.directionKnown);
        assertFalse(l.bodyVerified);assertFalse(l.rolesVerified);
        assertEquals(1306782000000L,l.header.ms);assertEquals("",l.header.key);
    }
    @Test public void nestedAlternativeHtmlNeverExecutesAndFilesAreInert()throws Exception{
        String multi="Content-Type: multipart/mixed; boundary=m\r\n\r\n";
        String alt="multipart/alternative; boundary=abc";
        String inner=part("abc","text/plain","plain only")+
            part("abc","text/html","<img src=https://example.invalid/x>")+"--abc--";
        String file="--m\r\nContent-Type: image/png\r\nContent-Disposition: attachment; filename=\"a/b.png\"\r\n"+
            "Content-Transfer-Encoding: base64\r\n\r\nAQIDBA==\r\n";
        Letter l=parse(head("MMS")+multi+part("m",alt,inner)+file+"--m--\r\n");
        assertTrue(l.complete);assertFalse(l.rolesVerified);
        assertEquals("plain only",l.text);
        assertEquals("a_b.png",l.files.get(0).name);
        assertArrayEquals(new byte[]{1,2,3,4},l.files.get(0).bytes);
        Letter skipped=parse(head("MMS")+"Content-Type: text/html\r\n\r\n<script>bad</script>");
        assertFalse(skipped.complete);assertEquals("",skipped.text);assertTrue(skipped.files.isEmpty());
    }
    @Test public void rejectsMalformedPayloadsAndNonBackupMessages()throws Exception{
        assertThrows(Match.Stop.class,()->parse("Subject: no backup\r\n\r\nOrdinary mail"));
        assertThrows(Match.Stop.class,()->parse(head("SMS")+"X-smssync-type: 1\r\n\r\ninconsistent"));
        assertThrows(Match.Stop.class,()->parse(head("SMS")+"Content-Type: text/plain\r\n\r\n"+"\0"));
        for(String s:new String[]{"@@@@","YQ","YQ==!!","YW!j","YWJjZA==X"}){
            assertThrows(Match.Stop.class,()->parse(head("SMS")+"Content-Transfer-Encoding: base64\r\n\r\n"+s));
        }
        assertThrows(Match.Stop.class,()->parse(head("MMS")+"Content-type: multipart/mixed; boundary=m\r\n\r\n"+
            part("m","text/plain","truncated")));
        assertThrows(Match.Stop.class,()->parse(head("SMS")+"Content-Transfer-Encoding: quoted-printable\r\n\r\n=FG"));
    }
    @Test public void multipartDepthCountAndTextAreBounded()throws Exception{
        String partText=part("a","text/plain","hello");
        assertThrows(Match.Stop.class,()->parse(head("MMS")+"Content-Type: multipart/mixed; boundary=a\r\n\r\n"+
            partText.repeat(100)+"--a--"));
        String body="Content-Type: text/plain\r\n\r\nNested";
        for(int i=0;i<6;i++)body="Content-Type: multipart/mixed; boundary=a"+i+"\r\n\r\n--a"+i+"\r\n"+body+"\r\n--a"+i+"--";
        String deep=body;
        assertThrows(Match.Stop.class,()->parse(head("MMS")+deep));
        assertThrows(Match.Stop.class,()->parse(head("SMS")+"\r\n"+"Z".repeat(300000)));
    }
    @Test public void checkedGroupMustContainEnoughMembersAndValidOrder()throws Exception{
        assertTrue(group("[[\"151\",\"+12025550120\"],[\"151\",\"+12025550121\"]]","[\"0\"]").rolesVerified);
        assertFalse(group("[[\"151\",\"+12025550120\"]]","[\"0\"]").rolesVerified);
        assertFalse(group("[[\"151\",\"+12025550120\"],[\"151\",\"+12025550121\"]]","[\"\"]").rolesVerified);
        assertFalse(group("[[\"151\",\"+12025550120\"],[\"151\",\"+12025550120\"]]","[\"0\"]").rolesVerified);
    }
    @Test public void malformedRoleArraysAreNeverRecursivelyDecoded()throws Exception{
        assertThrows(Match.Stop.class,()->group("[".repeat(4000)+"]".repeat(4000),"[\"0\"]"));
        assertThrows(Match.Stop.class,()->group("[[\"151\",12345]]","[\"0\"]"));
        assertThrows(Match.Stop.class,()->group("[[\"151\",\"+12025550120\"]]","[\"0\"][]"));
    }
    private static Letter group(String addresses,String order)throws Exception{
        String recipients=Base64.getEncoder().encodeToString(addresses.getBytes(StandardCharsets.UTF_8));
        String seq=Base64.getEncoder().encodeToString(order.getBytes(StandardCharsets.UTF_8));
        String metadata=Match.sha("mms-v1\n\n"+recipients+"\n"+seq+"\n0");
        return parse(head("MMS")+"X-Archive-Conversation: GROUP\r\nX-Archive-MMS-Roles-B64: "+recipients+
            "\r\nX-Archive-MMS-Sequence-B64: "+seq+"\r\nX-Archive-MMS-Metadata-SHA256: "+metadata+"\r\n\r\nTest");
    }
    @Test public void cancellationAndAccountChangesPreventNetworkWork()throws Exception{
        Context c=RuntimeEnvironment.getApplication();
        Vault.prefs(c).edit().putString("account",EMAIL).putString("sealed","synthetic").commit();
        LetterReader old=new LetterReader(c,EMAIL);
        Vault.prefs(c).edit().putString("sealed","changed").commit();
        assertThrows(Match.Stop.class,()->old.read("456"));
        old.close();
        LetterReader closed=new LetterReader(c,EMAIL);
        closed.close();assertThrows(Match.Stop.class,()->closed.read("456"));
        try(LetterReader other=new LetterReader(c,"another@example.invalid")){
            assertThrows(Match.Stop.class,()->other.read("456"));
        }
    }
}
