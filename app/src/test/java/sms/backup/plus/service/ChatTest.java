package sms.backup.plus.service;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.provider.ContactsContract.PhoneLookup;
import com.fsck.k9.mail.Message;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import sms.backup.plus.mail.DataType;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ChatMeta.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class ChatTest {
    android.app.Application app;
    SharedPreferences prefs;
    NameBook names;
    final String alice="5035550100", bob="5035550101", own="5035550199";
    @Before public void init(){
        app=RuntimeEnvironment.getApplication();
        prefs=MessageFilter.settings(app);
        prefs.edit().clear().putString("self",own).putString("aliases",alice+" = Alice\n"+bob+" = Bob").commit();
        names=new NameBook(app);
    }
    MessageFilter.Row row(boolean out,String...addrs){
        return new MessageFilter.Row(DataType.MMS,7,T,out,false,"Hello!",new LinkedHashSet<>(Arrays.asList(addrs)));
    }
    MatrixCursor c(String label,int restricted,String id,String tx){
        MatrixCursor c=new MatrixCursor(new String[]{"transport","restricted","m_id","tr_id","ct_l","thread_id"});
        c.addRow(new Object[]{label,restricted,id,tx,null,23});c.moveToFirst();return c;
    }
    @Test public void distinctProtocolAndGroupEvidence(){
        MessageFilter.Row group=row(true,bob,alice);
        for(String protocol:new String[]{"rcs","mms"}){
            ChatMeta m=new ChatMeta(c(protocol,0,null,null),group,names,Collections.emptyMap(),prefs);
            assertEquals(Chat.GROUP,m.chat);assertEquals(Format.valueOf(protocol.toUpperCase(Locale.ROOT)),m.tag.format);
            assertEquals("Alice, Bob",m.title);
        }
        ChatMeta one=new ChatMeta(c("rcs",0,"id","tx"),row(true,bob),names,Collections.emptyMap(),prefs);
        assertEquals(Chat.DIRECT,one.chat);assertEquals(Format.RCS,one.tag.format);
    }
    @Test public void selfAndRepeatedFormattingNeverMakeAGroup(){
        MessageFilter.Row r=row(false,alice);r.audience.addAll(Arrays.asList(own,"+1 503 555 0199",alice));
        ChatMeta one=new ChatMeta(c("",0,"m","t"),r,names,Collections.emptyMap(),prefs);
        assertEquals(Chat.DIRECT,one.chat);assertEquals("Alice",one.title);
        assertEquals(Format.LIKELY_MMS,one.tag.format);
        r.audience.add(bob);
        ChatMeta two=new ChatMeta(c("",0,null,null),r,names,Collections.emptyMap(),prefs);
        assertEquals(Chat.GROUP,two.chat);assertEquals("Alice, Bob",two.title);
        assertEquals(Format.POSSIBLE_RCS,two.tag.format);
        ChatMeta recycled=new ChatMeta(c("",0,null,null),row(true,alice,"+1 503-555-0100"),names,Collections.emptyMap(),prefs);
        assertEquals(Chat.DIRECT,recycled.chat);
    }
    @Test public void neitherRestrictedNorMediaProvesRcs(){
        MessageFilter.Row m=new MessageFilter.Row(DataType.MMS,2,T,false,true,"",Collections.singleton(bob));
        ChatMeta one=new ChatMeta(c("",1,null,null),m,names,Collections.emptyMap(),prefs);
        assertEquals(Chat.UNKNOWN,one.chat);assertEquals(Format.UNRESOLVED,one.tag.format);
        ChatMeta two=new ChatMeta(c("",1,null,null),m,names,Collections.singletonMap("23",3),prefs);
        assertEquals(Chat.GROUP,two.chat);assertEquals("Bob and others",two.title);
    }
    @Test public void correctionMatchesOnlyUnchangedMessage(){
        MessageFilter.Row r=row(true,bob);
        prefs.edit().putString("format."+ChatMeta.identity(r),"RCS").commit();
        assertEquals(Format.RCS,new ChatMeta(c("",1,null,null),r,names,Collections.emptyMap(),prefs).tag.format);
        MessageFilter.Row other=row(true,alice);
        assertEquals(Format.POSSIBLE_RCS,new ChatMeta(c("",1,null,null),other,names,Collections.emptyMap(),prefs).tag.format);
    }
    static String sms(long t,String name,String address){
        return "X-smssync-type: 1\r\nX-smssync-address: +15035550126\r\nFrom: "+name+" <"+address+"@unknown.email>\r\n"+headers("SMS",""+t,null);
    }
    @Test public void namesNeedTwoDistinctDatesAndAnExactDirectionalMatch()throws Exception{
        String who="5035550126";
        try(Index i=new Index(app,EMAIL)){
            assertNull(parse(sms(T,"Lee","5035550127")).hint);
            assertNull(parse(sms(T,"Lee",who).replace("From:","To:")).hint);
            assertNull(parse(sms(T,"Lee",who).replace("@unknown.email","@example.com")).hint);
            Match.Stamp a=parse(sms(T,"Lee",who));
            assertNotNull(a.hint);i.page("All",1,1,1,1,Arrays.asList(a,a));
            assertEquals("",i.lookupName(NameBook.digest(who)));
            i.page("All",1,2,2,2,Collections.singletonList(parse(sms(T+10000,"Lee","+15035550126"))));
            names.bind(i);assertEquals("Lee",names.display("+1 503 555 0126"));
            prefs.edit().putBoolean("history",false).commit();
            NameBook off=new NameBook(app);off.bind(i);assertEquals(who,off.display(who));
            i.page("All",1,3,3,3,Collections.singletonList(parse(sms(T+20000,"Casey",who))));
            assertEquals("",i.lookupName(NameBook.digest(who)));
        }
    }
    @Test public void archiveEmailSubjectAndSenderCarryLabelWithoutChangingSmsKey()throws Exception{
        Robolectric.setupContentProvider(ArchiveFlowTest.FakeProvider.class,"sms");
        Device orig=new Device(app,EMAIL);
        try(Cursor messages=orig.rows(DataType.SMS,Match.FIRST,T)){
            assertTrue(messages.moveToFirst());
            Device.Prepared before=orig.prepare(messages,DataType.SMS,T-10000);
            prefs.edit().putString("aliases","503-555-0126 = Pat and Co").commit();
            Device now=new Device(app,EMAIL);
            Device.Prepared after=now.prepare(messages,DataType.SMS,T-10000);
            assertEquals(before.stamp.key,after.stamp.key);
            assertEquals("[SMS] Pat and Co",after.message.getSubject());
            assertTrue(after.message.getFrom()[0].toString().contains("Pat and Co"));
            after.save(now.temp);
        }
    }
    public static class Contacts extends ContentProvider {
        boolean conflict;
        public boolean onCreate(){return true;}
        public String getType(Uri u){return "";}
        public Uri insert(Uri u,ContentValues v){throw new AssertionError();}
        public int delete(Uri u,String s,String[] a){throw new AssertionError();}
        public int update(Uri u,ContentValues v,String s,String[] a){throw new AssertionError();}
        public Cursor query(Uri u,String[] projection,String where,String[] args,String sort){
            MatrixCursor c=new MatrixCursor(projection);
            c.addRow(new Object[]{101,"Wrong prefix","2025550126","+12025550126"});
            c.addRow(new Object[]{102,"Sam","(503) 555-0126","+15035550126"});
            if(conflict)c.addRow(new Object[]{103,"Taylor","5035550126","+15035550126"});
            return c;
        }
    }
    @Test public void exactContactsOnlyAndNoArbitraryAmbiguousChoice(){
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_CONTACTS);
        Contacts people=Robolectric.setupContentProvider(Contacts.class,PhoneLookup.CONTENT_FILTER_URI.getAuthority());
        assertEquals("Sam",new NameBook(app).display("tel:+15035550126"));
        people.conflict=true;
        assertEquals("5035550126",new NameBook(app).display("5035550126"));
        assertEquals("Alice",new NameBook(app).display("tel:+15035550100/TYPE=PLMN"));
        assertEquals("+442071234567",NameBook.number("+44 20 7123 4567"));
    }
    @Test public void yearlyReportChecksAccountAndTracksCountsWithoutSavingBodies(){
        try(GapBook book=new GapBook(app)){
            book.begin(false,"A",EMAIL);long old=T-400L*86400000;
            book.count(T,GapBook.MATCH);book.count(T,GapBook.SKIP);book.count(T,GapBook.HELD);
            MessageFilter.Row r=row(true,alice,bob);
            ChatMeta m=new ChatMeta(c("rcs",0,null,null),r,names,Collections.emptyMap(),prefs);
            book.add(old,r,m);book.add(T,null,null);
            assertFalse(book.load(-1,null,null,0,"A",EMAIL).valid);
            book.finish();GapBook.Page v=book.load(-1,Format.RCS,Chat.GROUP,0,"A",EMAIL);
            assertEquals(2,v.years.size());assertEquals(1,v.count);
            assertArrayEquals(new int[]{1,1,1,1},v.years.get(2026));
            assertFalse(v.records.get(0).digest.contains("Hello"));
            assertFalse(book.load(-1,null,null,0,"A","other@example.test").valid);
            assertTrue(book.load(-1,null,null,0,"B",EMAIL).changed);
            assertEquals(0,book.load(-1,null,Chat.DIRECT,0,"B",EMAIL).count);
        }
    }
}
