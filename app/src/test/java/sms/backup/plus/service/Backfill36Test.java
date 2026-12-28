// SMS Backup+ Private 3.6. Synthetic phone and IMAP fault injection. Apache-2.0.
package sms.backup.plus.service;

import android.app.job.*;
import android.content.*;
import android.database.*;
import android.net.Uri;
import com.sun.mail.iap.*;
import com.sun.mail.imap.AppendUID;
import com.sun.mail.imap.protocol.*;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import sms.backup.plus.mail.DataType;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.Backfill.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Backfill36Test {
    static final String ALL="[Gmail]/Alle Nachrichten";
    static final int COUNT=520000;
    static final long STEP=600000L;
    static class Death extends Error {}
    public static class Messages extends ArchiveFlowTest.FakeProvider {
        int count,edited=-1,deleted=-1;
        List<Long> since=new ArrayList<>();
        @Override public Cursor query(Uri uri,String[] projection,String where,String[] args,String sort){
            long from=Long.parseLong(args[0]),until=Long.parseLong(args[args.length-1]);since.add(from);
            MatrixCursor c=new MatrixCursor(new String[]{"_id","address","date","type","body","thread_id","read","status","protocol","service_center"});
            for(int i=0;i<count;i++){
                long ms=T+i*STEP;
                if(ms<=from||ms>until||i==deleted)continue;
                c.addRow(new Object[]{i+1,"+15035550126",ms,2,(edited==i?"Changed":"Meet me at home ")+i,"17",1,0,0,"+15551234"});
            }
            return c;
        }
    }
    public static class Calls extends ArchiveFlowTest.FakeProvider {
        @Override public Cursor query(Uri uri,String[] projection,String where,String[] args,String sort){
            MatrixCursor c=new MatrixCursor(new String[]{"_id","number","duration","date","type"});
            c.addRow(new Object[]{11,"+15035550127",72,T,2});return c;
        }
    }
    Context ctx;
    SharedPreferences p;
    Messages sms;
    String scope,id;
    List<Match.Stamp> sent=new ArrayList<>();
    int crashAt=-1,missingAt=-1,pauseAt=-1,disconnectAt=-1;
    @Before public void setup(){
        ctx=RuntimeEnvironment.getApplication();
        sms=Robolectric.setupContentProvider(Messages.class,"sms");
        Engine.stop=false;Engine.running.set(false);Engine.status="";
        p=Vault.prefs(ctx);
        p.edit().clear().putString("account",EMAIL).putString("sealed","test")
            .putInt("mask",1).putLong("until",T+500*STEP).commit();
        scope=Backfill.scope(ctx);
    }
    void plan(int n)throws Exception{
        sms.count=n;
        try(Index idx=new Index(ctx,EMAIL)){
            idx.page(ALL,5,610000,COUNT,COUNT,Collections.emptyList());
            Engine preview=new Engine(ctx,Engine.PREVIEW,()->false,msg->{});
            preview.inspect(DataType.SMS,new Device(ctx,EMAIL),idx,null);
            assertEquals(n,idx.total("plan"));
        }
        sms.since.clear();
        p.edit().putLong("proposed",n).putString("ready",scope).putString("approved",scope).commit();
        startNew();
    }
    void startNew(){
        assertEquals("",Backfill.start(ctx,scope,null,true));
        id=p.getString(TOKEN,"");
        assertTrue(active(p,id));assertFalse(p.contains("approved"));
    }
    IMAPProtocol server()throws Exception{
        IMAPProtocol remote=mock(IMAPProtocol.class);
        WireTest.Session s=new WireTest.Session();
        ListInfo[] list=s.protocol(WireTest.flags()).list("","*");
        when(remote.list("","*")).thenReturn(list);
        when(remote.examine("SMS")).thenReturn(info(10002));
        when(remote.examine("Call log")).thenReturn(info(9000));
        when(remote.examine(ALL)).thenReturn(info(COUNT));
        when(remote.examine("[Gmail]/Junk")).thenReturn(info(0));
        when(remote.examine("[Gmail]/Bin")).thenReturn(info(0));
        when(remote.fetchUID(COUNT)).thenReturn(row(COUNT,610000,headers("SMS",""+T,null)).getItem(UID.class));
        when(remote.appenduid(anyString(),any(),any(),any())).thenAnswer(i->{
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            ((Literal)i.getArgument(3)).writeTo(out);
            Match.Stamp stamp=Match.parse(new ByteArrayInputStream(out.toByteArray()),-1);assertNotNull(stamp);
            for(Match.Stamp prior:sent)assertNotEquals("duplicate APPEND",prior.slot,stamp.slot);
            sent.add(stamp);int n=sent.size();
            if(n==crashAt)throw new Death();
            if(n==missingAt)return null;
            if(n==disconnectAt)throw new ConnectionException("disconnected");
            if(n==pauseAt)Backfill.stop(ctx,id,false);
            return new AppendUID(5,710000+n);
        });
        when(remote.command(startsWith("UID FETCH "),isNull())).thenAnswer(i->{
            Match.Stamp stamp=sent.get(sent.size()-1);
            return new Response[]{row(1,710000+sent.size(),headers(stamp.kind,""+stamp.ms,stamp.key)),ok()};
        });
        return remote;
    }
    Transfer attempt(){return new Transfer(ctx,id,()->false,msg->{});}
    boolean send()throws Exception{
        IMAPProtocol remote=server();
        return attempt().run(email->remote);
    }
    @Test public void threeConsecutiveLostReceiptsPauseLeavingTheRestUnsent()throws Exception{
        plan(7);disconnectAt=1;assertTrue(send());disconnectAt=2;assertTrue(send());
        disconnectAt=3;assertFalse(send());assertFalse(active(p,id));
        assertTrue(p.getString(NOTE,"").contains("several"));assertEquals(3,sent.size());
        try(Index idx=new Index(ctx,EMAIL)){assertEquals(3,idx.unknown());}
        assertEquals("",Backfill.start(ctx,scope,id,true));id=p.getString(TOKEN,"");
        assertFalse(send());assertEquals(7,sent.size());assertTrue(p.getString("last","").contains("3 awaiting confirmation"));
    }
    @Test public void mmsMediaAndCallAtSameSecondUseIndependentSlotsAfterPause()throws Exception{
        ArchiveFlowTest.FakeProvider media=Robolectric.setupContentProvider(ArchiveFlowTest.FakeProvider.class,"mms");
        media.media=new File(ctx.getCacheDir(),"sample.jpg");
        try(OutputStream o=new FileOutputStream(media.media)){o.write(new byte[]{1,2,3,4,5,6,7,8});}
        Robolectric.setupContentProvider(Calls.class,"call_log");
        p.edit().putInt("mask",6).commit();scope=Backfill.scope(ctx);
        try(Index idx=new Index(ctx,EMAIL)){
            idx.page(ALL,5,610000,COUNT,COUNT,Collections.emptyList());
            Engine preview=new Engine(ctx,Engine.PREVIEW,()->false,msg->{});
            Device phone=new Device(ctx,EMAIL);
            preview.inspect(DataType.MMS,phone,idx,null);preview.inspect(DataType.CALLLOG,phone,idx,null);
            assertEquals(2,idx.total("plan"));
        }
        p.edit().putLong("proposed",2).putString("ready",scope).commit();startNew();
        pauseAt=1;assertFalse(send());assertEquals(1,sent.size());assertEquals("MMS",sent.get(0).kind);
        assertEquals("",Backfill.start(ctx,scope,id,true));id=p.getString(TOKEN,"");
        IMAPProtocol remote=server();assertFalse(attempt().run(a->remote));
        assertEquals(2,sent.size());assertEquals("CALLLOG",sent.get(1).kind);
        verify(remote,times(1)).appenduid(eq("Call log"),any(),any(),any());
        verify(remote,never()).appenduid(eq("SMS"),any(),any(),any());
        assertTrue(p.getString("last","").contains("2 verified"));
    }
    @Test public void otherWriterAndPermissionFailuresNeverStartNewQueue()throws Exception{
        p.edit().putLong("proposed",2).putString("ready",scope).commit();
        Engine.running.set(true);
        try{assertFalse(Backfill.start(ctx,scope,null,true).isEmpty());assertFalse(exists(p));}
        finally{Engine.running.set(false);}
        plan(2);assertFalse(attempt().run(a->{throw new SecurityException("blocked");}));
        assertFalse(active(p,id));assertTrue(p.getString(NOTE,"").contains("permissions"));
        assertFalse(MessageFilter.save(ctx,MessageFilter.settings(ctx).edit().putString("rev","new")));
    }
    @Test public void persistedUidtHasOnlyOpaqueTokenAndNetworkCondition()throws Exception{
        plan(3);assertTrue(pending(ctx,id));
        JobInfo j=ctx.getSystemService(JobScheduler.class).getPendingJob(JOB);
        assertTrue(j.isUserInitiated());assertTrue(j.isPersisted());
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED,j.getNetworkType());
        assertEquals(JobInfo.BACKOFF_POLICY_LINEAR,j.getBackoffPolicy());
        assertEquals(30_000,j.getInitialBackoffMillis());
        assertEquals(1,j.getExtras().size());assertEquals(id,j.getExtras().getString(TOKEN));
        assertEquals(JobInfo.NETWORK_TYPE_ANY,job(ctx,id,false).getNetworkType());
        assertFalse(Backfill.start(ctx,scope,null,false).isEmpty());
    }
    @Test @Config(sdk=29) public void preUidtJobStillPersistsWithoutNewApiCalls(){
        JobInfo j=job(ctx,"older",true);
        assertTrue(j.isPersisted());assertEquals(JobInfo.NETWORK_TYPE_UNMETERED,j.getNetworkType());
    }
    @Test public void systemInterruptionRetriesUserStopDoesNot()throws Exception{
        plan(1);assertTrue(BackfillJob.interrupted(p,id,JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY));
        assertTrue(active(p,id));assertEquals(1,p.getInt(RETRIES,0));
        assertFalse(BackfillJob.interrupted(p,id,JobParameters.STOP_REASON_USER));
        assertFalse(active(p,id));assertTrue(exists(p));
        assertFalse(attempt().run(a->{throw new AssertionError("user stop must persist");}));
    }
    @Test public void pauseDuringAppendThenResumeSkipsFirstAndFencesOldCallbacks()throws Exception{
        plan(4);pauseAt=1;assertFalse(send());
        assertEquals(1,sent.size());assertFalse(active(p,id));assertFalse(pending(ctx,id));
        String old=id;
        assertEquals("",Backfill.start(ctx,scope,old,true));id=p.getString(TOKEN,"");
        assertNotEquals(old,id);Backfill.stop(ctx,old,true);assertTrue(active(p,id));
        assertFalse(BackfillJob.interrupted(p,old,JobParameters.STOP_REASON_USER));
        assertFalse(send());assertFalse(p.getString("last",""),exists(p));
        assertEquals(4,sent.size());assertTrue(p.getString("last","").contains("4 verified"));
        assertEquals(T+STEP-RecentNotices.WINDOW-1,sms.since.get(sms.since.size()-1).longValue());
    }
    @Test public void killedOnThirdAppendReconcilesJustOneNewHeaderAndNeverRepeats()throws Exception{
        plan(6);crashAt=3;assertThrows(Death.class,this::send);
        assertEquals(3,sent.size());assertTrue(active(p,id));
        try(Index idx=new Index(ctx,EMAIL)){assertEquals(1,idx.unknown());assertEquals(2,new PlanPage.Totals(idx).verified);}
        Match.Stamp third=sent.get(2);
        IMAPProtocol again=server();
        when(again.examine(ALL)).thenReturn(info(COUNT+1));
        when(again.fetch(eq(COUNT+1),eq(COUNT+1),anyString())).thenReturn(new Response[]{
            row(COUNT+1,610001,headers(third.kind,""+third.ms,third.key)),ok()});
        assertFalse(attempt().run(a->again));
        assertFalse(p.getString(NOTE,""),exists(p));assertEquals(6,sent.size());
        assertEquals(T+STEP*3-RecentNotices.WINDOW-1,sms.since.get(sms.since.size()-1).longValue());
        verify(again,times(1)).fetch(anyInt(),anyInt(),anyString());
        try(Index idx=new Index(ctx,EMAIL)){assertEquals(0,idx.unknown());assertEquals(6,new PlanPage.Totals(idx).verified);}
    }
    @Test public void lostAcknowledgementWithNoRemoteEvidenceIsHeldEvenAcrossNewConsent()throws Exception{
        plan(4);missingAt=2;
        assertFalse(send());assertEquals(4,sent.size());assertFalse(exists(p));
        assertTrue(p.getString("last","").contains("0 automatic retries"));
        String report=p.getString("last","");assertTrue(report,report.contains("1 awaiting confirmation"));
        assertTrue(report,report.contains("3 verified"));
        startNew();assertFalse(send());assertEquals(4,sent.size());
        try(Index idx=new Index(ctx,EMAIL)){assertEquals(1,idx.unknown());}
    }
    @Test public void networkDownRetryAndDisconnectMidAppend()throws Exception{
        plan(3);assertTrue(attempt().run(a->{throw new java.net.SocketTimeoutException();}));
        disconnectAt=1;assertTrue(send());assertEquals(1,sent.size());assertEquals(2,p.getInt(RETRIES,0));
        assertFalse(send());assertEquals(3,sent.size());
        assertTrue(p.getString("last","").contains("1 awaiting confirmation"));
    }
    @Test public void profileChangeBlocksEvenBeforeConnecting()throws Exception{
        plan(2);MessageFilter.settings(ctx).edit().putString("rev","changed").commit();
        assertFalse(attempt().run(a->{throw new AssertionError("must not connect");}));
        assertFalse(active(p,id));assertTrue(exists(p));
        assertFalse(Backfill.start(ctx,scope,id,true).isEmpty());
    }
    @Test public void changedPasswordOrDateCannotUsePriorConsent()throws Exception{
        plan(2);p.edit().putString("sealed","replaced").commit();
        assertFalse(attempt().run(a->{throw new AssertionError();}));
        assertFalse(active(p,id));assertFalse(Backfill.start(ctx,scope,id,true).isEmpty());
        p.edit().putString("sealed","test").putLong("until",T+100000).commit();
        assertFalse(Backfill.start(ctx,scope,id,true).isEmpty());
    }
    @Test public void changingOrLosingPhoneRowsAndNewUnapprovedRowsCannotExpandPlan()throws Exception{
        plan(5);sms.edited=1;sms.deleted=2;sms.count=8;
        assertFalse(send());assertFalse(p.getString(NOTE,""),exists(p));
        assertEquals(3,sent.size());assertTrue(p.getString("last","").contains("2 held"));
        assertEquals(T,sent.get(0).ms);assertEquals(T+3*STEP,sent.get(1).ms);assertEquals(T+4*STEP,sent.get(2).ms);
    }
    @Test public void cancelKeepsAccountCheckpointAndDropsConsent()throws Exception{
        plan(2);Backfill.stop(ctx,id,true);assertFalse(exists(p));assertFalse(p.contains("approved"));
        assertFalse(attempt().run(a->{throw new AssertionError();}));
        assertEquals("test",p.getString("sealed",""));
        try(Index idx=new Index(ctx,EMAIL)){assertEquals(610000,idx.check(ALL,5).uid);assertEquals(2,idx.total("plan"));}
    }
    @Test public void missingPlanAndMissingIndexBothFailClosed()throws Exception{
        plan(2);
        try(Index idx=new Index(ctx,EMAIL)){idx.db().delete("checkpoint",null,null);}
        IMAPProtocol remote=server();assertFalse(attempt().run(a->remote));
        verify(remote,never()).appenduid(anyString(),any(),any(),any());
        verify(remote,never()).fetch(anyInt(),anyInt(),anyString());
        assertTrue(p.contains("missingCheckpoint"));assertFalse(active(p,id));
        Backfill.stop(ctx,id,true);p.edit().remove("missingCheckpoint").putString("ready",scope).commit();startNew();
        try(Index idx=new Index(ctx,EMAIL)){idx.clearPlan();}
        assertFalse(attempt().run(a->{throw new AssertionError();}));assertFalse(active(p,id));
    }
    @Test public void permanentFailuresPauseAndDoNotExposeCredentials()throws Exception{
        plan(1);
        assertFalse(attempt().run(a->{throw new javax.net.ssl.SSLHandshakeException("private data");}));
        assertFalse(active(p,id));assertFalse(p.getString(NOTE,"").contains("private data"));
        assertFalse(Transfer.temporary(new Match.Stop("sign-in failed")));
        assertFalse(Transfer.temporary(new CommandFailedException("invalid")));
        assertTrue(Transfer.temporary(new CommandFailedException("[UNAVAILABLE] Try again later")));
    }
    @Test public void resumeAcrossFullPageSkipsTheSavedPrefix()throws Exception{
        plan(PlanPage.SIZE+5);pauseAt=PlanPage.SIZE+1;
        assertFalse(send());assertEquals(PlanPage.SIZE,p.getLong(DONE,0));
        assertEquals("",Backfill.start(ctx,scope,id,true));id=p.getString(TOKEN,"");
        sms.since.clear();assertFalse(send());assertEquals(PlanPage.SIZE+5,sent.size());
        assertEquals(1,sms.since.size());
        assertEquals(T+(PlanPage.SIZE+1)*STEP-RecentNotices.WINDOW-1,sms.since.get(0).longValue());
    }
    @Test public void largeV35IndexAnd203000RowQueueOpenNearEndWithNoFullReplay()throws Exception{
        int n=203000;
        try(Index idx=new Index(ctx,EMAIL)){
            idx.db().execSQL("WITH RECURSIVE r(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM r WHERE n<520000) "+
                "INSERT INTO seen SELECT n*2,'SMS',n*1000,'','remote' FROM r");
            idx.db().execSQL("WITH RECURSIVE r(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM r WHERE n<203000) "+
                "INSERT INTO plan SELECT (1700000000+n)*2,'SMS',(1700000000+n)*1000,CAST(n AS TEXT) FROM r");
            idx.page(ALL,5,610000,COUNT,COUNT,Collections.emptyList());
            assertEquals(n,new PlanPage.Totals(idx).total);
            PlanPage page=new PlanPage(idx,DataType.SMS,(1700000000L+n-8)*2);
            assertEquals(8,page.dates.size());assertEquals((1700000000L+n-7)*1000,page.first);
        }
        p.edit().putLong("proposed",n).putString("ready",scope).putString("summary","3.5 saved preview").commit();
        MessageFilter.retireOldPreview(ctx);
        assertFalse(p.contains("approved"));startNew();
        p.edit().putLong(SLOT,(1700000000L+n-8)*2).putLong(DONE,n-8).commit();
        IMAPProtocol remote=server();
        when(remote.examine(ALL)).thenReturn(info(COUNT+1));
        when(remote.fetch(eq(COUNT+1),eq(COUNT+1),anyString())).thenReturn(new Response[]{
            row(COUNT+1,610001,headers("SMS",""+(T+15000),null)),ok()});
        assertFalse(attempt().run(a->remote));
        assertFalse(p.getString(NOTE,""),exists(p));
        verify(remote,times(1)).fetch(anyInt(),anyInt(),anyString());
        assertEquals(1,sms.since.size());assertEquals((1700000000L+n-7)*1000-RecentNotices.WINDOW-1,sms.since.get(0).longValue());
        try(Index idx=new Index(ctx,EMAIL)){
            assertEquals(COUNT+1,idx.total("seen"));assertEquals(610001,idx.check(ALL,5).uid);assertEquals(3,idx.db().getVersion());
        }
    }
}
