// Private 3.9. Synthetic mail only. Apache-2.0.
package sms.backup.plus.service;

import android.app.Application;
import android.content.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static sms.backup.plus.service.InventoryWire.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class InventoryScan39Test {
    Application ctx;Catalog catalog;
    static final class Fake extends InventoryWire {
        int selected;
        long epoch=19;
        int full,subset,ids;
        boolean corrupt;
        Runnable after;
        final List<List<Row>> data=Arrays.asList(new ArrayList<>(),new ArrayList<>(),new ArrayList<>());
        final long[] next={1,1,1};
        Fake(){super(null);}
        void add(int f,int id){
            String h=headers("SMS",""+(T+id*1000L),Match.sha(""+id));
            data.get(f).add(new Row(0,next[f]++,""+id,h.getBytes(StandardCharsets.US_ASCII)));
        }
        Folder folder(int i){return new Folder(""+i,epoch,next[i],data.get(i).size());}
        @Override Folder[] folders(){return new Folder[]{folder(0),folder(1),folder(2)};}
        @Override Folder select(String name){selected=Integer.parseInt(name);return folder(selected);}
        Row at(int seq,boolean with){
            Row r=data.get(selected).get(seq-1);
            return new Row(seq,r.uid,r.id,with?r.headers:null);
        }
        @Override List<Row> page(int first,int last,boolean headers){
            ArrayList<Row> rows=new ArrayList<>();
            for(int i=first;i<=last;i++)rows.add(at(i,headers));
            if(headers)full+=rows.size();else ids+=rows.size();
            if(after!=null)after.run();
            return rows;
        }
        @Override List<Row> subset(List<Integer> seq){
            List<Row> batch=new ArrayList<>();
            for(int i:seq){
                Row r=at(i,true);
                batch.add(corrupt?new Row(i,r.uid,"99",r.headers):r);subset++;
            }
            return batch;
        }
    }
    Fake wire=new Fake();
    InventoryScan scan(){return new InventoryScan(catalog,()->{},msg->{});}
    @Before public void setup(){
        ctx=RuntimeEnvironment.getApplication();
        Engine.running.set(false);Engine.stop=false;
        catalog=new Catalog(ctx,EMAIL);
    }
    @After public void close(){catalog.close();Engine.running.set(false);}
    Catalog.Model read(){return catalog.read("All","",0,0,0);}
    void run()throws Exception{
        InventoryScan s=scan();s.headers(wire,wire.folders());s.publish(false);
    }
    @Test public void refreshFetchesOnlyNewHeadersAndReconcilesMovesRemovalsAndDuplicateIds()throws Exception{
        for(int i=1;i<=7;i++)wire.add(0,i);
        wire.add(1,7);wire.add(2,8);
        run();
        assertEquals(6,read().total.gmail);assertEquals(1,read().total.spam);assertEquals(1,read().total.trash);
        assertEquals(9,wire.full);assertFalse(read().phone);
        wire.data.get(0).remove(1);wire.data.get(0).remove(0);wire.data.get(1).clear();
        wire.add(2,1);wire.add(0,9);
        run();
        Catalog.Totals t=read().total;
        assertEquals(6,t.gmail);assertEquals(1,t.missing);assertEquals(0,t.spam);assertEquals(2,t.trash);
        assertEquals(9,wire.full);assertEquals(2,wire.subset);
        run();assertEquals(9,wire.full);assertEquals(2,wire.subset);assertEquals(1,read().total.missing);
        wire.epoch++;
        run();assertEquals(17,wire.full);assertEquals(6,read().total.gmail);
    }
    @Test public void interruptedPageResumesAfterLastCommitWithoutPublishingPartialResults()throws Exception{
        wire.add(0,1);run();
        for(int i=2;i<=410;i++)wire.add(0,i);
        final boolean[] stop={false};
        InventoryScan s=new InventoryScan(catalog,()->{if(stop[0])throw new Match.Stop("Paused");},msg->{});
        wire.after=()->{if(wire.ids>=410)stop[0]=true;};
        assertThrows(Match.Stop.class,()->s.headers(wire,wire.folders()));
        Catalog.Model old=read();
        assertEquals(1,old.total.gmail);assertTrue(old.partial);assertEquals(384,old.scanned);
        assertThrows(Match.Stop.class,()->s.publish(false));
        wire.after=null;int before=wire.subset;
        catalog.close();catalog=new Catalog(ctx,EMAIL);
        run();assertEquals(26,wire.subset-before);assertEquals(410,read().total.gmail);assertFalse(read().partial);
    }
    @Test public void substitutedHeaderAndExpungedPageNeverLeakIntoVisibleSnapshot()throws Exception{
        wire.add(0,10);run();wire.add(0,11);wire.corrupt=true;
        assertThrows(Match.Stop.class,this::run);
        assertEquals(1,read().total.gmail);wire.corrupt=false;run();assertEquals(2,read().total.gmail);
        InventoryScan s=scan();s.headers(wire,wire.folders());
        wire.data.get(0).remove(0);wire.add(0,12);
        assertThrows(Match.Stop.class,this::run);assertEquals(2,read().total.gmail);
        run();assertEquals(2,read().total.gmail);assertEquals(1,read().total.missing);
    }
    @Test public void inventoryDoesNotChangePreviousQueueOrCheckpointAndAccountIsIsolated()throws Exception{
        SharedPreferences p=Vault.prefs(ctx);
        p.edit().putString("account",EMAIL).putString("sealed","dummy").putString(Backfill.TOKEN,"active")
            .putBoolean(Backfill.RUN,false).putLong(Backfill.DONE,96).putLong(Backfill.SLOT,7900).commit();
        Map<String,?> snapshot=p.getAll();
        try(Index idx=new Index(ctx,EMAIL)){
            assertTrue(idx.propose(item()));assertTrue(idx.reserve(item()));
            idx.page("All",4,555,500,411,Collections.emptyList());
        }
        assertTrue(InventoryRun.blocked(ctx));assertThrows(Match.Stop.class,()->InventoryRun.estimate(ctx));
        assertThrows(Match.Stop.class,()->InventoryRun.start(ctx,true));assertFalse(Engine.running.get());
        wire.add(0,42);run();
        try(Catalog other=new Catalog(ctx,"other@example.test")){
            assertEquals(0,other.read("All","",0,0,0).total.gmail);
        }
        catalog.clear();assertEquals(0,read().total.gmail);assertEquals(snapshot,p.getAll());
        try(Index idx=new Index(ctx,EMAIL)){
            assertEquals(1,idx.unknown());assertEquals(1,idx.total("plan"));
            assertEquals(555,idx.check("All",4).uid);assertEquals(411,idx.check("All",4).recognized);
        }
    }
    @Test public void gmailAloneUsableWhenPhoneAccessUnavailable()throws Exception{
        wire.add(0,4);InventoryScan s=scan();s.headers(wire,wire.folders());
        assertFalse(s.phone(false));s.publish(false);
        assertFalse(read().phone);assertEquals(1,read().total.gmail);assertEquals(0,read().total.eligible);
        InventoryRun.validate(wire.folders());
        Folder[] capped=wire.folders();
        capped[0]=new Folder("All",1,25001,10000);
        assertThrows(Match.Stop.class,()->InventoryRun.validate(capped));
    }
    @Test public void failedPublicationLeavesPreviousDataAndCanRestartTheJoin()throws Exception{
        wire.add(0,4);run();
        wire.add(0,5);
        InventoryScan s=scan();s.headers(wire,wire.folders());
        InventoryScan.Sink sink=s.new Sink();
        sink.item("SMS",T+5000,Match.sha("5"),"2025550100","A. Person","Sent","eligible");
        sink.flush();
        catalog.db().execSQL("CREATE TRIGGER simulate_loss BEFORE INSERT ON listing BEGIN SELECT RAISE(ABORT,'storage'); END");
        assertThrows(android.database.sqlite.SQLiteException.class,()->s.publish(true));
        assertTrue(read().partial);assertEquals(1,read().total.gmail);
        catalog.db().execSQL("DROP TRIGGER simulate_loss");
        s.publish(true);assertEquals(1,read().total.exact);assertEquals(2,read().total.gmail);
    }

    @Test public void appendOnlyRefreshSkipsCheckedPrefixThenDetectsExpunge()throws Exception{
        for(int i=1;i<=400;i++)wire.add(0,i);
        run();assertEquals(400,wire.full);wire.ids=0;wire.add(0,401);
        run();assertEquals(401,read().total.gmail);assertEquals(1,wire.subset);assertTrue(wire.ids<10);
        wire.ids=0;wire.data.get(0).remove(5);wire.add(0,402);
        run();assertEquals(401,read().total.gmail);assertEquals(1,read().total.missing);
        assertTrue(wire.ids>=401);assertEquals(2,wire.subset);
        wire.ids=0;catalog.put("sweep",1);run();assertTrue(wire.ids>=401);
    }
}
