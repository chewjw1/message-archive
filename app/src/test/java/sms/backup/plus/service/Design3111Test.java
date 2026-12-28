// Synthetic UI regression checks, no Gmail connection.
package sms.backup.plus.service;

import android.app.*;
import android.view.*;
import android.widget.*;
import android.os.Looper;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.Backfill.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Design3111Test {
    final Design37Test ui=new Design37Test();
    @Before public void setUp(){ui.init();}
    @After public void tearDown(){ui.reset();}
    ActivityController<ArchiveActivity> start(){return Robolectric.buildActivity(ArchiveActivity.class).setup();}
    static String visible(View v){
        if(v.getVisibility()!=View.VISIBLE)return "";
        StringBuilder all=new StringBuilder();
        if(v instanceof TextView)all.append(((TextView)v).getText()).append(' ');
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)all.append(visible(group.getChildAt(i)));
        }
        return all.toString().trim()+" ";
    }
    @Test public void plainBackupActionAndShortConsentKeepThePriorQueueAndDataSafe()throws Exception{
        ui.fixture();try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.await(a,"Checked Dec 26, 2026");
            String words=visible(a.getWindow().getDecorView());
            assertTrue(words,words.trim().split("\\s+").length<32);
            for(String s:new String[]{"Backfill","Test backup","Check again","Receipts","candidates","previewed","Latest report"})
                assertFalse(s,words.contains(s));
            assertNotNull(ui.find(a,"Details"));assertNotNull(ui.find(a,"Settings"));
            ui.click(a,"Back up now");
            AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
            String consent=visible(d.getWindow().getDecorView());
            assertTrue(consent,consent.contains("12,400"));assertTrue(consent,consent.contains("readable in Gmail"));
            assertTrue(consent,consent.contains("Unmetered"));assertTrue(consent,consent.trim().split("\\s+").length<65);
            d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();shadowOf(Looper.getMainLooper()).idle();
            assertFalse(exists(ui.p));assertEquals(ui.scope,ui.p.getString("approved",""));
            ui.click(a,"More options");assertNotNull(ui.find(a,"Try up to 10 items"));assertNotNull(ui.find(a,"Check again"));
            ui.click(a,"More options");assertNull(ui.find(a,"Check again"));assertNull(shadowOf(a).getNextStartedService());
        }
    }
    @Test public void legacyReportIsTranslatedOnDisplayOnlyAndPaged()throws Exception{
        String raw="Backfill finished  ·  16 checked\n16 verified in Gmail\n0 held  ·  0 awaiting confirmation\n1 run\nLast stop  ·  Backfill paused\nPreview gaps";
        ui.p.edit().putString("last",raw).remove("approved").commit();
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.click(a,"Details");ui.click(a,"View activity");
            AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();View root=d.getWindow().getDecorView();
            assertTrue(visible(root),visible(root).contains("Backup finished"));assertFalse(visible(root).contains("Last stop"));
            assertFalse(visible(root).contains("Backfill"));assertTrue(visible(root).contains("1 of 2"));
            Button next=ui.ui.find(root,Button.class,"");
            assertNotNull(next);
            assertTrue(button(root,"Next").performClick());assertTrue(visible(root),visible(root).contains("Backup paused"));
            assertTrue(visible(root).contains("Check for new items"));assertTrue(button(root,"Previous").performClick());
            assertFalse(visible(root).contains("Check for new items"));
            d.dismiss();assertEquals(raw,ui.p.getString("last",""));assertFalse(exists(ui.p));
        }
    }
    private static View button(View v,String name){
        if(name.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){View child=button(group.getChildAt(i),name);if(child!=null)return child;}
        }
        return null;
    }
    @Test public void pausedBackupIsEasyToResumeAndNeedsAnExtraStepToCancel()throws Exception{
        ui.p.edit().putString(TOKEN,"previous").putLong(TOTAL,200000L).putLong(DISPLAY,123450L)
            .putLong(VERIFIED,123000L).putString(NOTE,"Backfill stopped.").putBoolean(RUN,false).commit();
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();
            assertNotNull(ui.find(a,"Resume backup"));assertNull(ui.find(a,"Cancel backup"));
            assertFalse(visible(a.getWindow().getDecorView()).contains("Backfill"));
            ui.click(a,"More options");ui.click(a,"Cancel backup");
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();assertTrue(owns(ui.p,"previous"));
            ui.click(a,"Details");assertNotNull(ui.find(a,"Conversations"));assertNotNull(ui.find(a,"By year"));
            assertFalse(ui.p.getBoolean(RUN,true));assertEquals(123450L,ui.p.getLong(DISPLAY,0));
            ui.click(a,"Settings");assertFalse(ui.find(a,"What to back up").isEnabled());
            ui.click(a,"Backup");assertNull(ui.find(a,"Cancel backup"));assertNotNull(ui.find(a,"Resume backup"));
        }
    }
    @Test public void shortHelpTopicsDoNotStartAnyWork(){
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();ui.click(a,"Settings");ui.click(a,"Help");
            AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(6,d.getListView().getAdapter().getCount());
            assertTrue(d.getListView().performItemClick(null,1,1));
            shadowOf(Looper.getMainLooper()).idle();AlertDialog one=ShadowAlertDialog.getLatestAlertDialog();
            String copy=visible(one.getWindow().getDecorView());assertTrue(copy,copy.contains("By year"));
            assertTrue(copy,copy.split("\\s+").length<47);
            assertNull(shadowOf(a).getNextStartedActivity());assertNull(shadowOf(a).getNextStartedService());
        }
    }
    private AlertDialog supportPrompt(ArchiveActivity a){
        ui.click(a,"Settings");ui.click(a,"Help");
        AlertDialog help=ShadowAlertDialog.getLatestAlertDialog();
        ListView list=help.getListView();
        int row=list.getAdapter().getCount()-1;
        assertEquals("Buy me a coffee",list.getAdapter().getItem(row));
        assertTrue(list.performItemClick(null,row,row));
        shadowOf(Looper.getMainLooper()).idle();
        AlertDialog prompt=ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(visible(prompt.getWindow().getDecorView()).contains("https://ko-fi.com/chewjw"));
        assertNull(shadowOf(a).getNextStartedActivity());
        return prompt;
    }
    @Test @Config(qualifiers="w320dp-h640dp-xhdpi")
    public void coffeeLinkRequiresConfirmationAndCancelLeavesTheBackupAlone(){
        float previous=RuntimeEnvironment.getFontScale();
        RuntimeEnvironment.setFontScale(1.6f);
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();AlertDialog prompt=supportPrompt(a);
            assertTrue(prompt.getButton(AlertDialog.BUTTON_POSITIVE).isShown());
            assertTrue(prompt.getButton(AlertDialog.BUTTON_NEGATIVE).isShown());
            assertTrue(prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick());
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(shadowOf(a).getNextStartedActivity());
            assertNull(shadowOf(a).getNextStartedService());
            assertEquals(ui.scope,ui.p.getString("approved",""));
        }finally{RuntimeEnvironment.setFontScale(previous);}
    }
    @Test public void coffeeLinkOpensOnlyThePublicUrlWithoutMailboxData(){
        try(ActivityController<ArchiveActivity> c=start()){
            ArchiveActivity a=c.get();AlertDialog prompt=supportPrompt(a);
            Button open=prompt.getButton(AlertDialog.BUTTON_POSITIVE);
            assertEquals("Open Ko-fi",open.getText().toString());
            assertTrue(open.getFilterTouchesWhenObscured());assertTrue(open.performClick());
            shadowOf(Looper.getMainLooper()).idle();
            android.content.Intent link=shadowOf(a).getNextStartedActivity();
            assertEquals(android.content.Intent.ACTION_VIEW,link.getAction());
            assertTrue(link.hasCategory(android.content.Intent.CATEGORY_BROWSABLE));
            assertEquals("https://ko-fi.com/chewjw",link.getDataString());
            assertNull(link.getExtras());assertNull(link.getClipData());
            assertNull(shadowOf(a).getNextStartedActivity());
            assertNull(shadowOf(a).getNextStartedService());
            assertEquals(ui.scope,ui.p.getString("approved",""));
        }
    }
}
