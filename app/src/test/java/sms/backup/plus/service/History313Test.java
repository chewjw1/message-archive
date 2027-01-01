// Private 3.13 • synthetic archive conversation tests. Apache-2.0.
package sms.backup.plus.service;

import android.app.Application;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import java.time.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class History313Test {
    private static final String A="2025550142",B="2025550168",C="2025550171";
    private static final long OLD=Instant.parse("2012-01-01T02:00:00Z").toEpochMilli();
    private static final long RECENT=Instant.parse("2026-09-01T11:15:00Z").toEpochMilli();
    private static final ZoneId Z=ZoneId.of("America/Chicago");
    private static final String MAX="18446744073709551615";
    private Catalog c;
    private SQLiteDatabase db;
    private Application app;
    private History h;
    private int gen=1;
    @Before public void start(){
        app=RuntimeEnvironment.getApplication();c=new Catalog(app,"local@test.invalid");
        db=c.db();h=new History(c);
    }
    @After public void end(){h.close();c.close();}
    private void add(int src,String id,String kind,long ms,String key,String addr,String title,String detail,String base){
        db.execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(?,?,?,?,?,?,?,?,?,?)",
            new Object[]{gen,id,src,kind,ms,key,addr,title,detail,base});
    }
    private void mail(String id,String kind,long ms,String key,String addr,String title,String detail){
        add(0,id,kind,ms,key,addr,title,detail,"");
    }
    private void local(long ms,String key,String state){
        add(4,null,"SMS",ms,key,B,"Local","Sent",state);
    }
    private void publish(boolean phone)throws Exception{
        new InventoryJoin(c,gen,Z,()->{}).build(msg->{});
        c.put("active",gen);c.put("zone",Z.getId());c.put("date",gen*1000L);
        c.put("phone",phone?1:0);h.prepare(n->{});
    }
    final String who="d/"+A;
    private Threads.Item find(String id){
        for(Threads.Item item:h.read("",0,0,id).items)if(item.id.equals(id))return item;
        throw new AssertionError("Missing item");
    }
    private void data()throws Exception{
        mail("1","SMS",OLD,"",A,"Alex","Received");
        mail("2","MMS",OLD+120000L,"",A,"Alex","Sent");
        mail("3","MMS",OLD+180000L,"",A,"Alex","Sent · One-to-one");
        mail("4","RCS",OLD+86400000L,"",A,"Alexander","Received · One-to-one");
        mail("5","MMS",OLD+86400000L,"",A,"Alex","Received · Group");
        mail("6","MMS",OLD+86400000L,"",B+", "+A,"Alex","Sent · Group");
        mail("7","MMS",RECENT,"",A+", "+B,"Alex","Sent · Group");
        mail("8","SMS",RECENT,"",B,"Alex","Sent");
        mail("9","SMS",RECENT,"",A,"Alexander","Sent");
        publish(true);
    }
    @Test public void samePersonMixedHistoryKeepsGroupBoundariesAndDetails()throws Exception{
        data();
        assertEquals(4,h.list("",0,0).rows.size());
        assertTrue(find("2").older);assertFalse(find("3").older);
        assertEquals(5,h.read(who,0,0,"2").total);assertEquals(3,h.read(who,2011,0,"1").total);
        assertNull(h.read(who,2011,0,"5").row);
        assertNull(h.read(who,2011,0,"8").row);
        assertEquals(2,h.read("",0,0,"7").total);assertTrue(h.read("",0,0,"5").row.uncertain);
        assertEquals("Alexander",h.read(who,0,0,"1").row.title);
        assertEquals("2",h.jump(who,OLD+1));assertEquals("9",h.jump(who,RECENT+1));
        assertNull(h.item("2",who,2026));assertNull(h.item("2","d/"+B,2011));
        assertEquals("2",h.item("2",who,2011).id);
        assertEquals(Arrays.asList(2026,2012,2011),h.list("Alexander",0,0).years);
        assertEquals(1,h.list("alexander",2011,0).rows.size());
    }
    @Test public void linkReversibleAndScopedToDisplay()throws Exception{
        data();
        h.link(who,"+1 (202) 555-0168",true);h.prepare(n->{});
        assertEquals(6,h.read(who,0,0,"8").total);
        assertEquals("Alexander",h.read(who,0,0,"8").row.title);
        assertEquals(A,h.read(who,0,0,"8").row.address);
        assertEquals(B,find("8").address);
        assertEquals(Collections.singletonList(B),h.linked(who));
        assertEquals(2,h.list(B,0,0).rows.size());
        try{h.link(who,A,true);fail();}catch(IllegalArgumentException ok){}
        try{h.link(who,C,true);fail();}catch(IllegalArgumentException ok){}
        h.link(who,B,false);h.prepare(n->{});
        assertEquals(5,h.read(who,0,0,null).total);assertEquals(1,h.read("",0,0,"8").total);
        assertEquals(9,DatabaseUtils.queryNumEntries(db,"listing"));
    }
    @Test public void phoneConflictAndDuplicateWarningsSurvive()throws Exception{
        mail("1","SMS",OLD,"x",A,"Taylor","Sent");mail("2","SMS",OLD,"x",A,"Taylor","Sent");
        mail("3","MMS",OLD+2000,"v",A,"Taylor","Sent");local(OLD+2999,"","filtered");
        publish(true);
        assertEquals(2,find("1").copies);assertEquals(2,find("2").copies);
        assertTrue(find("3").phoneCollision);assertFalse(find("1").phoneCollision);
    }
    static MediaInfo info(int bits,int photos,int videos){
        MediaInfo m=new MediaInfo();m.bits=bits;m.photos=photos;m.videos=videos;return m;
    }
    @Test public void mediaTypesRemainUnknownUntilVerifiedAndResumeById()throws Exception{
        data();assertEquals(6,h.unknown("",0));assertEquals(2,h.unknown(who,2011));
        assertEquals(2,h.filtered(who,0,History.TEXT,0,9).size());
        List<String> first=h.pending(who,0,Long.MAX_VALUE,2);assertEquals(2,first.size());
        assertEquals(1,h.pending(who,0,h.row(first.get(1)),2).size());
        h.save(Collections.singletonMap("2",info(History.TEXT,0,0)));
        h.save(Collections.singletonMap("3",info(History.PHOTO|History.VIDEO,2,1)));
        h.save(Collections.singletonMap("4",info(0,0,0)));
        h.close();h=new History(c);h.prepare(n->fail("Unexpected rebuild"));
        assertEquals(1,h.unknown(who,0));assertEquals(0,h.unknown(who,2026));
        assertEquals("4",h.pending(who,0,Long.MAX_VALUE,6).get(0));
        assertEquals(3,h.filtered(who,0,History.TEXT,0,9).size());
        assertEquals("3",h.filtered(who,2011,History.PHOTO,0,9).get(0).id);
        assertEquals("3",h.filtered("",0,History.VIDEO,0,9).get(0).id);
        assertEquals(0,h.filtered(who,0,History.AUDIO,0,9).size());
    }
    @Test public void personStatsLocalDaysAndNoLongGapInResponseTime()throws Exception{
        data();h.save(Collections.singletonMap("3",info(History.PHOTO|History.VIDEO,2,1)));
        PeopleStats s=PeopleStats.load(h,who,Z);
        assertEquals(5,s.total);assertEquals(2,s.sms);assertEquals(2,s.mms);assertEquals(1,s.rcs);
        assertEquals(2,s.photos);assertEquals(1,s.videos);assertEquals(2,s.unknown);assertEquals(1,s.legacy);
        assertEquals(3,s.sent);assertEquals(2,s.received);
        assertEquals(2,s.streak);assertEquals(3,s.days);assertEquals(2,s.replies);
        assertEquals(OLD,s.first);assertEquals(RECENT,s.last);assertEquals(3,s.peakCount);
        assertEquals(3,(int)s.years.get(2011));assertEquals(3,(int)s.months.get(201112));assertEquals(1,(int)s.months.get(201201));
    }
    @Test public void encryptedOptInSearchIsBoundToMessageAndCanBeErased()throws Exception{
        data();SavedText text=new SavedText(h,new javax.crypto.spec.SecretKeySpec(new byte[32],"AES"));
        text.put("1","hello");assertNull(text.get("1"));assertFalse(text.enabled());
        text.enable();
        text.put("1","Hello old photo");text.put("9","Hello again");
        assertEquals("Hello old photo",text.get("1"));
        assertEquals(0,DatabaseUtils.longForQuery(h.db,"SELECT count(*) FROM offline WHERE instr(encoded,cast('Hello' AS blob))>0",null));
        assertEquals(Arrays.asList("9","1"),text.find("hELLo",who,0,()->{}));
        assertEquals(Collections.singletonList("1"),text.find("hello",who,2011,()->{}));
        assertTrue(text.find("hello","d/"+B,0,()->{}).isEmpty());
        h.db.execSQL("UPDATE offline SET encoded=(SELECT encoded FROM offline WHERE id='9') WHERE id='1'");
        assertNull(text.get("1"));assertEquals(Collections.singletonList("9"),text.find("hello",who,0,()->{}));
        text.erase();assertFalse(text.enabled());assertEquals(0,DatabaseUtils.queryNumEntries(h.db,"offline"));
        assertEquals(9,DatabaseUtils.queryNumEntries(db,"listing"));
    }
    @Test public void cancelledPreparationRollsBackAndOtherAccountsStayIsolated()throws Exception{
        data();gen=2;c.put("draft",gen);mail("10","MMS",RECENT,"",A,"Draft","Received");
        assertNull(h.item("10","",0));
        try(Catalog other=new Catalog(app,"two@example.test");History h2=new History(other)){
            assertFalse(History.file(other).equals(History.file(c)));
            assertEquals(0,DatabaseUtils.queryNumEntries(h2.db,"routes"));
        }
        c.put("date",3333);
        try{h.prepare(n->{if(n==0)c.put("date",4444);});fail();}catch(IllegalStateException good){}
        assertEquals(9,DatabaseUtils.queryNumEntries(h.db,"routes"));h.prepare(n->{});
        assertEquals(9,DatabaseUtils.queryNumEntries(h.db,"routes"));c.clear();
        assertEquals(0,DatabaseUtils.queryNumEntries(h.db,"routes"));
    }
    @Test public void halfMillionReopensWithoutRebuildingOrChangingCoverage(){
        db.beginTransactionNonExclusive();
        try{
            db.execSQL("WITH RECURSIVE seq(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM seq WHERE n<527026) "+
                "INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) "+
                "SELECT 1,printf('%d',n),0,CASE n%5 WHEN 0 THEN 'MMS' ELSE 'SMS' END,"+(OLD-600000000L)+"+n*1000,'',"+
                "CASE n%2 WHEN 0 THEN '"+B+"' ELSE '"+A+"' END,CASE n%2 WHEN 0 THEN 'Kai' ELSE 'Jean' END,'Sent','' FROM seq");
            db.execSQL("INSERT INTO listing SELECT 1,r,0,t,2011,12,ms,'only',1,0,'' FROM source");
            c.put("active",1);c.put("zone",Z.getId());c.put("date",1);db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        long start=System.nanoTime();h.prepare(n->{});long built=System.nanoTime();
        h.close();h=new History(c);h.prepare(n->fail("Published routes must be reused"));
        assertEquals(263513,h.list("kai",2011,0).rows.get(0).count);
        long searched=System.nanoTime();
        Threads.View v=h.read("",0,0,"1");assertEquals(263513,v.total);assertFalse(v.more);
        assertEquals("1",v.items.get(v.items.size()-1).id);
        assertEquals(527026,DatabaseUtils.queryNumEntries(db,"listing"));
        System.out.println("Synthetic history 527026 rows: organize ms="+(built-start)/1000000+", reopen and find ms="+(searched-built)/1000000+", oldest jump ms="+(System.nanoTime()-searched)/1000000);
    }
    @Test public void explicitRcsAndUncertainMmsKeepOriginalRestoreType()throws Exception{
        mail("1","MMS",OLD,"",A,"Alex","Received · One-to-one · RCS (labeled)");
        mail("2","MMS",OLD+120000L,"",A,"Alex","Sent · Possible RCS");
        mail("3","MMS",OLD+180000L,"",A,"Alex","Sent · One-to-one · RCS (manual)");
        publish(true);h.save(Collections.singletonMap("1",info(History.TEXT,0,0)));
        assertEquals("MMS",find("1").kind);assertEquals("RCS · Text only",History.caption(find("1")));
        assertEquals("MMS",History.caption(find("2")));
        PeopleStats s=PeopleStats.load(h,who,Z);assertEquals(2,s.rcs);assertEquals(1,s.mms);
        assertEquals(2,h.unknown(who,0));
        assertEquals(Arrays.asList("3","1"),h.matches(Arrays.asList("4","3","1"),who,2011));
        assertTrue(h.matches(Arrays.asList("3","2","1"),who,2012).isEmpty());
    }
    @Test public void directionPreservesGroupYearAndUnclassifiedRows()throws Exception{
        mail("1","MMS",RECENT,"",A+", "+B,"Alex","Received · Group");
        mail("2","RCS",RECENT+10000,"",B+", "+A,"Alex","Sent · Group");
        mail("3","MMS",RECENT+20000,"",A,"Alex","Unknown");
        mail("4","MMS",OLD,"",A,"Alex","Received");
        publish(true);
        var received=History.Direction.RECEIVED;var sent=History.Direction.SENT;
        assertEquals(4,h.unknown("",0));assertEquals(2,h.unknown("",0,received));
        assertEquals(1,h.unknown("",2026,sent));assertEquals(1,h.unknown("",2026,received));
        assertEquals(List.of("1"),h.pending("",2026,Long.MAX_VALUE,50,received));
        assertEquals(List.of("2"),h.pending("",0,Long.MAX_VALUE,50,sent));
        h.db.execSQL("INSERT INTO parts SELECT id,2,1,0 FROM routes");
        assertEquals(4,h.mediaRows("",0,History.PHOTO).length);
        assertEquals(0,h.mediaRows(who,2026,History.PHOTO,received).length);
        String group="g/"+A+","+B;
        assertEquals(2,h.mediaRows(group,2026,History.PHOTO).length);
        long[] order=h.mediaRows(group,2026,History.PHOTO,received);
        assertEquals(1,order.length);
        assertEquals("1",h.mediaPage(group,2026,History.PHOTO,order,0,18,received).get(0).id);
        assertThrows(IllegalStateException.class,()->h.mediaPage(group,2026,History.PHOTO,order,0,18,sent));
        assertEquals(1,h.mediaRows(group,2026,History.PHOTO,sent).length);
    }
}
