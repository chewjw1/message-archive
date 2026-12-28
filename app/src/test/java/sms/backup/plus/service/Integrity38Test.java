package sms.backup.plus.service;
import android.content.Context;
import com.sun.mail.iap.CommandFailedException;
import com.sun.mail.imap.protocol.IMAPProtocol;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.WireTest.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Integrity38Test {
    Context c;
    Index idx;
    @Before public void start() { c=RuntimeEnvironment.getApplication(); idx=new Index(c,EMAIL); }
    @After public void done() {idx.close();}
    void assertBlocked(String replies, boolean calls, String phrase) throws Exception {
        Session sess=new Session();
        try (Mailbox b=new Mailbox(sess.protocol(replies),idx,m->{})) {
            Match.Stop err=assertThrows(Match.Stop.class,()->b.scan(true,calls,true));
            assertTrue(err.getMessage(),err.getMessage().contains(phrase));
            assertFalse(sess.sent().contains("APPEND"));
        }
    }
    @Test public void noSmsLabelIsBlocked() throws Exception {assertBlocked(flags().replace("\"SMS\"","\"Other\""),false,"labels");}
    @Test public void singleItemWithoutEvidenceIsBlocked() throws Exception {
        assertBlocked(flags()+examine(1,1)+examine(2,1)+fetch(3,1,4,"\r\n")+examine(4,0)+examine(5,0),false,"Fewer backup headers");
    }
    @Test public void tenThousandIsBlocked() throws Exception {
        assertBlocked(flags()+examine(1,10000)+examine(2,10000),false,"exactly 10,000");
    }
    @Test public void previouslyPopulatedCallLogCannotBecomeEmptySilently() throws Exception {
        idx.rememberLabel("Call log");
        assertBlocked(flags()+examine(1,10001)+examine(2,0),true,"now looks empty");
    }
    @Test public void planCountsHonorTokenAndNeverCountTimeOnly(){
        long ms=T-T%1000;
        Match.Stamp a=new Match.Stamp("MMS",ms,Match.sha("one"));
        Match.Stamp b=new Match.Stamp("MMS",ms,Match.sha("two"));
        assertNotEquals(a.key,b.key);
        assertTrue(idx.propose(a)); assertFalse(idx.propose(b));
        assertTrue(idx.reserve(a)); idx.confirm(a);
        idx.clearPlan();
        assertTrue(idx.propose(b)); assertEquals(1,new PlanPage.Totals(idx).held);
        assertEquals("Overlapping timestamp",idx.existing(b.kind,b.ms+1));
    }
    @Test public void trashAloneIsHeldEvenAfterAnEmptyNewEpoch(){
        idx.page("[Gmail]/Trash",5,9,1,1,Collections.singletonList(item()));
        assertEquals("In Spam or Trash",idx.existing("SMS",T));
        idx.page("[Gmail]/Trash",6,0,0,0,Collections.emptyList());
        assertEquals("In Spam or Trash",idx.existing("SMS",T));
    }
    @Test public void unverifiedExceptionWithoutTaggedRefusalRemainsPending() throws Exception{
        IMAPProtocol p=mock(IMAPProtocol.class);
        when(p.examine("SMS")).thenReturn(info(10002));
        when(p.appenduid(eq("SMS"),any(),any(),any())).thenThrow(new CommandFailedException("NO over quota"));
        File f=new File(c.getCacheDir(),"payload");
        try(FileOutputStream out=new FileOutputStream(f)){out.write(1);}
        try(Mailbox b=new Mailbox(p,idx,x->{})){
            assertThrows(CommandFailedException.class,()->b.write(item(),f));
            assertEquals(1,idx.unknown());assertFalse(idx.reserve(item()));
        } finally{f.delete();}
    }
    @Test public void scheduledMaskCannotOutliveVisibleChoice(){
        Vault.prefs(c).edit().putInt("mask",3).putInt("autoMask",7).putLong("auto",T).apply();
        assertEquals(3,new Engine(c,Engine.PREVIEW,()->false,x->{}).mask);
        assertEquals(3,new Engine(c,Engine.AUTO,()->false,x->{}).mask);
    }
    public static class Fixture extends ArchiveFlowTest.FakeProvider {
        int addresses,parts,opens;
        boolean collision;
        @Override public android.os.ParcelFileDescriptor openFile(android.net.Uri uri,String mode) throws FileNotFoundException{
            opens++;return super.openFile(uri,mode);
        }
        @Override public android.database.Cursor query(android.net.Uri uri,String[] proj,String sel,String[] args,String sort){
            if("addr".equals(uri.getLastPathSegment())){addresses++;return super.query(uri,proj,sel,args,sort);}
            if("part".equals(uri.getLastPathSegment())){
                parts++;
                android.database.MatrixCursor p=new android.database.MatrixCursor(new String[]{"_id","ct","cl","text"});
                p.addRow(new Object[]{5,"text/plain","caption.txt","Example caption for "+uri.getPathSegments().get(0)});
                p.addRow(new Object[]{6,"image/jpeg","demo.jpg",null});return p;
            }
            android.database.MatrixCursor rows=new android.database.MatrixCursor(new String[]{"_id","date","msg_box","thread_id","m_type","read","sub"});
            rows.addRow(new Object[]{15,T/1000,1,"17",132,1,"GlacierPebble203"});
            if(collision)rows.addRow(new Object[]{16,T/1000,1,"17",132,1,"SecondExample"});
            return rows;
        }
    }
    private Fixture mms()throws Exception{
        Fixture p=Robolectric.setupContentProvider(Fixture.class,"mms");
        p.media=new File(c.getCacheDir(),"testonly.bin");
        java.nio.file.Files.write(p.media.toPath(),new byte[]{1,2,3,4,5,6,7,8});
        Vault.prefs(c).edit().putString("account",EMAIL).putLong("until",T+2000).putInt("mask",2).apply();
        return p;
    }
    @Test public void singleArchivedMmsCanOnlyMatchOneOfTwoPhoneBodies()throws Exception{
        Fixture prov=mms();prov.collision=true;
        Device d=new Device(c,EMAIL);
        sms.backup.plus.mail.DataType t=sms.backup.plus.mail.DataType.MMS;
        try(android.database.Cursor q=d.rows(t,Match.FIRST,T)){
            q.moveToFirst();Match.Stamp a=d.prepare(q,t,T/1000*1000).stamp;
            q.moveToNext();Match.Stamp b=d.prepare(q,t,T/1000*1000).stamp;
            assertNotEquals(a.key,b.key);
            idx.page("All Mail",1,2,1,1,Collections.singletonList(a));
        }
        Engine e=new Engine(c,Engine.PREVIEW,()->false,x->{});
        e.inspect(t,d,idx,null);
        assertEquals(0,idx.total("plan"));assertEquals(1,idx.total("review"));
        assertTrue(e.report.toString(),e.report.toString().contains("1 already matched"));
    }
    @Test public void retainedMmsUsesFourMetadataCursorsAndTwoPhotoReads()throws Exception{
        Fixture p=mms();
        Device d=new Device(c,EMAIL);
        sms.backup.plus.mail.DataType t=sms.backup.plus.mail.DataType.MMS;
        IMAPProtocol proto=mock(IMAPProtocol.class);
        when(proto.examine("SMS")).thenReturn(info(10001));
        when(proto.appenduid(eq("SMS"),any(),any(),any())).thenReturn(new com.sun.mail.imap.AppendUID(5,41));
        when(proto.command(startsWith("UID FETCH 41"),isNull())).thenAnswer(i->{
            Match.Stamp h=Match.parse(new FileInputStream(d.temp),-1);
            return new com.sun.mail.iap.Response[]{row(3,41,headers(h.kind,""+h.ms,h.key)),ok()};
        });
        try(Mailbox box=new Mailbox(proto,idx,x->{})){
            new Engine(c,Engine.PREVIEW,()->false,x->{}).inspect(t,d,idx,box);
            assertEquals(1,idx.total("plan"));
            Engine write=new Engine(c,Engine.APPLY,()->false,x->{});
            write.nextRefresh=Long.MAX_VALUE;write.inspect(t,d,idx,box);
            assertEquals(1,write.written);assertEquals(2,p.addresses);assertEquals(2,p.parts);assertEquals(2,p.opens);
        }
    }
    @Test public void mmsSubjectRetainedSeparatelyFromConversationTitle()throws Exception{
        mms(); Device d=new Device(c,EMAIL);
        sms.backup.plus.mail.DataType t=sms.backup.plus.mail.DataType.MMS;
        try(android.database.Cursor q=d.rows(t,Match.FIRST,T)){
            q.moveToFirst();assertEquals("GlacierPebble203",q.getString(q.getColumnIndexOrThrow("sub")));
            d.prepare(q,t,T/1000*1000).save(d.temp);
            String wire=new String(java.nio.file.Files.readAllBytes(d.temp.toPath()),java.nio.charset.StandardCharsets.US_ASCII);
            assertTrue(wire.contains("demo.jpg"));assertTrue(wire.contains("AQIDBAUGBwg="));assertFalse(wire.contains("GlacierPebble203"));
            javax.mail.internet.MimeMessage m=new javax.mail.internet.MimeMessage(javax.mail.Session.getInstance(new Properties()), new FileInputStream(d.temp));
            assertFalse(m.getSubject().contains("GlacierPebble203"));
            assertEquals("GlacierPebble203",new String(Base64.getDecoder().decode(m.getHeader("X-Archive-MMS-Subject-B64",null)),java.nio.charset.StandardCharsets.UTF_8));
        }
    }
    @Test public void explicitRefusalReleasesOnlyOurReservation()throws Exception{
        Match.Stamp m=new Match.Stamp("SMS",T,Match.sha("message"),Match.sha("old"));
        IMAPProtocol p=mock(IMAPProtocol.class);
        when(p.examine("SMS")).thenReturn(info(10002));
        when(p.appenduid(eq("SMS"),any(),any(),any())).thenThrow(new CommandFailedException(new com.sun.mail.iap.Response("A94 NO [OVERQUOTA] mailbox full")));
        File f=new File(c.getCacheDir(),"payload");
        try(FileOutputStream out=new FileOutputStream(f)){out.write(1);}
        try(Mailbox b=new Mailbox(p,idx,x->{})){
            assertThrows(CommandFailedException.class,()->b.write(m,f));
            assertFalse(b.inFlight);assertEquals(0,idx.unknown());assertFalse(idx.legacyMatch(m));assertTrue(idx.reserve(m));
        }finally{f.delete();}
    }
    @Test public void interruptionReusesOnlyCandidateWorkAndRevalidatesAtUpload()throws Exception{
        Fixture p=mms();Device d=new Device(c,EMAIL);
        sms.backup.plus.mail.DataType t=sms.backup.plus.mail.DataType.MMS;
        Engine e=new Engine(c,Engine.PREVIEW,()->false,x->{});
        e.stagedPreview=true;
        PreviewBatch.begin(idx,"1");e.inspect(t,d,idx,null);
        assertEquals(1,p.opens);assertEquals(1,idx.total("preview_cache"));
        idx.close();idx=new Index(c,EMAIL);
        PreviewBatch.begin(idx,"1");e.inspect(t,d,idx,null);
        assertEquals(1,idx.total("plan"));assertEquals(1,p.opens);assertEquals(1,e.reused);
        PreviewBatch.finish(idx);assertEquals(0,idx.total("preview_cache"));
        java.nio.file.Files.write(p.media.toPath(),new byte[]{9,8,7,6});
        IMAPProtocol proto=mock(IMAPProtocol.class);
        try(Mailbox box=new Mailbox(proto,idx,x->{})){
            Engine write=new Engine(c,Engine.APPLY,()->false,x->{});write.nextRefresh=Long.MAX_VALUE;
            write.inspect(t,d,idx,box);
            assertEquals(1,write.uncertain);assertEquals(0,write.written);verifyNoInteractions(proto);
            assertFalse(d.temp.exists());
        }
    }
    @Test public void noUnapprovedMetadataEvenWhenTheBodyIsIdentical()throws Exception{
        Fixture p=mms();Device d=new Device(c,EMAIL);
        sms.backup.plus.mail.DataType t=sms.backup.plus.mail.DataType.MMS;
        new Engine(c,Engine.PREVIEW,()->false,x->{}).inspect(t,d,idx,null);
        assertEquals(1,idx.total("plan_meta"));
        idx.db().execSQL("UPDATE plan_meta SET digest='previous'");
        Engine write=new Engine(c,Engine.APPLY,()->false,x->{});write.nextRefresh=Long.MAX_VALUE;
        write.inspect(t,d,idx,null);assertEquals(0,write.written);assertEquals(1,write.uncertain);
        assertFalse(d.temp.exists());assertEquals(2,p.opens);
    }
    @Test public void timeOnlyEvidenceIsReportedAsHistoricalNotVerified()throws Exception{
        Fixture p=mms();p.collision=true;
        idx.page("All",1,3,1,1,Collections.singletonList(new Match.Stamp("MMS",T/1000*1000,"")));
        Engine scan=new Engine(c,Engine.PREVIEW,()->false,x->{});
        scan.inspect(sms.backup.plus.mail.DataType.MMS,new Device(c,EMAIL),idx,null);
        assertEquals(1,scan.historical);assertEquals(1,scan.uncertain);assertTrue(scan.needsReview);assertEquals(0,p.opens);
    }
    @Test public void differentContentWithOneRemoteIdentityNeverCountsAsMatch()throws Exception{
        mms();
        idx.page("All",1,3,1,1,Collections.singletonList(new Match.Stamp("MMS",T/1000*1000,Match.sha("other"))));
        Engine scan=new Engine(c,Engine.PREVIEW,()->false,x->{});
        scan.inspect(sms.backup.plus.mail.DataType.MMS,new Device(c,EMAIL),idx,null);
        assertEquals(0,scan.historical);assertEquals(1,scan.uncertain);assertEquals(1,idx.total("review"));assertEquals(0,idx.total("plan"));
    }
    @Test public void manualFilterPreviewKeepsGmailYearsAndScope(){
        Robolectric.setupContentProvider(ArchiveFlowTest.FakeProvider.class,"sms");
        android.content.SharedPreferences prefs=Vault.prefs(c);
        prefs.edit().putString("ready","old").putString("summary","private").putString("approved","approved").putString("account",EMAIL).putInt("mask",1).commit();
        try(GapBook g=new GapBook(c)){
            g.begin(false,MessageFilter.revision(c),EMAIL);g.count(T,GapBook.MATCH);g.finish();
        }
        assertTrue(new Engine(c,Engine.FILTER,()->false,x->{}).run());
        assertEquals("approved",prefs.getString("approved",""));
        assertEquals("private",prefs.getString("summary",""));
        assertEquals(1,PreviewLedger.read(c).sums[0]);
    }
    @Test public void uploadOldEpochDoesNotConfirmNewKeyThroughPlanTotals(){
        idx.propose(item());
        idx.page("All",5,5,1,1,Collections.singletonList(new Match.Stamp("SMS",T,Match.sha("not the planned key"))));
        PlanPage.Totals totals=new PlanPage.Totals(idx);assertEquals(0,totals.matched);assertEquals(1,totals.held);
    }
    @Test public void pendingExactKeyCanBeRepairedByReadOnlyGmailSearch()throws Exception{
        assertTrue(idx.reserve(item()));Coverage.Record r=Coverage.list(idx,0,0,0,0).get(0);
        String replies=flags()+examine(1,10)+"* SEARCH 78\r\nA2 OK search\r\n"+
            fetch(3,1,78,headers("SMS",""+T,item().key))+examine(4,0)+"* SEARCH\r\nA5 OK search\r\n"+
            examine(6,0)+"* SEARCH\r\nA7 OK search\r\n";
        Session session=new Session();
        try(Mailbox b=new Mailbox(session.protocol(replies),idx,s->{})){
            Coverage.Outcome outcome=Coverage.check(b,r,null);
            assertEquals(Coverage.Outcome.HEADER,outcome);Coverage.record(idx,r,outcome,T);
        }
        assertEquals(0,idx.unknown());assertEquals(0,Coverage.list(idx,0,0,0,0).size());
        assertFalse(idx.reserve(item()));assertTrue(session.sent().contains("UID SEARCH HEADER X-SMSSYNC-KEY"));
        assertFalse(session.sent().contains("APPEND"));assertFalse(session.sent().contains("STORE"));
        assertEquals(0,idx.total("checkpoint"));
    }
    @Test public void exactBodyIsReadWithPeekAndVerifiedWithoutAnyUpload()throws Exception{
        assertTrue(idx.reserve(item()));Coverage.Record r=Coverage.list(idx,0,0,0,0).get(0);
        String replies=flags()+examine(1,10)+"* SEARCH 78\r\nA2 OK search\r\n"+
            fetch(3,1,78,headers("SMS",""+T,item().key))+examine(4,0)+"* SEARCH\r\nA5 OK search\r\n"+
            examine(6,0)+"* SEARCH\r\nA7 OK search\r\n"+examine(8,10)+
            "* 1 FETCH (UID 78 BODY[TEXT]<0> {4}\r\nABCD)\r\nA9 OK read\r\n";
        Session session=new Session();
        try(Mailbox b=new Mailbox(session.protocol(replies),idx,s->{})){
            assertEquals(Coverage.Outcome.BODY,Coverage.check(b,r,Match.sha("ABCD")));
        }
        assertTrue(session.sent().contains("BODY.PEEK[TEXT]"));assertFalse(session.sent().contains("APPEND"));
        try(Mailbox b=new Mailbox(new Session().protocol(replies),idx,s->{})){
            assertEquals(Coverage.Outcome.DIFFERENT,Coverage.check(b,r,Match.sha("ABCE")));
        }
    }
    @Test public void searchMissNeverReleasesPendingAndNeverErasesOlderEvidence()throws Exception{
        assertTrue(idx.reserve(item()));Coverage.Record r=Coverage.list(idx,0,0,0,0).get(0);
        String replies=flags()+examine(1,10)+"* SEARCH\r\nA2 OK search\r\n"+
            examine(3,0)+"* SEARCH\r\nA4 OK search\r\n"+examine(5,0)+"* SEARCH\r\nA6 OK search\r\n";
        try(Mailbox b=new Mailbox(new Session().protocol(replies),idx,s->{})){
            assertEquals(Coverage.Outcome.ABSENT,Coverage.check(b,r,null));
        }
        Coverage.record(idx,r,Coverage.Outcome.ABSENT,T);assertEquals(1,idx.unknown());assertFalse(idx.reserve(item()));
        idx.confirm(item());assertThrows(Match.Stop.class,()->Coverage.record(idx,r,Coverage.Outcome.ABSENT,T));
        Coverage.record(idx,Coverage.list(idx,1,0,0,0).get(0),Coverage.Outcome.ABSENT,T);
        assertEquals("No current Gmail receipt",idx.existing("SMS",T));assertFalse(idx.reserve(item()));
    }
    @Test public void fullBatchBoundariesAndSavedDraftScopeUseIdenticalDecisions()throws Exception{
        android.database.MatrixCursor cursor=new android.database.MatrixCursor(new String[]{"date"});
        for(int i=0;i<775;i++)cursor.addRow(new Object[]{T+i*1000});
        List<Match.Stamp> keys=new ArrayList<>();
        for(int i=0;i<775;i+=3)keys.add(new Match.Stamp("SMS",T+i*1000,Match.sha("receipt"+i)));
        idx.page("All",1,999,775,keys.size(),keys);
        PreviewBatch.begin(idx,"scope-a");
        PreviewBatch batch=new PreviewBatch(idx,true,true);
        while(cursor.moveToNext()){
            int i=cursor.getPosition();
            if(i%PreviewBatch.SIZE==0)batch.fill(cursor,0,sms.backup.plus.mail.DataType.SMS);
            long ms=cursor.getLong(0);assertEquals(T+i*1000,ms);
            assertEquals(i%3==0,batch.seen.containsKey(Match.slot(false,ms)));
            if(i%3!=0)assertTrue(batch.propose(new PreviewBatch.Candidate(
                new Match.Stamp("SMS",ms,Match.sha("preview"+i)),"","test",1)));
        }
        batch.flush();cursor.close();assertEquals(516,idx.total("plan"));assertEquals(516,idx.total("preview_cache"));
        PreviewBatch.begin(idx,"scope-b");
        assertEquals(0,idx.total("plan"));assertEquals(0,idx.total("preview_cache"));assertEquals(999,idx.check("All",1).uid);
        assertEquals(259,idx.total("seen"));
    }
    @Test public void oldV37DatabaseOpensWithCheckpointsAndLegacyApprovalIntact()throws Exception{
        Match.Stamp s=item();assertTrue(idx.propose(s));
        idx.page("All",4,621001,511000,333000,Collections.emptyList());
        for(String name:new String[]{"plan_meta","inspection","draft","preview_cache"})idx.db().execSQL("DROP TABLE "+name);
        idx.db().execSQL("DROP INDEX queue_order");idx.db().execSQL("DROP INDEX open_writes");
        idx.close();idx=new Index(c,EMAIL);
        assertEquals(621001,idx.check("All",4).uid);assertTrue(idx.approved(s,"v38-optional-field"));
        assertEquals(1,idx.total("plan"));assertEquals(0,idx.total("plan_meta"));
    }
}
