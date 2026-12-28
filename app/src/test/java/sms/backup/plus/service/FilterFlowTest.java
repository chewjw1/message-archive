package sms.backup.plus.service;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.widget.*;
import com.sun.mail.imap.protocol.IMAPProtocol;
import com.sun.mail.imap.protocol.UID;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import sms.backup.plus.mail.DataType;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
public class FilterFlowTest {
    Context ctx;
    ArchiveFlowTest.FakeProvider sms;
    @Before public void setUp(){
        ctx=RuntimeEnvironment.getApplication();
        Vault.prefs(ctx).edit().clear().putString("account",EMAIL).putInt("mask",1).putLong("until",T+3000).commit();
        MessageFilter.settings(ctx).edit().clear().commit();
        sms=Robolectric.setupContentProvider(ArchiveFlowTest.FakeProvider.class,"sms");
        Robolectric.setupContentProvider(ArchiveFlowTest.FakeProvider.class,"mms");
        sms.body="Your verification code is 017381";
    }
    @Test public void phoneOnlyNoLoginBodyOrGmailRequired(){
        Vault.prefs(ctx).edit().remove("account").commit();
        assertTrue(new Engine(ctx,Engine.FILTER,()->false,s->{}).run());
        String report=Vault.prefs(ctx).getString("last","");
        assertTrue(report,report.contains("One-time sign-in codes  ·  1"));
        assertFalse(report.contains("017381"));assertFalse(report.contains("503555"));
        assertFalse(Vault.prefs(ctx).contains("approved"));
        try(FilterLog log=new FilterLog(ctx,MessageFilter.MANUAL)){
            assertEquals(1,log.totals().size());
            FilterLog.Entry entry=log.list(0,null).get(0);
            assertEquals(sms.body,MessageFilter.reopen(ctx,entry).body);
            assertFalse(entry.fingerprint.contains("Your verification code"));
            sms.body="message replaced on phone";
            assertNull(MessageFilter.reopen(ctx,entry));
        }
    }
    @Test public void automaticPreviewPilotAndWriteAllCheckFilters()throws Exception{
        for(String mode:new String[]{Engine.PREVIEW,Engine.PILOT,Engine.APPLY,Engine.AUTO}){
            Vault.prefs(ctx).edit().putLong("auto",T-20000).putInt("autoMask",1).commit();
            IMAPProtocol p=mock(IMAPProtocol.class);
            try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(p,idx,msg->{})){
                idx.page("All",13,1000,1000,1,Collections.singletonList(item()));
                Engine engine=new Engine(ctx,mode,()->false,s->{});
                engine.inspect(DataType.SMS,new Device(ctx,EMAIL),idx,box);
                assertEquals(mode,Integer.valueOf(1),engine.filter.counts.get(FilterRules.Reason.LOGIN));
                assertEquals(0,idx.total("plan"));assertEquals(0,engine.written);
                assertEquals(0,idx.unknown());verifyNoInteractions(p);
            }
        }
    }
    @Test public void perMessageExceptionRequiresNewPreviewAndIsContentBound()throws Exception{
        assertTrue(new Engine(ctx,Engine.FILTER,()->false,s->{}).run());
        Engine previous=new Engine(ctx,Engine.PREVIEW,()->false,s->{});
        Vault.prefs(ctx).edit().putString("approved",previous.scope).putString("ready",previous.scope).commit();
        try(FilterLog log=new FilterLog(ctx,MessageFilter.MANUAL)){
            String token=log.list(0,null).get(0).fingerprint;
            assertTrue(MessageFilter.save(ctx,MessageFilter.settings(ctx).edit().putStringSet("exceptions",Collections.singleton(token))));
        }
        assertThrows(Match.Stop.class,previous::active);
        assertFalse(Vault.prefs(ctx).contains("approved"));
        assertFalse(Vault.prefs(ctx).contains("ready"));
        Engine revised=new Engine(ctx,Engine.FILTER,()->false,s->{});
        assertTrue(revised.run());assertTrue(revised.filter.counts.isEmpty());
        sms.body="Your verification code is 312901";
        Engine changed=new Engine(ctx,Engine.FILTER,()->false,s->{});
        assertTrue(changed.run());assertEquals(1,changed.filter.counts.size());
    }
    @Test public void mmsCaptionsAndMediaPassThroughSameRules()throws Exception{
        Device d=new Device(ctx,EMAIL);
        try(Cursor c=d.rows(DataType.MMS,Match.FIRST,T)){
            assertTrue(c.moveToFirst());
            MessageFilter.Row m=MessageFilter.read(d.resolver,c,DataType.MMS,T);
            assertTrue(m.media);assertEquals("Example caption",m.body);
            assertNull(new MessageFilter(ctx).classify(d.resolver,m));
            MessageFilter.save(ctx,MessageFilter.settings(ctx).edit().putString("phrases","example caption"));
            assertEquals(FilterRules.Reason.WORD,new MessageFilter(ctx).classify(d.resolver,m));
            MessageFilter.save(ctx,MessageFilter.settings(ctx).edit().putString("trusted","5035550126"));
            assertNull(new MessageFilter(ctx).classify(d.resolver,m));
        }
    }
    @Test public void reviewCoversAllPagesAndDoesNotTouchIndex(){
        try(FilterLog log=new FilterLog(ctx,MessageFilter.MANUAL)){
            log.begin("initial","Phone");
            for(int i=0;i<221;i++){
                log.add(new MessageFilter.Row(DataType.SMS,i,T+i,false,false,"private",Collections.singleton("12345")),
                    i%2==0?FilterRules.Reason.PROMO:FilterRules.Reason.DELIVERY);
            }
            log.finish();assertEquals(25,log.list(0,null).size());
            assertEquals(21,log.list(8,null).size());
            assertEquals(11,log.list(4,FilterRules.Reason.PROMO).size());
            assertFalse(log.state("initial").contains("Incomplete"));
        }
    }
    @Test public void upgradeKeepsPriorPreferencesWithoutOverridingOptOuts(){
        int oldMask=63&~FilterRules.Reason.PICKUP.bit();
        SharedPreferences p=MessageFilter.settings(ctx);
        p.edit().putInt("mask",oldMask).putString("rev","custom")
            .putString("trusted","55555").putString("blocked","33333")
            .putString("phrases","ticket sale").putStringSet("exceptions",Collections.singleton("kept")).commit();
        MessageFilter upgraded=new MessageFilter(ctx);
        assertEquals(oldMask|FilterRules.Reason.BULLETIN.bit()|FilterRules.NEW_33|(FilterRules.DEFAULT&FilterRules.NEW_34)|FilterRules.Reason.SAVE_REPLY.bit(),upgraded.rules.mask);
        assertEquals(Collections.singleton("55555"),upgraded.rules.trusted);
        assertEquals(Collections.singleton("33333"),upgraded.rules.blocked);
        assertEquals(Collections.singleton("ticket sale"),upgraded.rules.phrases);
        assertTrue(upgraded.except.contains("kept"));
        assertNotEquals("custom",upgraded.revision);
        p.edit().putInt("mask",oldMask&~FilterRules.Reason.PROMO.bit()).commit();
        assertEquals((oldMask&~FilterRules.Reason.PROMO.bit())|FilterRules.Reason.BLANK.bit()|FilterRules.Reason.REPEAT.bit(),MessageFilter.mask(p));
        p.edit().putInt("mask",0).commit();
        assertEquals(0,new MessageFilter(ctx).rules.mask);
        p.edit().putInt("mask",63).putInt("maskVersion",32).commit();
        assertEquals(63|FilterRules.NEW_33|(FilterRules.DEFAULT&FilterRules.NEW_34)|FilterRules.Reason.SAVE_REPLY.bit(),new MessageFilter(ctx).rules.mask);
    }
    @Test public void previousApprovalCannotAuthorizeUploadEvenBeforeFirstLaunch(){
        SharedPreferences v=Vault.prefs(ctx);
        String old=Match.sha("private3/"+EMAIL+"/1/"+Match.FIRST+"/"+(T+3000)+"/initial");
        v.edit().putString("approved",old).putString("ready",old).commit();
        Engine e=new Engine(ctx,Engine.PILOT,()->false,s->{});
        assertNotEquals(old,e.scope);assertFalse(e.run());assertEquals(0,e.written);
        assertTrue(v.getString("last","").contains("Source selection changed"));
    }
    @Test public void samePackageV31PreviewKeepsIndexAndFetchesOnlyNewMail()throws Exception{
        final int count=520000;
        SharedPreferences v=Vault.prefs(ctx);
        String scope=Match.sha("private3/"+EMAIL+"/1/"+Match.FIRST+"/"+(T+3000)+"/initial");
        v.edit().putString("sealed","synthetic").putLong("auto",T-1000000)
            .putString("ready",scope).putString("approved",scope).putString("summary","v3.1").putLong("proposed",123).commit();
        MockData.seed(ctx,count);
        MessageFilter.retireOldPreview(ctx);
        for(String key:new String[]{"ready","approved","summary","proposed"})assertFalse(key,v.contains(key));
        assertEquals("synthetic",v.getString("sealed",""));
        assertEquals(EMAIL,v.getString("account",""));assertEquals(T-1000000,v.getLong("auto",0));
        IMAPProtocol p=mock(IMAPProtocol.class);
        when(p.fetchUID(count)).thenReturn(row(count,610000,headers("SMS",""+T,null)).getItem(UID.class));
        com.sun.mail.iap.Response done=ok();
        when(p.fetch(eq(count+1),eq(count+1),anyString())).thenReturn(new com.sun.mail.iap.Response[]{
            row(count+1,610001,headers("SMS",""+(T+10000),null)),done});
        try(Index idx=new Index(ctx,EMAIL);Mailbox b=new Mailbox(p,idx,x->{})){
            assertEquals(3,idx.db().getVersion());assertEquals(count,idx.total("seen"));
            assertEquals(1,idx.unknown());assertEquals(1,idx.total("legacy"));
            assertEquals("Sample",idx.lookupName("digest"));
            assertEquals("matched",idx.existing("SMS",T));
            assertEquals(count+1,b.folder("All","All Mail",info(count+1)));
            verify(p).fetchUID(count);verify(p).fetch(eq(count+1),eq(count+1),anyString());
            verify(p).handleResult(done);verifyNoMoreInteractions(p);
            assertEquals(count+1,idx.total("seen"));assertEquals(610001,idx.check("All",5).uid);
            assertEquals(1,idx.unknown());assertEquals("matched",idx.existing("SMS",T+10000));
            idx.clearPlan();
            sms.body="Text STOP to opt out of service updates.";
            Engine preview=new Engine(ctx,Engine.PREVIEW,()->false,s->{});
            preview.inspect(DataType.SMS,new Device(ctx,EMAIL),idx,b);
            assertEquals(Integer.valueOf(1),preview.filter.counts.get(FilterRules.Reason.BULLETIN));
            assertEquals(0,idx.total("plan"));assertEquals(0,preview.written);
            assertEquals(1,idx.unknown());verifyNoMoreInteractions(p);
            v.edit().putString("ready",preview.scope).putString("approved",preview.scope).putLong("until",preview.until).commit();
            MessageFilter.retireOldPreview(ctx);
            assertEquals(preview.scope,v.getString("approved",""));
        }
    }
    private static class MockData{
        static void seed(Context ctx,int count){
            String name="archive-"+Match.sha(EMAIL)+".db";ctx.deleteDatabase(name);
            try(Index idx=new Index(ctx,EMAIL)){
                SQLiteDatabase db=idx.db();
                db.execSQL("WITH RECURSIVE records(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM records WHERE n<"+(count-2)+") "+
                    "INSERT INTO seen SELECT n*2,'SMS',n*1000,'','remote' FROM records");
                idx.page("All",5,610000,count,count,Collections.singletonList(item()));
                assertTrue(idx.reserve(new Match.Stamp("SMS",T+90000,Match.sha("pending"))));
                db.execSQL("INSERT INTO legacy VALUES('fingerprint')");
                db.execSQL("INSERT INTO display_name VALUES('digest','Sample',1,1)");
            }
        }
    }
    @Test public void newRulesProtectAutomaticPilotAndManualPaths()throws Exception{
        sms.body="Text STOP to opt out of service updates.";
        for(String mode:new String[]{Engine.PREVIEW,Engine.PILOT,Engine.APPLY,Engine.AUTO}){
            Vault.prefs(ctx).edit().putLong("auto",T-20000).putInt("autoMask",1).commit();
            IMAPProtocol p=mock(IMAPProtocol.class);
            try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(p,idx,msg->{})){
                idx.page("All",13,1000,1000,1,Collections.singletonList(item()));
                Engine engine=new Engine(ctx,mode,()->false,s->{});
                engine.inspect(DataType.SMS,new Device(ctx,EMAIL),idx,box);
                assertEquals(mode,Integer.valueOf(1),engine.filter.counts.get(FilterRules.Reason.BULLETIN));
                assertEquals(0,engine.written);assertEquals(0,idx.total("plan"));verifyNoInteractions(p);
            }
        }
    }
    @Test public void private32FilterChoicesSurviveTheUpgrade(){
        SharedPreferences p=MessageFilter.settings(ctx);
        for(int prior:new int[]{0,1,4,45,63,127,224,255,384,511}){
            p.edit().putInt("maskVersion",32).putInt("mask",prior).commit();
            int upgraded=new MessageFilter(ctx).rules.mask;
            assertEquals(prior,upgraded&511);
            assertEquals(prior==0?0:(prior&4)!=0?FilterRules.NEW_33:FilterRules.Reason.BLANK.bit(),
                upgraded&FilterRules.NEW_33);
        }
        p.edit().putInt("maskVersion",33).putInt("mask",511).commit();
        assertEquals(511|(FilterRules.DEFAULT&FilterRules.NEW_34)|FilterRules.Reason.SAVE_REPLY.bit(),new MessageFilter(ctx).rules.mask);
        p.edit().putInt("mask",FilterRules.Reason.REAL_ESTATE.bit()).commit();
        assertEquals(FilterRules.Reason.REAL_ESTATE.bit()|FilterRules.Reason.REPEAT.bit(),new MessageFilter(ctx).rules.mask);
    }
    @Test public void private32CannotUploadAnOldPlanOnColdStart(){
        rejectColdStart(32);
    }
    @Test public void private33CannotUploadAnOldPlanOnColdStart(){rejectColdStart(33);}
    @Test public void private34CannotUploadAnOldPlanOnColdStart(){rejectColdStart(34);}
    private void rejectColdStart(int version){
        String old=Match.sha("private3/"+EMAIL+"/1/"+Match.FIRST+"/"+(T+3000)+"/filters"+version+"/initial");
        for(String mode:new String[]{Engine.PILOT,Engine.APPLY}){
            Vault.prefs(ctx).edit().putString("approved",old).putString("ready",old).commit();
            Engine write=new Engine(ctx,mode,()->false,s->{});
            assertNotEquals(old,write.scope);assertFalse(write.run());assertEquals(0,write.written);
            assertTrue(Vault.prefs(ctx).getString("last","").contains("Source selection changed"));
        }
    }
    @Test public void private32To35LauncherAndThreeGmailFoldersFetchJustOneNewHeader()throws Exception{
        checkUpgrade(32,511);
    }
    @Test public void private33To35LauncherAndThreeGmailFoldersFetchJustOneNewHeader()throws Exception{
        checkUpgrade(33,4095);
    }
    @Test public void private34To35LauncherAndThreeGmailFoldersFetchJustOneNewHeader()throws Exception{
        checkUpgrade(34,32767);
    }
    @Test public void private34SwitchesSurviveAndNewOptOutSticks(){
        SharedPreferences p=MessageFilter.settings(ctx);
        int sales=FilterRules.Reason.PROMO.bit(), reply=FilterRules.Reason.SAVE_REPLY.bit();
        assertEquals(65536,reply);
        for(int mask:new int[]{0,1,4,65,511,4095,32767,32768,65535,65535&~sales}){
            p.edit().putInt("maskVersion",34).putInt("mask",mask).commit();
            assertEquals(mask|((mask&sales)==0?0:reply), MessageFilter.mask(p));
            p.edit().putInt("maskVersion",35).commit();
            assertEquals(mask,MessageFilter.mask(p));
            p.edit().putInt("mask",mask|reply).commit();
            assertEquals(mask|reply,MessageFilter.mask(p));
        }
    }
    private void checkUpgrade(int previous,int previousMask)throws Exception{
        final int count=520000;
        final String folder="[Gmail]/Alle Nachrichten";
        MockData.seed(ctx,count);
        try(Index idx=new Index(ctx,EMAIL)){
            idx.db().execSQL("UPDATE checkpoint SET folder=? WHERE folder='All'",new Object[]{folder});
            idx.page("[Gmail]/Junk",5,120,1,0,Collections.emptyList());
            idx.page("[Gmail]/Bin",5,180,2,0,Collections.emptyList());
        }
        String old=Match.sha("private3/"+EMAIL+"/1/"+Match.FIRST+"/"+(T+3000)+"/filters"+previous+"/custom");
        SharedPreferences v=Vault.prefs(ctx);
        v.edit().putString("sealed","synthetic").putString("ready",old).putString("approved",old)
            .putString("summary","old").putLong("proposed",100).putLong("auto",T-160000).putInt("autoMask",1).commit();
        SharedPreferences p=MessageFilter.settings(ctx);
        p.edit().putString("rev","custom").putInt("mask",previousMask).putInt("maskVersion",previous)
            .putString("trusted","2025550136").putString("blocked","99000").putString("phrases","example block")
            .putStringSet("exceptions",Collections.singleton("prior-keep")).putString("aliases","2025550136 = Sample").commit();
        try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            assertNotNull(c.get());
            for(String name:new String[]{"ready","approved","summary","proposed"})assertFalse(name,v.contains(name));
            assertTrue(v.getString("last","").contains("saved Gmail index"));
            assertEquals(EMAIL,v.getString("account",""));assertEquals("synthetic",v.getString("sealed",""));
            assertEquals(T-160000,v.getLong("auto",0));assertEquals(1,v.getInt("mask",0));
            MessageFilter filter=new MessageFilter(ctx);
            assertEquals(FilterRules.ALL&~FilterRules.Reason.TRAVEL.bit(),filter.rules.mask);assertEquals("filters35/custom",filter.revision);
            assertEquals("2025550136 = Sample",Privacy315.option(ctx,p,"aliases"));
            assertTrue(filter.rules.trusted.contains("2025550136"));assertTrue(filter.rules.blocked.contains("99000"));
            assertTrue(filter.except.contains("prior-keep"));assertTrue(filter.rules.phrases.contains("example block"));
        }
        WireTest.Session wire=new WireTest.Session();
        String replies=WireTest.flags()+WireTest.examine(1,500000).replace("UIDNEXT 20005","UIDNEXT 600000")+WireTest.examine(2,9000)+
            WireTest.examine(3,count+1).replace("UIDNEXT 20005","UIDNEXT 610002")+
            "* 520000 FETCH (UID 610000)\r\nA4 OK UID\r\n"+
            WireTest.fetch(5,count+1,610001,headers("SMS",""+(T+15000),null))+
            WireTest.examine(6,1)+"* 1 FETCH (UID 120)\r\nA7 OK UID\r\n"+
            WireTest.examine(8,2)+"* 2 FETCH (UID 180)\r\nA9 OK UID\r\n";
        try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(wire.protocol(replies),idx,s->{})){
            assertEquals(3,idx.db().getVersion());assertEquals(count,idx.total("seen"));
            assertEquals(3,idx.total("checkpoint"));assertEquals(610000,idx.check(folder,5).uid);
            assertEquals("Sample",idx.lookupName("digest"));assertEquals(1,idx.total("legacy"));assertEquals(1,idx.unknown());
            // This uses a normal preview. Missing state would raise MissingIndex before the fetch.
            box.scan(true,true,false);
            String sent=wire.sent();
            assertEquals(sent,1,sent.split("BODY.PEEK",-1).length-1);
            assertTrue(sent,sent.contains("FETCH 520001"));
            assertFalse(sent.contains("APPEND"));assertFalse(sent.contains("EXPUNGE"));
            assertEquals(610001,idx.check(folder,5).uid);assertEquals(120,idx.check("[Gmail]/Junk",5).uid);
            assertEquals(180,idx.check("[Gmail]/Bin",5).uid);assertEquals(count+1,idx.total("seen"));
            assertEquals("matched",idx.existing("SMS",T));assertEquals("matched",idx.existing("SMS",T+15000));
            assertFalse(idx.reserve(item()));assertEquals(1,idx.unknown());
            assertEquals("Sample",idx.lookupName("digest"));assertEquals(1,idx.total("legacy"));
            sms.body=Private33RulesTest.PITCH;
            Engine e=new Engine(ctx,Engine.PREVIEW,()->false,s->{});
            e.inspect(DataType.SMS,new Device(ctx,EMAIL),idx,box);
            assertEquals(Integer.valueOf(1),e.filter.counts.get(FilterRules.Reason.REAL_ESTATE));
            assertEquals(0,idx.total("plan"));assertEquals(0,e.written);assertEquals(sent,wire.sent());
        }
    }
    @Test public void newReasonsReachPhoneReviewAndRespectContentBoundExceptions()throws Exception{
        String[] inputs={Private33RulesTest.SPACE,Private33RulesTest.PITCH,Private33RulesTest.RETURN,Private35RulesTest.OFFER};
        FilterRules.Reason[] why={FilterRules.Reason.BLANK,FilterRules.Reason.REAL_ESTATE,FilterRules.Reason.RETURN_OFFER,FilterRules.Reason.SAVE_REPLY};
        for(int i=0;i<inputs.length;i++){
            sms.body=inputs[i];
            Engine phone=new Engine(ctx,Engine.FILTER,()->false,s->{});
            assertTrue(phone.run());
            try(FilterLog log=new FilterLog(ctx,MessageFilter.MANUAL)){
                assertEquals(Integer.valueOf(1),log.totals().get(why[i]));
                FilterLog.Entry entry=log.list(0,why[i]).get(0);
                assertEquals(inputs[i],MessageFilter.reopen(ctx,entry).body);
                assertTrue(MessageFilter.save(ctx,MessageFilter.settings(ctx).edit()
                    .putStringSet("exceptions",Collections.singleton(entry.fingerprint))));
            }
            Engine again=new Engine(ctx,Engine.FILTER,()->false,s->{});
            assertTrue(again.run());assertTrue(again.filter.counts.isEmpty());
        }
    }
    @Test public void newReasonsApplyToPilotBackfillAutomaticAndPreview()throws Exception{
        String[] inputs={Private33RulesTest.SPACE,Private33RulesTest.PITCH,Private33RulesTest.RETURN,Private35RulesTest.OFFER};
        FilterRules.Reason[] why={FilterRules.Reason.BLANK,FilterRules.Reason.REAL_ESTATE,FilterRules.Reason.RETURN_OFFER,FilterRules.Reason.SAVE_REPLY};
        Vault.prefs(ctx).edit().putLong("auto",T-20000).putInt("autoMask",1).commit();
        IMAPProtocol p=mock(IMAPProtocol.class);
        try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(p,idx,s->{})){
            idx.page("All",13,1000,1000,1,Collections.singletonList(item()));
            for(String mode:new String[]{Engine.PREVIEW,Engine.PILOT,Engine.APPLY,Engine.AUTO}){
                for(int i=0;i<inputs.length;i++){
                    sms.body=inputs[i];
                    Engine engine=new Engine(ctx,mode,()->false,s->{});
                    engine.inspect(DataType.SMS,new Device(ctx,EMAIL),idx,box);
                    assertEquals(mode,Integer.valueOf(1),engine.filter.counts.get(why[i]));
                    assertEquals(0,engine.written);assertEquals(0,idx.total("plan"));verifyNoInteractions(p);
                }
            }
        }
    }
    @Test public void simulatedLargeV2IndexResumesWithoutRefetch()throws Exception{
        // Same package and Android data sandbox. This does not emulate an APK replacement.
        String name="archive-"+Match.sha(EMAIL)+".db";
        ctx.deleteDatabase(name);
        try(SQLiteDatabase db=ctx.openOrCreateDatabase(name,Context.MODE_PRIVATE,null)){
            db.execSQL("CREATE TABLE legacy(digest TEXT PRIMARY KEY) WITHOUT ROWID");
            db.execSQL("CREATE TABLE seen(slot INTEGER PRIMARY KEY,kind TEXT,ms INTEGER,token TEXT,state TEXT)");
            db.execSQL("CREATE TABLE checkpoint(folder TEXT PRIMARY KEY,epoch INTEGER,uid INTEGER,pos INTEGER,recognized INTEGER)");
            db.execSQL("CREATE TABLE plan(slot INTEGER PRIMARY KEY,kind TEXT,ms INTEGER,token TEXT UNIQUE)");
            db.execSQL("CREATE TABLE review(ms INTEGER,kind TEXT,reason TEXT)");
            db.execSQL("INSERT INTO checkpoint VALUES('All',5,610000,520000,520000)");
            db.execSQL("INSERT INTO legacy VALUES('fingerprint')");
            db.execSQL("WITH RECURSIVE records(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM records WHERE n<520000) "+
                "INSERT INTO seen SELECT n*2,'SMS',n*1000,'','remote' FROM records");
            db.setVersion(2);
        }
        IMAPProtocol p=mock(IMAPProtocol.class);
        UID old=row(520000,610000,headers("SMS",""+T,null)).getItem(UID.class);
        when(p.fetchUID(520000)).thenReturn(old);
        try(Index idx=new Index(ctx,EMAIL);Mailbox b=new Mailbox(p,idx,x->{})){
            assertEquals(520000,idx.total("seen"));assertEquals(1,idx.total("legacy"));
            assertEquals(520000,b.folder("All","All Mail",info(520000)));
            verify(p).fetchUID(520000);verifyNoMoreInteractions(p);
            assertTrue(idx.reserve(item()));assertEquals(1,idx.unknown());
        }
        MessageFilter.save(ctx,MessageFilter.settings(ctx).edit().putInt("mask",0));
        try(Index idx=new Index(ctx,EMAIL)){
            assertEquals(610000,idx.check("All",5).uid);
            assertEquals(520001,idx.total("seen"));assertEquals(1,idx.unknown());
            assertFalse(idx.reserve(item()));
        }
    }

    @Test public void tenExpungesAfterPilotRepositionWithUidLookupsOnly()throws Exception{
        IMAPProtocol p=mock(IMAPProtocol.class);
        int oldCount=520000, newCount=oldCount-10;
        when(p.fetchUID(anyInt())).thenAnswer(invocation->{
            int position=invocation.getArgument(0);
            return row(position,position+200,headers("SMS",""+T,null)).getItem(UID.class);
        });
        try(Index idx=new Index(ctx,EMAIL);Mailbox b=new Mailbox(p,idx,x->{})){
            idx.page("All",5,oldCount+200,oldCount,oldCount,Collections.singletonList(item()));
            assertEquals(oldCount,b.folder("All","All Mail",info(newCount)));
            assertTrue(idx.has(item().slot));assertFalse(idx.reserve(item()));
            verify(p,atMost(20)).fetchUID(anyInt());
            verifyNoMoreInteractions(p);
        }
    }
}
