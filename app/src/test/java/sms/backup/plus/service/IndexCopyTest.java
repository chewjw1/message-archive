package sms.backup.plus.service;
import org.junit.*;
import org.junit.runner.RunWith;
import android.content.Context;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import java.io.*;
import java.util.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class IndexCopyTest {
    final char[] pw="synthetic passphrase for a test".toCharArray();
    Context ctx;
    ByteArrayOutputStream bytes;
    @Before public void init()throws Exception{
        ctx=RuntimeEnvironment.getApplication();bytes=new ByteArrayOutputStream();
        try(Index idx=new Index(ctx,EMAIL)){
            idx.db().execSQL("WITH RECURSIVE s(n) AS (VALUES (1) UNION ALL SELECT n+1 FROM s WHERE n<1501) INSERT INTO seen SELECT n*2,'SMS',n*1000,'','remote' FROM s");
            idx.page("All Mail",87,9001,8000,7000,Collections.singletonList(new Match.Stamp("SMS",T+100000,"","legacy evidence")));
            idx.observeName(new NameBook.Hint("name-hash","Sample Name"),T);
            idx.observeName(new NameBook.Hint("name-hash","Sample Name"),T+60000);
            assertTrue(idx.reserve(item()));assertTrue(idx.propose(item()));
            IndexCopy.save(idx,EMAIL,pw,bytes,n->{});
        }
        assertTrue(ctx.deleteDatabase("archive-"+Match.sha(EMAIL)+".db"));
    }
    @Test public void encryptedEvidenceRoundTripNeverRestoresApproval()throws Exception{
        assertFalse(bytes.toString("ISO-8859-1").contains("Sample Name"));assertFalse(bytes.toString("ISO-8859-1").contains(EMAIL));
        try(Index idx=new Index(ctx,EMAIL)){
            IndexCopy.restore(idx,EMAIL,pw,new ByteArrayInputStream(bytes.toByteArray()),n->{});
            assertEquals(9001,idx.check("All Mail",87).uid);
            assertEquals(1503,idx.total("seen"));assertEquals("Sample Name",idx.lookupName("name-hash"));
            assertEquals(1,idx.unknown());assertEquals(1,idx.total("legacy"));assertFalse(idx.approved(item()));
            assertFalse(idx.reserve(item()));
            assertThrows(Exception.class,()->IndexCopy.restore(idx,EMAIL,pw,new ByteArrayInputStream(bytes.toByteArray()),n->{}));
            assertEquals(1503,idx.total("seen"));
        }
    }
    @Test public void rejectsIncompleteOrWrongBackupsAtomically()throws Exception{
        try(Index idx=new Index(ctx,EMAIL)){
            byte[] raw=bytes.toByteArray();
            assertThrows(Exception.class,()->IndexCopy.restore(idx,EMAIL,"wrong archive phrase".toCharArray(),new ByteArrayInputStream(raw),n->{}));
            assertThrows(Exception.class,()->IndexCopy.restore(idx,"other@example.test",pw,new ByteArrayInputStream(raw),n->{}));
            assertThrows(Exception.class,()->IndexCopy.restore(idx,EMAIL,pw,new ByteArrayInputStream(raw,0,raw.length-2),n->{}));
            raw[raw.length-7]^=1;
            assertThrows(Exception.class,()->IndexCopy.restore(idx,EMAIL,pw,new ByteArrayInputStream(raw),n->{}));
            assertEquals(0,idx.total("seen"));assertEquals(0,idx.total("checkpoint"));assertEquals(0,idx.total("legacy"));
        }
    }

    @Test public void indexRecoveryAtFullArchiveScale()throws Exception{
        File copy=new File(ctx.getCacheDir(),"synthetic-recovery.sai");
        try(Index idx=new Index(ctx,EMAIL);OutputStream out=new FileOutputStream(copy)){
            idx.db().execSQL("WITH RECURSIVE s(n) AS (VALUES (1) UNION ALL SELECT n+1 FROM s WHERE n<520000) INSERT INTO seen SELECT n*2,'SMS',n*1000,'','remote' FROM s");
            idx.page("All Mail",178,570000,520000,520000,Collections.emptyList());
            assertEquals(520001,IndexCopy.save(idx,EMAIL,pw,out,n->{}));
        }
        assertTrue(ctx.deleteDatabase("archive-"+Match.sha(EMAIL)+".db"));
        try(Index idx=new Index(ctx,EMAIL);InputStream in=new FileInputStream(copy)){
            assertEquals(520001,IndexCopy.restore(idx,EMAIL,pw,in,n->{}));
            assertEquals(520000,idx.total("seen"));assertEquals(570000,idx.check("All Mail",178).uid);
            assertEquals("matched",idx.existing("SMS",520000000L));
            assertFalse(idx.has(Match.slot(false,T)));
        }finally{copy.delete();}
    }
}
