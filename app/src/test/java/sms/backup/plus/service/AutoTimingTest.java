// Synthetic WorkManager snapshots. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import androidx.lifecycle.MutableLiveData;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.WorkInfo;
import androidx.work.WorkInfo.State;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
@LooperMode(LooperMode.Mode.PAUSED)
public class AutoTimingTest {
    private static final long START=1700000000000L;
    private SharedPreferences prefs;
    private final AutoTiming timing=new AutoTiming();

    @Before public void setup(){
        prefs=RuntimeEnvironment.getApplication().getSharedPreferences("timing-test",Context.MODE_PRIVATE);
        prefs.edit().clear().putLong("auto",START).putInt("autoMask",1).putInt("mask",1)
            .putInt(AutoSchedule.HOURS,24).putString("sealed","test").commit();
        ArchiveWorker.inProgress=false;
    }
    @After public void reset(){
        timing.stop();
        ArchiveWorker.inProgress=false;
        prefs.edit().clear().commit();
    }
    private WorkInfo work(State state,int hours,int attempt,long next){
        long interval=TimeUnit.HOURS.toMillis(hours);
        return new WorkInfo(UUID.randomUUID(),state,Collections.emptySet(),Data.EMPTY,Data.EMPTY,
            attempt,0,Constraints.NONE,0,hours==0?null:new WorkInfo.PeriodicityInfo(interval,interval),next);
    }
    @Test public void timingUsesEarliestEligibleTimeAndBackoff(){
        long when=START+5000;
        WorkInfo queued=work(State.ENQUEUED,24,0,when);
        prefs.edit().putLong(ArchiveWorker.LAST_SUCCESS,START-100000).commit();
        assertEquals("From "+AutoTiming.stamp(when),AutoTiming.next(prefs,queued,true,START));
        assertEquals("Retry from "+AutoTiming.stamp(when),
            AutoTiming.next(prefs,work(State.ENQUEUED,24,2,when),true,START));
        assertEquals("Due since "+AutoTiming.stamp(when)+" · waiting for Android",
            AutoTiming.next(prefs,queued,true,when));
        assertEquals("Time unavailable",AutoTiming.next(prefs,work(State.ENQUEUED,24,0,Long.MAX_VALUE),true,START));
        assertEquals("No active schedule",AutoTiming.next(prefs,null,true,START));
    }
    @Test public void reschedulingAndPausedWorkNeverShowAnOldTime(){
        WorkInfo queued=work(State.ENQUEUED,24,0,START+10);
        assertEquals("Checking schedule…",AutoTiming.next(prefs,queued,false,START));
        prefs.edit().putBoolean(AutoSchedule.DIRTY,true).commit();
        assertEquals("Checking schedule…",AutoTiming.next(prefs,queued,true,START));
        prefs.edit().remove(AutoSchedule.DIRTY).putInt(AutoSchedule.HOURS,1).commit();
        assertEquals("Updating schedule…",AutoTiming.next(prefs,queued,true,START));
        prefs.edit().putString(Backfill.TOKEN,"queue").commit();
        assertEquals("Resume your paused backup first",AutoTiming.next(prefs,queued,true,START));
        prefs.edit().putBoolean(Backfill.RUN,true).commit();
        assertEquals("Waiting for this backup to finish",AutoTiming.next(prefs,queued,true,START));
        prefs.edit().putLong("auto",0).commit();
        assertEquals("Off",AutoTiming.next(prefs,queued,true,START));
        assertEquals("Off",AutoTiming.last(prefs));
    }
    @Test public void foregroundObserverFollowsOnlyActivePeriodicWorkAndStopsCleanly(){
        MutableLiveData<List<WorkInfo>> live=new MutableLiveData<>();
        AtomicInteger updates=new AtomicInteger();
        timing.observe(live,updates::incrementAndGet);
        long future=System.currentTimeMillis()+60000;
        WorkInfo queued=work(State.ENQUEUED,24,0,future);
        live.setValue(Arrays.asList(queued,work(State.CANCELLED,24,0,0),work(State.RUNNING,0,0,0)));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("From "+AutoTiming.stamp(future),timing.next(prefs));
        assertEquals(1,updates.get());
        live.setValue(Arrays.asList(work(State.RUNNING,24,1,0),queued));
        assertEquals("Running now",timing.next(prefs));
        timing.stop();
        assertFalse(live.hasObservers());
        shadowOf(Looper.getMainLooper()).idleFor(2,TimeUnit.MINUTES);
        assertEquals(1,updates.get());
        assertEquals("Checking schedule…",timing.next(prefs));
    }
    @Test public void lastRunRetainsPreviousResultUntilCurrentAttemptEnds(){
        assertEquals("No runs yet",AutoTiming.last(prefs));
        AutoRuns.begin(prefs,START,START+1).end(START+2,8,AutoRuns.Outcome.OK);
        ArchiveWorker.inProgress=true;
        AutoRuns.begin(prefs,START,START+3);
        assertEquals("Complete · 8 confirmed\n"+AutoTiming.stamp(START+1),AutoTiming.last(prefs));
        ArchiveWorker.inProgress=false;
        assertEquals("Interrupted\n"+AutoTiming.stamp(START+3),AutoTiming.last(prefs));
        prefs.edit().putLong("auto",START+4).commit();
        assertEquals("No runs yet",AutoTiming.last(prefs));
    }
    @Test public void automaticHeadingsExplainFailuresAndDeferrals(){
        prefs.edit().putString(ArchiveWorker.STATE,"held").commit();
        assertEquals("Items skipped",ArchiveWorker.heading(prefs));
        assertTrue(ArchiveWorker.summary(prefs).contains("look again"));
        prefs.edit().putString(ArchiveWorker.STATE,"error").commit();
        assertEquals("Check failed",ArchiveWorker.heading(prefs));
        assertFalse(ArchiveWorker.summary(prefs).contains("retry automatically"));
        prefs.edit().putString(ArchiveWorker.STATE,"retry").commit();
        assertEquals("Retry queued",ArchiveWorker.heading(prefs));
    }
    @Test public void failedUploadsAreSeparateFromItemsNeedingReview(){
        AutoRuns.begin(prefs,START,START).end(START+1,0,AutoRuns.Outcome.CHECK);
        AutoRuns.begin(prefs,START,START+2).end(START+3,4,AutoRuns.Outcome.FAIL);
        String clean=prefs.getString(AutoRuns.KEY,"");
        prefs.edit().putString(AutoRuns.KEY,"secret\n1,0,3,START\n2,1,9,OK\n3,4,-1,OK\n"+clean).commit();
        assertEquals("Failed · 4 confirmed\n"+AutoTiming.stamp(START+2),AutoTiming.last(prefs));
        String recent=AutoRuns.recent(prefs,START+100);
        assertTrue(recent.contains("0 of 2 completed  ·  4 uploads confirmed"));
        assertTrue(recent.contains("1 failed"));
        assertTrue(recent.contains("1 need review"));
        assertFalse(AutoRuns.display(prefs).contains("secret"));
    }
}
