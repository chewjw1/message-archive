// SMS Backup+ Private 3.8.2. Synthetic 3.8.1 disk fixture. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import com.fsck.k9.mail.internet.MimeMessage;
import com.fsck.k9.mail.internet.MimeMessageHelper;
import com.fsck.k9.mail.internet.TextBody;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.protocol.IMAPProtocol;
import com.sun.mail.imap.protocol.UID;
import java.io.ByteArrayOutputStream;
import java.util.Collections;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.Backfill36Test.ALL;
import static sms.backup.plus.service.Backfill36Test.COUNT;
import static sms.backup.plus.service.Backfill36Test.STEP;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public final class Resume382Test {
    // The last complete 3.8.1 page ends at 96. Two later items were verified,
    // and Gmail accepted another one just before the process disappeared.
    static final int DONE=96, ACKED=98, ACCEPTED=99, TOTAL=102;
    static final String PREVIOUS="synthetic-381-token";
    static final long UNTIL=T+500*STEP;
    final Backfill36Test f=new Backfill36Test();
    SharedPreferences prefs;
    Context ctx;

    @Before public void setup(){
        f.setup();
        ctx=f.ctx;
        prefs=ctx.getSharedPreferences("private_archive",Context.MODE_PRIVATE);
        f.id=PREVIOUS;
        f.sms.count=TOTAL;
    }
    // Use the previous serialization contract, independently of new Device,
    // Index, plan-builder and queue creation paths.
    Match.Stamp stamp(int n)throws Exception {
        MimeMessage message=new MimeMessage();
        MimeMessageHelper.setBody(message,new TextBody("Meet me at home "+n));
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        message.getBody().writeTo(out);
        String body=Match.hex(Match.digest().digest(out.toByteArray()));
        long when=T+n*STEP;
        return new Match.Stamp("SMS",when,Match.sha("v3\nSMS\n"+when+"\n5035550126\n2\n"+body));
    }
    void restoreFixture(boolean active,int oldRows)throws Exception{
        try(SQLiteDatabase db=ctx.openOrCreateDatabase("archive-"+Match.sha(EMAIL)+".db",0,null)){
            db.beginTransaction();
            try{
                db.execSQL("CREATE TABLE display_name(digest TEXT PRIMARY KEY,label TEXT,first_ms INTEGER,consistent INTEGER) WITHOUT ROWID");
                db.execSQL("CREATE TABLE legacy(digest TEXT PRIMARY KEY) WITHOUT ROWID");
                db.execSQL("CREATE TABLE seen(slot INTEGER PRIMARY KEY,kind TEXT,ms INTEGER,token TEXT,state TEXT)");
                db.execSQL("CREATE TABLE checkpoint(folder TEXT PRIMARY KEY,epoch INTEGER,uid INTEGER,pos INTEGER,recognized INTEGER)");
                db.execSQL("CREATE TABLE plan(slot INTEGER PRIMARY KEY,kind TEXT,ms INTEGER,token TEXT UNIQUE)");
                db.execSQL("CREATE TABLE review(ms INTEGER,kind TEXT,reason TEXT)");
                db.execSQL("CREATE TABLE plan_meta(slot INTEGER PRIMARY KEY,digest TEXT NOT NULL)");
                db.execSQL("CREATE TABLE inspection(slot INTEGER PRIMARY KEY,checked INTEGER,outcome TEXT)");
                db.execSQL("CREATE TABLE preview_cache(slot INTEGER PRIMARY KEY,rowhash TEXT,token TEXT,legacy TEXT,meta TEXT,bytes INTEGER)");
                db.execSQL("CREATE TABLE draft(scope TEXT PRIMARY KEY,started INTEGER)");
                db.execSQL("CREATE INDEX queue_order ON plan(kind,slot)");
                db.execSQL("CREATE INDEX open_writes ON seen(state,slot) WHERE state IN ('pending','outside','missing','conflict')");
                db.setVersion(3);
                db.execSQL("INSERT INTO checkpoint VALUES(?,5,610000,?,?)",new Object[]{ALL,COUNT,COUNT});
                db.execSQL("INSERT INTO checkpoint VALUES('[Gmail]/Junk',5,80,4,0)");
                db.execSQL("INSERT INTO checkpoint VALUES('[Gmail]/Bin',5,72,3,0)");
                db.execSQL("INSERT INTO legacy VALUES('older-sentinel')");
                db.execSQL("WITH RECURSIVE r(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM r WHERE n<?) "+
                    "INSERT INTO seen SELECT (1500000000+n)*2,'SMS',(1500000000+n)*1000,'','remote' FROM r",
                    new Object[]{oldRows});
                for(int i=0;i<TOTAL;i++){
                    Match.Stamp s=stamp(i);
                    assertEquals(s.ms/1000*2,s.slot);
                    db.execSQL("INSERT INTO plan VALUES(?,'SMS',?,?)",new Object[]{s.slot,s.ms,s.key});
                    if(i<ACCEPTED){
                        db.execSQL("INSERT INTO seen VALUES(?,'SMS',?,?,?)",new Object[]{
                            s.slot,s.ms,s.key,i<ACKED?"verified":"pending"});
                        // The shared fake server fails the test on duplicate APPEND.
                        f.sent.add(s);
                    }
                }
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }
        String scope=Match.sha("private3/"+EMAIL+"/1/315532800000/"+UNTIL+"/filters35/initial");
        assertTrue(prefs.edit().clear().putString("account",EMAIL).putString("nonce","test")
            .putString("sealed","placeholder").putInt("mask",1).putLong("until",UNTIL)
            .putLong("proposed",TOTAL).putString("ready",scope)
            .putString("backfill.id",PREVIOUS).putBoolean("backfill.run",active)
            .putString("backfill.scope",scope).putString("backfill.login",Match.sha("test/placeholder"))
            .putBoolean("backfill.unmetered",true).putLong("backfill.total",TOTAL)
            .putInt("backfill.kind",0).putLong("backfill.slot",stamp(DONE-1).slot)
            .putLong("backfill.done",DONE).putLong("backfill.display",ACKED)
            .putLong("backfill.verified",ACKED).putInt("backfill.attempts",2)
            .putInt("backfill.retries",1).putInt("backfill.unsure",1).commit());
        MessageFilter.retireOldPreview(ctx);
        assertEquals(scope,Backfill.scope(ctx));
        assertTrue(Backfill.valid(prefs,scope));
    }
    IMAPProtocol mailbox(Match.Stamp... arrivals)throws Exception{
        IMAPProtocol remote=f.server();
        when(remote.examine("[Gmail]/Junk")).thenReturn(info(4));
        when(remote.examine("[Gmail]/Bin")).thenReturn(info(3));
        when(remote.fetchUID(4)).thenReturn(row(4,80,"\r\n").getItem(UID.class));
        when(remote.fetchUID(3)).thenReturn(row(3,72,"\r\n").getItem(UID.class));
        if(arrivals.length>0){
            int last=COUNT+arrivals.length;
            when(remote.examine(ALL)).thenReturn(info(last));
            Response[] responses=new Response[arrivals.length+1];
            for(int i=0;i<arrivals.length;i++){
                Match.Stamp s=arrivals[i];
                responses[i]=row(COUNT+1+i,610001+i,headers(s.kind,""+s.ms,s.key));
            }
            responses[arrivals.length]=ok();
            when(remote.fetch(eq(COUNT+1),eq(last),anyString())).thenReturn(responses);
            when(remote.fetchUID(last)).thenReturn(row(last,610000+arrivals.length,"\r\n").getItem(UID.class));
        }
        return remote;
    }
    void checkIndex(int oldRows,int newHeaders,int pending){
        try(Index idx=new Index(ctx,EMAIL)){
            assertEquals(3,idx.db().getVersion());
            assertEquals(oldRows+TOTAL,idx.total("seen"));
            assertEquals(TOTAL,idx.total("plan"));
            assertEquals(1,DatabaseUtils.queryNumEntries(idx.db(),"legacy","digest='older-sentinel'"));
            assertEquals(3,idx.total("checkpoint"));
            assertEquals(610000+newHeaders,idx.check(ALL,5).uid);
            assertEquals(COUNT+newHeaders,idx.check(ALL,5).pos);
            assertEquals(80,idx.check("[Gmail]/Junk",5).uid);
            assertEquals(72,idx.check("[Gmail]/Bin",5).uid);
            assertEquals(pending,idx.unknown());
            assertEquals(TOTAL-pending,new PlanPage.Totals(idx).verified);
        }
        assertEquals(TOTAL,f.sent.size());
        assertEquals(TOTAL-pending,prefs.getLong("backfill.result.verified",-1));
        assertEquals(pending,prefs.getLong("backfill.result.pending",-1));
        assertFalse(Backfill.exists(prefs));
        assertFalse(prefs.contains("missingCheckpoint"));
    }
    @Test public void pausedV381ResumesFromItsSavedPageAndOnlyFetchesOneNewHeader()throws Exception{
        restoreFixture(false,COUNT);
        assertFalse(f.attempt().run(email->{throw new AssertionError("Paused queue started itself");}));
        assertEquals("",Backfill.start(ctx,Backfill.scope(ctx),PREVIOUS,true));
        f.id=prefs.getString("backfill.id","");
        assertNotEquals(PREVIOUS,f.id);
        assertFalse(Backfill.pause(prefs,PREVIOUS,"stale callback"));
        assertTrue(prefs.getBoolean("backfill.unmetered",false));
        assertEquals(DONE,prefs.getLong("backfill.done",0));
        assertEquals(1,prefs.getInt("backfill.retries",0));
        IMAPProtocol after=mailbox(f.sent.get(ACKED));
        assertFalse(f.attempt().run(a->after));
        verify(after,times(1)).fetch(anyInt(),anyInt(),anyString());
        verify(after,times(TOTAL-ACCEPTED)).appenduid(eq("SMS"),any(),any(),any());
        assertEquals(Collections.singletonList(T+ACCEPTED*STEP-RecentNotices.WINDOW-1),f.sms.since);
        checkIndex(COUNT,1,0);
    }
    @Test public void interruptedV381ThenAnotherDeathBeforeAckReconcilesBothAfterRestart()throws Exception{
        restoreFixture(true,5);
        f.crashAt=ACCEPTED+1;
        IMAPProtocol first=mailbox();
        assertThrows(Backfill36Test.Death.class,()->f.attempt().run(a->first));
        assertEquals(ACCEPTED+1,f.sent.size());
        verify(first,never()).fetch(anyInt(),anyInt(),anyString());
        assertTrue(Backfill.active(prefs,PREVIOUS));
        try(Index fresh=new Index(ctx,EMAIL)){assertEquals(2,fresh.unknown());}
        IMAPProtocol second=mailbox(f.sent.get(ACKED),f.sent.get(ACCEPTED));
        assertFalse(f.attempt().run(a->second));
        verify(second,times(1)).fetch(anyInt(),anyInt(),anyString());
        verify(second,times(TOTAL-ACCEPTED-1)).appenduid(eq("SMS"),any(),any(),any());
        checkIndex(5,2,0);
    }
    @Test public void invisibleAcknowledgementRemainsReservedAcrossFreshConsent()throws Exception{
        restoreFixture(true,5);
        IMAPProtocol first=mailbox();
        assertFalse(f.attempt().run(a->first));
        verify(first,never()).fetch(anyInt(),anyInt(),anyString());
        checkIndex(5,0,1);
        f.scope=Backfill.scope(ctx);
        f.startNew();
        IMAPProtocol second=mailbox();
        assertFalse(f.attempt().run(a->second));
        verify(second,never()).appenduid(anyString(),any(),any(),any());
        checkIndex(5,0,1);
    }
    @Test public void oldQueueWillNotWriteIfAccountOrSelectionChanges()throws Exception{
        restoreFixture(false,5);
        prefs.edit().putString("sealed","other").commit();
        assertFalse(Backfill.start(ctx,Backfill.scope(ctx),PREVIOUS,true).isEmpty());
        prefs.edit().putString("sealed","placeholder").putInt("mask",3).commit();
        assertFalse(Backfill.start(ctx,Backfill.scope(ctx),PREVIOUS,true).isEmpty());
        assertTrue(Backfill.owns(prefs,PREVIOUS));
        assertFalse(Backfill.active(prefs,PREVIOUS));
        try(Index idx=new Index(ctx,EMAIL)){
            assertEquals(TOTAL,idx.total("plan"));assertEquals(1,idx.unknown());
            assertEquals(610000,idx.check(ALL,5).uid);
        }
    }
}
