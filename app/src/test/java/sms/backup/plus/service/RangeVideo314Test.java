// Synthetic only, Apache-2.0.
package sms.backup.plus.service;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
public class RangeVideo314Test {
    static class Wire implements RangeVideo.Source {
        byte[] bytes;
        int requests,amount;
        boolean encoded;
        Wire(byte[] data,boolean mode){bytes=data;encoded=mode;}
        public int length(){return bytes.length;}
        public boolean encoded(){return encoded;}
        public byte[] read(int pos,int length)throws IOException{
            assertTrue(length<=LetterReader.CHUNK);assertTrue(pos>=0&&pos+length<=bytes.length);
            requests++;amount+=length;
            return Arrays.copyOfRange(bytes,pos,pos+length);
        }
    }
    static byte[] pattern(int n){byte[] data=new byte[n];new Random(621).nextBytes(data);return data;}
    static void check(RangeVideo v,byte[] expected,int start,int n)throws Exception{
        byte[] dst=new byte[n+7];
        for(int done=0;done<n;){
            int read=v.readAt(start+done,dst,3+done,n-done);assertTrue(read>0);done+=read;
        }
        assertArrayEquals(Arrays.copyOfRange(expected,start,start+n),Arrays.copyOfRange(dst,3,3+n));
    }
    void playback(int width,String nl,int length)throws Exception{
        byte[] raw=pattern(length);
        byte[] wire=width<0?raw:((width==0?Base64.getEncoder():Base64.getMimeEncoder(width,nl.getBytes(StandardCharsets.US_ASCII))).encodeToString(raw)+nl).getBytes(StandardCharsets.US_ASCII);
        Wire w=new Wire(wire,width>=0);
        RangeVideo v=new RangeVideo(w);assertEquals(raw.length,v.getSize());
        assertTrue(w.amount<=1056);
        check(v,raw,raw.length-101,101);int repeat=w.requests;check(v,raw,raw.length-58,54);
        assertEquals(repeat,w.requests);assertTrue(w.amount<wire.length/4);
        check(v,raw,RangeVideo.BLOCK-37,121);
        check(v,raw,0,RangeVideo.BLOCK*6+1);check(v,raw,73,955);
        assertEquals(-1,v.readAt(length,new byte[1],0,1));assertEquals(0,v.readAt(4,new byte[0],0,0));
        assertThrows(IOException.class,()->v.readAt(-1,new byte[4],0,4));
        assertThrows(IOException.class,()->v.readAt(0,new byte[4],2,3));
        v.close();assertEquals(0,v.getSize());
        assertThrows(IOException.class,()->v.readAt(0,new byte[1],0,1));
    }
    @Test public void wrappedVideoTailFirstSeekCacheAndPadding()throws Exception{playback(76,"\r\n",2100001);playback(64,"\n",2100002);}
    @Test public void unwrappedAndRawVideoUseBoundedReads()throws Exception{playback(0,"",2100000);playback(-1,"",2100003);}
    @Test public void shortClipsAndExactLineEnd()throws Exception{
        for(int n:new int[]{1,2,3,56,57,58,114,570,798,2048,4096}){
            byte[] raw=pattern(n);
            for(String end:new String[]{"","\r\n"}){
                byte[] wire=(Base64.getMimeEncoder().encodeToString(raw)+end).getBytes(StandardCharsets.US_ASCII);
                try(RangeVideo v=new RangeVideo(new Wire(wire,true))){assertEquals(n,v.getSize());check(v,raw,0,n);}
            }
        }
    }
    @Test public void malformedVideoCannotProduceIncorrectSeekData()throws Exception{
        for(String text:new String[]{"","Y","YWJ","abc\r\ndefg","abcd\rXefgh","a%cd"}){
            assertThrows(IOException.class,()->{try(RangeVideo v=new RangeVideo(new Wire(text.getBytes(StandardCharsets.US_ASCII),true))){v.readAt(0,new byte[3],0,3);}});
        }
        Wire w=new Wire(Base64.getMimeEncoder().encode(pattern(30000)),true);
        try(RangeVideo v=new RangeVideo(w)){
            w.bytes[78*100+76]='!';
            assertThrows(IOException.class,()->v.readAt(0,new byte[50],0,50));
        }
    }
    static Threads.Item row(){
        Threads.Item item=new Threads.Item();item.id="432";item.kind="MMS";item.key="";
        item.ms=Browser310Test.DATE;item.address=Browser310Test.number(0);item.detail="Received";
        return item;
    }
    static String message(){
        String header="X-smssync-date: "+row().ms+"\r\nX-smssync-datatype: MMS\r\nX-smssync-address: 2025550100\r\nX-smssync-type: 132\r\n\r\n";
        return "* SEARCH 3\r\nA0 OK found\r\n* 3 FETCH (UID 3 X-GM-MSGID 432 BODYSTRUCTURE "+
          "((\"TEXT\" \"PLAIN\" NIL NIL NIL \"8BIT\" 4 1)((\"IMAGE\" \"JPEG\" NIL NIL NIL \"BASE64\" 8)(\"VIDEO\" \"MP4\" NIL NIL NIL \"BASE64\" 1000000) \"MIXED\") \"MIXED\")"+
          " BODY[HEADER.FIELDS (X-SMSSYNC-DATE)] {"+header.length()+"}\r\n"+header+")\r\nA1 OK found\r\n"+
          "* 3 FETCH (UID 3 X-GM-MSGID 432 BODY[2.1]<0> {8}\r\nYWJjZGU=)\r\nA2 OK fine\r\n";
    }
    @Test public void peekOnlyPhotoIgnoringVideoAndText()throws Exception{
        HistoryWire313Test imap=new HistoryWire313Test();MailPart p=MailPart.open(imap.script(message()),row(),History.PHOTO);
        assertEquals(8,p.length());assertTrue(p.encoded());
        assertThrows(IOException.class,()->p.photo(7));
        Letter.File file=p.photo(8);
        assertArrayEquals(new byte[]{97,98,99,100,101},file.bytes);assertEquals("image/jpeg",file.type);
        String cmd=imap.sent.toString("UTF-8");assertTrue(cmd.contains("BODY.PEEK[2.1]<0.8>"));
        for(String bad:new String[]{"STORE","APPEND","BODY.PEEK[]","PEEK[2.2]","EXPUNGE"})assertFalse(cmd.contains(bad));
    }
    @Test public void wrongAddressMessageFolderPartOrByteRangeIsRejected()throws Exception{
        String m=message();
        for(String bad:new String[]{m.replace("2025550100","2025550101"),m.replace("UID 3","UID 5"),
            m.replace("432 BODY[","433 BODY["),m.replace("432 BODYSTRUCTURE","433 BODYSTRUCTURE"),
            m.replace("[2.1]","[2.2]"),m.replace("<0>","<1>"),m.replace("A2 OK","* 3 EXPUNGE\r\nA2 OK"),
            m.replace("{8}\r\nYWJjZGU=","{4}\r\nYWJj"),m.replace("SEARCH 3","SEARCH 3 4")}){
            assertThrows(Exception.class,()->MailPart.open(new HistoryWire313Test().script(bad),row(),History.PHOTO).photo(9));
        }
    }
}
