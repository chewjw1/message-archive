// Private v3.8, synthetic provider and MIME fidelity tests, Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import javax.mail.Multipart;
import javax.mail.Session;
import javax.mail.internet.MimeMessage;
import org.json.JSONArray;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import sms.backup.plus.mail.DataType;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Media38Test {
    static final long MS=T/1000*1000;
    static final byte[] PHOTO={1,2,3,4,5,6,7,8};
    public static class Fixture extends ArchiveFlowTest.FakeProvider {
        int addresses,parts,opens;
        String subject="照片 🍃\r\nX-Injected: hello";
        boolean missingType,optional,invalidAddress,carrier;
        @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
            opens++;return super.openFile(uri,mode);
        }
        @Override public Cursor query(Uri u,String[] proj,String where,String[] args,String sort){
            if("addr".equals(u.getLastPathSegment())){
                addresses++;
                if(invalidAddress)return new MatrixCursor(new String[]{"address"});
                return super.query(u,proj,where,args,sort);
            }
            if("part".equals(u.getLastPathSegment())){
                parts++;
                if(missingType)return new MatrixCursor(new String[]{"_id","text"});
                if(optional){
                    MatrixCursor c=new MatrixCursor(new String[]{"_id","ct"});
                    c.addRow(new Object[]{6,"image/jpeg"});return c;
                }
                MatrixCursor c=new MatrixCursor(new String[]{"_id","ct","cl","text","seq"});
                c.addRow(new Object[]{4,"application/smil",null,null,-1});
                c.addRow(new Object[]{5,"text/plain","caption.txt","Example caption",7});
                c.addRow(new Object[]{6,"image/jpeg","demo.jpg",null,3});
                return c;
            }
            if(carrier){
                MatrixCursor verified=new MatrixCursor(new String[]{"_id","date","msg_box","thread_id","m_type","read","sub","m_id","tr_id"});
                verified.addRow(new Object[]{15,T/1000,1,"17",132,1,subject,"mms-fixture","transaction-fixture"});
                return verified;
            }
            MatrixCursor c=new MatrixCursor(new String[]{"_id","date","msg_box","thread_id","m_type","read","sub"});
            c.addRow(new Object[]{15,T/1000,1,"17",132,1,subject});return c;
        }
    }
    Context ctx;
    Fixture provider;
    Device phone;
    @Before public void init() throws Exception {
        ctx=RuntimeEnvironment.getApplication();
        provider=Robolectric.setupContentProvider(Fixture.class,"mms");
        provider.media=new File(ctx.getCacheDir(),"synthetic.bin");
        Files.write(provider.media.toPath(),PHOTO);
        phone=new Device(ctx,EMAIL);
        phone.temp.delete();
    }
    Device.Prepared pass(boolean stage)throws Exception{
        try(Cursor c=phone.rows(DataType.MMS,Match.FIRST,T)){
            assertTrue(c.moveToFirst());
            MessageFilter.Row r=MessageFilter.read(phone.resolver,c,DataType.MMS,MS);
            return phone.prepare(c,DataType.MMS,MS,phone.describe(c,r),stage);
        }
    }
    private static String decoded(MimeMessage message,String name)throws Exception{
        StringBuilder b=new StringBuilder();
        for(int i=1;;i++){
            String part=message.getHeader(name+(i==1?"":"-"+i),null);
            if(part==null)break;
            assertTrue(part.length()<=720);
            b.append(part);
        }
        return new String(Base64.getDecoder().decode(b.toString()),StandardCharsets.UTF_8);
    }
    @Test public void oneMetadataSnapshotAndOnePhotoReadPerPassWithPreservedEnvelope()throws Exception{
        Device.Prepared preview=pass(false);
        assertFalse(phone.temp.exists());
        Device.Prepared upload=pass(true);
        assertEquals(preview.stamp.key,upload.stamp.key);
        assertEquals(preview.metadata,upload.metadata);
        assertEquals(64,upload.metadata.length());
        upload.save(phone.temp);
        assertEquals(2,provider.opens);assertEquals(2,provider.addresses);assertEquals(2,provider.parts);
        try(InputStream input=new FileInputStream(phone.temp)){
            MimeMessage m=new MimeMessage(Session.getInstance(new Properties()),input);
            assertEquals(upload.hash,m.getHeader("X-Archive-Body-SHA256",null));
            assertEquals(upload.metadata,m.getHeader("X-Archive-MMS-Metadata-SHA256",null));
            assertNull(m.getHeader("X-Injected"));
            assertEquals(provider.subject,decoded(m,"X-Archive-MMS-Subject-B64"));
            assertEquals("1",m.getHeader("X-Archive-MMS-SMIL-Skipped",null));
            JSONArray sequence=new JSONArray(decoded(m,"X-Archive-MMS-Sequence-B64"));
            assertEquals("7",sequence.getString(0));assertEquals("3",sequence.getString(1));
            JSONArray address=new JSONArray(decoded(m,"X-Archive-MMS-Roles-B64")).getJSONArray(0);
            assertEquals("137",address.getString(0));assertEquals("+15035550126",address.getString(1));
            Multipart body=(Multipart)m.getContent();
            assertEquals(2,body.getCount());
            assertEquals("Example caption",body.getBodyPart(0).getContent().toString().trim());
            try(InputStream in=body.getBodyPart(1).getInputStream()){assertArrayEquals(PHOTO,in.readAllBytes());}
        }
    }
    @Test public void changedSubjectKeepsV3BodyKeyButChangesApprovalAndSurvivesLongHeader()throws Exception{
        Device.Prepared first=pass(false);
        provider.subject="測試 abc".repeat(200);
        Device.Prepared next=pass(true);next.save(phone.temp);
        assertEquals(first.stamp.key,next.stamp.key);
        assertNotEquals(first.metadata,next.metadata);
        try(InputStream in=new FileInputStream(phone.temp)){
            assertEquals(provider.subject,decoded(new MimeMessage(Session.getInstance(new Properties()),in),
                    "X-Archive-MMS-Subject-B64"));
        }
    }
    @Test public void mediaChangeBetweenPassesInvalidatesApprovalAndTamperBlocksStaging()throws Exception{
        Device.Prepared first=pass(false);
        Files.write(provider.media.toPath(),new byte[]{9,10,11});
        Device.Prepared next=pass(true);
        assertNotEquals(first.stamp.key,next.stamp.key);
        try(RandomAccessFile file=new RandomAccessFile(phone.temp,"rw")){
            file.seek(file.length()-1);file.write(1);
        }
        assertThrows(Device.Storage.class,()->next.save(phone.temp));
        assertFalse(phone.temp.exists());
    }
    @Test public void missingProviderMediaIsNotTreatedAsLocalDiskExhaustion()throws Exception{
        assertTrue(provider.media.delete());
        IOException e=assertThrows(IOException.class,()->pass(true));
        assertFalse(e instanceof Device.Storage);
        assertFalse(phone.temp.exists());
    }
    @Test public void cacheWriteFailureMustStopTheRun()throws Exception{
        assertTrue(phone.temp.mkdir());
        try{assertThrows(Device.Storage.class,()->pass(true));}
        finally{phone.temp.delete();}
    }
    @Test public void optionalMetadataCanBeMissingButMissingRequiredColumnsFailClosed()throws Exception{
        provider.optional=true;
        Device.Prepared item=pass(true);item.save(phone.temp);
        assertEquals(1,provider.opens);
        provider.missingType=true;
        assertThrows(IllegalArgumentException.class,()->pass(false));
        provider.invalidAddress=true;
        assertThrows(IllegalArgumentException.class,()->pass(false));
    }
    @Test public void overLimitBinaryCannotLeaveAnOversizedStagingFile()throws Exception{
        try(RandomAccessFile f=new RandomAccessFile(provider.media,"rw")){f.setLength(19*1024L*1024L);}
        assertThrows(Device.Large.class,()->pass(true));
        assertFalse(phone.temp.exists());
    }
    @Test public void fullEngineMmsPreviewCanApproveExactlyOneWriteAndBlockChangedSubject()throws Exception{
        Engine.stop=false;
        Vault.prefs(ctx).edit().putString("account",EMAIL).putLong("until",T+2000).putInt("mask",2).apply();
        com.sun.mail.imap.protocol.IMAPProtocol p=mock(com.sun.mail.imap.protocol.IMAPProtocol.class);
        try(Index idx=new Index(ctx,EMAIL);Mailbox box=new Mailbox(p,idx,x->{})){
            new Engine(ctx,Engine.PREVIEW,()->false,x->{}).inspect(DataType.MMS,phone,idx,box);
            assertEquals(1,idx.total("plan"));assertEquals(1,idx.total("plan_meta"));
            String original=provider.subject;provider.subject="changed after preview";
            Engine apply=new Engine(ctx,Engine.APPLY,()->false,x->{});
            apply.nextRefresh=Long.MAX_VALUE;
            apply.inspect(DataType.MMS,phone,idx,box);
            assertFalse(phone.temp.exists());assertEquals(0,apply.written);verifyNoInteractions(p);
            provider.subject=original;
            when(p.examine("SMS")).thenReturn(info(10002));
            when(p.appenduid(eq("SMS"),any(),any(),any())).thenReturn(new com.sun.mail.imap.AppendUID(5,41));
            when(p.command(startsWith("UID FETCH 41"),isNull())).thenAnswer(i->{
                try(FileInputStream in=new FileInputStream(phone.temp)){
                    Match.Stamp h=Match.parse(in,-1);
                    return new com.sun.mail.iap.Response[]{row(3,41,headers(h.kind,""+h.ms,h.key)),ok()};
                }
            });
            apply.inspect(DataType.MMS,phone,idx,box);
            assertEquals(1,apply.written);assertFalse(phone.temp.exists());
            assertEquals(3,provider.opens);assertEquals(3,provider.addresses);assertEquals(3,provider.parts);
            apply.inspect(DataType.MMS,phone,idx,box);
            assertEquals(1,apply.written);verify(p,times(1)).appenduid(eq("SMS"),any(),any(),any());
        }
    }
}
