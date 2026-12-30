// SMS Backup+ Private 3.8. All displayed data is synthetic. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.database.sqlite.SQLiteDatabase;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.time.Duration;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.Backfill.*;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Design37Test {
    Application app;
    SharedPreferences p;
    RcsActivityTest ui=new RcsActivityTest();
    long until=1798312800000L;
    String scope;
    @Before public void init(){
        app=RuntimeEnvironment.getApplication();
        p=Vault.prefs(app);
        Engine.stop=false;Engine.running.set(false);Engine.status="";
        p.edit().clear().putString("account",EMAIL).putString("sealed","synthetic")
            .putLong("until",until).putInt("mask",7).putLong("proposed",12400).commit();
        scope=Backfill.scope(app);
        String msg="Preview  ·  12,400 candidates";
        p.edit().putString("ready",scope).putString("approved",scope).putString("summary",msg).putString("last",msg).commit();
    }
    @After public void reset(){Engine.stop=false;Engine.running.set(false);Engine.status="";}
    View visible(View v,String text){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if(v instanceof TextView&&text.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){
            ViewGroup parent=(ViewGroup)v;
            for(int i=0;i<parent.getChildCount();i++){View x=visible(parent.getChildAt(i),text);if(x!=null)return x;}
        }
        return null;
    }
    View find(Activity a,String s){return visible(a.getWindow().getDecorView(),s);}
    void click(Activity a,String s){
        View v=find(a,s);assertNotNull(s,v);assertTrue(s,v.isEnabled());
        if(v instanceof CompoundButton){
            CompoundButton cb=(CompoundButton)v;boolean old=cb.isChecked();cb.performClick();assertNotEquals(old,cb.isChecked());
        }else assertTrue(s,v.performClick());
        shadowOf(Looper.getMainLooper()).idle();
    }
    void fixture(){
        try(GapBook book=new GapBook(app)){
            book.begin(false,MessageFilter.revision(app),EMAIL);
            book.totals.put(2022,new int[]{1550,19000,3200,30});
            book.totals.put(2023,new int[]{2190,25820,5100,42});
            book.totals.put(2024,new int[]{2640,39200,6000,12});
            book.totals.put(2025,new int[]{3040,41230,9130,15});
            book.totals.put(2026,new int[]{2980,33750,8300,32});
            book.finish();
        }
    }
    void await(Activity a,String s)throws Exception{
        for(int i=0;i<150&&find(a,s)==null;i++){
            Thread.sleep(10);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));
        }
        assertNotNull(s,find(a,s));
    }
    private void captureTabs(String suffix)throws Exception{
        fixture();
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();
            assertNotNull(find(a,"Back up now"));assertNull(find(a,"Gmail account"));
            assertNull(find(a,"159,000"));await(a,"Checked Dec 26, 2026");ui.capture(a,"ready"+suffix);
            click(a,"Details");click(a,"Last check");await(a,"159,000");await(a,"203,261");assertNotNull(find(a,"12,400"));
            ui.capture(a,"breakdown"+suffix);
            click(a,"Settings");assertNotNull(find(a,"Gmail account"));assertNull(find(a,"Years & conversations"));
            ui.capture(a,"settings"+suffix);
            click(a,"Backup");assertNull(find(a,"Try up to 10 items"));click(a,"More options");assertNotNull(find(a,"Try up to 10 items"));
            assertEquals(scope,p.getString("approved",""));assertFalse(Backfill.exists(p));
            assertEquals("",Backfill.start(app,scope,null,true));
            p.edit().putLong(DONE,7845).putLong(DISPLAY,7874).putLong(VERIFIED,7861).putInt(ATTEMPTS,1).commit();
            Engine.running.set(true);Engine.status=counts(7874,12400,7861)+"\n53 uploads/min  ·  ~1 h 25 min left\nChecking MMS / RCS…";
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700));
            assertNotNull(find(a,"7,861"));assertNotNull(find(a,"4,526"));assertNotNull(find(a,"53"));
            ui.capture(a,"transfer"+suffix);
            click(a,"Settings");assertFalse(find(a,"Gmail account").isEnabled());
            assertTrue(Backfill.exists(p));click(a,"Backup");assertNotNull(find(a,"Pause backup"));
        }
    }
    @Test public void dayTabsAndSavedReview()throws Exception{captureTabs("");}
    @Test @Config(qualifiers="w393dp-h852dp-night-xhdpi") public void nightTabsAndSavedReview()throws Exception{
        assertEquals(Configuration.UI_MODE_NIGHT_YES,app.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK);
        captureTabs("-dark");
    }
    @Test public void yearOpensChosenConversationSlice()throws Exception{
        fixture();
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();click(a,"Details");click(a,"Last check");await(a,"2024");
            ((View)find(a,"2024").getParent()).performClick();
            Intent started=shadowOf(a).getNextStartedActivity();
            assertEquals(ChatActivity.class.getName(),started.getComponent().getClassName());assertEquals(2024,started.getIntExtra("year",-1));
            assertFalse(Backfill.exists(p));
        }
    }
    @Test public void newUserCanReachGmailAndSourcesWithoutSending()throws Exception{
        p.edit().clear().commit();
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();
            assertNull(find(a,"Disconnect Gmail"));click(a,"Connect Gmail");
            assertNotNull(find(a,"Connect and check"));assertNull(find(a,"Details"));
            assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)==0);
            a.onBackPressed();assertNotNull(find(a,"Connect Gmail"));click(a,"What to back up");
            assertFalse(((CheckBox)find(a,"Call history")).isChecked());
            assertEquals(3,p.getInt("mask",0));
            click(a,"Call history");assertEquals(7,p.getInt("mask",0));
            click(a,"Call history");assertEquals(3,p.getInt("mask",0));
            a.onBackPressed();assertNotNull(find(a,"2 selected"));assertFalse(Engine.running.get());
            assertFalse(p.contains("sealed"));assertFalse(Backfill.exists(p));
        }
    }
    @Test public void incompleteOrDifferentAccountIsNeverDisplayed(){
        fixture();PreviewLedger r=PreviewLedger.read(app);
        assertTrue(r.complete);assertEquals(12400,r.sums[1]);assertEquals(5,r.years.size());
        p.edit().putString("account","other@example.test").commit();assertFalse(PreviewLedger.read(app).complete);
        p.edit().putString("account",EMAIL).commit();
        try(GapBook book=new GapBook(app)){book.begin(false,MessageFilter.revision(app),EMAIL);}
        assertFalse(PreviewLedger.read(app).complete);
    }
    @Test public void changingSourcesDisablesSavedApprovalAndBackReturnsToSettings(){
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();
            click(a,"Settings");click(a,"What to back up");click(a,"Text messages");assertNotNull(find(a,"Date range"));a.onBackPressed();
            assertNotNull(find(a,"What to back up"));a.onBackPressed();
            assertNull(find(a,"Back up now"));assertNotNull(find(a,"Check for new items"));
            assertFalse(Backfill.exists(p));assertNull(shadowOf(a).getNextStartedService());
        }
    }
    @Test public void originalCredentialsAndCheckpointRemainUntouchedDuringNavigation(){
        try(Index index=new Index(app,EMAIL)){
            index.page("All",7,610000,520000,520000,Collections.emptyList());
        }
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();click(a,"Settings");click(a,"Gmail account");
            assertNotNull(find(a,"Disconnect Gmail"));a.onBackPressed();click(a,"Automatic backups");
            assertEquals(0,p.getLong("auto",0));a.onBackPressed();click(a,"Backup");
            assertEquals("synthetic",p.getString("sealed",""));assertFalse(Backfill.exists(p));
        }
        try(Index index=new Index(app,EMAIL)){assertEquals(610000,index.check("All",7).uid);}
    }
    @Test @Config(sdk=29,qualifiers="w320dp-h640dp-xhdpi")
    public void compactOlderDeviceRunsTabsAndShowsProgress()throws Exception{
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();click(a,"Settings");click(a,"Backup");assertNull(find(a,"Try up to 10 items"));click(a,"More options");assertNotNull(find(a,"Try up to 10 items"));
            assertEquals("",Backfill.start(app,scope,null,true));
            p.edit().putLong(DISPLAY,9999).putLong(VERIFIED,9980).commit();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700));
            View root=((ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0);
            root.measure(View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1160,View.MeasureSpec.EXACTLY));
            root.layout(0,0,640,1160);
            View pause=find(a,"Pause backup");assertNotNull(pause);
            assertTrue(pause.getWidth()>=96);assertTrue(pause.getBottom()<=((View)pause.getParent()).getHeight());
            assertTrue(find(a,"Settings").getHeight()>=96);assertNotNull(find(a,"9,980"));
        }
    }
    @Test public void manualReportAndFullIndexPromptRemainReachableWithoutTriggeringScan(){
        p.edit().remove("approved").remove("ready").putString("missingCheckpoint",Match.sha(EMAIL)).commit();
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();
            assertNotNull(find(a,"Check Gmail first"));assertNull(find(a,"Check for new items"));
            click(a,"Scan Gmail");assertNotNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
            assertFalse(Engine.running.get());assertFalse(Backfill.exists(p));assertNull(shadowOf(a).getNextStartedService());
        }
    }
    @Test public void phoneOnlyChartNeverDescribesRecordsAsGmailMatches()throws Exception{
        try(GapBook book=new GapBook(app)){
            book.begin(true,MessageFilter.revision(app),"");book.totals.put(2026,new int[]{282,0,23,1});book.finish();
        }
        p.edit().remove("approved").remove("ready").commit();
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();click(a,"Details");click(a,"Last check");await(a,"Phone only");
            assertNotNull(find(a,"306"));assertNull(find(a,"Matched"));assertNotNull(find(a,"Kept"));
        }
    }
    @Test public void completedBackfillShowsHoldsInsteadOfPromisingCompleteCoverage(){
        p.edit().remove("approved").putString("last","Backfill finished  ·  12,400 checked\n12,393 verified in Gmail  ·  3 matched\n3 held  ·  1 awaiting confirmation").commit();
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();assertNotNull(find(a,"3 skipped  ·  1 awaiting confirmation"));
            assertNotNull(find(a,"Check for new items"));assertNull(find(a,"Continue backup"));
        }
    }
    @Test public void noSourcesRequiresChoosingOneBeforeSetup(){
        p.edit().putInt("mask",0).commit();
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=c.get();assertNull(find(a,"Check for new items"));click(a,"Choose what to back up");
            assertNotNull(find(a,"Text messages"));
        }
    }
}
