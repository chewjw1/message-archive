// SMS Backup+ Private 3.17.1. Synthetic group MMS fixtures only. Apache-2.0.
package sms.backup.plus.service;
import android.database.DatabaseUtils;
import android.content.Intent;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
public class Group3171Test {
    static final String A="2025550101",B="2025550102",C="2025550103",ME="2025550100",AB="g/"+A+","+B;
    final Browser310Test f=new Browser310Test();
    Catalog c;History h;
    static long time(int i){return 1680000000L+i;}
    static String person(String n){return n.equals(A)?"Alex":n.equals(B)?"Bailey":"Casey";}
    static String box(String n){return person(n)+" <+1"+n+"@unknown.email>";}
    static String roles(String a,String b){
        return "[[\"130\",\"+1"+a+"\"],[\"130\",\"+1"+b+"\"],[\"137\",\"+1"+a+"\"],[\"151\",\""+ME+"\"]]";
    }
    static byte[] header(int id,String a,String b,String own,String data){
        String raw="From: "+box(a)+"\r\nTo: "+box(b)+", "+own+" <"+ME+"@unknown.email>\r\n"+
            "X-smssync-date: "+time(id)+"\r\nX-smssync-datatype: MMS\r\nX-smssync-address: +1"+a+
            "\r\nX-smssync-type: 132\r\nX-Archive-Transport: UNRESOLVED\r\nX-Archive-Conversation: GROUP\r\n"+
            "X-smssync-key: "+Match.sha("msg"+id)+"\r\nX-Archive-MMS-Roles-B64: "+
            Base64.getEncoder().encodeToString(data.getBytes(StandardCharsets.UTF_8))+"\r\n\r\n";
        return raw.getBytes(StandardCharsets.US_ASCII);
    }
    static byte[] incoming(int id){
        String a=id%2==0?A:B,b=id%2==0?B:A;
        return header(id,a,b,"Me",roles(a,b));
    }
    @Before public void setup()throws Exception{
        f.setup();f.oldData();f.ui.p.edit().putInt("browse.photo.network",2).commit();
        c=new Catalog(f.ui.app,EMAIL);h=new History(c);
    }
    @After public void close(){h.close();c.close();f.after();}
    void mail(int i,String a,String t,String detail,String packed){
        String id=""+i;
        c.db().execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(1,?,0,'MMS',?,?,?,?,?,?)",
            new Object[]{id,1000*time(i),Match.sha("msg"+i),c.fields.put("addr",a),c.fields.put("title",t),detail,packed});
    }
    void seed(int count)throws Exception{
        mail(1,B+", "+A,"","Sent · Group","");
        mail(2,A,"Alex","Received · One-to-one","");
        mail(3,C+", "+A,"","Sent · Group","");
        for(int i=10;i<10+count;i++){String n=i%2==0?A:B;mail(i,n,person(n),"Received · Group · MMS or RCS","");}
        new InventoryJoin(c,1,ZoneOffset.UTC,()->{}).build(x->{});
        c.put("active",1);c.put("zone","UTC");c.put("date",1);c.put("draft",2);
        h.prepare(n->{});
    }
    Map<String,GroupRoster> verified()throws Exception{
        GroupRepair repair=new GroupRepair(h);
        Map<String,Threads.Item> candidates=repair.candidates(h.list("",0,0),"",0);
        Map<String,byte[]> data=new HashMap<>();
        for(String id:candidates.keySet())data.put(id,incoming(Integer.parseInt(id)));
        return repair.verify(candidates,data,Collections.emptySet());
    }
    @Test public void multiPageTwoSpeakersJoinSentRepliesNeverDirectOrDifferentRoster()throws Exception{
        seed(34);
        assertEquals(1,h.read("",0,0,"10").total);
        h.db.execSQL("INSERT INTO parts VALUES('10',2,1,0)");
        Map<String,GroupRoster> good=verified();assertEquals(34,good.size());
        GroupRepair repair=new GroupRepair(h);assertEquals(34,repair.apply(good,()->{}));
        assertEquals(0,repair.apply(good,()->{}));
        for(int i=0;i<3;i++){
            assertEquals(3,h.list("",0,0).rows.size());
            assertEquals(1,h.list("bailey",0,0).rows.size());
            assertEquals(35,h.read(AB,0,0,"10").total);
            assertEquals("Alex, Bailey",h.read(AB,2023,0,"11").row.title);
            assertEquals(1,h.read("d/"+A,0,0,"2").total);
            assertEquals(1,h.read("g/"+A+","+C,0,0,"3").total);
            assertEquals(A,h.item("10",AB,0).address);
            assertEquals(B,h.item("11",AB,0).address);
            PeopleStats stats=PeopleStats.load(h,AB,ZoneOffset.UTC);
            assertEquals(34,stats.received);assertEquals(1,stats.sent);assertEquals(1,stats.photos);
            assertEquals(37,c.read("All","",0,0,0).total.gmail);assertEquals(2,c.number("draft"));
            assertEquals(0,DatabaseUtils.longForQuery(h.db,"SELECT count(*) FROM rosters317 WHERE data LIKE '%Bailey%'",null));
            h.close();h=new History(c);
            if(i==1)c.put("date",3);
            h.prepare(n->{});
        }
        try(Index idx=new Index(f.ui.app,EMAIL)){
            assertEquals(990,idx.check("All Mail",778).uid);assertEquals(1,idx.unknown());assertEquals(1,idx.total("plan"));
        }
        assertEquals(212,f.ui.p.getLong(Backfill.SLOT,0));
        assertFalse(f.ui.p.getBoolean(Backfill.RUN,true));
    }
    @Test public void incompleteConflictingOrUnverifiedHeadersStaySeparate()throws Exception{
        for(byte[] b:Arrays.asList(header(10,A,B,"Someone",roles(A,B)),header(10,A,B,"Me",roles(A,C)),
            header(10,A,B,"Me",roles(B,A)),header(10,A,B,"Me","[]"),header(10,A,B,"Me",roles(A,B).replace("130","129")))){
            assertNull(GroupRoster.parse(b,ArchiveHeader.parse(b),Collections.emptySet()));
        }
        byte[] known=header(10,A,B,"Owner",roles(A,B));
        assertEquals(AB,GroupRoster.parse(known,ArchiveHeader.parse(known),Collections.singleton(ME)).key);
        assertNull(GroupRoster.parse(known,ArchiveHeader.parse(known),Collections.singleton(A)));
        seed(1);GroupRepair repair=new GroupRepair(h);
        Map<String,Threads.Item> rows=repair.candidates(h.list("",0,0),"",0);
        assertTrue(repair.verify(rows,Collections.singletonMap("10",incoming(12)),Collections.emptySet()).isEmpty());
        assertThrows(Match.Stop.class,()->repair.verify(rows,Collections.singletonMap("52",incoming(52)),Collections.emptySet()));
        assertEquals(1,h.read("",0,0,"10").total);
    }
    @Test public void filteringBySenderAlsoRecoversRepliesFromTheOtherSpeaker()throws Exception{
        seed(10);
        GroupRepair repair=new GroupRepair(h);
        Map<String,Threads.Item> candidates=repair.candidates(h.list("alex",2023,0),"alex",2023);
        assertEquals(10,candidates.size());
        assertFalse(candidates.containsKey("2"));
        for(String id:candidates.keySet())assertTrue(Integer.parseInt(id)>=10);
        byte[] conflicting=header(10,A,B,"Me",roles(A,B));
        assertNull(GroupRoster.parse(conflicting,ArchiveHeader.parse(conflicting),Collections.singleton(B)));
    }
    @Test public void cancellationRollsBackAndPublishedRowsStayIntact()throws Exception{
        seed(4);Map<String,GroupRoster> changed=verified();int[] n={0};
        GroupRepair repair=new GroupRepair(h);
        assertThrows(Match.Stop.class,()->repair.apply(changed,()->{if(++n[0]>1)throw new Match.Stop("Stopped");}));
        assertEquals(0,DatabaseUtils.queryNumEntries(h.db,"rosters317"));assertEquals(7,h.list("",0,0).rows.size());
        c.put("active",2);assertThrows(IllegalStateException.class,()->repair.apply(changed,()->{}));
        assertEquals(0,DatabaseUtils.queryNumEntries(h.db,"rosters317"));
    }
    @Test public void newlyScannedHeadersAreAvailableOffline()throws Exception{
        byte[] b=incoming(10);
        GroupRoster roster=GroupRoster.parse(b,ArchiveHeader.parse(b),Collections.emptySet());
        mail(10,A,"Alex","Received · Group",c.fields.put("roster/10",roster.pack()));
        seed(0);assertEquals(2,h.read(AB,0,0,"10").total);assertFalse(GroupRepair.relevant(h.list("",0,0)));
    }
    @Test public void boundedReadOnlyHeadersVerifyImmutableGmailId()throws Exception{
        byte[] b=incoming(10);String header=new String(b,StandardCharsets.US_ASCII);
        String s="* SEARCH 72\r\nA0 OK found\r\n* 5 FETCH (UID 72 X-GM-MSGID 10 BODY[HEADER.FIELDS (FROM TO)] {"+
            b.length+"}\r\n"+header+")\r\nA1 OK done\r\n";
        HistoryWire313Test wire=new HistoryWire313Test();
        List<String> ids=Collections.singletonList("10");
        assertArrayEquals(b,wire.script(s).groupHeaders(ids).get("10"));
        String sent=wire.sent.toString("US-ASCII");
        assertTrue(sent.contains("BODY.PEEK[HEADER.FIELDS"));assertTrue(sent.contains("X-ARCHIVE-MMS-ROLES-B64"));
        assertFalse(sent.contains("APPEND"));assertFalse(sent.contains("BODY.PEEK[]"));
        assertThrows(Exception.class,()->wire.script(s.replace("MSGID 10","MSGID 13")).groupHeaders(ids));
        assertThrows(Exception.class,()->wire.script(s.replace("UID 72","UID 73")).groupHeaders(ids));
    }
    public static final class Browser extends ConversationActivity {
        int calls,items;
        @Override Map<String,byte[]> recipientHeaders(LetterReader l,List<String> ids){
            assertNotSame(android.os.Looper.getMainLooper(),android.os.Looper.myLooper());
            calls++;items+=ids.size();assertTrue(ids.size()<=24);
            Map<String,byte[]> out=new LinkedHashMap<>();
            for(String s:ids)out.put(s,incoming(Integer.parseInt(s)));return out;
        }
    }
    @Test public void recentListRegroupsOnOpenAndDoesNotFetchAgain()throws Exception{
        seed(31);
        for(int i=0;i<2;i++){
            Intent intent=new Intent(f.ui.app,Browser.class);
            try(var controller=Robolectric.buildActivity(Browser.class,intent).setup()){
                Browser b=controller.get();for(int j=0;j<4;j++)f.settle(b);
                assertNotNull(f.ui.find(b,"Alex, Bailey"));
                assertEquals(i==0?31:0,b.items);assertEquals(i==0?2:0,b.calls);
            }
        }
    }
}
