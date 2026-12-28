// Private 3.8 · disconnected job and scheduling tests · Apache-2.0
package sms.backup.plus.service;

import android.app.job.*;
import android.content.*;
import android.net.*;
import androidx.work.ListenableWorker.Result;
import androidx.work.testing.TestWorkerBuilder;
import javax.net.SocketFactory;
import java.net.Socket;
import java.net.SocketException;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import sms.backup.plus.mail.DataType;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.Backfill.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public final class Jobs38Test {
    Context ctx;
    SharedPreferences p;
    @Before public void start(){
        ctx=RuntimeEnvironment.getApplication();
        p=Vault.prefs(ctx);
        p.edit().clear().putString("account",EMAIL).putInt("mask",7).putLong("auto",T).putInt("autoMask",7).commit();
        Engine.stop=false;Engine.running.set(false);
    }
    @After public void stopEngine(){Engine.stop=false;Engine.running.set(false);}
    @Test public void legacyMismatchNeverWidensThroughFutureSelections()throws Exception{
        p.edit().putInt("mask",3).commit();
        assertEquals(3,new Engine(ctx,Engine.AUTO,()->false,m->{}).mask);
        ArchiveWorker.narrow(ctx,7);
        p.edit().putInt("mask",7).commit();
        assertEquals(3,p.getInt("autoMask",0));
        assertEquals(3,ArchiveWorker.effective(p));
        assertTrue(ArchiveWorker.summary(p).contains("include more"));
        assertEquals(T,p.getLong("auto",0));
    }
    @Test public void noSilentGrantWhenScheduledSelectionMissing(){
        p.edit().remove("autoMask").commit();
        assertEquals(0,ArchiveWorker.effective(p));
        p.edit().putInt("autoMask",9).commit();assertEquals(0,ArchiveWorker.effective(p));
        p.edit().putInt("autoMask",7).putInt("mask",0).commit();assertEquals(0,ArchiveWorker.effective(p));
    }
    @Test public void removalStopsInFlightAutoAtNextWriteBoundary()throws Exception{
        Engine e=new Engine(ctx,Engine.AUTO,()->false,m->{});
        e.active();
        ArchiveWorker.narrow(ctx,3);
        assertThrows(Match.Stop.class,e::active);
        assertEquals(3,new Engine(ctx,Engine.AUTO,()->false,m->{}).mask);
        assertEquals(7,new Engine(ctx,Engine.PREVIEW,()->false,m->{}).mask);
        assertEquals(Result.success(),ArchiveWorker.finish(p,T,7,0,true,false,false,false));
        assertFalse(p.contains(ArchiveWorker.LAST_SUCCESS));
    }
    @Test public void removingEverythingDisablesEvenAfterRecheck(){
        ArchiveWorker.narrow(ctx,0);ArchiveWorker.narrow(ctx,7);
        assertEquals(0,ArchiveWorker.effective(p));assertEquals(0,p.getLong("auto",-1));
        assertEquals("Off",ArchiveWorker.status(p));
    }
    @Test public void interruptedQueueBlocksAutomaticWritesAndExplainsWhy(){
        p.edit().putString(TOKEN,"fake").putBoolean(RUN,false).commit();
        ArchiveWorker w=TestWorkerBuilder.from(ctx,ArchiveWorker.class,Runnable::run).build();
        assertEquals(Result.success(),w.doWork());
        assertFalse(Engine.running.get());assertFalse(p.contains(ArchiveWorker.LAST_SUCCESS));
        assertEquals("Paused",ArchiveWorker.status(p));
        assertTrue(ArchiveWorker.summary(p).contains("paused backup"));
        p.edit().putBoolean(RUN,true).commit();
        assertEquals("Waiting",ArchiveWorker.status(p));
    }
    @Test public void busyWriterStaysOwnedAndAutomaticGetsRetry(){
        Engine.running.set(true);
        ArchiveWorker w=TestWorkerBuilder.from(ctx,ArchiveWorker.class,Runnable::run).build();
        assertEquals(Result.retry(),w.doWork());assertTrue(Engine.running.get());
        assertEquals("Waiting",ArchiveWorker.status(p));
    }
    @Test public void retriesAreBoundedAndNeverOverrideUncertainty(){
        for(int i=0;i<3;i++)assertEquals(Result.retry(),ArchiveWorker.finish(p,T,7,i,false,true,false,false));
        assertEquals("Retry queued",ArchiveWorker.status(p));
        assertEquals(Result.failure(),ArchiveWorker.finish(p,T,7,3,false,true,false,false));
        assertEquals(Result.failure(),ArchiveWorker.finish(p,T,7,0,false,true,true,false));
        assertEquals(Result.failure(),ArchiveWorker.finish(p,T,7,0,false,false,false,false));
        assertEquals("Needs review",ArchiveWorker.status(p));assertFalse(p.contains(ArchiveWorker.LAST_SUCCESS));
        assertEquals(Result.success(),ArchiveWorker.finish(p,T,7,0,true,false,true,false));
        assertEquals("Needs review",ArchiveWorker.status(p));assertFalse(p.contains(ArchiveWorker.LAST_SUCCESS));
        assertEquals(Result.success(),ArchiveWorker.finish(p,T,7,0,true,false,false,false));
        assertTrue(p.getLong(ArchiveWorker.LAST_SUCCESS,0)>0);assertEquals("On",ArchiveWorker.status(p));
    }
    @Test public void cappedSourcesRotateWithoutMovingOptIn(){
        assertEquals(DataType.SMS,ArchiveWorker.order(p)[0]);
        for(DataType type:new DataType[]{DataType.MMS,DataType.CALLLOG,DataType.SMS}){
            ArchiveWorker.finish(p,T,7,0,true,false,false,true);
            assertEquals(type,ArchiveWorker.order(p)[0]);
            assertFalse(p.contains(ArchiveWorker.LAST_SUCCESS));assertEquals(T,p.getLong("auto",0));
        }
    }
    @Test @Config(sdk=29) public void normalOldAndroidJobBoundaryDoesNotCountAsFailure(){
        String id="synthetic";
        p.edit().putString(TOKEN,id).putBoolean(RUN,true).putLong(DONE,96).putLong(SLOT,42).commit();
        assertTrue(continueLater(p,id));
        assertTrue(scheduleNext(ctx,id,JOB));assertFalse(scheduleNext(ctx,id,JOB));
        JobInfo job=ctx.getSystemService(JobScheduler.class).getPendingJob(CONTINUATION);
        assertTrue(job.isPersisted());assertEquals(JobInfo.NETWORK_TYPE_UNMETERED,job.getNetworkType());
        assertEquals(1,job.getExtras().size());assertTrue(pending(ctx,id));assertEquals(0,p.getInt(RETRIES,0));
        assertEquals(96,p.getLong(DONE,0));assertEquals(42,p.getLong(SLOT,0));
        Backfill.stop(ctx,id,false);assertFalse(pending(ctx,id));assertFalse(continueLater(p,id));
    }
    @Test public void typedEndCountsAreCommittedTogetherWithLatestReport(){
        p.edit().putString(TOKEN,"example").putBoolean(RUN,true).commit();
        try(Index idx=new Index(ctx,EMAIL)){
            assertTrue(idx.propose(item()));assertTrue(idx.reserve(item()));
            assertTrue(Backfill.complete(p,"test",new PlanPage.Totals(idx),"scope"));
        }
        assertFalse(exists(p));assertFalse(p.contains(PhoneWindow.FINISHED));
        assertEquals(1,p.getLong("backfill.result.pending",0));assertEquals(0,p.getLong("backfill.result.held",-1));
        assertEquals(p.getString("last",""),p.getString("backfill.result.report","missing"));
        assertTrue(p.getLong("backfill.result.when",0)>0);
    }
    @Test public void boundNetworkAndCancelSafelyCloseTheSession()throws Exception{
        Network network=mock(Network.class);SocketFactory factory=mock(SocketFactory.class);Socket raw=mock(Socket.class);
        ConnectivityManager cm=ctx.getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps=ShadowNetworkCapabilities.newInstance();
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(cm).setNetworkCapabilities(network,caps);
        when(network.getSocketFactory()).thenReturn(factory);when(factory.createSocket()).thenReturn(raw);
        JobSockets sockets=new JobSockets();
        assertThrows(SocketException.class,()->sockets.forJob(ctx,network,true));
        verifyNoInteractions(factory);
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        assertSame(raw,sockets.forJob(ctx,network,true).createSocket());
        verify(factory).createSocket();
        sockets.cancel();verify(raw,timeout(2000)).close();
        assertThrows(SocketException.class,sockets::createSocket);
    }
    @Test public void stoppingBeforeLoginNeverOpensAnySocket()throws Exception{
        JobSockets sockets=new JobSockets();sockets.cancel();
        assertThrows(SocketException.class,sockets::createSocket);
        assertThrows(SocketException.class,()->sockets.createSocket("invalid.example",993));
    }
}
