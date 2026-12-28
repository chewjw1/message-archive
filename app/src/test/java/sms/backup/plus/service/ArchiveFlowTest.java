package sms.backup.plus.service;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import com.sun.mail.iap.*;
import com.sun.mail.imap.AppendUID;
import com.sun.mail.imap.protocol.IMAPProtocol;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import sms.backup.plus.mail.DataType;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Synthetic end-to-end provider fixtures. No live network or real account. */
@RunWith(RobolectricTestRunner.class)
public class ArchiveFlowTest {
    public static class FakeProvider extends ContentProvider {
        File media;
        String body="old gap";
        boolean outgoing=false;
        public boolean onCreate(){return true;}
        public String getType(Uri uri){return "image/jpeg";}
        public Uri insert(Uri uri,ContentValues values){throw new AssertionError();}
        public int update(Uri uri,ContentValues values,String where,String[] args){throw new AssertionError();}
        public int delete(Uri uri,String where,String[] args){throw new AssertionError();}
        public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
            return ParcelFileDescriptor.open(media,ParcelFileDescriptor.MODE_READ_ONLY);
        }
        public Cursor query(Uri uri,String[] projection,String where,String[] args,String sort){
            if(uri.getAuthority().equals("sms")){
                assertFalse(sort.toUpperCase(Locale.US).contains("LIMIT"));
                MatrixCursor c=new MatrixCursor(new String[]{"_id","address","date","type","body","thread_id","read","status","protocol","service_center"});
                c.addRow(new Object[]{1,"+15035550126",T-10000,1,body,"17",1,0,0,"+15551234"});
                c.addRow(new Object[]{2,"+15035550126",T,2,"already present","17",1,0,0,"+15551234"});
                return c;
            }
            if("addr".equals(uri.getLastPathSegment())){
                MatrixCursor c=new MatrixCursor(new String[]{"address","type"});
                c.addRow(new Object[]{"+15035550126",outgoing?"151":"137"});return c;
            }
            if("part".equals(uri.getLastPathSegment())){
                MatrixCursor c=new MatrixCursor(new String[]{"_id","ct","cl","text"});
                c.addRow(new Object[]{5,"text/plain","caption.txt","Example caption"});
                c.addRow(new Object[]{6,"image/jpeg","demo.jpg",null});return c;
            }
            MatrixCursor c=new MatrixCursor(new String[]{"_id","date","msg_box","thread_id","m_type","read"});
            c.addRow(new Object[]{15,T/1000,outgoing?2:1,"17",outgoing?128:132,1});
            return c;
        }
    }
    Context ctx;
    Device device;
    FakeProvider mms,sms;
    @Before public void setup()throws Exception{
        ctx=RuntimeEnvironment.getApplication();
        sms=Robolectric.setupContentProvider(FakeProvider.class,"sms");
        mms=Robolectric.setupContentProvider(FakeProvider.class,"mms");
        mms.media=new File(ctx.getCacheDir(),"media.bin");
        try(FileOutputStream f=new FileOutputStream(mms.media)){f.write(new byte[]{1,2,3,4,5,6,7,8});}
        device=new Device(ctx,EMAIL);
        Vault.prefs(ctx).edit().putString("account",EMAIL).putLong("until",T+2000).putInt("mask",1).commit();
    }
    @Test public void phoneOnlyCheckNeedsNoAccountAndReportsVisibleRecords(){
        Vault.prefs(ctx).edit().clear().putInt("mask",3).commit();
        Engine check=new Engine(ctx,Engine.CHECK,()->false,s->{});
        assertTrue(check.run());
        String result=Vault.prefs(ctx).getString("last","");
        assertTrue(result,result.contains("SMS  ·  2 in range"));
        assertTrue(result,result.contains("MMS  ·  1 in range"));
        assertFalse(Vault.prefs(ctx).contains("account"));
        assertFalse(Vault.prefs(ctx).contains("approved"));
    }
    @Test public void changedApprovalCannotWriteEvenBeforeOpeningNetwork(){
        Vault.prefs(ctx).edit().putString("approved","stale").commit();
        Engine write=new Engine(ctx,Engine.APPLY,()->false,s->{});
        assertFalse(write.run());
        assertFalse(Vault.prefs(ctx).contains("approved"));
        assertTrue(Vault.prefs(ctx).getString("last","").contains("Source selection changed"));
    }
    @Test public void mediaInBothDirectionsIsStableAndReadable()throws Exception{
        for(boolean outgoing:new boolean[]{true,false}){
            mms.outgoing=outgoing;
            try(Cursor c=device.rows(DataType.MMS,Match.FIRST,T)){
                c.moveToFirst();
                Device.Prepared q=device.prepare(c,DataType.MMS,T/1000*1000);
                assertNotNull(q);
                assertEquals(q.stamp.key,device.prepare(c,DataType.MMS,T/1000*1000).stamp.key);
                q.save(device.temp);
                String wire=new String(java.nio.file.Files.readAllBytes(device.temp.toPath()),java.nio.charset.StandardCharsets.US_ASCII);
                assertTrue(wire.contains("demo.jpg"));
                assertTrue(wire.contains("AQIDBAUGBwg="));
                assertEquals("MMS",parse(wire).kind);
            }
        }
    }
    @Test public void missingMediaIsNeverSilentlyBlank()throws Exception{
        try(Cursor c=device.rows(DataType.MMS,Match.FIRST,T)){
            c.moveToFirst();
            Device.Prepared q=device.prepare(c,DataType.MMS,T/1000*1000);
            assertTrue(mms.media.delete());
            assertThrows(IOException.class,()->q.save(device.temp));
            assertThrows(IOException.class,()->device.prepare(c,DataType.MMS,T/1000*1000));
        }
    }
    @Test public void backfillOneOlderGapAndRecheckWithoutDuplicates()throws Exception{
        IMAPProtocol p=mock(IMAPProtocol.class);
        when(p.examine("SMS")).thenReturn(info(10));
        when(p.appenduid(eq("SMS"),any(),any(),any())).thenReturn(new AppendUID(5,41));
        try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(p,idx,s->{})){
            idx.page("Archive",9,99,1,1,Collections.singletonList(parse(headers("SMS",""+T,null))));
            Engine scan=new Engine(ctx,Engine.PREVIEW,()->false,s->{});
            scan.inspect(DataType.SMS,device,idx,box);
            assertEquals(1,idx.total("plan"));
            assertTrue(scan.candidateBytes>0);assertEquals(0,scan.mediaCandidates);
            verifyNoInteractions(p);
            Engine write=new Engine(ctx,Engine.APPLY,()->false,s->{});
            write.nextRefresh=Long.MAX_VALUE;
            sms.body="changed after approval";
            write.inspect(DataType.SMS,device,idx,box);
            verifyNoInteractions(p);
            sms.body="old gap";
            when(p.command(startsWith("UID FETCH 41"),isNull())).thenAnswer(i->{
                Match.Stamp h=Match.parse(new FileInputStream(device.temp),-1);
                return new Response[]{row(3,41,headers(h.kind,""+h.ms,h.key)),ok()};
            });
            write.inspect(DataType.SMS,device,idx,box);
            assertEquals(1,write.written);
            write.inspect(DataType.SMS,device,idx,box);
            assertEquals(1,write.written);
            idx.clearPlan();
            scan.inspect(DataType.SMS,device,idx,box);
            assertEquals(0,idx.total("plan"));
            verify(p,times(1)).appenduid(eq("SMS"),any(),any(),any());
        }
    }
}
