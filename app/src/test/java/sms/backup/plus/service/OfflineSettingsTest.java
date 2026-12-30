// Synthetic local settings only. Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.database.DatabaseUtils;
import android.os.Looper;
import android.view.View;
import android.widget.CheckBox;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
public class OfflineSettingsTest {
    private final Design37Test ui=new Design37Test();
    private static final String MODE="browse.photo.network";
    @Before public void setup(){ui.init();}
    @After public void reset(){ui.reset();}

    private AlertDialog dialog(){
        shadowOf(Looper.getMainLooper()).idle();
        AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(d.isShowing());
        return d;
    }
    private View control(AlertDialog d,String label){
        View v=ui.visible(d.getWindow().getDecorView(),label);
        assertNotNull(label,v);
        return v;
    }
    private void done(AlertDialog d){
        d.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }
    @Test public void choosingTapOnlyDisablesPreparationAndDoesNotOptInToTextStorage(){
        ui.p.edit().putInt(MODE,1).putBoolean(WarmWorker.ON,true).commit();
        try(var controller=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity activity=controller.get();
            PreviewCache.options(activity,Runnable::run);
            AlertDialog d=dialog();
            CheckBox warm=(CheckBox)control(d,activity.getString(sms.backup.plus.R.string.prepare_photo_previews));
            assertTrue(warm.isChecked());
            control(d,"Tap to load").performClick();
            assertFalse(warm.isEnabled());
            assertFalse(warm.isChecked());
            done(d);
            assertEquals(2,ui.p.getInt(MODE,-1));
            assertFalse(ui.p.getBoolean(WarmWorker.ON,true));
            assertFalse(SavedText.enabled(ui.p,EMAIL));
        }
    }
    @Test public void disablingTextsRequiresConfirmationAndPreservesBackupData()throws Exception{
        try(var controller=Robolectric.buildActivity(ArchiveActivity.class).setup();
            Catalog c=new Catalog(ui.app,EMAIL);History history=new History(c)){
            ArchiveActivity activity=controller.get();
            SavedText saved=Browse318Test.cache(history);
            saved.enable();
            history.db.execSQL("INSERT INTO offline VALUES('1',X'00',123)");
            for(boolean confirm:new boolean[]{false,true}){
                PreviewCache.options(activity,Runnable::run);
                AlertDialog d=dialog();
                CheckBox texts=(CheckBox)control(d,"Save viewed texts");
                assertTrue(texts.isChecked());
                texts.performClick();
                done(d);
                AlertDialog question=dialog();
                assertNotSame(d,question);
                assertTrue(saved.enabled());
                assertEquals(1,DatabaseUtils.queryNumEntries(history.db,"offline"));
                question.getButton(confirm?DialogInterface.BUTTON_POSITIVE:DialogInterface.BUTTON_NEGATIVE).performClick();
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals(!confirm,saved.enabled());
                assertEquals(confirm?0:1,DatabaseUtils.queryNumEntries(history.db,"offline"));
                assertEquals(ui.scope,ui.p.getString("ready",""));
                assertEquals(12400L,ui.p.getLong("proposed",0));
            }
        }
    }
    @Test public void queuedTextChangeDoesNotCrossASignIn(){
        List<Runnable> pending=new ArrayList<>();
        try(var controller=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            PreviewCache.options(controller.get(),pending::add);
            AlertDialog d=dialog();
            control(d,"Save viewed texts").performClick();
            done(d);
            assertEquals(1,pending.size());
            ui.p.edit().putString("nonce","new-login").commit();
            pending.get(0).run();
            assertFalse(SavedText.enabled(ui.p,EMAIL));
        }
    }
}
