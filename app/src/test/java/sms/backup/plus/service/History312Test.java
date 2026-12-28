// Synthetic UI checks. Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.view.View;
import android.os.Looper;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.Backfill.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class History312Test {
    final Design37Test ui=new Design37Test();
    @Before public void setUp(){ui.init();}
    @After public void clean(){ui.reset();}
    @Test public void historyAppearsOnlyAfterAnEventAndDoesNotStartAJob()throws Exception{
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();
            ui.click(a,"Details");assertNull(ui.find(a,"Interruption history"));
            ui.p.edit().putString(TOKEN,"owner").putBoolean(RUN,true).putLong(DISPLAY,6878).putLong(TOTAL,11520)
                .putLong(VERIFIED,6867).commit();
            for(Interruptions.Event e:new Interruptions.Event[]{Interruptions.Event.NETWORK,Interruptions.Event.RETURNED,
                Interruptions.Event.DELAYED,Interruptions.Event.STALLED,Interruptions.Event.RESUMED})Interruptions.event(ui.p,"owner",e);
            Backfill.stop(a,"owner",false);
            shadowOf(Looper.getMainLooper()).idle();
            ui.click(a,"Backup");assertNotNull(ui.find(a,"Resume backup"));ui.click(a,"Details");
            ui.ui.capture(a,"details312");
            ui.click(a,"Interruption history");
            AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
            View body=d.getWindow().getDecorView();
            String text=Design3111Test.visible(body);
            assertTrue(text,text.contains("1 of 2"));assertTrue(text,text.contains("No progress"));
            assertTrue(text,text.contains("Paused on this phone"));
            assertFalse(text,text.contains("owner"));d.dismiss();
            assertFalse(active(ui.p,"owner"));assertTrue(owns(ui.p,"owner"));
            assertEquals(6878,ui.p.getLong(DISPLAY,0));assertFalse(pending(a,"owner"));
            assertNull(shadowOf(a).getNextStartedService());
        }
    }
}
