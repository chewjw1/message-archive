// Private 3.10 • synthetic archive conversation tests. Apache-2.0.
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
public class Threads310Test {
    private static final String A="2025550142",B="2025550168",C="2025550171";
    private static final long OLD=Instant.parse("2012-01-01T02:00:00Z").toEpochMilli();
    private static final long RECENT=Instant.parse("2026-09-01T11:15:00Z").toEpochMilli();
    private static final ZoneId Z=ZoneId.of("America/Chicago");
    private static final String MAX="18446744073709551615";
    private Catalog c;
    private SQLiteDatabase db;
    private Application app;
    private Threads threads;
    private int gen=1;
    @Before public void start(){
        app=RuntimeEnvironment.getApplication();c=new Catalog(app,"local@test.invalid");
        db=c.db();threads=new Threads(c);
    }
    @After public void end(){threads.close();c.close();}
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
        c.put("phone",phone?1:0);
    }
    private Threads.View anchor(String id){return threads.read("",0,0,id);}
    private Threads.Item item(String id){
        for(Threads.Item v:anchor(id).items)if(id.equals(v.id))return v;
        throw new AssertionError("Anchor missing");
    }
    @Test public void olderThanPhoneSearchTimeZoneAndLargeGmailIds()throws Exception{
        mail(MAX,"SMS",OLD,"",A,"Older label","Received");
        mail("2","MMS",RECENT,"x",A,"Alex Chen","Sent · One-to-one");
        mail("3","SMS",RECENT,"y",B,"Alex Chen","Sent");
        mail("4","Unknown",0,"","","","Direction unknown");
        local(RECENT,"y","eligible");publish(true);
        Threads.Page all=threads.list("",0,0);
        assertEquals(Z.getId(),all.zone);
        assertEquals(Arrays.asList(2026,2011,-1),all.years);assertEquals(3,all.rows.size());
        assertEquals(2,threads.list("aLeX",0,0).rows.size());
        assertEquals(1,threads.list("+1 (202) 555-0142",0,0).rows.size());
        assertEquals("Alex Chen",threads.list("Older label",0,0).rows.get(0).title);
        assertTrue(threads.list("%_",0,0).rows.isEmpty());
        Threads.ThreadRow only=threads.list("alex",2011,0).rows.get(0);
        assertEquals(1,only.count);assertEquals(OLD,only.first);assertEquals(OLD,only.last);
        Threads.View thread=anchor(MAX);
        assertEquals(2,thread.total);assertEquals(Z.getId(),thread.zone);
        assertEquals(Arrays.asList(2026,2011),thread.years);
        assertEquals(only.key,thread.row.key);assertEquals("only",item(MAX).state);
        assertEquals(2011,item(MAX).year);assertFalse(item(MAX).phoneCollision);
        assertTrue(item(MAX).phoneCompared);
        assertEquals(MAX,threads.read(only.key,2011,0,null).items.get(0).id);
        assertEquals("exact",item("3").state);
        assertNull(threads.read(only.key,0,0,"3").row);
        assertEquals(-1,threads.read("",-1,0,"4").items.get(0).year);
    }
    @Test public void groupsPartialRostersAndUnlabeledMmsStayApart()throws Exception{
        mail("1","SMS",OLD,"",A,"Taylor","Sent");
        mail("2","MMS",OLD,"",A,"Taylor","Received · Group");
        mail("3","MMS",OLD,"",A,"Taylor","Received · Group");
        mail("4","MMS",OLD,"",A+", "+B,"","Sent · Group");
        mail("5","MMS",OLD,"",B+", "+A,"","Sent · Multiple recipients");
        mail("6","MMS",OLD,"",A+", "+C,"","Sent · Group");
        mail("7","MMS",OLD,"",A,"Taylor","Received");
        mail("8","MMS",OLD,"",A,"Taylor","Received · One-to-one");
        mail("9","SMS",OLD,"","","Taylor","Sent");
        mail("10","SMS",OLD,"","","Taylor","Sent");
        publish(false);
        assertEquals(8,threads.list("",0,0).rows.size());
        assertEquals(2,anchor("1").total);assertFalse(anchor("1").row.group);
        assertEquals(1,anchor("2").total);assertTrue(anchor("2").row.group);assertTrue(anchor("2").row.uncertain);
        assertEquals(2,anchor("4").total);assertTrue(anchor("4").row.group);assertFalse(anchor("4").row.uncertain);
        assertEquals(1,anchor("6").total);assertTrue(anchor("7").row.uncertain);
        assertEquals(1,anchor("9").total);assertFalse(item("9").phoneCompared);
    }
    @Test public void ambiguousCopiesWeakMatchesAndPhoneOnlyCollisions()throws Exception{
        mail("1","SMS",OLD,"",A,"Taylor","Sent");local(OLD,"local","eligible");
        mail("2","SMS",OLD+1000,"k",A,"Taylor","Sent");mail("3","SMS",OLD+1000,"k",A,"Taylor","Sent");
        local(OLD+1000,"k","eligible");
        mail("4","MMS",OLD+2000,"v",A,"Taylor","Sent");local(OLD+2999,"","filtered");
        mail("5","SMS",OLD+3000,"",A,"Taylor","Sent");mail("6","SMS",OLD+3000,"",A,"Taylor","Sent");
        mail("7","SMS",OLD+3000,"",B,"Taylor","Sent");
        for(int i=1;i<=3;i++)add(i,"20"+i,"SMS",RECENT,"",A,"Taylor","Received","");
        publish(true);
        assertEquals("time",item("1").state);assertEquals(A,item("1").address);
        assertEquals("ambiguous",item("2").state);assertEquals("extra",item("3").state);
        assertEquals(2,item("2").copies);assertEquals(2,item("3").copies);
        assertTrue(item("4").phoneCollision);assertFalse(item("5").phoneCollision);
        assertEquals(2,item("5").copies);assertEquals(2,item("6").copies);assertEquals(1,item("7").copies);
        assertNull(anchor("201").row);assertNull(anchor("202").row);assertNull(anchor("203").row);
    }
    @Test public void oldestNewestAndAnchorNavigationHaveStablePageBoundaries()throws Exception{
        int n=3*Threads.PAGE+1;
        for(int i=1;i<=n;i++)mail(""+i,"SMS",OLD+i/2*1000L,"k"+i,A,"Taylor","Sent");
        for(int i=1;i<=Threads.PAGE;i++)mail("100"+i,"SMS",RECENT,"","555"+i,"","Sent");
        publish(false);
        Threads.Page first=threads.list("",0,0);assertTrue(first.more);assertEquals(Threads.PAGE,first.rows.size());
        Threads.Page second=threads.list("",0,1);assertFalse(second.more);assertEquals(1,second.rows.size());
        String key=second.rows.get(0).key;
        assertEquals(1,threads.read(key,0,-1,"").items.size());
        assertEquals(3,anchor("1").page);assertEquals(0,anchor(""+n).page);
        Set<String> seen=new HashSet<>();
        long last=Long.MAX_VALUE;
        for(int p=0;p<=3;p++){
            Threads.View v=threads.read(key,0,p,"");
            assertEquals(p,v.page);assertEquals(p<3,v.more);
            for(Threads.Item row:v.items){assertTrue(seen.add(row.id));assertTrue(last>=row.ms);last=row.ms;}
        }
        assertEquals(n,seen.size());
    }
    @Test public void noCatalogWritesAcrossDraftPublicationClearAndAccountSwitch()throws Exception{
        assertTrue(threads.list("",0,0).rows.isEmpty());
        mail("1","SMS",OLD,"",A,"Old","Sent");publish(false);
        gen=2;c.put("draft",2);mail("2","MMS",RECENT,"",B,"New","Sent");
        String before=DatabaseUtils.stringForQuery(db,"SELECT total_changes()",null);
        assertEquals("Old",threads.list("",0,0).rows.get(0).title);assertNull(anchor("2").row);
        assertEquals(before,DatabaseUtils.stringForQuery(db,"SELECT total_changes()",null));
        publish(false);assertNull(anchor("1").row);assertEquals("New",anchor("2").row.title);
        try(Catalog other=new Catalog(app,"another@test.invalid");Threads t=new Threads(other)){
            assertTrue(t.list("",0,0).rows.isEmpty());assertNull(t.read("",0,0,"2").row);
        }
        c.clear();assertTrue(threads.list("",0,0).rows.isEmpty());
    }
    @Test public void halfMillionReadOnlyReferencesCanJumpTo2011WithoutRebuildingCoverage(){
        // Construct a complete catalog using 3.9's existing unmodified schema.
        db.beginTransactionNonExclusive();
        try{
            db.execSQL("WITH RECURSIVE seq(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM seq WHERE n<500000) "+
                "INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) "+
                "SELECT 1,'18446744073708'||printf('%06d',n),0,'SMS',"+(OLD-600000000L)+"+n*1000,'',"+
                "CASE n%5 WHEN 0 THEN '"+B+"' ELSE '"+A+"' END,CASE n%5 WHEN 0 THEN 'Kai' ELSE 'Jean' END,'Sent','' FROM seq");
            db.execSQL("INSERT INTO listing SELECT 1,r,0,t,2011,12,ms,'only',1,0,'' FROM source");
            c.put("active",1);c.put("zone",Z.getId());c.put("date",1);db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        Threads.Page p=threads.list("",0,0);assertEquals(2,p.rows.size());
        assertEquals(500000,p.rows.get(0).count+p.rows.get(1).count);
        Threads.View v=anchor("18446744073708000001");
        assertEquals(400000,v.total);assertFalse(v.more);
        assertEquals(Collections.singletonList(2011),v.years);
        assertEquals("18446744073708000001",v.items.get(v.items.size()-1).id);
        assertEquals(100000,threads.list("kai",2011,0).rows.get(0).count);
        assertEquals(500000,DatabaseUtils.queryNumEntries(db,"listing"));
    }
}
