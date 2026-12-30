// SMS Backup+ Private. Synthetic fixtures only. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Home311Test {
    final Design37Test ui=new Design37Test();
    @Before public void init(){ui.init();}
    @After public void done(){ui.reset();}
    ActivityController<ArchiveActivity> start(){return Robolectric.buildActivity(ArchiveActivity.class).setup();}
    private void snapshot(){
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            c.put("active",3);c.put("draft",4);
            SQLiteDatabase d=c.db();
            d.execSQL("INSERT INTO totals VALUES (3,2011,2,'SMS','only',11,0,11),"+
                "(3,2026,2,'MMS','exact',1200,1200,1200),(3,2000,4,'SMS','trash',0,0,1),"+
                "(3,2001,3,'SMS','gap',0,7,7),(4,1999,5,'SMS','only',10,0,10)");
        }
    }
    @Test public void publishedRangeIgnoresDraftTrashAndPhoneOnly()throws Exception{
        snapshot();ui.fixture();
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.click(a,"Details");
            ui.await(a,"2011–2026  ·  1,211 saved emails");
            assertNotNull(ui.find(a,"Conversations"));assertNull(ui.find(a,"Check backups"));
            assertNull(ui.find(a,"2024"));ui.ui.capture(a,"review-home");
            ui.click(a,"Last check");assertNotNull(ui.find(a,"2024"));
            ui.click(a,"Last check");assertNull(ui.find(a,"2024"));
            ui.click(a,"Backup checks");assertNotNull(ui.find(a,"Check backups"));
            ui.click(a,"Backup checks");assertNull(ui.find(a,"Check backups"));
            assertNull(shadowOf(a).getNextStartedService());
        }
    }
    @Test @Config(qualifiers="w393dp-h852dp-night-xhdpi")
    public void savedQueueKeepsBothBrowsersAvailableAndNeverResumesItself()throws Exception{
        snapshot();
        ui.p.edit().putString(Backfill.TOKEN,"frozen").putBoolean(Backfill.RUN,false).commit();
        assertTrue(Backfill.exists(ui.p));
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.click(a,"Details");
            ui.await(a,"2011–2026  ·  1,211 saved emails");
            ui.ui.capture(a,"review-home-dark");
            ui.click(a,"Conversations");
            assertEquals(ConversationActivity.class.getName(),shadowOf(a).getNextStartedActivity().getComponent().getClassName());
            ui.click(a,"By year");
            assertEquals(InventoryActivity.class.getName(),shadowOf(a).getNextStartedActivity().getComponent().getClassName());
            assertNull(shadowOf(a).getNextStartedService());
            assertEquals("frozen",ui.p.getString(Backfill.TOKEN,""));assertFalse(ui.p.getBoolean(Backfill.RUN,true));
        }
        try(Catalog c=new Catalog(ui.app,EMAIL)){assertEquals(3,c.number("active"));assertEquals(4,c.number("draft"));}
    }
    @Test public void optionalSummaryNeverCreatesAnEmptyCatalog(){
        snapshot();String other="other@example.test";
        File f=ui.app.getDatabasePath("coverage39-"+Match.sha(other)+".db");
        assertFalse(f.exists());assertFalse(ArchiveHomeSummary.read(ui.app,other).saved);
        assertFalse(f.exists());assertFalse(ArchiveHomeSummary.read(ui.app,"").saved);
    }
    @Test @Config(qualifiers="w320dp-h620dp-xhdpi")
    public void compactArchiveTargetsAreAccessible()throws Exception{
        snapshot();
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.click(a,"Details");
            ui.await(a,"2011–2026  ·  1,211 saved emails");
            android.view.View root=((android.view.ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0);
            int exact=android.view.View.MeasureSpec.EXACTLY;
            root.measure(android.view.View.MeasureSpec.makeMeasureSpec(640,exact),android.view.View.MeasureSpec.makeMeasureSpec(1140,exact));
            root.layout(0,0,640,1140);
            for(String label:new String[]{"Conversations","By year","Backup checks","Last check"}){
                android.view.View target=ui.find(a,label);
                assertTrue(target.getHeight()>=96);assertTrue(target.isEnabled());assertTrue(target.isClickable());
                assertTrue(target.getContentDescription().toString().startsWith(label));
            }
        }
    }
    @Test public void settingsHideDiagnosticsUntilRequested(){
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.click(a,"Settings");
            assertNull(ui.find(a,"RCS diagnostics"));assertNotNull(ui.find(a,"Automatic backups"));
            ui.click(a,"Data & privacy");assertNull(ui.find(a,"RCS diagnostics"));assertNotNull(ui.find(a,"Help"));
            assertNotNull(ui.find(a,"Backup index"));assertNull(shadowOf(a).getNextStartedService());
            ui.click(a,"Data & privacy");assertNull(ui.find(a,"RCS diagnostics"));
        }
    }
}
