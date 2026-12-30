// SMS Archive 4.0. Synthetic dialog, session binding and Gmail protocol tests.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.content.Intent;
import android.view.WindowManager;
import android.os.Looper;
import android.Manifest;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;
import static sms.backup.plus.service.WireTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LabelSetupTest {
    private final Design37Test ui=new Design37Test();
    private Index idx;
    private String binding;
    private static String fresh(){
        return flags().replace("\"SMS\"","\"Other\"").replace("\"Call log\"","\"Other2\"");
    }
    @Before public void start(){
        ui.init();
        idx=new Index(ui.app,EMAIL);
        binding=LabelSetup.binding(ui.p,3);
        ui.p.edit().remove("approved").remove("ready").remove("summary").remove("last")
            .putInt(LabelSetup.MISSING,3).putString(LabelSetup.OFFER,binding).commit();
    }
    @After public void end(){idx.close();ui.reset();}
    @Test public void regularChecksOnlyReportMissingLabels()throws Exception{
        Session s=new Session();
        try(Mailbox b=new Mailbox(s.protocol(fresh()),idx,m->{})){
            LabelSetup.Needed e=assertThrows(LabelSetup.Needed.class,()->b.scan(true,true,true));
            assertEquals(3,e.labels);
            assertFalse(s.sent().contains("CREATE"));assertFalse(s.sent().contains("APPEND"));assertFalse(s.sent().contains("FETCH"));
        }
    }
    @Test public void setupCreatesOnlyTheSelectedLabelsAndRelistsWithoutUploading()throws Exception{
        for(int choice:new int[]{1,2,3}){
            Session s=new Session();
            int count=Integer.bitCount(choice);
            String replies=fresh()+"A1 OK created\r\n"+(count==2?"A2 OK created\r\n":"")
                +flags().replace("A0 OK","A"+(count+1)+" OK");
            try(Mailbox b=new Mailbox(s.protocol(replies),idx,m->{})){
                b.setup((choice&1)!=0,(choice&2)!=0,choice,()->{});
                String sent=s.sent();
                assertEquals(sent,count,sent.split("CREATE ",-1).length-1);
                assertEquals(sent,(choice&1)!=0,sent.contains("CREATE SMS"));
                assertEquals(sent,(choice&2)!=0,sent.contains("CREATE \"Call log\""));
                assertEquals(2,sent.split("LIST ",-1).length-1);
                assertFalse(sent.contains("APPEND"));assertFalse(sent.contains("FETCH"));
                assertEquals(0,idx.total("checkpoint"));
            }
        }
    }
    @Test public void noCreationIfTheMailboxChangedOrAnOldLabelDisappeared()throws Exception{
        for(String replies:new String[]{flags(),flags().replace("\"SMS\"","\"sms\""),fresh().replace("\\All","\\Other"),
                flags().replace("\"SMS\"","\"Example\""), flags().replace("\\HasNoChildren","\\Noselect")}){
            Session s=new Session();
            try(Mailbox b=new Mailbox(s.protocol(replies),idx,m->{})){
                assertThrows(Match.Stop.class,()->b.setup(true,true,3,()->{}));
                assertFalse(s.sent().contains("CREATE"));
            }
        }
        idx.rememberLabel("SMS");
        Session s=new Session();
        try(Mailbox b=new Mailbox(s.protocol(fresh()),idx,m->{})){
            assertThrows(Match.Stop.class,()->b.setup(true,true,3,()->{}));
            assertFalse(s.sent().contains("CREATE"));
        }
    }
    @Test public void refusalOrCancellationAfterOneLabelNeverUploadsOrCreatesMore()throws Exception{
        Session s=new Session();
        try(Mailbox b=new Mailbox(s.protocol(fresh()+"A1 NO [ALREADYEXISTS] hidden\r\n"),idx,m->{})){
            assertThrows(Match.Stop.class,()->b.setup(true,true,3,()->{}));
            assertEquals(1,s.sent().split("CREATE ",-1).length-1);
            assertFalse(s.sent().contains("APPEND"));
        }
        Session interrupted=new Session();
        try(Mailbox b=new Mailbox(interrupted.protocol(fresh()+"A1 OK created\r\n"),idx,m->{})){
            assertThrows(Match.Stop.class,()->b.setup(true,true,3,()->{
                if(interrupted.sent().contains("CREATE "))throw new Match.Stop("Stopped.");
            }));
            assertFalse(interrupted.sent().contains("Call log"));
            assertFalse(interrupted.sent().contains("APPEND"));
        }
    }
    @Test public void consentCannotCrossAccountsMasksLoginsSchedulesOrQueueBoundaries()throws Exception{
        Engine e=new Engine(ui.app,Engine.PREVIEW,()->false,m->{});
        assertEquals(3,LabelSetup.offered(ui.p));
        assertThrows(Match.Stop.class,()->e.checkLabelGrant(3));
        e.labelGrant=binding;e.checkLabelGrant(3);
        assertThrows(Match.Stop.class,()->e.checkLabelGrant(1));
        ui.p.edit().putString("account","second@example.test").commit();
        assertThrows(Match.Stop.class,()->e.checkLabelGrant(3));
        ui.p.edit().putString("account",EMAIL).putInt("mask",3).commit();
        assertEquals(0,LabelSetup.offered(ui.p));
        ui.p.edit().putInt("mask",7).putString("nonce","replaced").commit();
        assertThrows(Match.Stop.class,()->e.checkLabelGrant(3));
        ui.p.edit().remove("nonce").putLong("auto",9).commit();
        assertThrows(Match.Stop.class,()->e.checkLabelGrant(3));
        ui.p.edit().remove("auto").putString(Backfill.TOKEN,"active").commit();
        assertThrows(Match.Stop.class,()->e.checkLabelGrant(3));
        ui.p.edit().remove(Backfill.TOKEN).commit();
        for(String mode:new String[]{Engine.FULL,Engine.AUTO,Engine.PILOT,Engine.APPLY}){
            Engine other=new Engine(ui.app,mode,()->false,m->{});
            other.labelGrant=binding;
            assertThrows(Match.Stop.class,()->other.checkLabelGrant(3));
        }
    }
    @Test public void cancellationStartsNothingAndPositiveButtonOnlyStartsABoundPreview()throws Exception{
        shadowOf(ui.app).grantPermissions(Manifest.permission.READ_SMS,Manifest.permission.READ_CALL_LOG);
        try(var ctrl=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=ctrl.get();
            assertNull(ui.find(a,"Back up now"));assertNull(ui.find(a,"Scan Gmail"));
            ui.ui.capture(a,"setup-labels");
            ui.click(a,"Set up Gmail labels");
            AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
            assertTrue((d.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)==0);
            assertTrue(Design3111Test.visible(d.getWindow().getDecorView()).contains("SMS and Call log"));
            d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();shadowOf(Looper.getMainLooper()).idle();
            assertNull(shadowOf(a).getNextStartedService());
            ui.click(a,"Set up Gmail labels");
            d=ShadowAlertDialog.getLatestAlertDialog();
            d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();shadowOf(Looper.getMainLooper()).idle();
            Intent i=shadowOf(a).getNextStartedService();
            assertNotNull(i);assertEquals(Engine.PREVIEW,i.getAction());
            assertEquals(binding,i.getStringExtra(LabelSetup.EXTRA));
            assertFalse(ui.p.contains("approved"));assertFalse(Backfill.exists(ui.p));
        }
    }
}
