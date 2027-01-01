// SMS Backup+ Private 3.18. Synthetic provider and Gmail protocol. Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.Looper;
import androidx.work.*;
import androidx.work.ListenableWorker.Result;
import androidx.work.testing.TestWorkerBuilder;
import com.sun.mail.imap.AppendUID;
import com.sun.mail.imap.protocol.IMAPProtocol;
import com.sun.mail.iap.Response;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import sms.backup.plus.mail.DataType;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Schedule318Test {
    final Design37Test ui=new Design37Test();
    SharedPreferences p;
    @Before public void start(){ui.init();p=ui.p;}
    @After public void stop(){ui.reset();}
    @Test public void allThreeIntervalsAreConstrainedAndDelayed(){
        assertEquals("Daily",AutoSchedule.label(p));
        for(int n:new int[]{1,24,168}){
            var spec=AutoSchedule.request(n).getWorkSpec();
            assertEquals(TimeUnit.HOURS.toMillis(n),spec.intervalDuration);
            assertEquals(spec.intervalDuration,spec.initialDelay);
            assertTrue(spec.constraints.requiresBatteryNotLow());
            assertEquals(NetworkType.UNMETERED,spec.constraints.getRequiredNetworkType());
            assertTrue(spec.input.getKeyValueMap().isEmpty());
        }
        assertThrows(IllegalArgumentException.class,()->AutoSchedule.request(0));
        assertThrows(IllegalArgumentException.class,()->AutoSchedule.change(ui.app,2));
        assertFalse(p.contains("auto"));
    }
    @Test public void switchingPeriodsPreservesConsentHistoryWindowFiltersAndQueue()throws Exception{
        p.edit().putLong("auto",T).putInt("autoMask",3).putLong(ArchiveWorker.LAST_SUCCESS,T+1)
            .putInt(ArchiveWorker.NEXT,1).putLong(PhoneWindow.AUTO_END,T+5000).putString(Backfill.TOKEN,"paused")
            .putBoolean(Backfill.RUN,false).putLong(Backfill.SLOT,277).commit();
        String filter=MessageFilter.revision(ui.app);
        assertEquals("Hourly",AutoSchedule.label(p));
        for(int n:new int[]{168,24,1,168}){
            AutoSchedule.change(ui.app,n);
            assertEquals(n,AutoSchedule.hours(p));assertEquals(3,ArchiveWorker.effective(p));
            assertEquals(T,p.getLong("auto",0));assertEquals(T+1,p.getLong(ArchiveWorker.LAST_SUCCESS,0));
            assertEquals(1,p.getInt(ArchiveWorker.NEXT,0));assertEquals(T+5000,p.getLong(PhoneWindow.AUTO_END,0));
            assertEquals(filter,MessageFilter.revision(ui.app));assertEquals(277,p.getLong(Backfill.SLOT,0));
            assertEquals(Result.success(),TestWorkerBuilder.from(ui.app,ArchiveWorker.class,Runnable::run).build().doWork());
        }
        ArchiveWorker.set(ui.app,false,0);assertEquals(0,ArchiveWorker.effective(p));
        assertEquals("Weekly",AutoSchedule.label(p));
    }
    @Test public void frequencyIsNotAnOptInAndConfirmationRechecksScope()throws Exception{
        try(var control=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=control.get();ui.click(a,"Settings");ui.click(a,"Automatic backups");
            assertNotNull(ui.find(a,"Daily"));ui.click(a,"Frequency");
            AlertDialog choose=ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(3,choose.getListView().getAdapter().getCount());
            shadowOf(choose).clickOnItem(1);shadowOf(Looper.getMainLooper()).idle();
            assertNotNull(ui.find(a,"Weekly"));assertEquals(0,ArchiveWorker.effective(p));
            ui.ui.capture(a,"weekly");
            ui.click(a,"Enable automatic backups");AlertDialog confirmation=ShadowAlertDialog.getLatestAlertDialog();
            p.edit().remove("ready").commit();
            confirmation.getButton(-1).performClick();shadowOf(Looper.getMainLooper()).idle();
            assertEquals(0,ArchiveWorker.effective(p));
        }
    }
    @Test public void boundedContinuationAndUncertainOrRevokedBatchesNeverScheduleAnotherWrite(){
        p.edit().putLong("auto",T).putInt("autoMask",7).putInt(AutoSchedule.HOURS,168).commit();
        assertEquals(Result.retry(),ArchiveWorker.finish(p,T,7,0,true,false,false,true));
        assertFalse(p.contains(ArchiveWorker.LAST_SUCCESS));
        assertEquals(Result.success(),ArchiveWorker.finish(p,T,7,1,true,false,true,true));
        assertEquals("held",p.getString(ArchiveWorker.STATE,""));
        assertEquals(Result.success(),ArchiveWorker.finish(p,T-1,7,2,true,false,false,true));
        assertEquals("held",p.getString(ArchiveWorker.STATE,""));
    }
    public static final class Week extends ArchiveFlowTest.FakeProvider {
        @Override public Cursor query(Uri uri,String[] projection,String where,String[] args,String sort){
            MatrixCursor c=new MatrixCursor(new String[]{"_id","address","date","type","body","thread_id","read","status","protocol","service_center"});
            for(int i=0;i<247;i++)c.addRow(new Object[]{i+1,"+15035550126",T+60000L*i,1,"Walk by the river "+i,"17",1,0,0,"+15551234"});
            return c;
        }
    }
    @Test public void weeklyBacklogUsesThreeRealEngineBatchesAndNoDuplicateAppends()throws Exception{
        Robolectric.setupContentProvider(Week.class,"sms");
        p.edit().putInt("mask",1).putLong("auto",T-1000).putInt("autoMask",1).putInt(AutoSchedule.HOURS,168).commit();
        Device phone=new Device(ui.app,EMAIL);
        IMAPProtocol protocol=mock(IMAPProtocol.class);
        when(protocol.examine("SMS")).thenReturn(info(11));
        AtomicInteger uid=new AtomicInteger(60);
        when(protocol.appenduid(eq("SMS"),any(),any(),any())).thenAnswer(call->new AppendUID(5,uid.incrementAndGet()));
        Set<Long> stamps=new HashSet<>();
        when(protocol.command(startsWith("UID FETCH "),isNull())).thenAnswer(call->{
            Match.Stamp m=Match.parse(new FileInputStream(phone.temp),-1);
            assertTrue(stamps.add(m.ms));
            return new Response[]{row(3,uid.get(),headers(m.kind,""+m.ms,m.key)),ok()};
        });
        for(int expected:new int[]{100,100,47,0}){
            try(Index index=new Index(ui.app,EMAIL);Mailbox inbox=new Mailbox(protocol,index,m->{})){
                Engine run=new Engine(ui.app,Engine.AUTO,()->false,m->{});
                run.nextRefresh=Long.MAX_VALUE;
                run.inspect(DataType.SMS,phone,index,inbox);
                assertEquals(expected,run.written);
                Result r=ArchiveWorker.finish(p,T-1000,1,0,true,false,run.needsReview,run.reachedLimit());
                assertEquals(expected==100?Result.retry():Result.success(),r);
                assertEquals(0,index.unknown());
            }
        }
        assertEquals(247,stamps.size());
        verify(protocol,times(247)).appenduid(eq("SMS"),any(),any(),any());
    }
    @Test public void updateKeepsASingleUniquePeriodicRegistrationAndItsConsentDate()throws Exception{
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ui.app,
            new Configuration.Builder().setExecutor(Runnable::run).setTaskExecutor(Runnable::run).build());
        WorkManager w=WorkManager.getInstance(ui.app);
        ArchiveWorker.set(ui.app,true,7);
        long from=p.getLong("auto",0);assertTrue(from>0);
        UUID id=null;
        for(int cadence:new int[]{24,168,1,24}){
            AutoSchedule.change(ui.app,cadence);
            AutoSchedule.reconcile(ui.app);
            List<WorkInfo> infos=w.getWorkInfosForUniqueWork(ArchiveWorker.NAME).get(10,TimeUnit.SECONDS);
            assertEquals(1,infos.size());
            if(id==null)id=infos.get(0).getId();
            assertEquals(id,infos.get(0).getId());
            assertEquals(WorkInfo.State.ENQUEUED,infos.get(0).getState());
            assertEquals(from,p.getLong("auto",0));assertFalse(p.getBoolean(AutoSchedule.DIRTY,false));
        }
        ArchiveWorker.set(ui.app,false,0);assertEquals(0,ArchiveWorker.effective(p));
        assertEquals(WorkInfo.State.CANCELLED,w.getWorkInfoById(id).get(10,TimeUnit.SECONDS).getState());
    }
    @Test public void successfulContinuationResetsTransportFailureBudget(){
        p.edit().putLong("auto",T).putInt("autoMask",7).putInt(AutoSchedule.HOURS,168).commit();
        assertEquals(Result.retry(),ArchiveWorker.finish(p,T,7,1,false,true,false,false));
        assertEquals(2,p.getInt(ArchiveWorker.FAILURES,0));
        assertEquals(Result.retry(),ArchiveWorker.finish(p,T,7,2,true,false,false,true));
        assertEquals(0,p.getInt(ArchiveWorker.FAILURES,0));
    }
    private long at(String iso){return java.time.Instant.parse(iso).toEpochMilli();}
    @Test public void dailyUsesNextLocalStartAndClearsOverrideForOtherCadences(){
        var zone=java.time.ZoneId.of("America/New_York");
        long now=at("2026-12-31T04:30:00Z"),target=at("2026-12-31T07:00:00Z");
        assertEquals(120,AutoSchedule.minute(p));
        assertEquals(target,AutoSchedule.request(24,120,now,zone).getWorkSpec().getNextScheduleTimeOverride());
        assertEquals(at("2027-01-01T07:00:00Z"),AutoSchedule.nextNight(target,120,zone));
        assertEquals(at("2027-01-01T05:00:00Z"),AutoSchedule.nextNight(target+87*60000,0,zone));
        for(int n:new int[]{1,168})assertEquals(Long.MAX_VALUE,
            AutoSchedule.request(n,120,now,zone).getWorkSpec().getNextScheduleTimeOverride());
    }
    @Test public void springGapAndFallOverlapStayOnLocalCalendar(){
        var zone=java.time.ZoneId.of("America/New_York");
        long gap=AutoSchedule.nextNight(at("2026-03-08T04:30:00Z"),135,zone);
        assertEquals(at("2026-03-08T07:15:00Z"),gap);
        assertEquals(at("2026-03-09T06:15:00Z"),AutoSchedule.nextNight(gap,135,zone));
        long first=AutoSchedule.nextNight(at("2026-11-01T04:10:00Z"),90,zone);
        assertEquals(at("2026-11-01T05:30:00Z"),first);
        assertEquals(at("2026-11-02T06:30:00Z"),AutoSchedule.nextNight(first+60000,90,zone));
    }
    @Test public void dailyTimePickerDoesNotEnableBackupsAndRetainsChoice()throws Exception{
        try(var control=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity a=control.get();ui.click(a,"Settings");ui.click(a,"Automatic backups");
            assertNotNull(ui.find(a,"Start time"));ui.ui.capture(a,"nightly");
            ui.click(a,"Start time");
            android.app.TimePickerDialog picker=(android.app.TimePickerDialog)ShadowAlertDialog.getLatestAlertDialog();
            picker.updateTime(23,15);picker.getButton(-1).performClick();shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1395,AutoSchedule.minute(p));assertEquals(0,ArchiveWorker.effective(p));
            assertNotNull(ui.find(a,AutoSchedule.timeLabel(a,p)));
            ui.click(a,"Frequency");shadowOf(ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(1);
            shadowOf(Looper.getMainLooper()).idle();assertNull(ui.find(a,"Start time"));
            AutoSchedule.change(ui.app,24);assertEquals(1395,AutoSchedule.minute(p));
            assertThrows(IllegalArgumentException.class,()->AutoSchedule.changeTime(ui.app,1440));
        }
    }
    @Test public void existingDailyScheduleKeepsConsentAndRealignsAfterTerminalRun()throws Exception{
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ui.app,
            new Configuration.Builder().setExecutor(Runnable::run).setTaskExecutor(Runnable::run).build());
        WorkManager w=WorkManager.getInstance(ui.app);
        p.edit().putLong("auto",T).putInt("autoMask",3).putInt(AutoSchedule.HOURS,24)
            .putLong(PhoneWindow.AUTO_END,T+5000).commit();
        AutoSchedule.reconcile(ui.app);
        WorkInfo initial=w.getWorkInfosForUniqueWork(ArchiveWorker.NAME).get().get(0);
        assertEquals(AutoSchedule.nextNight(System.currentTimeMillis(),120,java.time.ZoneId.systemDefault()),
            initial.getNextScheduleTimeMillis());
        AutoSchedule.changeTime(ui.app,93);
        WorkInfo edited=w.getWorkInfoById(initial.getId()).get();
        assertEquals(AutoSchedule.nextNight(System.currentTimeMillis(),93,java.time.ZoneId.systemDefault()),
            edited.getNextScheduleTimeMillis());
        AutoSchedule.reconcile(ui.app);
        AutoSchedule.afterRun(ui.app,T-1);
        assertEquals(edited.getGeneration(),w.getWorkInfoById(initial.getId()).get().getGeneration());
        AutoSchedule.afterRun(ui.app,T);
        assertTrue(w.getWorkInfoById(initial.getId()).get().getGeneration()>edited.getGeneration());
        assertEquals(1,w.getWorkInfosForUniqueWork(ArchiveWorker.NAME).get().size());
        assertEquals(T,p.getLong("auto",0));assertEquals(3,ArchiveWorker.effective(p));
        assertEquals(T+5000,p.getLong(PhoneWindow.AUTO_END,0));
        ArchiveWorker.set(ui.app,false,0);AutoSchedule.afterRun(ui.app,T);
        assertEquals(WorkInfo.State.CANCELLED,w.getWorkInfoById(initial.getId()).get().getState());
    }
}
