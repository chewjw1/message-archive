// SMS Archive. Synthetic local receipts, no network. Apache-2.0.
package sms.backup.plus.service;

import android.app.Application;
import android.content.SharedPreferences;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.util.*;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class StatusDetailsTest {
    private Application app;
    private SharedPreferences prefs;
    @Before public void init(){
        app=RuntimeEnvironment.getApplication();prefs=Vault.prefs(app);
        prefs.edit().clear().putString("account",EMAIL).putString("sealed","fake").commit();
    }
    Match.Stamp itemAt(long seconds){
        return new Match.Stamp("SMS",T+seconds*1000,Match.sha(Long.toString(seconds)));
    }
    @Test public void planAndReceiptJoinMatchesRealFinishedTotalsAndKeepsPreviewSkipsSeparate(){
        try(Index idx=new Index(app,EMAIL)){
            for(long n=0;n<5;n++)assertTrue(idx.propose(itemAt(n)));
            assertTrue(idx.reserve(itemAt(0)));idx.confirm(itemAt(0));
            idx.page("All",1,1,1,1,Collections.singletonList(itemAt(1)));
            assertTrue(idx.reserve(itemAt(2)));
            idx.page("All",1,2,2,2,Collections.singletonList(new Match.Stamp("SMS",itemAt(3).ms,Match.sha("different"))));
            idx.held("MMS",T-1000,"Larger than 24 MiB encoded");
            prefs.edit().putLong("previewUncertain",1).putLong("previewHistorical",130).commit();
            PlanPage.Totals totals=new PlanPage.Totals(idx);
            assertTrue(Backfill.complete(prefs,"Backfill finished  ·  5 checked",totals,"scope"));
            StatusResult result=new StatusResult(prefs,true,null);
            assertEquals("2 of 5 confirmed in Gmail",result.confirmed());
            assertEquals(1,result.verified);assertEquals(1,result.matched);assertEquals(2,result.held);
            assertEquals(1,result.pending);assertEquals(130,result.historical);assertEquals(1,result.skipped);
            assertEquals("3 unconfirmed  ·  1 skipped before backup",result.summary());
            assertEquals(1,StatusDetails.read(app,EMAIL,false,0).size());
            List<StatusDetails.Item> rows=StatusDetails.read(app,EMAIL,true,0);
            assertEquals(4,rows.size());
            HashSet<String> reasons=new HashSet<>();for(StatusDetails.Item i:rows)reasons.add(i.reason);
            assertTrue(reasons.containsAll(Arrays.asList("Waiting for Gmail","Couldn’t confirm this item","Possible duplicate","Attachment too large")));
            assertEquals(1,idx.unknown());assertEquals(5,idx.total("plan"));assertEquals(1,idx.total("review"));
            assertFalse(Backfill.exists(prefs));assertFalse(prefs.contains("approved"));
            idx.confirm(itemAt(2));
            assertEquals(3,StatusDetails.read(app,EMAIL,true,0).size());
        }
    }
    @Test public void pendingFromOtherDatesAppearsOnceAndAnUnrunPlanNeverLooksLikeAFailedUpload(){
        try(Index idx=new Index(app,EMAIL)){
            assertTrue(idx.propose(itemAt(0)));
            assertTrue(idx.reserve(itemAt(1)));assertTrue(idx.reserve(itemAt(2)));
            idx.held("SMS",itemAt(1).ms,"Unconfirmed upload");
            List<StatusDetails.Item> rows=StatusDetails.read(app,EMAIL,false,0);
            assertEquals(2,rows.size());
            for(StatusDetails.Item r:rows)assertEquals("Waiting for Gmail",r.reason);
            assertNotEquals(rows.get(0).title,rows.get(1).title);
            assertEquals(2,idx.unknown());
            idx.confirm(itemAt(1));
            List<StatusDetails.Item> newer=StatusDetails.read(app,EMAIL,false,0);
            assertEquals(2,newer.size());
            int changed=0;
            for(StatusDetails.Item row:newer)if(row.reason.equals("Gmail status changed")){
                assertFalse(row.checkable);changed++;
            }
            assertEquals(1,changed);
            String other="different@example.test";
            assertTrue(StatusDetails.read(app,other,true,0).isEmpty());
            assertFalse(app.getDatabasePath("archive-"+Match.sha(other)+".db").exists());
        }
    }
    @Test public void shortOverlapCannotDropOlderExceptionsFromTheNextManualCheck(){
        String report="Backfill finished  ·  500 checked";
        long start=Match.FIRST,end=start+365*PhoneWindow.DAY;
        prefs.edit().putString("last",report).putString("ready","scope").putString(PhoneWindow.FINISHED,"scope")
            .putLong("until",end).putString("backfill.result.report",report).putLong("backfill.result.held",1)
            .putLong("backfill.result.pending",0).commit();
        assertEquals(0,PhoneWindow.recent(prefs,"scope",start,end));
        prefs.edit().putLong("backfill.result.held",0).putLong("backfill.result.pending",1).commit();
        assertEquals(0,PhoneWindow.recent(prefs,"scope",start,end));
        prefs.edit().putLong("backfill.result.pending",0).commit();
        assertEquals(end-PhoneWindow.OVERLAP,PhoneWindow.recent(prefs,"scope",start,end));
        assertFalse(Backfill.exists(prefs));
    }
    @Test public void oldTimeOnlyEvidenceIsInformationalAndStaleReportsCannotSupplyTotals(){
        prefs.edit().putLong("previewHistorical",12).putString("last","Preview  ·  0 candidates")
            .putString("backfill.result.report","Backfill finished  ·  24 checked").putLong("backfill.result.held",24).commit();
        StatusResult current=new StatusResult(prefs,true,null);
        assertFalse(current.exceptions());assertEquals(0,current.left());
        assertEquals("12 matched by time only",current.details());
        assertEquals("",new StatusResult(prefs,false,null).details());
    }
    @Test public void pagesCarryPastTheOldSixtyItemCutoffAndSuppressRawErrors(){
        try(Index idx=new Index(app,EMAIL)){
            for(int n=0;n<89;n++)idx.held("SMS",T+n*1000,"Unreadable content (sensitive sample)");
            Set<String> unique=new HashSet<>();
            for(int page=0;page<12;page++){
                List<StatusDetails.Item> rows=StatusDetails.read(app,EMAIL,false,page);
                assertTrue(rows.size()<=StatusDetails.SIZE+1);
                for(StatusDetails.Item item:rows.subList(0,Math.min(StatusDetails.SIZE,rows.size()))){
                    assertFalse(item.reason.contains("sensitive"));assertTrue(unique.add(item.title));
                }
            }
            assertEquals(89,unique.size());
        }
    }
    @Test public void timeOnlyAndOverlappingSlotsCannotBeCredited(){
        try(Index idx=new Index(app,EMAIL)){
            assertTrue(idx.propose(itemAt(0)));assertTrue(idx.propose(itemAt(1)));
            idx.page("All",1,1,1,2,Arrays.asList(new Match.Stamp("SMS",T,""),new Match.Stamp("SMS",T+1001,itemAt(1).key)));
            assertEquals(2,new PlanPage.Totals(idx).held);
            assertEquals(2,StatusDetails.read(app,EMAIL,true,0).size());
        }
    }
}
