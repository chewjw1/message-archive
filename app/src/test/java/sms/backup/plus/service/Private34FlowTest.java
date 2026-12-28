// Synthetic providers, no network or actual user data.
package sms.backup.plus.service;

import android.content.*;
import android.database.*;
import android.net.Uri;
import com.sun.mail.iap.Response;
import com.sun.mail.imap.AppendUID;
import com.sun.mail.imap.protocol.IMAPProtocol;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.io.FileInputStream;
import java.util.*;
import sms.backup.plus.mail.DataType;
import sms.backup.plus.service.MessageFilter.Row;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.Private34RulesTest.*;
import static sms.backup.plus.service.FilterRules.Reason.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Private34FlowTest {
    static final long M=T/1000*1000;
    static final String NOTICE="This is an automated message. Your ride is ready.";
    public static class Provider extends ArchiveFlowTest.FakeProvider {
        List<Object[]> data=new ArrayList<>();
        int parts;
        boolean missing;
        void add(int id,String peer,long ms,int type,String body){
            data.add(new Object[]{id,peer,ms,type,body,"17",1,0,0,"+15551234"});
        }
        @Override public Cursor query(Uri uri,String[] projection,String where,String[] args,String sort){
            if("sms".equals(uri.getAuthority())){
                MatrixCursor c=new MatrixCursor(new String[]{"_id","address","date","type","body","thread_id","read","status","protocol","service_center"});
                String id=uri.getLastPathSegment();
                for(Object[] r:data)if(id==null||id.equals(String.valueOf(r[0])))c.addRow(r);
                return c;
            }
            if("part".equals(uri.getLastPathSegment())){
                parts++;
                MatrixCursor c=new MatrixCursor(new String[]{"_id","ct","cl","text"});
                c.addRow(new Object[]{5,"text/plain","caption.txt",NOTICE});
                return c;
            }
            if(missing&&"15".equals(uri.getLastPathSegment()))return null;
            return super.query(uri,projection,where,args,sort);
        }
    }
    Context ctx;
    Provider sms,mms;
    Device device;
    @Before public void setup(){
        Engine.stop=false;
        ctx=RuntimeEnvironment.getApplication();
        sms=Robolectric.setupContentProvider(Provider.class,"sms");
        mms=Robolectric.setupContentProvider(Provider.class,"mms");
        Vault.prefs(ctx).edit().clear().putString("account",EMAIL).putLong("until",T+600000)
            .putInt("mask",1).putInt("autoMask",1).putLong("auto",T-60000).commit();
        MessageFilter.settings(ctx).edit().clear().commit();
        device=new Device(ctx,EMAIL);
    }
    Row text(long id,long offset,String address,String body){
        return new Row(DataType.SMS,id,T+offset,false,false,body,Collections.singleton(address));
    }
    Engine engine(String mode){return new Engine(ctx,mode,()->false,s->{});}
    @Test public void exactWindowIsAnchoredAtFirstRetainedCopy(){
        RecentNotices n=new RecentNotices(usual);
        Row first=text(1,0,SHORT,FLIGHT);
        assertFalse(n.repeated(null,first));n.retained(first);
        assertFalse(n.repeated(null,first));
        assertTrue(n.repeated(null,text(2,1,SHORT,FLIGHT)));
        assertTrue(n.repeated(null,text(3,299999,SHORT,FLIGHT)));
        assertTrue(n.repeated(null,text(4,300000,SHORT,FLIGHT)));
        Row later=text(5,300001,SHORT,FLIGHT);
        assertFalse(n.repeated(null,later));n.retained(later);
        assertTrue(n.repeated(null,text(6,301000,SHORT,FLIGHT)));
        assertFalse(n.repeated(null,text(7,500,SHORT,FLIGHT)));
    }
    @Test public void identicalSenderAndOriginalBodyAreRequired(){
        RecentNotices n=new RecentNotices(usual);
        String receipt="Your receipt is at https://example.test/orders/AA";
        n.retained(text(1,0,SHORT,receipt));
        assertFalse(n.repeated(null,text(2,2,SHORT,receipt.toLowerCase(Locale.US))));
        assertFalse(n.repeated(null,text(3,3,SHORT,receipt+"2")));
        assertFalse(n.repeated(null,text(4,4,SHORT,receipt+" ")));
        assertFalse(n.repeated(null,text(5,5,"12345",receipt)));
        assertTrue(n.repeated(null,text(6,6,SHORT,receipt)));
        n.retained(text(7,7,LONG,NOTICE));
        assertTrue(n.repeated(null,text(8,8,"5035550134",NOTICE)));
        assertFalse(n.repeated(null,text(9,9,LONG,NOTICE+" Now")));
    }
    @Test public void neverCollapseOrdinaryChatsMediaSentOrTrustedSenders(){
        RecentNotices n=new RecentNotices(usual);
        n.retained(text(1,0,LONG,"On my way!"));
        assertFalse(n.repeated(null,text(2,1,LONG,"On my way!")));
        n.retained(text(3,100,SHORT,NOTICE));
        assertFalse(n.repeated(null,new Row(DataType.SMS,4,T+150,true,false,NOTICE,Collections.singleton(SHORT))));
        assertFalse(n.repeated(null,new Row(DataType.SMS,5,T+200,false,true,NOTICE,Collections.singleton(SHORT))));
        Row group=text(6,225,SHORT,NOTICE);group.audience.addAll(Arrays.asList("123","321"));
        assertFalse(n.repeated(null,group));
        assertFalse(n.repeated(null,new Row(DataType.MMS,7,T+300,false,false,NOTICE,Collections.singleton(SHORT))));
        for(FilterRules r:new FilterRules[]{new FilterRules(FilterRules.ALL,SHORT,"",""),new FilterRules(FilterRules.ALL&~REPEAT.bit(),"","","")}){
            RecentNotices no=new RecentNotices(r);no.retained(text(8,400,SHORT,NOTICE));
            assertFalse(no.repeated(null,text(9,500,SHORT,NOTICE)));
        }
    }
    @Test public void priorMmsLookupsAreLazyAndFailOpen(){
        for(boolean missing:new boolean[]{false,true}){
            mms.missing=missing;mms.parts=0;
            RecentNotices n=new RecentNotices(usual);
            try(Cursor c=device.resolver.query(Uri.parse("content://mms"),null,null,null,"date")){
                assertTrue(c.moveToFirst());n.matched(device.resolver,c,DataType.MMS,M);
            }
            assertEquals(0,mms.parts);
            Row later=new Row(DataType.MMS,17,M+5000,false,false,NOTICE,Collections.singleton("+15035550126"));
            assertEquals(!missing,n.repeated(device.resolver,later));
            assertEquals(missing?0:1,mms.parts);
        }
    }
    @Test public void oldFlagsRemainIntactAndTravelRequiresExplicitConsent(){
        SharedPreferences p=MessageFilter.settings(ctx);
        for(int mask:new int[]{0,1,4,511,2048,2437,4095}){
            p.edit().putInt("maskVersion",33).putInt("mask",mask).commit();
            int actual=MessageFilter.mask(p);
            assertEquals(mask,actual&4095);
            assertEquals(0,actual&TRAVEL.bit());
            assertEquals(mask==0?0:REPEAT.bit(),actual&REPEAT.bit());
            assertEquals((mask&4)==0?0:DISCOUNT.bit()|ACTIVITY.bit(),actual&(DISCOUNT.bit()|ACTIVITY.bit()));
        }
        p.edit().putInt("maskVersion",34).putInt("mask",TRAVEL.bit()).commit();
        assertEquals(TRAVEL.bit(),MessageFilter.mask(p));
    }
    void makeTen(){
        sms.add(1,LONG,T,1,CAMP);
        sms.add(2,LONG,T+10000,2,"I'm here now");
        sms.add(3,SHORT,T+20000,1,FLIGHT);sms.add(4,SHORT,T+23000,1,FLIGHT);
        sms.add(5,SHORT,T+27000,1,FLIGHT);sms.add(6,LONG,T+30000,1,"Good luck tomorrow");
        sms.add(7,LONG,T+39000,1,DEAL);
        sms.add(8,SHORT,T+51000,1,"Your receipt is at https://example.test/A");
        sms.add(9,SHORT,T+60000,1,"Your receipt is at https://example.test/B");
        sms.add(10,LONG,T+91000,1,"School reminder: students return tomorrow");
    }
    @Test public void tenRecordPreviewWithAndWithoutTravel()throws Exception{
        makeTen();
        IMAPProtocol p=mock(IMAPProtocol.class);
        try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(p,idx,s->{})){
            for(boolean travel:new boolean[]{false,true}){
                idx.clearPlan();
                MessageFilter.settings(ctx).edit().putInt("maskVersion",34)
                    .putInt("mask",travel?FilterRules.ALL:FilterRules.DEFAULT).commit();
                Engine scan=engine(Engine.PREVIEW);scan.inspect(DataType.SMS,device,idx,box);
                assertEquals(travel?5:6,idx.total("plan"));
                assertEquals(Integer.valueOf(1),scan.filter.counts.get(ACTIVITY));
                assertEquals(Integer.valueOf(1),scan.filter.counts.get(DISCOUNT));
                if(travel)assertEquals(Integer.valueOf(3),scan.filter.counts.get(TRAVEL));
                else assertEquals(Integer.valueOf(2),scan.filter.counts.get(REPEAT));
                verifyNoInteractions(p);
            }
        }
    }
    @Test public void keepExceptionWorksOnOneRepeatedRecord(){
        makeTen();assertTrue(engine(Engine.FILTER).run());
        try(FilterLog log=new FilterLog(ctx,MessageFilter.MANUAL)){
            assertEquals(2,log.list(0,REPEAT).size());
            FilterLog.Entry one=log.list(0,REPEAT).get(0);
            assertEquals(FLIGHT,MessageFilter.reopen(ctx,one).body);
            assertTrue(MessageFilter.save(ctx,MessageFilter.settings(ctx).edit()
                .putStringSet("exceptions",Collections.singleton(one.fingerprint))));
        }
        Engine rerun=engine(Engine.FILTER);assertTrue(rerun.run());
        assertEquals(Integer.valueOf(1),rerun.filter.counts.get(REPEAT));
    }
    @Test public void heldOrUncertainFirstMessageCannotSuppressAnother()throws Exception{
        sms.add(1,SHORT,T,1,NOTICE);sms.add(2,SHORT,T+3000,1,NOTICE);
        IMAPProtocol p=mock(IMAPProtocol.class);
        try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(p,idx,s->{})){
            assertTrue(idx.reserve(item()));
            Engine e=engine(Engine.PREVIEW);e.inspect(DataType.SMS,device,idx,box);
            assertEquals(1,idx.total("plan"));assertEquals(1,idx.unknown());
            assertTrue(e.filter.counts.isEmpty());verifyNoInteractions(p);
        }
    }
    @Test public void singleAppendThenNewPreviewAndAutomaticRunRememberFirstCopy()throws Exception{
        sms.add(1,SHORT,T,1,FLIGHT);sms.add(2,SHORT,T+3000,1,FLIGHT);sms.add(3,SHORT,T+7000,1,FLIGHT);
        IMAPProtocol p=mock(IMAPProtocol.class);
        when(p.examine("SMS")).thenReturn(info(11));
        when(p.appenduid(eq("SMS"),any(),any(),any())).thenReturn(new AppendUID(5,42));
        when(p.command(startsWith("UID FETCH 42"),isNull())).thenAnswer(i->{
            try(FileInputStream in=new FileInputStream(device.temp)){
                Match.Stamp h=Match.parse(in,-1);
                return new Response[]{row(4,42,headers(h.kind,""+h.ms,h.key)),ok()};
            }
        });
        try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(p,idx,s->{})){
            Engine scan=engine(Engine.PREVIEW);scan.inspect(DataType.SMS,device,idx,box);
            assertEquals(1,idx.total("plan"));
            Engine pilot=engine(Engine.PILOT);pilot.nextRefresh=Long.MAX_VALUE;
            pilot.inspect(DataType.SMS,device,idx,box);assertEquals(1,pilot.written);
            assertEquals(Integer.valueOf(2),pilot.filter.counts.get(REPEAT));assertEquals(0,idx.unknown());
        }
        try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(p,idx,s->{})){
            idx.clearPlan();
            for(String mode:new String[]{Engine.PREVIEW,Engine.AUTO,Engine.APPLY}){
                Engine again=engine(mode);again.nextRefresh=Long.MAX_VALUE;
                again.inspect(DataType.SMS,device,idx,box);
                assertEquals(Integer.valueOf(2),again.filter.counts.get(REPEAT));
                assertEquals(0,idx.total("plan"));assertEquals(0,again.written);
            }
            verify(p,times(1)).appenduid(eq("SMS"),any(),any(),any());
        }
    }
}
