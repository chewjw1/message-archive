// SMS Backup+ Private 3.17.2. Synthetic messages only. Apache-2.0.
package sms.backup.plus.service;
import android.database.DatabaseUtils;
import androidx.work.*;
import androidx.work.testing.TestWorkerBuilder;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static sms.backup.plus.service.Group3171Test.*;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
public class Group3172Test {
    final Group3171Test f=new Group3171Test();
    final Set<String> seen=new HashSet<>();
    @Before public void setup()throws Exception{f.setup();}
    @After public void close(){f.close();}
    GroupSweep fresh(){return new GroupSweep(f.h,Collections.emptySet(),"first");}
    Map<String,byte[]> fetch(List<String> ids){
        assertTrue(ids.size()<=24);
        Map<String,byte[]> results=new HashMap<>();
        for(String id:ids){assertTrue(seen.add(id));results.put(id,incoming(Integer.parseInt(id)));}
        return results;
    }
    @Test public void walkAllPagesAndResumeAfterProcessRestartWithoutUserSearch()throws Exception{
        f.seed(405);
        GroupSweep a=fresh();
        assertTrue(a.step(this::fetch,()->{}));assertEquals(24,a.moved);
        f.h.close();f.h=new History(f.c);f.h.prepare(n->fail("rebuilt"));
        GroupSweep b=fresh();assertEquals(a.before,b.before);
        while(b.step(this::fetch,()->{})){}
        assertEquals(405,seen.size());assertEquals(381,b.moved);
        assertEquals(406,f.h.read(AB,0,0,"10").total);
        assertEquals(3,f.h.list("",0,0).rows.size());
        assertFalse(fresh().step(this::fetch,()->{}));
        f.c.put("date",2);f.h.prepare(n->{});
        assertTrue(fresh().before>0);
        while(fresh().step(this::fetch,()->{})){}
        assertEquals(405,seen.size());
        assertEquals(408,f.c.read("All","",0,0,0).total.gmail);
        try(Index idx=new Index(f.f.ui.app,EMAIL)){
            assertEquals(990,idx.check("All Mail",778).uid);
            assertEquals(1,idx.unknown());assertEquals(1,idx.total("plan"));
        }
        assertEquals(212,f.f.ui.p.getLong(Backfill.SLOT,0));assertFalse(f.f.ui.p.getBoolean(Backfill.RUN,true));
    }
    @Test public void cancelAtCommitRollsBackRoutesAndCheckpoint()throws Exception{
        f.seed(25);GroupSweep a=fresh();
        try{a.step(this::fetch,()->{if(f.h.db.inTransaction())throw new Match.Stop("pause");});fail();}
        catch(Match.Stop expected){}
        assertEquals(Long.MAX_VALUE,fresh().before);
        assertEquals(0,DatabaseUtils.longForQuery(f.h.db,"SELECT count(*) FROM rosters317",null));
        assertEquals(1,f.h.read("",0,0,"14").total);
        seen.clear();while(a.step(this::fetch,()->{})){}
        assertEquals(25,a.moved);assertEquals(26,f.h.read(AB,0,0,"14").total);
    }
    @Test public void missingHeadersAreIsolatedAndRetryableOnNewOwnerEvidence()throws Exception{
        f.seed(50);GroupSweep a=fresh();
        try{a.step(ids->{throw new java.io.IOException("offline");},()->{});fail();}
        catch(java.io.IOException expected){}
        assertEquals(Long.MAX_VALUE,fresh().before);
        while(a.step(ids->{Map<String,byte[]> r=fetch(ids);r.remove("59");return r;},()->{})){}
        assertEquals(49,a.moved);assertEquals(1,f.h.read("",0,0,"59").total);
        assertFalse(fresh().step(this::fetch,()->{}));
        GroupSweep b=new GroupSweep(f.h,Collections.singleton(ME),"owner");
        seen.clear();while(b.step(this::fetch,()->{})){}
        assertEquals(Collections.singleton("59"),seen);assertEquals(1,b.moved);
    }
    @Test public void oldSnapshotCannotPublishOrAdvance()throws Exception{
        f.seed(40);GroupSweep a=fresh();
        try{a.step(ids->{f.c.put("date",40);return fetch(ids);},()->{});fail();}
        catch(IllegalStateException expected){}
        assertEquals(Long.MAX_VALUE,GroupSweep.checkpoint(f.h,a.scope));
        assertEquals(0,DatabaseUtils.longForQuery(f.h.db,"SELECT count(*) FROM rosters317",null));
    }
    GroupWorker worker(String identity){
        return TestWorkerBuilder.from(f.f.ui.app,GroupWorker.class,Runnable::run).setInputData(
            new Data.Builder().putString("scope",identity).build()).build();
    }
    @Test public void queueWinsAndStaleWorkerNeverOpensMailbox()throws Exception{
        f.seed(2);String identity=GroupWorker.session(f.f.ui.p);
        assertFalse(identity.isEmpty());
        OneTimeWorkRequest request=GroupWorker.request(identity);
        assertEquals(NetworkType.UNMETERED,request.getWorkSpec().constraints.getRequiredNetworkType());
        assertTrue(request.getWorkSpec().constraints.requiresBatteryNotLow());
        assertFalse(request.getWorkSpec().input.toString().contains(EMAIL));
        f.f.ui.p.edit().putBoolean(Backfill.RUN,true).commit();
        assertEquals(ListenableWorker.Result.retry(),worker(identity).doWork());
        assertEquals(ListenableWorker.Result.success(),worker("old").doWork());
        assertEquals(Long.MAX_VALUE,fresh().before);
        f.f.ui.p.edit().putBoolean(Backfill.RUN,false).commit();
        GroupSweep a=new GroupSweep(f.h,Collections.emptySet(),GroupWorker.owner(f.f.ui.app));
        while(a.step(this::fetch,()->{})){}
        assertEquals(ListenableWorker.Result.success(),worker(identity).doWork());
        assertFalse(GroupWorker.REPAIRING.get());
    }
    public static final class SyntheticWorker extends GroupWorker {
        int reads;boolean drop;
        public SyntheticWorker(android.content.Context c,WorkerParameters params){super(c,params);}
        @Override Map<String,byte[]> headers(LetterReader reader,List<String> ids)throws Exception{
            if(drop&&reads>0)throw new java.io.IOException("interrupted");
            Map<String,byte[]> result=new HashMap<>();
            for(String id:ids)result.put(id,incoming(Integer.parseInt(id)));
            reads+=ids.size();return result;
        }
    }
    SyntheticWorker task(){
        return TestWorkerBuilder.from(f.f.ui.app,SyntheticWorker.class,Runnable::run).setInputData(
            new Data.Builder().putString("scope",GroupWorker.session(f.f.ui.p)).build()).build();
    }
    @Test public void workerResumesWithoutOpeningBrowseAndDoesNoNetworkOnCompletion()throws Exception{
        f.seed(125);
        assertEquals(1,f.h.read(AB,0,0,"1").total);
        SyntheticWorker first=task();first.drop=true;
        assertEquals(ListenableWorker.Result.retry(),first.doWork());assertEquals(24,first.reads);
        SyntheticWorker second=task();
        assertEquals(ListenableWorker.Result.success(),second.doWork());assertEquals(101,second.reads);
        assertTrue(f.f.ui.p.contains(GroupWorker.CHANGED));
        f.h.prepare(n->fail("snapshot replaced"));
        assertEquals(126,f.h.read(AB,0,0,"1").total);
        assertEquals(3,f.h.list("",0,0).rows.size());
        SyntheticWorker done=task();
        assertEquals(ListenableWorker.Result.success(),done.doWork());assertEquals(0,done.reads);
    }
    @Test public void unreadableHeaderDoesNotBlockValidNeighbor()throws Exception{
        String good=new String(incoming(11),java.nio.charset.StandardCharsets.US_ASCII);
        String response="* SEARCH 72 73\r\nA0 OK done\r\n* 5 FETCH (UID 72 X-GM-MSGID 10 BODY[HEADER.FIELDS (FROM TO)] {3}\r\nbad)\r\n"+
            "* 6 FETCH (UID 73 X-GM-MSGID 11 BODY[HEADER.FIELDS (FROM TO)] {"+good.length()+"}\r\n"+good+")\r\nA1 OK done\r\n";
        assertEquals(Collections.singleton("11"),new HistoryWire313Test().script(response).groupHeaders(Arrays.asList("10","11")).keySet());
    }
}
