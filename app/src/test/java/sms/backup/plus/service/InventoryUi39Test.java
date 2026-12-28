// SMS Backup+ Private 3.9. Local synthetic catalog fixtures, never live Gmail. Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class InventoryUi39Test {
    final Design37Test ui=new Design37Test();
    @Before public void setup(){
        ui.init();shadowOf(ui.app).grantPermissions("android.permission.READ_SMS");
    }
    @After public void done(){ui.reset();}
    void fixture(boolean stale,boolean partial){
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            SQLiteDatabase d=c.db();d.beginTransaction();
            try{
                c.put("date",System.currentTimeMillis()-(stale?100000000L:0));
                c.put("zone",ZoneId.systemDefault().getId());c.put("active",1);c.put("phone",1);
                c.put("changed",c.changeStamp());c.put("filter",MessageFilter.revision(ui.app));
                c.put("oldestSMS",1650000000000L);c.put("newestSMS",1798312800000L);
                c.put("oldestMMS",1698361200000L);c.put("newestMMS",1798312800000L);
                if(partial){
                    c.put("draft",2);
                    d.execSQL("INSERT INTO folder VALUES(2,0,'All Mail',7,9000,400,120,500)");
                }
                for(int y=2019;y<=2026;y++)for(int m=1;m<=12;m++)for(int i=1;i<=40;i++){
                    int id=y*10000+m*100+i;
                    String status=y<2022?"only":i<=29?"exact":i<=33?"time":i<=36?"gap":i<=38?"filtered":"held";
                    boolean alex=(i%2)==0;
                    String person=alex?"Alex Rivera":"Jordan Lee",address=alex?"2025550102":"2025550117";
                    String type=i%3==0?"MMS":"SMS";
                    long ms=LocalDate.of(y,m,12).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()+i*60000L;
                    int mail=i<=33||y<2022?1:0,eligible=i<=36&&y>=2022?1:0;
                    d.execSQL("INSERT INTO source VALUES(?,1,?,?,?,?,?,?,?,?,?)",new Object[]{
                        id,"fixture"+id,mail==1?0:4,type,ms,"",address,person,i%3==0?"Group · Received":"Direct · Sent",""});
                    d.execSQL("INSERT INTO listing VALUES(1,?,NULL,?,?,?,?,?,?,?,?)",new Object[]{
                        id,type,y,m,ms,status,mail,eligible,person.toLowerCase(Locale.ROOT)+" "+address});
                }
                d.execSQL("INSERT INTO totals SELECT g,y,m,t,state,sum(mail),sum(eligible),count(*) FROM listing GROUP BY g,y,m,t,state");
                d.setTransactionSuccessful();
            }finally{d.endTransaction();}
        }
    }
    ActivityController<InventoryActivity> open(){return Robolectric.buildActivity(InventoryActivity.class).setup();}
    void settle(InventoryActivity a)throws Exception{
        a.loader.submit(()->{}).get(10,TimeUnit.SECONDS);shadowOf(Looper.getMainLooper()).idle();
    }
    void period(InventoryActivity a,String label)throws Exception{
        View cell=ui.find(a,label);assertNotNull(label,cell);
        View row=(View)cell.getParent().getParent();
        assertTrue(row.isScreenReaderFocusable());assertTrue(row.getContentDescription().toString().contains(label));
        assertTrue(row.performClick());settle(a);
    }
    @Test public void browseYearsMonthsAndRecordsWithoutServiceOrDataChanges()throws Exception{
        fixture(false,false);
        String scope=ui.p.getString("approved","");
        try(ActivityController<InventoryActivity> c=open()){
            InventoryActivity a=c.get();settle(a);
            assertNotNull(ui.find(a,"Phone coverage"));
            assertNotNull(ui.find(a,"Gmail only"));
            assertNotNull(ui.find(a,"1,740 of 2,160"));
            assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
            ui.ui.capture(a,"inventory");
            ui.click(a,"See details");assertNotNull(ui.find(a,"Time only"));
            period(a,"2026");assertNotNull(ui.find(a,"By month"));
            period(a,"December");assertNotNull(ui.find(a,"December 2026"));
            assertNotNull(ui.find(a,"Page 1  ·  30 shown"));assertNotNull(ui.find(a,"Group · Received"));
            ui.click(a,"Next page");settle(a);assertNotNull(ui.find(a,"Page 2  ·  10 shown"));
            ui.click(a,"Previous page");settle(a);assertNotNull(ui.find(a,"Next page"));
            a.onBackPressed();settle(a);assertNotNull(ui.find(a,"By month"));
            a.onBackPressed();settle(a);assertNotNull(ui.find(a,"By year"));
            assertNull(shadowOf(a).getNextStartedService());assertEquals(scope,ui.p.getString("approved",""));
            assertFalse(Engine.running.get());
        }
    }
    @Test @Config(qualifiers="w393dp-h852dp-night-xhdpi") public void formatAndNameOrNumberSearchAreLocalAndDebounced()throws Exception{
        fixture(false,false);
        try(ActivityController<InventoryActivity> c=open()){
            InventoryActivity a=c.get();settle(a);assertTrue(a.ui.dark);
            ui.click(a,"MMS");settle(a);
            EditText field=ui.ui.find(a.root,EditText.class,null);
            assertFalse(field.isSaveEnabled());
            field.setText("Nobody");field.setText("Alex");
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));settle(a);
            assertNotNull(ui.find(a,"240 of 360"));
            field.setText("+1 (202) 555-0102");
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));settle(a);
            assertNotNull(ui.find(a,"240 of 360"));
            ui.ui.capture(a,"inventory-dark");
            ui.click(a,"Other");settle(a);
            assertNotNull(ui.find(a,"No messages found."));
            ui.click(a,"Clear filters");settle(a);assertNotNull(ui.find(a,"1,740 of 2,160"));
            assertNull(shadowOf(a).getNextStartedService());
        }
    }
    @Test public void pausedBackfillProtectsBothScansAndLocalDeletion()throws Exception{
        fixture(false,false);
        ui.p.edit().putString(Backfill.TOKEN,"saved").putBoolean(Backfill.RUN,false).commit();
        try(ActivityController<InventoryActivity> c=open()){
            InventoryActivity a=c.get();settle(a);
            ui.click(a,"See details");assertNull(ui.find(a,"Refresh"));assertNull(ui.find(a,"Clear saved counts"));
            period(a,"2019");assertNotNull(ui.find(a,"Gmail only · no phone comparison"));
            assertNull(ui.find(a,"Phone coverage"));
            assertTrue(Backfill.exists(ui.p));assertEquals("saved",ui.p.getString(Backfill.TOKEN,""));
        }
    }
    @Test public void partialInventoryNeverShowsPercentagesOrSendsMessages()throws Exception{
        fixture(false,true);
        try(ActivityController<InventoryActivity> c=open()){
            InventoryActivity a=c.get();settle(a);
            assertNull(ui.find(a,"Phone coverage"));assertNotNull(ui.find(a,"Resume scan"));
            assertNotNull(ui.find(a,"Paused  ·  120 of 400 checked"));
            assertNotNull(ui.find(a,"Saved in Gmail"));assertNull(shadowOf(a).getNextStartedService());
            assertNull(ui.find(a,"Clear saved counts"));ui.click(a,"See details");
            ui.click(a,"Clear saved counts");AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();settle(a);
            try(Catalog cat=new Catalog(ui.app,EMAIL)){assertEquals(1,cat.number("active"));}
        }
    }
    @Test @Config(qualifiers="w320dp-h640dp-xhdpi") public void staleDataAndLargeTextNeverClaimCoverage()throws Exception{
        fixture(true,false);
        try(ActivityController<InventoryActivity> c=open()){
            InventoryActivity a=c.get();a.getResources().getConfiguration().fontScale=1.6f;settle(a);
            assertNotNull(ui.find(a,"Out of date"));assertNull(ui.find(a,"Phone coverage"));
            int width=a.px(276);
            a.root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            a.root.layout(0,0,width,a.root.getMeasuredHeight());
            assertTrue(((View)ui.find(a,"2026").getParent().getParent()).getHeight()>=a.px(48));
            assertTrue(ui.find(a,"Other").getMeasuredWidth()>=a.px(48));
        }
    }
    @Test public void phonePermissionIsOptionalAndNoAccountMakesNoNetworkRequest()throws Exception{
        shadowOf(ui.app).denyPermissions("android.permission.READ_SMS");
        try(ActivityController<InventoryActivity> c=open()){
            InventoryActivity a=c.get();settle(a);
            assertNotNull(ui.find(a,"Allow SMS in Settings"));assertNotNull(ui.find(a,"Check scan size"));
            assertNull(shadowOf(a).getNextStartedService());
            ui.p.edit().putString("account","another@example.test").commit();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2000));assertTrue(a.isFinishing());
        }
        ui.p.edit().remove("sealed").commit();
        try(ActivityController<InventoryActivity> c=open()){
            assertNotNull(ui.find(c.get(),"Back to Details"));assertNull(ui.find(c.get(),"Check scan size"));
        }
    }
    @Test public void jumpToAnOlderYearUsesTheExistingScanAndKeepsDetailsCollapsed()throws Exception{
        fixture(false,false);
        try(ActivityController<InventoryActivity> c=open()){
            InventoryActivity a=c.get();settle(a);
            assertNull(ui.find(a,"Time only"));assertNull(ui.find(a,"Clear saved counts"));
            ui.click(a,"Jump to year");
            AlertDialog years=ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(years);assertEquals("2019",years.getListView().getItemAtPosition(7));
            assertTrue(years.getListView().performItemClick(null,7,7));settle(a);
            assertNotNull(ui.find(a,"Conversations in 2019"));assertNotNull(ui.find(a,"By month"));
            assertNull(ui.find(a,"Refresh"));assertNull(ui.find(a,"Phone coverage"));
            assertNull(shadowOf(a).getNextStartedService());assertFalse(Engine.running.get());
            a.onBackPressed();settle(a);assertNotNull(ui.find(a,"Refresh"));
        }
    }
    @Test public void tinyGapsCannotRoundUpToFullCoverage(){
        assertEquals("—",InventoryActivity.percentage(0,0));
        assertEquals("100%",InventoryActivity.percentage(5,5));
        assertEquals(">99.9%",InventoryActivity.percentage(99999,100000));
        assertEquals("<0.1%",InventoryActivity.percentage(1,100000));
        assertEquals("80.6%",InventoryActivity.percentage(29,36));
    }
}
