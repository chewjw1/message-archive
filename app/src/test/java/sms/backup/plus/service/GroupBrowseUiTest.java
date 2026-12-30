// Fictional conversation and Gmail account only. Apache-2.0.
package sms.backup.plus.service;
import android.content.Intent;
import android.view.WindowManager;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GroupBrowseUiTest {
    private final Browser310Test browser=new Browser310Test();
    private final Design37Test ui=browser.ui;
    private final InventoryScan39Test fixture=new InventoryScan39Test();
    @Before public void setup(){ui.init();fixture.setup();}
    @After public void after(){fixture.close();ui.reset();}
    private Intent intent(){
        return new Intent(ui.app,ConversationActivity.class).putExtra("browseTab",true);
    }
    private void group(boolean includeSent)throws Exception{
        for(int i=1;i<=42;i++){
            byte[] headers=LargeGroupTest.header(i,6,includeSent?i%7:(i-1)%6,
                includeSent?"Me":"My phone",i%2==0,!includeSent);
            fixture.wire.data.get(0).add(new InventoryWire.Row(0,fixture.wire.next[0]++,""+i,headers));
        }
        fixture.run();
    }
    @Test public void sevenPersonConversationIsOneRowOnTheBrowseScreen()throws Exception{
        group(true);
        try(var ctrl=Robolectric.buildActivity(ConversationActivity.class,intent()).setup()){
            var a=ctrl.get();browser.settle(a);
            assertNotNull(ui.find(a,"42 messages"));assertNotNull(ui.find(a,"6"));
            assertNull(ui.find(a,"Group replies split?"));
            assertNull(ui.find(a,"More conversations"));
            assertEquals(0,a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE);
            ui.ui.capture(a,"seven-person-group");
        }
    }
    @Test public void unknownPhoneLeavesTheListUnclutteredAndDoesNotUpload()throws Exception{
        group(false);
        try(var ctrl=Robolectric.buildActivity(ConversationActivity.class,intent()).setup()){
            var a=ctrl.get();browser.settle(a);assertNull(ui.find(a,"Group replies split?"));
            assertNull(ui.find(a,"My numbers"));
            assertNull(shadowOf(a).getNextStartedActivity());
            assertNull(shadowOf(a).getNextStartedService());
        }
    }
    @Test public void blankBrowseOffersScanWithoutStartingAnUpload()throws Exception{
        try(var ctrl=Robolectric.buildActivity(ConversationActivity.class,intent()).setup()){
            var a=ctrl.get();browser.settle(a);assertFalse(ui.find(a,"Photos and videos").isEnabled());
            ui.ui.capture(a,"browse-empty");ui.click(a,"Scan Gmail");
            Intent target=shadowOf(a).getNextStartedActivity();
            assertEquals(InventoryActivity.class.getName(),target.getComponent().getClassName());
            assertEquals(InventoryActivity.binding(ui.p),target.getStringExtra(InventoryActivity.BROWSE_SCAN));
            assertNull(shadowOf(a).getNextStartedService());
        }
    }
    @Test public void automaticStatusAndDonationLinkRemainInSettings()throws Exception{
        ui.p.edit().putLong("auto",ui.until).putInt("autoMask",7).commit();
        try(var ctrl=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=ctrl.get();ui.click(a,"Settings");
            assertNotNull(ui.find(a,"Buy me a coffee on Ko-fi"));ui.click(a,"Automatic backups");
            assertNotNull(ui.find(a,"Last run"));assertNotNull(ui.find(a,"Next attempt"));ui.ui.capture(a,"automatic");
        }
    }
}
