// Simulated v3.14 install. No personal data, keys or IMAP connections. Apache-2.0.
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
import static sms.backup.plus.service.Catalog.args;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
public class Privacy315Test {
    Application app;
    final Browser310Test f=new Browser310Test();
    SharedPreferences p;
    @Before public void before()throws Exception{f.setup();app=RuntimeEnvironment.getApplication();p=Vault.prefs(app);}
    @After public void after(){f.after();}
    static String one(SQLiteDatabase d,String query){return DatabaseUtils.stringForQuery(d,query,null);}
    @Test public void legacyCoverageAndIdentityMigrationRetainsDraftQueueLinksAndPhotos()throws Exception{
        f.seed();
        try(Catalog c=new Catalog(app,EMAIL);History history=new History(c);Index idx=new Index(app,EMAIL)){
            SQLiteDatabase d=c.db();
            d.execSQL("UPDATE listing SET needle='alex rivera 2025550100' WHERE r IN (SELECT r FROM source WHERE id='1')");
            d.execSQL("DROP TABLE protected315");
            history.db.execSQL("INSERT INTO links VALUES('d/2025550101','d/2025550100')");
            history.db.execSQL("INSERT INTO parts VALUES('1',2,1,0)");
            history.db.execSQL("INSERT INTO snapshot VALUES(1,7,1)");
            history.db.execSQL("DROP TABLE protected315");
            idx.db().execSQL("INSERT INTO display_name VALUES('digest','Alex Rivera',1,1)");
            idx.db().execSQL("DROP TABLE protected315");
        }
        String scope=Backfill.scope(app);
        for(int run=0;run<2;run++){
            try(Catalog c=new Catalog(app,EMAIL);History h=new History(c);Index idx=new Index(app,EMAIL)){
                assertEquals("Alex Rivera",idx.lookupName("digest"));
                assertTrue(SealedFields.protectedValue(one(idx.db(),"SELECT label FROM display_name")));
                assertEquals(1,c.read("All","alex rivera",2011,0,0).total.gmail);
                assertTrue(SealedFields.protectedValue(one(c.db(),"SELECT addr FROM source WHERE id='1'")));
                assertFalse(one(c.db(),"SELECT title FROM source WHERE id='1'").contains("Rivera"));
                int pass=run;
                h.prepare(n->{if(pass>0)fail("repeat migration");});
                assertEquals(7,h.list("alex",0,0).rows.get(0).count);
                assertEquals(7,h.read("d/2025550100",0,0,"").total);
                assertEquals(Collections.singletonList("2025550101"),h.linked("d/2025550100"));
                assertTrue(SealedFields.protectedValue(one(h.db,"SELECT who FROM routes LIMIT 1")));
                assertTrue(SealedFields.protectedValue(one(h.db,"SELECT terms FROM names LIMIT 1")));
                assertEquals(1,DatabaseUtils.queryNumEntries(h.db,"parts"));
                assertEquals(1,c.number("active"));assertEquals(2,c.number("draft"));
            }
            assertEquals(scope,Backfill.scope(app));f.intact();
        }
    }
    @Test public void failedMigrationRollsBackAndCanResume()throws Exception{
        f.seed();
        try(Catalog c=new Catalog(app,EMAIL)){
            SQLiteDatabase d=c.db();d.execSQL("DROP TABLE protected315");
            assertThrows(IllegalStateException.class,()->SealedFields.migrate(d,()->{
                c.fields.convert(d,"source","rowid","addr","title");
                throw new IllegalStateException("Simulated interruption");
            }));
            assertEquals("Alex Rivera",one(d,"SELECT title FROM source WHERE id='1'"));
        }
        try(Catalog c=new Catalog(app,EMAIL)){
            assertTrue(SealedFields.protectedValue(one(c.db(),"SELECT title FROM source WHERE id='1'")));
        }
        f.intact();
    }
    @Test public void accountAndTypeBoundAndModifiedCiphertextFailsClosed(){
        SealedFields a=new SealedFields(app,EMAIL,"coverage");
        String s=a.put("addr","2025550100");
        assertEquals("2025550100",a.get("addr",s));
        assertThrows(IllegalStateException.class,()->a.get("title",s));
        assertThrows(IllegalStateException.class,()->new SealedFields(app,"other@example.test","coverage").get("addr",s));
        assertThrows(IllegalStateException.class,()->new SealedFields(app,EMAIL,"index").get("addr",s));
        assertThrows(IllegalStateException.class,()->a.get("addr",s.substring(0,12)+"!"+s.substring(14)));
    }
    @Test public void existingRulesAndRevisionStayIntactWithNoPlaintextInSavedLists()throws Exception{
        f.seed();
        SharedPreferences s=MessageFilter.settings(app);
        s.edit().putString("self","2025550188").putString("aliases","2025550120 = Taylor").putString("phrases","test keyword")
          .putString("trusted","2025550103").putString("blocked","78223").putInt("mask",7).putInt("maskVersion",35)
          .putString("rev","no_change").putStringSet("exceptions",Collections.singleton("keep")).commit();
        String scope=Backfill.scope(app);
        Privacy315.migrateOptions(app);Privacy315.migrateOptions(app);
        for(String name:new String[]{"self","aliases","phrases","trusted","blocked"})assertTrue(SealedFields.protectedValue(s.getString(name,"")));
        assertEquals("2025550120 = Taylor",Privacy315.option(app,s,"aliases"));
        assertEquals("test keyword",Privacy315.option(app,s,"phrases"));
        assertEquals(7,MessageFilter.mask(s));assertEquals(scope,Backfill.scope(app));
        assertEquals(Collections.singleton("keep"),MessageFilter.exceptions(app));
        assertEquals("no_change",s.getString("rev",""));
    }
    @Test public void exportHasNoUserContentAndCannotResetPausedQueue(){
        p.edit().putString("last","Private notification 5550123").putString("diagnosticToken","unknown credential").commit();
        assertFalse(Privacy315.canClear(app));
        String r=Privacy315.report(app);assertTrue(r.contains("Queue present  true"));
        for(String forbidden:new String[]{EMAIL,"5550123","Private notification","unknown credential","hold","synthetic"})
            assertFalse(r.contains(forbidden));
        assertFalse(Privacy315.write(app,new Intent().setData(android.net.Uri.parse("file:///bad")),r));
        p.edit().remove(Backfill.TOKEN).putLong("auto",8).commit();assertFalse(Privacy315.canClear(app));
        p.edit().putLong("auto",0).commit();assertTrue(Privacy315.canClear(app));
        assertFalse(PreviewCache.automatic(app));
    }
}
