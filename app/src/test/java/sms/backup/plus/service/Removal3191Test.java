// SMS Backup+ Private 3.19.1. Isolated synthetic profiles and retired shortcuts.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.widget.ListAdapter;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;
import java.util.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Removal3191Test {
    final Browser310Test f=new Browser310Test();
    final Design37Test ui=f.ui;
    @Before public void init(){f.setup();ui.p.edit().putInt("browse.photo.network",1).commit();}
    @After public void clean(){f.after();}
    @Test public void cleanupDeletesOnlyTheRetiredPreferenceFileAndIsRepeatable()throws Exception{
        f.seed();
        Map<String,?> snapshot=new HashMap<>(ui.p.getAll());
        SharedPreferences rules=MessageFilter.settings(ui.app);
        rules.edit().putString("rev","synthetic").putInt("mask",133).commit();
        Map<String,?> filters=new HashMap<>(rules.getAll());
        SharedPreferences old=ui.app.getSharedPreferences("talk319",0);
        assertTrue(old.edit().putString("synthetic.2011","encrypted-listing").commit());
        assertEquals(1,old.getAll().size());
        for(int i=0;i<2;i++){
            StartupCleanup.removeRetiredListings(ui.app);
            assertTrue(ui.app.getSharedPreferences("talk319",0).getAll().isEmpty());
            assertEquals(snapshot,ui.p.getAll());assertEquals(filters,rules.getAll());
            f.intact();
        }
    }
    @Test public void reopeningAnObsoleteScreenEndsBeforeSearchOrCredentialLookup()throws Exception{
        f.seed();
        for(String mode:new String[]{"talk","obsolete",""}){
            Intent i=new Intent(ui.app,HistoryUi313Test.Screen.class).putExtra("mode",mode)
                .putExtra("scope",Match.sha(EMAIL)).putExtra("title","Archived").putExtra("key","").putExtra("year",2011);
            try(var ctrl=Robolectric.buildActivity(HistoryUi313Test.Screen.class,i).create()){
                var a=ctrl.get();assertTrue(a.isFinishing());assertEquals(0,a.opens);assertEquals(0,a.reads);
                assertNull(shadowOf(a).getNextStartedActivity());
            }
        }
        f.intact();
    }
    @Test public void settingsKeepsIndexDiagnosticsAndNoChatTools(){
        try(var ctrl=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            var a=ctrl.get();ui.click(a,"Settings");ui.click(a,"Data & privacy");
            assertNull(ui.find(a,"Google Talk history"));assertNotNull(ui.find(a,"Backup index"));
            assertNull(ui.find(a,"RCS diagnostics"));assertNotNull(ui.find(a,"Help"));assertNotNull(ui.find(a,"Offline access & photos"));
        }
    }
    private List<String> years(Browser310Test.Browser a)throws Exception{
        f.settle(a);ui.click(a,"All years");
        AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(d);ListAdapter adapter=d.getListView().getAdapter();
        List<String> options=new ArrayList<>();
        for(int j=0;j<adapter.getCount();j++)options.add(adapter.getItem(j).toString());
        d.dismiss();return options;
    }
    @Test public void genuine2011SmsRemainsBrowsableAndCounted()throws Exception{
        f.seed();
        try(var ctrl=Robolectric.buildActivity(Browser310Test.Browser.class).setup()){
            var a=ctrl.get();assertTrue(years(a).contains("2011"));
            assertNull(ui.find(a,"Google Talk  ·  2011"));assertNotNull(ui.find(a,"Alex Rivera"));
            assertEquals(0,a.reads);
        }
        InventoryUi39Test view=new InventoryUi39Test();
        try(var ctrl=view.open()){
            var a=ctrl.get();view.settle(a);assertNotNull(ui.find(a,"2011"));
            assertNull(ui.find(a,"2011  ·  Google Talk  ·  Check chats"));
        }
        f.intact();
    }
    @Test public void absentYearsAreNeverInjectedIntoThePicker()throws Exception{
        f.seed();
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            c.db().execSQL("UPDATE source SET ms=ms+31536000000 WHERE g=1");
            c.db().execSQL("UPDATE listing SET y=2012,ms=ms+31536000000 WHERE g=1");
            c.db().execSQL("UPDATE totals SET y=2012 WHERE g=1");
        }
        try(var ctrl=Robolectric.buildActivity(Browser310Test.Browser.class).setup()){
            List<String> options=years(ctrl.get());
            assertTrue(options.toString(),options.contains("2012"));assertFalse(options.contains("2011"));
        }
        f.intact();
    }
}
