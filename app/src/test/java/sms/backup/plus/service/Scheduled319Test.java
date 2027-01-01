// SMS Backup+ Private 3.19. Real engine and journals, scripted Gmail sessions.
package sms.backup.plus.service;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Scheduled319Test {
    private final Pipeline382Test pipe=new Pipeline382Test();
    private final Backfill36Test f=pipe.f;
    @Before public void init()throws Exception{
        pipe.setup();
        f.p.edit().putLong("auto",T-1000).putInt("autoMask",1).putInt(AutoSchedule.HOURS,168).commit();
        f.sms.count=131;
    }
    @After public void clean(){pipe.cleanup();}
    Engine engine(){Engine e=new Engine(f.ctx,Engine.AUTO,()->false,m->{});e.nextRefresh=Long.MAX_VALUE;return e;}
    void run(Engine e)throws Exception{
        pipe.opened.set(1);
        try(Index index=new Index(f.ctx,EMAIL);Mailbox primary=new Mailbox(pipe.sessions.get(0),index,m->{})){
            primary.beforeWrite=e::active;
            e.inspectTypes(new Device(f.ctx,EMAIL),index,primary,email->{
                assertEquals(EMAIL,email);return pipe.sessions.get(pipe.opened.getAndIncrement());
            });
        }
    }
    @Test public void automaticPoolOverlapsThenConfirmsInGroupsAndRespectsOneHundred()throws Exception{
        pipe.overlap=new CountDownLatch(2);
        Engine e=engine();run(e);
        assertEquals(100,e.written);assertEquals(100,e.autoSubmitted);assertTrue(e.reachedLimit());
        assertEquals(100,pipe.appends.get());assertTrue(pipe.peak.get()>=2);assertTrue(pipe.largest.get()>1);
        assertTrue(pipe.opened.get()>=3&&pipe.opened.get()<=4);
        Engine next=engine();run(next);assertEquals(31,next.written);assertFalse(next.reachedLimit());
        run(engine());assertEquals(131,pipe.slots.size());assertEquals(131,pipe.appends.get());
        try(Index i=new Index(f.ctx,EMAIL)){assertEquals(0,i.unknown());}
    }
    @Test public void automaticLostAckIsHeldAcrossRestart()throws Exception{
        f.sms.count=21;pipe.lose.set(true);Engine e=engine();
        assertThrows(Match.Stop.class,()->run(e));
        assertTrue(e.needsReview&&e.flight);
        try(Index i=new Index(f.ctx,EMAIL)){assertTrue(i.unknown()>0);}
        Engine again=engine();run(again);
        assertEquals(21,pipe.appends.get());assertEquals(21,pipe.slots.size());
        assertTrue(again.needsReview);
    }
    @Test public void cooldownAndConsentStopAreHonored()throws Exception{
        f.sms.count=8;UploadPool.slow(f.p,EMAIL);run(engine());
        assertEquals(1,pipe.opened.get());assertEquals(8,pipe.appends.get());
        f.sms.count=10;Engine e=engine();f.p.edit().putString("nonce","changed").commit();
        assertThrows(Match.Stop.class,()->run(e));assertEquals(8,pipe.appends.get());
        Engine stopped=engine();f.p.edit().putInt("autoMask",0).commit();
        assertThrows(Match.Stop.class,()->run(stopped));assertEquals(8,pipe.appends.get());
    }
    @Test public void dailyBacklogDrainsInThousandItemBatchesWithoutDuplicateUploads()throws Exception{
        f.p.edit().putInt(AutoSchedule.HOURS,24).commit();f.sms.count=1007;
        for(int count:new int[]{1000,7,0}){
            Engine e=engine();run(e);
            assertEquals(count,e.written);assertEquals(count,e.autoSubmitted);
            assertEquals(count==1000,e.reachedLimit());assertFalse(e.needsReview);
            var result=ArchiveWorker.finish(f.p,e.from,e.mask,0,true,false,e.needsReview,e.reachedLimit());
            assertEquals(count==1000?androidx.work.ListenableWorker.Result.retry():
                androidx.work.ListenableWorker.Result.success(),result);
            assertEquals(count!=1000,f.p.contains(ArchiveWorker.LAST_SUCCESS));
        }
        assertEquals(1007,pipe.appends.get());assertEquals(1007,pipe.slots.size());
        try(Index i=new Index(f.ctx,EMAIL)){assertEquals(0,i.unknown());}
    }
    @Test public void slowDailyWorkerVerifiesOutstandingWritesThenResumes()throws Exception{
        f.p.edit().putInt(AutoSchedule.HOURS,24).commit();
        Engine first=engine();first.autoDeadline=0;run(first);
        assertTrue(first.reachedLimit());assertEquals(1,first.written);assertFalse(first.needsReview);
        Engine next=engine();run(next);assertEquals(130,next.written);assertFalse(next.reachedLimit());
        assertEquals(131,pipe.appends.get());assertEquals(131,pipe.slots.size());
    }
}
