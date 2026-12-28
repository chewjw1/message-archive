// Private 3.9. Deterministically generated local records only. Apache-2.0.
package sms.backup.plus.service;

import android.Manifest;
import android.app.Application;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Catalog39Test {
    private static final String ACCOUNT="catalog@example.test";
    private static final long T=1610000000000L;
    private final ZoneId zone=ZoneId.systemDefault();
    private Catalog c;
    private Application app;
    private SQLiteDatabase db;
    private int serial;
    @Before public void init(){
        app=RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.READ_SMS);
        c=new Catalog(app,ACCOUNT);db=c.db();
    }
    @After public void close(){c.close();}
    private void source(int src,String kind,long ms,String key,String state){
        db.execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(1,?,?,?,?,?,'2025550142','Taylor','Sent',?)",
            new Object[]{src==4?null:"m"+(++serial),src,kind,ms,key,state});
    }
    private void mail(int src,String kind,long ms,String key){source(src,kind,ms,key,"");}
    private void local(long ms,String key){source(4,"SMS",ms,key,"eligible");}
    private void publish(ZoneId z)throws Exception{
        new InventoryJoin(c,1,z,()->{}).build(msg->{});
        c.put("date",System.currentTimeMillis());c.put("zone",z.getId());
        c.put("filter",MessageFilter.revision(app));c.put("changed",c.changeStamp());
        c.put("phone",1);c.put("active",1);
    }
    private Catalog.Model all(){return c.read("All","",0,0,0);}
    private static void reconcile(Catalog.Totals expected,Collection<Catalog.Totals> parts){
        long mail=0,sms=0,mms=0,eligible=0,exact=0,filtered=0,held=0,only=0,gap=0;
        for(Catalog.Totals p:parts){
            mail+=p.gmail;sms+=p.sms;mms+=p.mms;eligible+=p.eligible;exact+=p.exact;
            filtered+=p.filtered;held+=p.held;only+=p.only;gap+=p.gap;
        }
        assertEquals(expected.gmail,mail);assertEquals(expected.sms,sms);assertEquals(expected.mms,mms);
        assertEquals(expected.eligible,eligible);assertEquals(expected.exact,exact);assertEquals(expected.gap,gap);
        assertEquals(expected.filtered,filtered);assertEquals(expected.held,held);assertEquals(expected.only,only);
    }
    @Test public void halfMillionHeadersAndTwoHundredThousandPhoneRecordsAcrossFiveYears()throws Exception{
        // Ten half-year cohorts of 50,000. The phone retains only the last four.
        // IDs are decimal strings beyond signed 64-bit range. Fixture keys need
        // only be distinct, so no real addresses, messages or digests are used.
        StringBuilder time=new StringBuilder("CASE n/50000 ");
        for(int i=0;i<10;i++)time.append("WHEN ").append(i).append(" THEN ")
            .append(LocalDate.of(2021+i/2,i%2==0?1:7,5).atStartOfDay(zone).toInstant().toEpochMilli()).append(" ");
        time.append("END");
        db.beginTransactionNonExclusive();
        try{
            db.execSQL("WITH RECURSIVE seq(n) AS (VALUES(0) UNION ALL SELECT n+1 FROM seq WHERE n<499999) "+
                "INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) "+
                "SELECT 1,'18446744073709'||printf('%06d',n),0,CASE n%2 WHEN 0 THEN 'SMS' ELSE 'MMS' END,"+
                time+"+(n%50000)*1000,printf('%064x',n+1),"+
                "CASE n%5 WHEN 0 THEN '2025550102' ELSE '2025550117' END,"+
                "CASE n%5 WHEN 0 THEN 'Parker' ELSE 'Taylor' END,'Sent','' FROM seq");
            db.execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) "+
                "SELECT g,NULL,4,t,ms+CASE WHEN (r-1)%10 IN(3,5,8) THEN 86400000 ELSE 0 END,"+
                "CASE WHEN (r-1)%10 IN(5,8) THEN '' ELSE k END,addr,title,detail,"+
                "CASE (r-1)%10 WHEN 5 THEN 'filtered' WHEN 8 THEN 'held' ELSE 'eligible' END "+
                "FROM source WHERE g=1 AND src=0 AND r>300000");
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        assertEquals(700000,DatabaseUtils.queryNumEntries(db,"source"));
        publish(zone);
        Catalog.Model result=c.read("All","",2025,7,0);
        assertFalse(result.stale);assertFalse(result.partial);assertTrue(result.phone);
        Catalog.Totals t=result.total;
        assertEquals(500000,t.gmail);assertEquals(250000,t.sms);assertEquals(250000,t.mms);
        assertEquals(160000,t.eligible);assertEquals(140000,t.exact);assertEquals(20000,t.gap);
        assertEquals(20000,t.filtered);assertEquals(20000,t.held);assertEquals(360000,t.only);
        assertEquals("87.5%",InventoryActivity.percentage(t.exact,t.eligible));
        assertEquals(5,result.years.size());assertEquals(2,result.months.size());
        reconcile(t,result.years.values());reconcile(result.years.get(2025),result.months.values());
        assertEquals(100000,result.years.get(2021).only);assertEquals(0,result.years.get(2021).eligible);
        assertEquals(50000,result.months.get(7).gmail);assertEquals(35000,result.months.get(7).exact);
        Catalog.Model names=c.read("All"," pArKeR ",2025,7,0);
        Catalog.Model digits=c.read("All","+1 (202) 555-0102",2025,7,0);
        assertEquals(100000,names.total.gmail);assertEquals(20000,names.total.eligible);
        assertEquals(20000,names.total.exact);assertEquals(20000,names.total.filtered);
        reconcile(names.total,digits.years.values());reconcile(digits.years.get(2025),names.months.values());
        assertEquals(10000,digits.months.get(7).gmail);assertEquals("Parker",digits.items.get(0).title);
        Catalog.Totals sms=c.read("SMS","",0,0,0).total,mms=c.read("MMS","",0,0,0).total;
        reconcile(t,Arrays.asList(sms,mms));assertEquals(80000,sms.exact);assertEquals(60000,mms.exact);
        assertEquals(20000,mms.gap);assertEquals(0,sms.gap);
        assertTrue(result.more);assertEquals(Catalog.PAGE,result.items.size());
        Catalog.Model second=c.read("All","",2025,7,1);
        assertTrue(result.items.get(Catalog.PAGE-1).ms>second.items.get(0).ms);
    }
    @Test public void collisionsOutsideAndNoLongerPresentAreNotExactMatches()throws Exception{
        String a=Match.sha("sample A"),b=Match.sha("sample B");
        mail(0,"SMS",T,a);mail(0,"SMS",T,b);local(T,a);local(T,b);
        mail(0,"SMS",T+1000,a);mail(0,"SMS",T+1000,a);local(T+1000,a);
        mail(0,"SMS",T+2000,"");local(T+2000,a);
        mail(0,"MMS",T+3000,a);local(T+3000,a);
        for(int src=1;src<=3;src++){
            long ms=T+3000+src*1000L;
            mail(src,"SMS",ms,a);local(ms,a);
        }
        mail(0,"SMS",T+7000,a);local(T+7000,a);local(T+7000,a);
        mail(0,"Unknown",T+8000,a);local(T+8000,a);
        mail(0,"SMS",T+9000,b);local(T+9000,a);
        source(4,"SMS",T+10000,"","filtered");source(4,"SMS",T+10000,"","held");
        mail(0,"SMS",T+11000,"");local(T+11100,a);
        publish(zone);
        Catalog.Totals t=all().total;
        assertEquals(10,t.gmail);assertEquals(8,t.sms);assertEquals(1,t.mms);assertEquals(1,t.other);
        assertEquals(13,t.eligible);assertEquals(2,t.exact);assertEquals(1,t.time);
        assertEquals(6,t.ambiguous);assertEquals(1,t.extra);assertEquals(1,t.gap);assertEquals(4,t.only);
        assertEquals(1,t.spam);assertEquals(1,t.trash);assertEquals(1,t.missing);
        assertEquals(1,t.filtered);assertEquals(1,t.held);
        assertEquals(1,c.read("Other","",0,0,0).total.gmail);
        assertEquals(0,c.read("All","%_",0,0,0).total.gmail);
    }
    @Test public void originalLocalTimeLeapDayUndatedAndFinalPagination()throws Exception{
        ZoneId chicago=ZoneId.of("America/Chicago");
        long boundary=Instant.parse("2024-01-01T06:00:00Z").toEpochMilli();
        long march=Instant.parse("2024-03-01T06:00:00Z").toEpochMilli();
        mail(0,"Unknown",0,"");source(4,"SMS",0,"","held");
        mail(0,"SMS",boundary-1,"");
        for(int i=0;i<=Catalog.PAGE;i++)mail(0,"SMS",boundary+1000L*i,"");
        mail(0,"MMS",march-1,"");mail(0,"MMS",march,"");
        publish(chicago);
        Catalog.Model first=c.read("All","",2024,1,0);
        assertEquals(1,first.years.get(2023).gmail);assertEquals(Catalog.PAGE+1,first.months.get(1).gmail);
        assertEquals(1,first.months.get(2).mms);assertEquals(1,first.months.get(3).mms);
        assertEquals(1,first.years.get(-1).other);assertEquals(1,first.years.get(-1).held);
        assertEquals(2,c.read("All","",-1,-1,0).items.size());
        assertEquals(Catalog.PAGE,first.items.size());assertTrue(first.more);
        Catalog.Model last=c.read("All","",2024,1,1);
        assertEquals(1,last.items.size());assertEquals(boundary,last.items.get(0).ms);assertFalse(last.more);
        assertTrue(c.read("All","",2024,1,2).items.isEmpty());
    }
    @Test public void firstScanAndInterruptedReplacementPreservePublishedRows()throws Exception{
        c.put("draft",1);
        db.execSQL("INSERT INTO folder VALUES(1,0,'Archive',7,50,41,25,30)");
        mail(0,"SMS",T,"");
        Catalog.Model partial=all();
        assertTrue(partial.partial);assertEquals(25,partial.scanned);assertEquals(41,partial.expected);
        assertEquals(0,partial.total.gmail);
        publish(zone);c.put("draft",2);
        db.execSQL("INSERT INTO folder VALUES(2,0,'Archive',7,55,46,12,12)");
        db.execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(2,'m2',0,'MMS',1,'','','','','')");
        assertThrows(Match.Stop.class,()->new InventoryJoin(c,2,zone,()->{throw new Match.Stop("Pause");}).build(msg->{}));
        c.discard(1);Catalog.Model previous=all();
        assertTrue(previous.partial);assertEquals(12,previous.scanned);assertEquals(46,previous.expected);
        assertEquals(1,previous.total.sms);assertEquals(0,previous.total.mms);
        c.discard(2);c.put("draft",0);assertFalse(all().partial);assertEquals(1,all().total.gmail);
        try(Catalog other=new Catalog(app,"other@example.test")){
            assertEquals(0,other.read("All","",0,0,0).total.gmail);
        }
    }
    @Test public void staleOnAgePermissionsRulesClockOrWriterChange()throws Exception{
        mail(0,"SMS",T,"");publish(zone);assertFalse(all().stale);
        long at=c.number("date");
        c.put("date",at-86400001);assertTrue(all().stale);
        c.put("date",at+3600000);assertTrue(all().stale);
        c.put("date",at);c.put("changed",c.changeStamp()+1);assertTrue(all().stale);
        c.put("changed",c.changeStamp());c.put("filter","different");assertTrue(all().stale);
        c.put("filter",MessageFilter.revision(app));assertFalse(all().stale);
        shadowOf(app).denyPermissions(Manifest.permission.READ_SMS);
        assertTrue(all().stale);c.put("phone",0);
        assertFalse(all().phone);assertFalse(all().stale);assertEquals(1,all().total.gmail);
        assertEquals("—",InventoryActivity.percentage(0,0));
        assertEquals("0%",InventoryActivity.percentage(0,77));
        assertEquals("<0.1%",InventoryActivity.percentage(1,100000));
        assertEquals(">99.9%",InventoryActivity.percentage(199999,200000));
        assertEquals("100%",InventoryActivity.percentage(200000,200000));
        assertEquals("66.7%",InventoryActivity.percentage(2,3));
    }
}
