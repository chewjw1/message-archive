// Local UI smoke tests. Generated PNGs contain synthetic data only.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RcsActivityTest {
    Application app;
    SharedPreferences state;
    @Before public void setup()throws Exception{
        app=RuntimeEnvironment.getApplication();
        state=app.getSharedPreferences("visibility_only",0);
        state.edit().clear().commit();
        RcsInspectorTest.register(app,"sms");RcsInspectorTest.register(app,"mms");
    }
    <T> T find(View v,Class<T> cls,String content){
        if(cls.isInstance(v)&&(content==null||((TextView)v).getText().toString().contains(content)))return cls.cast(v);
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){T x=find(g.getChildAt(i),cls,content);if(x!=null)return x;}
        }
        return null;
    }
    Button action(Activity activity,String text){
        Button x=find(activity.getWindow().getDecorView(),Button.class,text);
        if(x==null)x=byDescription(activity.getWindow().getDecorView(),text);
        assertNotNull(text,x);assertEquals(View.VISIBLE,x.getVisibility());return x;
    }
    private Button byDescription(View v,String text){
        if(v instanceof Button&&text.equals(v.getContentDescription()))return (Button)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){Button b=byDescription(g.getChildAt(i),text);if(b!=null)return b;}
        }
        return null;
    }
    void capture(Activity a,String name)throws Exception{
        capture(a,name,786,1620);
    }
    void capture(Activity a,String name,int w,int height)throws Exception{
        ViewGroup root=a.findViewById(android.R.id.content);
        boolean tabs=a instanceof ArchiveActivity||a instanceof ConversationActivity||a instanceof HistoryActivity&&((HistoryActivity)a).gallery!=null;
        View view=tabs?root.getChildAt(0):((ScrollView)root.getChildAt(0)).getChildAt(0);
        view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(tabs?height:0,tabs?View.MeasureSpec.EXACTLY:View.MeasureSpec.UNSPECIFIED));
        // ScrollView.fillViewport fills a short page to screen height without
        // requiring extra controls or explanatory copy solely for a capture.
        assertTrue(view.getMeasuredHeight()>0);
        if(!tabs&&view.getMeasuredHeight()<height)
            view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        view.layout(0,0,w,view.getMeasuredHeight());assertTrue(view.getHeight()>=height);
        Bitmap b=Bitmap.createBitmap(w,view.getHeight(),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(b);canvas.drawColor(new ArchiveUi(a).paper);
        view.draw(canvas);
        File out=new File("build/diagnostic-checks");out.mkdirs();
        try(FileOutputStream stream=new FileOutputStream(new File(out,name+".png"))){
            assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,stream));
        }
        b.recycle();
    }
    @Test public void launcherLinksToInternalDiagnostics()throws Exception{
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity home=c.get();
            capture(home,"archive");
            action(home,"Settings").performClick();
            action(home,"Help").performClick();
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            var diagnostics=ShadowAlertDialog.getLatestAlertDialog().getListView();
            assertEquals("RCS diagnostics",diagnostics.getAdapter().getItem(0));
            diagnostics.performItemClick(null,0,0);
            Intent intent=shadowOf(home).getNextStartedActivity();
            assertEquals(RcsActivity.class.getName(),intent.getComponent().getClassName());
            assertFalse(app.getPackageManager().getActivityInfo(intent.getComponent(),0).exported);
        }
    }
    @Test public void setupDialogCopiesOnlyTargetedCommand()throws Exception{
        try(ActivityController<RcsActivity> c=Robolectric.buildActivity(RcsActivity.class).setup()){
            Activity a=c.get();
            capture(a,"first-run");
            // Without SMS access or a supported app-op, setup should stay out of the main flow.
            assertEquals(View.GONE,find(a.getWindow().getDecorView(),Button.class,"Set up with Termux").getVisibility());
            ((RcsActivity)a).termux();
            AlertDialog alert=ShadowAlertDialog.getLatestAlertDialog();assertTrue(alert.isShowing());
            assertNotNull(find(alert.getWindow().getDecorView(),TextView.class,"sensitive texts"));
            for(int i=1;i<=3;i++){
                assertNotNull(find(alert.getWindow().getDecorView(),TextView.class,"Step "+i+" of 5"));
                assertNull(find(alert.getWindow().getDecorView(),Button.class,"Copy allow"));
                alert.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                shadowOf(Looper.getMainLooper()).idle();
                alert=ShadowAlertDialog.getLatestAlertDialog();assertTrue(alert.isShowing());
            }
            find(alert.getWindow().getDecorView(),Button.class,"Copy allow").performClick();
            String cmd=a.getSystemService(ClipboardManager.class).getPrimaryClip().getItemAt(0).getText().toString();
            assertEquals("adb shell appops set "+a.getPackageName()+" READ_RESTRICTED_MESSAGES allow && adb shell appops get "+a.getPackageName()+" READ_RESTRICTED_MESSAGES",cmd);
            alert.dismiss();
        }
    }
    @Test public void knownPhraseIsClearedAndNeverCopiedOrSaved()throws Exception{
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_SMS);
        try(ActivityController<RcsActivity> c=Robolectric.buildActivity(RcsActivity.class).setup()){
            Activity a=c.get();
            EditText phrase=find(a.getWindow().getDecorView(),EditText.class,null);
            assertFalse(phrase.isSaveEnabled());
            phrase.setText(RcsInspectorTest.SECRET);
            action(a,"Find on this phone").performClick();
            assertEquals("",phrase.getText().toString());
            for(int i=0;i<150&&!action(a,"Find on this phone").isEnabled();i++){
                Thread.sleep(10);shadowOf(Looper.getMainLooper()).idle();
            }
            assertTrue(action(a,"Find on this phone").isEnabled());
            assertFalse(state.getAll().toString().contains(RcsInspectorTest.SECRET));
            assertFalse(state.contains("report"));
            assertFalse(Vault.prefs(a).contains("account"));
            assertNull(a.getSystemService(ClipboardManager.class).getPrimaryClip());
        }
    }
    @Test public void scanRunsOfflineAndPreservesArchiveState()throws Exception{
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_SMS);
        Vault.prefs(app).edit().putString("approved","preserve").commit();
        try(ActivityController<RcsActivity> c=Robolectric.buildActivity(RcsActivity.class).setup()){
            Activity a=c.get();
            action(a,"Scan phone").performClick();
            for(int i=0;i<150&&!state.contains("report");i++){
                Thread.sleep(10);shadowOf(Looper.getMainLooper()).idle();
            }
            assertTrue(state.getAll().toString(),state.contains("report"));
            assertEquals(2,state.getInt("multimedia",-1));
            assertFalse(state.getAll().toString().contains(RcsInspectorTest.SECRET));
            assertEquals("preserve",Vault.prefs(a).getString("approved",""));
            assertFalse(Vault.prefs(a).contains("account"));
            capture(a,"example");
            Button open=action(a,"Scan details");
            assertEquals("Scan details, collapsed",open.getContentDescription().toString());
            open.performClick();
            assertEquals("Scan details, expanded",open.getContentDescription().toString());
            action(a,"Clear comparison").performClick();
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse(state.contains("baseline"));
            assertEquals("preserve",Vault.prefs(a).getString("approved",""));
        }
    }
    @Test public void settingsSaveAndReviewOnlyMetadata()throws Exception{
        Engine.stop=false;
        try(ActivityController<FilterActivity> c=Robolectric.buildActivity(FilterActivity.class).setup()){
            FilterActivity a=c.get();capture(a,"filters");
            assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)==0);
            Button ads=action(a,"Ads & offers");
            assertTrue(ads.getContentDescription().toString().endsWith("collapsed"));
            ads.performClick();
            Switch reply=find(a.getWindow().getDecorView(),Switch.class,"Reply YES to save");
            assertTrue(reply.isShown());assertTrue(reply.isChecked());reply.performClick();
            Switch sales=find(a.getWindow().getDecorView(),Switch.class,"Discount promotions");
            Switch events=find(a.getWindow().getDecorView(),Switch.class,"Event & activity ads");
            Switch pitches=find(a.getWindow().getDecorView(),Switch.class,"Real estate pitches");
            Switch offers=find(a.getWindow().getDecorView(),Switch.class,"Return-visit offers");
            Switch marketing=find(a.getWindow().getDecorView(),Switch.class,"Marketing");
            assertTrue(sales.isChecked());assertTrue(events.isChecked());
            assertTrue(pitches.isChecked());assertTrue(offers.isChecked());assertTrue(marketing.isChecked());
            events.performClick();pitches.performClick();marketing.performClick();
            assertTrue(ads.getText().toString().contains("2 of 6"));
            action(a,"Codes & bulk texts").performClick();
            assertFalse(reply.isShown());
            Switch repeated=find(a.getWindow().getDecorView(),Switch.class,"Repeated automated texts");
            Switch blank=find(a.getWindow().getDecorView(),Switch.class,"Blank texts");
            Switch bulk=find(a.getWindow().getDecorView(),Switch.class,"Bulk texts");
            assertTrue(repeated.isShown());assertTrue(repeated.isChecked());
            assertTrue(blank.isChecked());assertTrue(bulk.isChecked());bulk.performClick();
            action(a,"Orders & travel").performClick();
            Switch travel=find(a.getWindow().getDecorView(),Switch.class,"Routine travel reminders");
            assertTrue(travel.isShown());assertFalse(travel.isChecked());travel.performClick();
            action(a,"Other alerts").performClick();
            Switch financial=find(a.getWindow().getDecorView(),Switch.class,"Routine trades");
            Switch other=find(a.getWindow().getDecorView(),Switch.class,"Other short codes");
            assertTrue(financial.isShown());assertFalse(financial.isChecked());assertFalse(other.isChecked());
            financial.performClick();
            action(a,"Save filters").performClick();
            int mask=new MessageFilter(a).rules.mask;
            assertEquals(35,MessageFilter.settings(a).getInt("maskVersion",0));
            assertEquals(0,mask&FilterRules.Reason.SAVE_REPLY.bit());
            assertEquals(0,mask&FilterRules.Reason.ACTIVITY.bit());
            assertTrue((mask&FilterRules.Reason.DISCOUNT.bit())!=0);
            assertTrue((mask&FilterRules.Reason.REPEAT.bit())!=0);
            assertTrue((mask&FilterRules.Reason.TRAVEL.bit())!=0);
            assertEquals(0,mask&FilterRules.Reason.REAL_ESTATE.bit());
            assertTrue((mask&FilterRules.Reason.BLANK.bit())!=0);
            assertTrue((mask&FilterRules.Reason.RETURN_OFFER.bit())!=0);
            assertEquals(0,mask&FilterRules.Reason.PROMO.bit());
            assertEquals(0,mask&FilterRules.Reason.BULLETIN.bit());
            assertTrue((mask&FilterRules.Reason.FINANCE.bit())!=0);
            assertEquals(0,mask&FilterRules.Reason.STRICT.bit());
            assertTrue(a.isFinishing());
        }
        try(FilterLog log=new FilterLog(app,MessageFilter.MANUAL)){
            log.begin(MessageFilter.revision(app),"Phone only");
            for(int i=0;i<9;i++)log.add(new MessageFilter.Row(sms.backup.plus.mail.DataType.SMS,230+i,
                ArchiveSafetyTest.T-i*5000000L,false,false,RcsInspectorTest.SECRET,Collections.singleton("55501")),
                FilterRules.Reason.values()[i%8]);
            log.finish();
        }
        Intent intent=new Intent(app,FilterActivity.class).putExtra("review",true);
        try(ActivityController<FilterActivity> c=Robolectric.buildActivity(FilterActivity.class,intent).setup()){
            FilterActivity a=c.get();capture(a,"review");
            assertNull(find(a.getWindow().getDecorView(),TextView.class,RcsInspectorTest.SECRET));
            assertTrue(action(a,"All reasons").isEnabled());
        }
    }

    @Test public void privateNamesAndReportScreens()throws Exception{
        Intent intent=new Intent(app,ChatActivity.class).putExtra("edit",true);
        try(ActivityController<ChatActivity> controller=Robolectric.buildActivity(ChatActivity.class,intent).setup()){
            ChatActivity a=controller.get();capture(a,"names");action(a,"Save names").performClick();
            assertTrue(a.isFinishing());
        }
        Vault.prefs(app).edit().putString("account","owner@example.test").commit();
        try(ActivityController<IndexActivity> controller=Robolectric.buildActivity(IndexActivity.class).setup()){
            IndexActivity a=controller.get();
            a.loader.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(action(a,"Restore from file").isShown());
            assertFalse(find(a.getWindow().getDecorView(),Button.class,"Save encrypted file").isShown());
            capture(a,"recovery");
        }
        try(ActivityController<ChatActivity> controller=Robolectric.buildActivity(ChatActivity.class).setup()){
            ChatActivity a=controller.get();
            GapBook.Page p=new GapBook.Page();p.valid=true;
            p.years.put(2022,new int[]{22,14330,37,2});p.years.put(2023,new int[]{9,22341,183,1});
            p.years.put(2024,new int[]{31,34331,92,1});p.years.put(2025,new int[]{33,47001,107,5});
            p.years.put(2026,new int[]{212,7216,323,4});
            p.count=307;p.formats.put(ChatMeta.Format.SMS,221);p.sizes.put(ChatMeta.Chat.GROUP,17);
            a.render(p);capture(a,"years");
        }
    }

    @Test public void filtersExplainOneRuleAndRevealValidationInClosedSection()throws Exception{
        try(ActivityController<FilterActivity> c=Robolectric.buildActivity(FilterActivity.class).setup()){
            FilterActivity a=c.get();action(a,"Ads & offers").performClick();
            action(a,"About Reply YES to save").performClick();
            AlertDialog explanation=ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(explanation.isShowing());
            assertNotNull(find(explanation.getWindow().getDecorView(),TextView.class,"Skip direct promotional texts"));
            assertNull(find(explanation.getWindow().getDecorView(),TextView.class,"Routine travel reminders"));
            explanation.dismiss();action(a,"Numbers & phrases").performClick();
            EditText words=a.findViewById(0x423042);assertTrue(words.isShown());words.setText("x");
            action(a,"Numbers & phrases").performClick();assertFalse(words.isShown());
            action(a,"Save filters").performClick();assertFalse(a.isFinishing());assertTrue(words.isShown());assertNotNull(words.getError());
        }
    }
    @Test public void savedIndexOffersExportOnly()throws Exception{
        String account="saved@example.test";
        Vault.prefs(app).edit().putString("account",account).commit();
        try(Index idx=new Index(app,account)){
            idx.page("All Mail",1245,1,1,0,Collections.emptyList());
        }
        try(ActivityController<IndexActivity> c=Robolectric.buildActivity(IndexActivity.class).setup()){
            IndexActivity a=c.get();a.loader.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(action(a,"Save encrypted file").isShown());
            assertFalse(find(a.getWindow().getDecorView(),Button.class,"Restore from file").isShown());
            action(a,"What’s in the file?").performClick();
            assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        }
    }
}
