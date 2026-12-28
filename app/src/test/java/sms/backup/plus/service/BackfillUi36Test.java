// SMS Backup+ Private 3.6. Synthetic state only. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.widget.*;
import android.os.Looper;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.Backfill.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BackfillUi36Test {
    Application app;
    SharedPreferences p;
    String scope;
    RcsActivityTest ui=new RcsActivityTest();
    @Before public void setup(){
        app=RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions("android.permission.READ_SMS","android.permission.POST_NOTIFICATIONS");
        Engine.running.set(false);Engine.stop=false;Engine.status="";
        p=Vault.prefs(app);
        p.edit().clear().putString("account",EMAIL).putString("sealed","test")
            .putLong("until",T).putLong("proposed",12400).putInt("mask",1).commit();
        scope=Backfill.scope(app);
        p.edit().putString("ready",scope).putString("last","Backfill interrupted").commit();
    }
    @After public void clean(){Engine.running.set(false);Engine.stop=false;Engine.status="";}
    @Test public void oldApprovalRequiresConfirmationThenPauseResumeCancel()throws Exception{
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();
            assertFalse(exists(p));
            ui.action(a,"Continue backup").performClick();
            AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(dialog.isShowing());assertFalse(exists(p));
            CheckBox wifi=ui.find(dialog.getWindow().getDecorView(),CheckBox.class,"Unmetered");
            assertTrue(wifi.isChecked());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            String id=p.getString(TOKEN,"");assertTrue(active(p,id));assertTrue(pending(app,id));
            Design37Test screen=new Design37Test();assertNull(screen.find(a,"Check for new items"));assertNull(screen.find(a,"Continue backup"));assertFalse(ui.action(a,"Disconnect").isEnabled());
            ui.action(a,"Pause backup").performClick();
            assertFalse(active(p,id));assertFalse(pending(app,id));
            assertTrue(ui.action(a,"Resume backup").isEnabled());
            ui.action(a,"Resume backup").performClick();
            assertNotEquals(id,p.getString(TOKEN,""));assertTrue(pending(app,p.getString(TOKEN,"")));
            ui.action(a,"More options").performClick();ui.action(a,"Cancel backup").performClick();
            assertTrue(exists(p));
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(exists(p));assertTrue(screen.find(a,"Continue backup").isEnabled());screen.click(a,"More options");assertTrue(screen.find(a,"Check again").isEnabled());
        }
    }
    @Test public void progressAndInterruptionAreVisibleAcrossActivityRecreation()throws Exception{
        p.edit().putInt("mask",3).commit();scope=Backfill.scope(app);p.edit().putString("ready",scope).commit();
        assertEquals("",Backfill.start(app,scope,null,true));
        String id=p.getString(TOKEN,"");
        p.edit().putLong(DONE,4000).putLong(DISPLAY,4096).putLong(VERIFIED,4096).putInt(RETRIES,1)
            .putInt(ATTEMPTS,2).putString(NOTE,"Network disconnected.").commit();
        Engine.running.set(true);Engine.status=counts(4096,12400,4096)+"\n45 uploads/min  ·  ~3 h 4 min left\nChecking MMS / RCS…";
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            assertTrue(ui.action(c.get(),"Pause backup").isEnabled());
            ui.capture(c.get(),"backfill");
        }
        Engine.running.set(false);app.getSystemService(JobScheduler.class).cancel(JOB);
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            assertFalse(pending(app,id));
            assertTrue(ui.action(c.get(),"Resume backup").isEnabled());
            assertNotNull(ui.find(c.get().getWindow().getDecorView(),TextView.class,"Android stopped"));
            ui.capture(c.get(),"recover-backfill");
        }
    }
    @Test public void privateNotificationPausesOnlyItsOwnRun()throws Exception{
        assertEquals("",Backfill.start(app,scope,null,true));String id=p.getString(TOKEN,"");
        BackfillJob service=Robolectric.buildService(BackfillJob.class).create().get();
        Notification n=service.notice(id,counts(5,12,5));
        assertEquals(Notification.VISIBILITY_PRIVATE,n.visibility);
        assertFalse(n.extras.toString().contains(EMAIL));assertEquals("Pause",n.actions[0].title.toString());
        n.actions[0].actionIntent.send();shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10));
        assertFalse(active(p,id));assertFalse(pending(app,id));
        assertEquals("",Backfill.start(app,scope,id,true));
        n.actions[0].actionIntent.send();shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10));
        assertTrue(active(p,p.getString(TOKEN,"")));
        service.onDestroy();
    }
    @Test public void staleOrMissingJobIsNeverRestartedOnOpeningTheApp(){
        assertEquals("",Backfill.start(app,scope,null,true));String id=p.getString(TOKEN,"");
        app.getSystemService(JobScheduler.class).cancel(JOB);
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            assertTrue(ui.action(c.get(),"Resume backup").isEnabled());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
            assertFalse(pending(app,id));assertEquals(id,p.getString(TOKEN,""));
        }
    }
    @Test public void quickCheckOnlyAppearsAfterMatchingCompletedPlan(){
        long now=System.currentTimeMillis();
        p.edit().putLong("until",now-10000).commit();scope=Backfill.scope(app);
        p.edit().putString("ready",scope).commit();assertEquals(0,PhoneWindow.recent(p,scope,Match.FIRST,now));
        p.edit().putString(PhoneWindow.FINISHED,scope).commit();
        assertEquals(now-10000-PhoneWindow.OVERLAP,PhoneWindow.recent(p,scope,Match.FIRST,now));
        assertEquals(0,PhoneWindow.recent(p,"different",Match.FIRST,now));
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            assertTrue(ui.action(c.get(),"Check for new items").isEnabled());
            ui.action(c.get(),"More options").performClick();assertTrue(ui.action(c.get(),"Check full date range").isEnabled());
        }
    }
    @Test public void hourlyWindowRechecksLateRowsAndNeverAdvancesPastACap(){
        long day=PhoneWindow.DAY,start=T-90*day;
        p.edit().putLong("auto",start).commit();
        PhoneWindow.mark(p,"selection",start,start,T,true);
        assertEquals(start,PhoneWindow.automatic(p,"selection",start,T+day));
        PhoneWindow.mark(p,"selection",start,start,T,false);
        assertEquals(T-2*day,PhoneWindow.automatic(p,"selection",start,T+day));
        PhoneWindow.mark(p,"selection",start,T-2*day,T+day,false);
        assertEquals(T-day,PhoneWindow.automatic(p,"selection",start,T+2*day));
        assertEquals(start,PhoneWindow.automatic(p,"selection",start,T+7*day));
        assertEquals(start,PhoneWindow.automatic(p,"other",start,T+day));
        assertEquals(start,PhoneWindow.automatic(p,"selection",start,T-20));
    }
}
