// SMS Backup+ Private 3.19. Synthetic prior-version Android profile.
package sms.backup.plus.service;

import android.content.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Archive319Test {
    HistoryUi313Test screen=new HistoryUi313Test();
    Design37Test ui=screen.ui;
    @Before public void init()throws Exception{screen.setup();}
    @After public void clean(){screen.teardown();}
    @Test public void preservePriorCountersQueueFiltersAndCheckpointsOnOpenAndWarm()throws Exception{
        SharedPreferences rules=MessageFilter.settings(ui.app);
        rules.edit().putInt("maskVersion",35).putInt("mask",121).putString("rev","custom")
            .putStringSet("exceptions",Collections.singleton("synthetic")).commit();
        Map<String,?> before=new HashMap<>(rules.getAll());
        String oldRevision=MessageFilter.revision(ui.app);
        try(Index idx=new Index(ui.app,EMAIL)){
            idx.page("[Gmail]/All Mail",515,998877,590000,590000,Collections.emptyList());
        }
        try(ActivityController<ArchiveActivity> controller=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=controller.get();ui.click(a,"Settings");assertNotNull(ui.find(a,"Offline access & photos"));
        }
        screen.f.intact();
        try(Catalog catalog=new Catalog(ui.app,EMAIL)){
            assertTrue(WarmWorker.candidates(catalog,"").rows.isEmpty());
        }
        StartupCleanup.removeRetiredListings(ui.app);
        try(Index idx=new Index(ui.app,EMAIL)){
            assertEquals(590000,idx.check("[Gmail]/All Mail",515).pos);
            assertEquals(998877,idx.check("[Gmail]/All Mail",515).uid);
        }
        assertEquals(before,rules.getAll());assertEquals(oldRevision,MessageFilter.revision(ui.app));
        screen.f.intact();
    }
    @Test public void chargingPreviewPagesRespectPublishedGenerationAndStableTies()throws Exception{
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            for(int n=0;n<116;n++)c.db().execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(?,?,?,'MMS',987654000,'','','','Received','')",
                new Object[]{n==115?2:1,""+(8000+n),n==114?2:0});
            WarmWorker.Page page=WarmWorker.candidates(c,"");assertEquals(96,page.rows.size());
            WarmWorker.Page tail=WarmWorker.candidates(c,page.next);assertEquals(18,tail.rows.size());assertEquals("",tail.next);
            Set<String> ids=new HashSet<>();for(var a:page.rows)assertTrue(ids.add(a.id));for(var a:tail.rows)assertTrue(ids.add(a.id));
            assertFalse(ids.contains("8114"));assertFalse(ids.contains("8115"));
            c.put("date",123);
            assertEquals(96,WarmWorker.candidates(c,page.next).rows.size());
            assertEquals(1,c.number("active"));assertEquals(2,c.number("draft"));
        }
    }
}
