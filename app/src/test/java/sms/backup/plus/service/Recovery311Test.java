// SMS Backup+ Private. Synthetic restore preview checks. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;
import static sms.backup.plus.service.RecoveryCheck.*;
import static sms.backup.plus.service.RecoveryCheck.Presence.*;
import static sms.backup.plus.service.RecoveryCheck.Result.*;
import static sms.backup.plus.service.Browser310Test.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Recovery311Test {
    final Browser310Test test=new Browser310Test();
    final Design37Test ui=test.ui;
    @Before public void setup(){test.setup();}
    @After public void after(){test.after();}
    static Letter keyed(int i,boolean altered)throws Exception{
        String digest=Match.sha(message(i)),addr=number(0),direction=""+(i%2+1);
        String key=Match.id("SMS",date(i),addr,direction,digest);
        String raw="X-smssync-date: "+date(i)+"\r\nX-smssync-datatype: SMS\r\nX-smssync-address: "+addr+
            "\r\nX-smssync-type: "+direction+"\r\nX-Archive-Body-SHA256: "+digest+
            "\r\nX-smssync-key: "+key+"\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Transfer-Encoding: 8bit\r\n\r\n"+
            (altered?"Something else":message(i));
        return Letter.parse(""+(i+1),raw.getBytes(StandardCharsets.UTF_8));
    }
    static Threads.Item item(Letter m){
        Threads.Item r=new Threads.Item();r.id=m.id;r.key=m.header.key;r.ms=m.header.ms;r.state="only";
        r.kind=m.header.kind;r.address=m.header.address;r.detail=m.header.detail;return r;
    }
    @Test public void strongMessageRequiresVisiblePhoneCheckAndNoCompetingEvidence()throws Exception{
        Letter m=keyed(2,false);Threads.Item r=item(m);
        assertEquals(CANDIDATE,decide(r,m,ABSENT));assertEquals(PRESENT,decide(r,m,SAME));
        assertEquals(COLLISION,decide(r,m,OVERLAP));assertEquals(ACCESS,decide(r,m,UNKNOWN));
        r.phoneCollision=true;assertEquals(COLLISION,decide(r,m,ABSENT));r.phoneCollision=false;
        r.copies=2;assertEquals(COPIES,decide(r,m,ABSENT));r.copies=1;
        for(String flag:new String[]{"time","exact","ambiguous"}){r.state=flag;assertEquals(COLLISION,decide(r,m,ABSENT));}
    }
    @Test public void oldHeadersRemainReadableAndDamagedContentNeverPromoted()throws Exception{
        Letter old=letter(1);Threads.Item r=item(old);assertEquals(LEGACY,decide(r,old,ABSENT));
        assertEquals(PRESENT,decide(r,old,SAME));assertEquals(OFFLINE,decide(r,null,ABSENT));
        Letter corrupt=keyed(1,true);assertEquals(DAMAGE,decide(item(corrupt),corrupt,SAME));
        r.id="112";assertEquals(MISMATCH,decide(r,old,SAME));
        Letter m=keyed(1,false);r=item(m);r.detail+=" · Possible RCS";assertEquals(FORMAT,decide(r,m,ABSENT));
    }
    @Test public void mmsWriterAndPreviewVerifyContentAndParticipantEvidence()throws Exception{
        Media38Test test=new Media38Test();test.init();Device.Prepared prepared=test.pass(true);prepared.save(test.phone.temp);
        Letter mixed=Letter.parse("544",Files.readAllBytes(test.phone.temp.toPath()));
        assertTrue(mixed.bodyVerified);assertEquals(FORMAT,decide(item(mixed),mixed,ABSENT));
        test.provider.carrier=true;test.pass(true).save(test.phone.temp);
        Letter m=Letter.parse("545",Files.readAllBytes(test.phone.temp.toPath()));
        Threads.Item row=item(m);assertTrue(m.rolesVerified);assertTrue(m.bodyVerified);assertFalse(m.files.isEmpty());
        assertEquals(CANDIDATE,decide(row,m,ABSENT));
        Report report=new Report(1);report.add(CANDIDATE,m,"2011");assertEquals(1,report.checked);
        assertTrue(report.filesOk>0);assertEquals(report.parts,report.filesOk);
        String raw="X-smssync-datatype: MMS\r\nX-smssync-type: 132\r\nX-smssync-date: "+DATE+
            "\r\nX-smssync-address: 2025550100\r\nContent-Type: text/plain\r\n\r\nold format";
        Letter plain=Letter.parse("546",raw.getBytes(StandardCharsets.US_ASCII));
        assertEquals(GROUP,decide(item(plain),plain,ABSENT));
    }
    public static class Local extends RcsInspectorTest.Provider{
        int count;boolean fail,mismatch;
        @Override public Cursor query(Uri url,String[] cols,String selection,String[] args,String sort){
            if(fail)return null;
            MatrixCursor rows=new MatrixCursor(cols);
            boolean sms=url.getAuthority().equals("sms");
            assertEquals(sms?"date>=? AND date<?":"date=?",selection);
            if(sms)assertArrayEquals(new String[]{""+DATE,""+(DATE+1000)},args);
            else assertArrayEquals(new String[]{""+(DATE/1000)},args);
            for(int i=0;i<count;i++){
                if(sms)rows.addRow(new Object[]{DATE,number(0),1,mismatch?"changed":message(0)});
                else rows.addRow(new Object[]{DATE/1000,1});
            }
            return rows;
        }
    }
    @Test public void restrictLiveQueriesToOneSecondAndCheckBothProviders()throws Exception{
        shadowOf(ui.app).grantPermissions("android.permission.READ_SMS");
        Local sms=Robolectric.setupContentProvider(Local.class,"sms"),mms=Robolectric.setupContentProvider(Local.class,"mms");
        Letter m=keyed(0,false);Threads.Item r=item(m);CancellationSignal stop=new CancellationSignal();
        assertEquals(ABSENT,probe(ui.app,r,m,stop));sms.count=1;
        assertEquals(SAME,probe(ui.app,r,m,stop));sms.mismatch=true;assertEquals(OVERLAP,probe(ui.app,r,m,stop));
        sms.mismatch=false;mms.count=1;assertEquals(OVERLAP,probe(ui.app,r,m,stop));
        sms.count=0;assertEquals(OVERLAP,probe(ui.app,r,m,stop));mms.fail=true;assertEquals(UNKNOWN,probe(ui.app,r,m,stop));
        mms.fail=false;shadowOf(ui.app).denyPermissions("android.permission.READ_SMS");
        assertEquals(UNKNOWN,probe(ui.app,r,m,stop));
    }
    public static class Preview extends Browser {
        @Override Letter fetch(LetterReader r,String id)throws Exception{
            int i=Integer.parseInt(id)-1;reads++;return i>=4?letter(i):keyed(i,false);
        }
        @Override Presence phone(Threads.Item item,Letter letter,CancellationSignal stop){
            return item.id.equals("1")?SAME:item.id.equals("2")?OVERLAP:ABSENT;
        }
    }
    @Test public void selected2011ConversationReportsAndLeavesOldStateUnchanged()throws Exception{
        test.seed();
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            for(int i=0;i<4;i++)c.db().execSQL("UPDATE source SET k=? WHERE id=?",new Object[]{keyed(i,false).header.key,""+(i+1)});
        }
        try(ActivityController<Preview> control=Robolectric.buildActivity(Preview.class,new Intent(ui.app,Preview.class)
            .putExtra("anchor","4").putExtra("year",2011)).setup()){
            Preview a=control.get();test.settle(a);assertEquals(6,a.reads);
            ui.click(a,"Preview restore");AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(6,a.reads);dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();test.settle(a);
            assertEquals(12,a.reads);assertNotNull(ui.find(a,"6 of 6 checked"));assertNotNull(ui.find(a,"Likely recoverable"));
            assertNotNull(ui.find(a,"2"));assertNotNull(ui.find(a,"3"));assertNotNull(ui.find(a,"1"));
            assertNotNull(ui.find(a,"Already on phone"));assertNotNull(ui.find(a,"Needs review"));
            assertNull(ui.find(a,"Examples"));ui.click(a,"Why some need review");
            assertNotNull(ui.find(a,"Examples"));ui.ui.capture(a,"restore-preview");ui.click(a,"Back to conversation");test.settle(a);
            assertNotNull(ui.find(a,message(0)));assertEquals(12,a.reads);
        }
        test.intact();
    }
    public static class Network extends Preview {
        boolean down;
        @Override Letter fetch(LetterReader r,String id)throws Exception{
            if(down)throw new Match.Stop("Unavailable");
            return super.fetch(r,id);
        }
    }
    @Test public void fullSelectionPagesAcrossDatesAndNetworkFailureOnlyReportsCompletedWork()throws Exception{
        test.seed();
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            for(int i=0;i<20;i++){
                Letter m=i>=4?letter(i):keyed(i,false);
                c.db().execSQL("INSERT OR REPLACE INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(1,?,0,'SMS',?,?,?,'Alex Rivera',?,'')",
                    new Object[]{m.id,m.header.ms,m.header.key,m.header.address,m.header.detail});
            }
            new InventoryJoin(c,1,java.time.ZoneOffset.UTC,()->{}).build(s->{});
        }
        try(ActivityController<Network> control=Robolectric.buildActivity(Network.class,new Intent(ui.app,Network.class)
            .putExtra("anchor","20").putExtra("year",2011)).setup()){
            Network a=control.get();test.settle(a);assertEquals(12,a.reads);
            ui.click(a,"Preview restore");ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            test.settle(a);assertEquals(32,a.reads);assertNotNull(ui.find(a,"20 of 20 checked"));
            ui.click(a,"Back to conversation");test.settle(a);
            ui.click(a,"Preview restore");ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            test.settle(a);assertEquals(44,a.reads);assertNotNull(ui.find(a,"12 of 12 checked"));
            ui.click(a,"Back to conversation");test.settle(a);
            a.down=true;ui.click(a,"Preview restore");ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            test.settle(a);assertNotNull(ui.find(a,"3 of 20 checked"));
            ui.click(a,"Why some need review");assertNotNull(ui.find(a,Result.OFFLINE.label));
            assertNotNull(ui.find(a,"Gmail stopped returning messages. Try the remaining pages later."));
            ui.click(a,"Back to conversation");test.settle(a);
            ui.click(a,"Preview restore");ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            test.settle(a);assertNotNull(ui.find(a,"Preview restore"));assertNull(ui.find(a,"3 of 20 checked"));
        }
    }

    public static class Offline extends Browser {
        boolean failed;int attempts;
        @Override Letter fetch(LetterReader reader,String id)throws Exception{
            attempts++;
            if(!failed){failed=true;throw new LetterReader.ConnectionIssue();}
            return super.fetch(reader,id);
        }
    }
    @Test public void oneOfflinePromptForWholePageThenRecoverAndPreserveSavedQueue()throws Exception{
        test.seed();
        try(ActivityController<Offline> control=Robolectric.buildActivity(Offline.class,new Intent(ui.app,Offline.class)
            .putExtra("anchor","1").putExtra("year",2011)).setup()){
            Offline a=control.get();test.settle(a);assertEquals(1,a.attempts);
            assertNotNull(ui.find(a,"Retry loading texts"));assertNull(ui.find(a,"Try again"));
            ui.click(a,"Retry loading texts");test.settle(a);
            assertEquals(7,a.attempts);assertNull(ui.find(a,"Retry loading texts"));assertNotNull(ui.find(a,message(2)));
        }
        test.intact();
    }
}
