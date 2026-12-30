// SMS Backup+ Private 3.18. Local fixtures. Apache-2.0.
package sms.backup.plus.service;
import android.app.AlertDialog;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.CheckBox;
import java.io.*;
import java.nio.file.Files;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Privacy318Test {
    final Design37Test ui=new Design37Test();
    @Before public void init(){ui.init();}
    @After public void exit(){ArchiveWorker.inProgress=false;ui.reset();}
    void shareable(){
        AlertDialog a=ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(a.isShowing());assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)==0);
        a.dismiss();
    }
    @Test public void approvalWindowsAndStatusReportsAllowScreenshots()throws Exception{
        ui.fixture();
        try(var ctrl=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=ctrl.get();
            ui.click(a,"Back up now");shareable();
            ui.click(a,"Settings");ui.click(a,"Automatic backups");ui.click(a,"Enable automatic backups");shareable();
            ReportView.show(new ArchiveUi(a),"Activity","Dates and counts");shareable();
            assertEquals(0,ui.p.getLong("auto",0));
        }
        ui.p.edit().remove("approved").remove("ready").putString("missingCheckpoint",Match.sha(EMAIL)).commit();
        try(var ctrl=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ui.click(ctrl.get(),"Scan Gmail");shareable();assertFalse(Engine.running.get());
        }
    }
    @Test public void sourceClickJustAsAutomaticBackupStartsNarrowsImmediately()throws Exception{
        ui.p.edit().putLong("auto",T).putInt("autoMask",7).commit();
        try(var ctrl=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=ctrl.get();ui.click(a,"Settings");ui.click(a,"What to back up");
            CheckBox calls=(CheckBox)ui.find(a,"Call history");
            Engine running=new Engine(ui.app,Engine.AUTO,()->false,m->{});
            Engine.running.set(true);ArchiveWorker.inProgress=true;calls.setChecked(false);
            assertFalse(calls.isChecked());assertEquals(3,ArchiveWorker.effective(ui.p));
            assertThrows(Match.Stop.class,running::active);
            a.onBackPressed();ui.click(a,"Automatic backups");ui.click(a,"Turn off automatic backups");
            assertEquals(0,ArchiveWorker.effective(ui.p));
        }
    }
    @Test public void manualWorkResetsRejectedSelectionSoCheckmarkMatchesAuthorization(){
        try(var ctrl=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=ctrl.get();ui.click(a,"Settings");ui.click(a,"What to back up");
            CheckBox calls=(CheckBox)ui.find(a,"Call history");
            Engine.running.set(true);calls.setChecked(false);
            assertTrue(calls.isChecked());assertEquals(7,ui.p.getInt("mask",0));
        }
    }
    @Test public void newProfileDoesNotScanGrantOrEnableAutomatically()throws Exception{
        ui.p.edit().clear().commit();
        try(var ctrl=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=ctrl.get();assertNull(ui.find(a,"Details"));ui.click(a,"Connect Gmail");
            assertNotNull(ui.find(a,"Create an app password"));assertNotNull(ui.find(a,"Connect and check"));
            assertEquals(3,ui.p.getInt("mask",0));assertEquals(0,ArchiveWorker.effective(ui.p));
            assertFalse(ui.p.contains("approved"));assertFalse(ui.p.contains("sealed"));
            assertNull(shadowOf(a).getNextStartedService());assertNull(shadowOf(a).getNextStartedActivity());
            ui.ui.capture(a,"connect");
        }
    }
    @Test public void cacheMaintenanceIsAccountBoundAndLeavesValidFiles()throws Exception{
        PreviewCache cache=new PreviewCache(ui.app,EMAIL);
        File bad=cache.entry("100",2),ok=cache.entry("101",2),other=new PreviewCache(ui.app,"other@example.invalid").entry("100",2);
        File tmp=new File(bad.getParentFile(),"pending");
        for(File file:new File[]{bad,ok,other,tmp}){
            file.getParentFile().mkdirs();Files.write(file.toPath(),new byte[file==ok?120:3]);
        }
        PreviewCache.maintain(ui.app);
        assertFalse(tmp.exists());assertFalse(bad.exists());assertTrue(ok.exists());assertTrue(other.exists());
    }
}
