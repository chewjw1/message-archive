// SMS Backup+ Private 3.8. Synthetic in-process UI fixtures. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Design38Test {
    final Design37Test ui=new Design37Test();
    SharedPreferences p;
    @Before public void init(){ui.init();p=ui.p;}
    @After public void done(){ui.reset();}
    ActivityController<ArchiveActivity> start(){return Robolectric.buildActivity(ArchiveActivity.class).setup();}
    AlertDialog awaitItems()throws Exception{
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        for(int i=0;i<250&&!dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled();i++){
            Thread.sleep(10);shadowOf(Looper.getMainLooper()).idle();
        }
        assertTrue(dialog.isShowing());assertTrue(dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        return dialog;
    }
    @Test public void historicalMatchesAreSeparateAndSkippedItemsOpenInOneTap()throws Exception{
        p.edit().remove("approved").putLong("previewUncertain",3).putLong("previewHistorical",72)
            .putLong("proposed",0).putString("last","Preview  ·  0 candidates").commit();
        try(Index index=new Index(ui.app,p.getString("account",""))){
            Match.Stamp sample=ArchiveSafetyTest.item();assertTrue(index.reserve(sample));
            index.held("SMS",sample.ms,"Unconfirmed upload");
            index.held("MMS",sample.ms-1000,"Larger than 24 MiB encoded");
            index.held("SMS",sample.ms-2000,"Another candidate at this time");
        }
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();
            assertNull(ui.find(a,"Some items need review"));
            assertNotNull(ui.find(a,"3 skipped during the check"));
            ui.click(a,"See 3 unconfirmed items");
            AlertDialog dialog=awaitItems();
            assertNotNull(ui.visible(dialog.getWindow().getDecorView(),"Waiting for Gmail"));
            assertNotNull(ui.visible(dialog.getWindow().getDecorView(),"Attachment too large"));
            assertNotNull(ui.visible(dialog.getWindow().getDecorView(),"Messages share a time"));
            assertEquals("Check Gmail",dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
            assertNull(shadowOf(a).getNextStartedActivity());assertNull(shadowOf(a).getNextStartedService());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(CoverageActivity.class.getName(),shadowOf(a).getNextStartedActivity().getComponent().getClassName());
            assertNull(shadowOf(a).getNextStartedService());assertFalse(Backfill.exists(p));
        }
    }
    @Test public void completedTransferHasSeparateReceiptMatchAndExceptionCounts()throws Exception{
        String msg="Backfill finished  ·  12,400 checked";
        p.edit().remove("approved").putString("last",msg).putString("backfill.result.report",msg)
            .putLong("backfill.result.when",ui.until).putLong("backfill.result.verified",12393)
            .putLong("backfill.result.matched",3).putLong("backfill.result.held",3)
            .putLong("backfill.result.pending",1).commit();
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();assertNotNull(ui.find(a,"12,396 of 12,400 confirmed in Gmail"));
            assertNotNull(ui.find(a,"Backup finished"));
            assertNotNull(ui.find(a,"3 skipped  ·  1 awaiting Gmail"));assertNull(ui.find(a,"No gaps found"));
            ui.ui.capture(a,"exceptions");
            ui.click(a,"See 4 unconfirmed items");
            assertNotNull(ui.visible(awaitItems().getWindow().getDecorView(),"3 skipped  ·  1 awaiting Gmail"));
            assertNull(shadowOf(a).getNextStartedService());assertFalse(Engine.running.get());
        }
    }
    @Test public void automaticAccessNarrowsImmediatelyAndDoesNotExpandOnReselection(){
        p.edit().putLong("auto",ui.until-86400000).putInt("autoMask",7).commit();
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.click(a,"Settings");ui.click(a,"What to back up");
            ui.click(a,"Call history");assertEquals(3,p.getInt("autoMask",0));
            ui.click(a,"Call history");assertEquals(7,p.getInt("mask",0));
            assertEquals(3,p.getInt("autoMask",0));assertEquals(3,ArchiveWorker.effective(p));
        }
    }
    @Test public void recentCheckDoesNotReplacePreferredRangeAndRegularPreviewRestoresIt(){
        Application app=ui.app;
        shadowOf(app).grantPermissions("android.permission.READ_SMS","android.permission.READ_CALL_LOG","android.permission.POST_NOTIFICATIONS");
        long until=System.currentTimeMillis()-60000;
        p.edit().putLong("until",until).remove("approved").putLong("from",Match.FIRST).commit();
        String scope=Backfill.scope(app);
        p.edit().putString("ready",scope).putString(PhoneWindow.FINISHED,scope).commit();
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.click(a,"More options");assertNotNull(ui.find(a,"Check full date range"));ui.click(a,"Check for new items");
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(until-PhoneWindow.OVERLAP,p.getLong("from",-1));
            assertEquals(Match.FIRST,p.getLong("ui.start",-1));
        }
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.click(a,"Settings");ui.click(a,"What to back up");assertNotNull(ui.find(a,"All dates"));a.onBackPressed();
            ui.click(a,"Backup");ui.click(a,"Check for new items");assertEquals(Match.FIRST,p.getLong("from",-1));
        }
    }
    @Test public void dialExposesProgressAndClearsRangeWhenIdle(){
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveArt.Dial d=new ArchiveArt.Dial(new ArchiveUi(c.get()));
            d.set(ArchiveArt.LIVE,40,80,"50%","checked");
            AccessibilityNodeInfo n=d.createAccessibilityNodeInfo();
            assertNotNull(n.getRangeInfo());assertEquals(40f,n.getRangeInfo().getCurrent(),0f);
            assertEquals(80f,n.getRangeInfo().getMax(),0f);
            d.set(ArchiveArt.READY,0,0,"","Preview ready");
            assertNull(d.createAccessibilityNodeInfo().getRangeInfo());
        }
    }
    @Test public void idleDashboardRefreshesAfterPreferenceChange(){
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();assertNotNull(ui.find(a,"Back up now"));
            p.edit().remove("approved").remove("ready").putString("last","Review changed filters.").apply();
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(ui.find(a,"Back up now"));assertNotNull(ui.find(a,"Review changed filters."));
        }
    }
    @Test public void coverageOffersOfflineReceiptReviewAndExplicitConsent()throws Exception{
        String email=p.getString("account","");
        try(Index idx=new Index(ui.app,email)){
            assertTrue(idx.reserve(ArchiveSafetyTest.item()));
            assertTrue(idx.reserve(new Match.Stamp("MMS",ArchiveSafetyTest.T+592000,Match.sha("sample 2"))));
            assertTrue(idx.reserve(new Match.Stamp("SMS",ArchiveSafetyTest.T+671000,Match.sha("sample 3"))));
        }
        try(ActivityController<CoverageActivity> c=Robolectric.buildActivity(CoverageActivity.class).setup()){
            CoverageActivity a=c.get();
            a.loader.submit(()->{}).get(8,java.util.concurrent.TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertNotNull(ui.find(a,"Check 3 messages"));ui.ui.capture(a,"coverage");
            ui.click(a,"Check 3 messages");assertFalse(Engine.running.get());
            assertNotNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
        }
    }
}
