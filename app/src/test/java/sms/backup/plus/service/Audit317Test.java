// Synthetic accounting, interrupted writes, folder moves and sealed settings. Apache-2.0.
package sms.backup.plus.service;
import android.app.Application;
import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
public class Audit317Test {
    Application app;
    SharedPreferences p;
    Index index;
    final long ms=1567599100000L;
    final String id=Match.sha("synthetic");
    final Match.Stamp first=new Match.Stamp("SMS",ms,id);
    @Before public void init(){
        app=RuntimeEnvironment.getApplication();p=Vault.prefs(app);
        p.edit().clear().putString("account",EMAIL).putString("sealed","synthetic box").commit();
        app.deleteDatabase("archive-"+Match.sha(EMAIL)+".db");
        index=new Index(app,EMAIL);
    }
    @After public void close(){index.close();}
    @Test public void noApprovalWithIncompleteOrOvercountedRows()throws Exception{
        Audit317 a=new Audit317();
        assertThrows(Match.Stop.class,()->a.count(3,1,1,1,0,1));
        assertThrows(Match.Stop.class,()->a.count(4,1,1,1,0,0));
        a.count(8,1,2,3,1,1);
        assertThrows(Match.Stop.class,()->a.verify(index));
        assertTrue(index.propose(first));
        assertThrows(Match.Stop.class,()->a.verify(index));
        index.held("SMS",ms+1,"Synthetic issue");a.verify(index);
        index.db().execSQL("DELETE FROM plan");
        assertThrows(Match.Stop.class,()->a.verify(index));
        assertFalse(p.contains("approved"));
    }
    @Test public void changedMetadataMustNotReuseApprovedToken(){
        assertTrue(index.propose(first));assertTrue(index.approved(first));
        assertFalse(index.approved(new Match.Stamp("MMS",ms,id)));
        assertFalse(index.approved(new Match.Stamp("SMS",ms+1,id)));
        assertFalse(index.approved(new Match.Stamp("SMS",ms,Match.sha("other"))));
    }
    @Test public void displacedIdentityStopsAnotherWriteEvenAfterRestart()throws Exception{
        assertTrue(index.reserve(first));index.close();index=new Index(app,EMAIL);
        Match.Stamp displaced=new Match.Stamp("SMS",ms+60000,id);
        assertTrue(index.knownIdentity(displaced));assertFalse(index.reserve(displaced));
        assertEquals(1,index.unknown());
        index.confirm(first);
        Coverage.record(index,Coverage.list(index,1,0,0,0).get(0),Coverage.Outcome.ABSENT,ms+1);
        assertFalse(index.reserve(displaced));
        assertTrue(index.reserve(new Match.Stamp("SMS",ms+60000,id.substring(0,16)+Match.sha("different").substring(16))));
        assertEquals(2,index.total("seen"));
    }
    @Test public void conflictSurvivesTrashAndSearchMissUntilBodyMatch()throws Exception{
        index.page("All Mail",1,1,1,1,Collections.singletonList(first));
        index.page("Trash",4,1,1,1,Collections.singletonList(new Match.Stamp("SMS",ms+1,Match.sha("different"))));
        for(Coverage.Outcome event:new Coverage.Outcome[]{Coverage.Outcome.OUTSIDE,Coverage.Outcome.ABSENT,Coverage.Outcome.HEADER}){
            Coverage.Record r=Coverage.list(index,0,0,0,0).get(0);
            assertEquals("conflict",r.state);
            Coverage.record(index,r,event,ms+1);assertFalse(index.reserve(first));
        }
        Coverage.Record r=Coverage.list(index,0,0,0,0).get(0);
        assertEquals("conflict",r.state);Coverage.record(index,r,Coverage.Outcome.BODY,ms+2);
        assertEquals("verified",Coverage.list(index,1,0,0,0).get(0).state);
    }
    @Test public void healthIsReadOnlyAndAccountScoped()throws Exception{
        assertFalse(Audit317.summary(app,EMAIL).contains("Verified receipts"));
        assertFalse(app.getDatabasePath("archive-"+Match.sha(EMAIL)+".db").exists());
        Audit317 a=new Audit317();a.count(11,2,1,4,3,1);
        String scope=Backfill.scope(app);
        SharedPreferences.Editor e=p.edit().putString("ready",scope);
        a.save(e,scope);e.commit();
        assertTrue(index.reserve(first));
        index.page("Trash",4,1,1,1,Collections.singletonList(first));
        assertEquals(1,index.unknown());
        String health=Audit317.summary(app,EMAIL);
        assertTrue(health,health.contains("Waiting for Gmail   ·   1"));
        assertTrue(health.contains("Checked   ·   11"));assertTrue(health.contains("Filtered out   ·   4"));
        assertFalse(health.contains(EMAIL));assertFalse(health.contains(id));
        assertEquals(1,index.unknown());assertEquals(1,index.check("Trash",4).uid);
        p.edit().putLong("from",ms).commit();
        assertFalse(Audit317.summary(app,EMAIL).contains("Last phone check"));
        p.edit().putString("account","second@example.test").commit();
        assertEquals("Connect Gmail to see your saved checks.",Audit317.summary(app,EMAIL));
    }
    @Test public void queueBlocksCredentialChangeAndDisconnect()throws Exception{
        for(boolean active:new boolean[]{false,true}){
            p.edit().putString(Backfill.TOKEN,"queued").putBoolean(Backfill.RUN,active).putLong(Backfill.SLOT,774).commit();
            assertFalse(Privacy315.canDisconnect(app));
            assertThrows(Match.Stop.class,()->Vault.forget(app));
            assertThrows(Match.Stop.class,()->Vault.save(app,EMAIL,"unused"));
            assertEquals(774,p.getLong(Backfill.SLOT,0));assertEquals("synthetic box",p.getString("sealed",""));
        }
    }
    @Test public void stableOnLargerLegacyDatabaseAndRepeatedOpen(){
        try(Catalog c=new Catalog(app,EMAIL)){
            SQLiteDatabase db=c.db();db.beginTransaction();
            try{
                db.execSQL("DROP TABLE protected315");
                for(int i=0;i<8194;i++){
                    db.execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(1,?,0,'SMS',?,'',?,?,'','')",
                        new Object[]{""+i,ms+i,"20255501"+(i%90),"Fictional "+(i%90)});
                    db.execSQL("INSERT INTO listing VALUES(1,?,0,'SMS',2019,9,?,'only',1,1,?)",
                        new Object[]{i+1,ms+i,"fictional "+(i%90)});
                }
                c.put("active",1);c.put("draft",2);db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }
        for(int i=0;i<2;i++)try(Catalog c=new Catalog(app,EMAIL)){
            assertEquals(8194,DatabaseUtils.queryNumEntries(c.db(),"source"));
            assertEquals(8194,c.read("All","fictional",2019,0,0).total.gmail);
            assertEquals(91,c.read("All","fictional 89",2019,0,0).total.gmail);
            assertEquals(1,c.number("active"));assertEquals(2,c.number("draft"));
            assertEquals(0,DatabaseUtils.longForQuery(c.db(),"SELECT count(*) FROM source WHERE title LIKE 'Fictional%'",null));
        }
    }
}
