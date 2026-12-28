// Synthetic local provider fixtures for Private 2. Apache 2.0.
package sms.backup.plus.service;

import android.app.AppOpsManager;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.time.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import sms.backup.plus.service.RcsInspector.Access;
import sms.backup.plus.service.RcsInspector.Baseline;
import sms.backup.plus.service.RcsInspector.Report;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class RcsInspectorTest {
    static final long NOW=Instant.parse("2026-09-15T21:26:12Z").toEpochMilli();
    static final String SECRET="vivid private words";
    public static class Provider extends ContentProvider {
        boolean after,refuse,absent,unlabeled,partFailure,rejectHints,requestBody;
        int extraRows=0,parts=0,opens=0;
        File sample;
        public boolean onCreate(){return true;}
        public String getType(Uri u){return "application/octet-stream";}
        public Uri insert(Uri u,ContentValues c){throw new AssertionError("insert");}
        public int delete(Uri u,String s,String[] w){throw new AssertionError("delete");}
        public int update(Uri u,ContentValues c,String s,String[] w){throw new AssertionError("update");}
        public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{
            assertEquals("r",mode);opens++;
            if(u.getLastPathSegment().equals("11"))throw new FileNotFoundException();
            return ParcelFileDescriptor.open(sample,ParcelFileDescriptor.MODE_READ_ONLY);
        }
        static void row(MatrixCursor c,String[] all,Object...values){
            Object[] selected=new Object[c.getColumnCount()];
            for(int i=0;i<selected.length;i++){
                int j=Arrays.asList(all).indexOf(c.getColumnName(i));
                if(j<0)throw new IllegalArgumentException("unknown column");
                selected[i]=values[j];
            }
            c.addRow(selected);
        }
        public Cursor query(Uri u,String[] projection,String where,String[] args,String order){
            if(refuse)throw new SecurityException("test denial");
            if(absent)return null;
            boolean sms="sms".equals(u.getAuthority());
            if("part".equals(u.getLastPathSegment())){
                parts++;
                if(partFailure)return null;
                String[] cols={"_id","ct","text"};
                MatrixCursor c=new MatrixCursor(projection==null?cols:projection);
                if(c.getColumnIndex("text")>=0)requestBody=true;
                int id=Integer.parseInt(u.getPathSegments().get(0));
                row(c,cols,9,"text/plain",id==20?SECRET:"A different text");
                if(id==20){
                    row(c,cols,10,"image/jpeg",null);
                    row(c,cols,11,"video/mp4",null);
                    row(c,cols,12,"application/smil",null);
                    row(c,cols,13,"text/plain",SECRET);
                }
                return c;
            }
            String[] cols=sms?new String[]{"_id","date","type","body","protocol"}:
                unlabeled?new String[]{"_id","date","msg_box"}:new String[]{"_id","date","msg_box","restricted","is_rcs","transport"};
            MatrixCursor c=new MatrixCursor(projection==null?cols:projection);
            if("_id = ?".equals(where))return c;
            assertTrue(where.contains("date <= ?"));
            assertTrue(where.contains(sms?"type IN (1,2)":"msg_box IN (1,2)"));
            if(rejectHints&&c.getColumnIndex("is_rcs")>=0)throw new IllegalArgumentException("optional field");
            assertNotNull(projection);
            if(sms){
                if(c.getColumnIndex("body")>=0)requestBody=true;
                row(c,cols,4,NOW-18000,1,"SMS sample",0);
                row(c,cols,5,NOW-12000,2,"old sample",0);
            }else{
                if(after)row(c,cols,19,NOW/1000-25,2,1,0,"rcs");
                row(c,cols,20,NOW/1000-20,1,1,0,"mms");
                row(c,cols,21,NOW/1000-15,2,0,1,"unknown");
                if(after)row(c,cols,22,NOW/1000+20,1,0,0,"mms");
                for(int i=0;i<extraRows;i++)row(c,cols,30+i,NOW/1000-10,1,0,0,"mms");
            }
            return c;
        }
    }
    static Provider register(Context ctx,String name)throws Exception{
        Provider p=Robolectric.setupContentProvider(Provider.class,name);
        p.sample=new File(ctx.getCacheDir(),"fixture");
        try(FileOutputStream o=new FileOutputStream(p.sample)){o.write(123);}
        return p;
    }
    Context context;
    Provider sms,mms;
    CancellationSignal cancel;
    RcsInspector scan;
    SharedPreferences prefs;
    @Before public void init()throws Exception{
        context=RuntimeEnvironment.getApplication();
        prefs=context.getSharedPreferences("visibility_only",0);prefs.edit().clear().commit();
        sms=register(context,"sms");mms=register(context,"mms");
        cancel=new CancellationSignal();
        scan=new RcsInspector(context,cancel,v->{});
    }
    private Report first(){return scan.inspect(NOW,null,Access.DEFAULT);}
    @Test public void noAssumptionFromMmsOrRestrictions(){
        Report a=first();
        assertTrue(a.text(),a.complete());
        assertEquals(1,a.mms.tagged);assertEquals(1,a.mms.restricted);assertEquals(2,a.mms.total());
        assertEquals(1,a.sms.sent);assertEquals(1,a.sms.received);
        assertFalse(a.text().contains(SECRET));
        assertFalse(sms.requestBody);assertFalse(mms.requestBody);
        assertFalse(Vault.prefs(context).contains("sealed"));
    }
    @Test public void missingFlagsDoNotImplyNoRcs(){
        mms.unlabeled=true;Report r=first();
        assertTrue(r.complete());assertEquals(2,r.mms.total());assertEquals(0,r.mms.tagged);
        assertTrue(r.labels().contains("No explicit"));assertTrue(r.labels().contains("omitted restriction status"));
    }
    @Test public void restrictedColumnDeniedFallsBackToMinimalProjection(){
        mms.rejectHints=true;Report r=first();
        assertTrue(r.complete());assertEquals(2,r.mms.total());assertEquals(0,r.mms.tagged);
    }
    @Test public void beforeAndAfterFiltersOutNewArrivals(){
        Report prior=first();Baseline.save(prefs,prior);
        Baseline fixed=Baseline.load(prefs);
        mms.after=true;Report r=scan.inspect(NOW+30000,fixed,Access.ALLOWED);
        assertEquals(4,r.mms.total());assertEquals(3,r.mms.before);
        assertEquals(2,r.mms.tagged);assertEquals(2,r.mms.restricted);
        assertEquals("+0 SMS   ·   +1 MMS",fixed.delta(r));assertEquals(2,Baseline.load(prefs).mms);
        assertFalse(prefs.getAll().toString().contains(SECRET));
    }
    @Test public void mediaReportedWithUnreadableSample(){
        Report a=first();assertEquals(2,a.media.sampled);assertEquals(1,a.media.readable);
        assertEquals(1,a.media.unreadable);assertEquals(1,a.media.images);assertEquals(1,a.media.videos);
        assertEquals(2,mms.opens);
    }
    @Test public void samplingIsBounded(){
        mms.extraRows=25;Report a=first();
        assertEquals(27,a.mms.total());assertEquals(RcsInspector.SAMPLE,mms.parts);
        assertEquals(0,mms.opens);
    }
    @Test public void missingProviderIsNeverSavedAsAnEmptyBaseline(){
        sms.absent=true;Report a=first();assertFalse(a.complete());assertFalse(a.sms.ok());assertTrue(a.mms.ok());
        assertThrows(IllegalArgumentException.class,()->Baseline.save(prefs,a));
        assertNull(Baseline.load(prefs));
    }
    @Test public void refusedPermissionIsActionable(){
        mms.refuse=true;Report a=first();
        assertFalse(a.complete());assertTrue(a.mms.summary().contains("denied"));
    }
    @Test public void phraseMatchesOnlyOnceForMultipleParts(){
        RcsInspector.Test r=scan.find(LocalDate.parse("2026-09-15"),ZoneOffset.UTC,"VIVID private");
        assertEquals(1,r.matches);assertTrue(r.summary().contains("MMS"));assertTrue(r.summary().contains("received"));
        assertFalse(r.summary().contains("private"));assertEquals(0,mms.opens);
        assertEquals(0,scan.find(LocalDate.parse("2026-09-16"),ZoneOffset.UTC,SECRET).matches);
        assertEquals(1,scan.find(LocalDate.parse("2026-09-15"),ZoneOffset.UTC,"SMS sample").matches);
        assertEquals(0,prefs.getAll().size());
    }
    @Test public void failedPartsAreInconclusive(){
        mms.partFailure=true;
        assertEquals(2,first().media.failed);
        assertTrue(scan.find(LocalDate.parse("2026-09-15"),ZoneOffset.UTC,SECRET).summary().contains("Inconclusive"));
    }
    @Test public void cancellationDoesNotWrite(){
        cancel.cancel();assertThrows(OperationCanceledException.class,this::first);assertNull(Baseline.load(prefs));
    }
    @Test public void appOpsDistinguishesUnknownAndDenied(){
        assertEquals(Access.ALLOWED,RcsInspector.mode(AppOpsManager.MODE_ALLOWED));
        assertEquals(Access.DENIED,RcsInspector.mode(AppOpsManager.MODE_ERRORED));
        assertEquals(Access.DEFAULT,RcsInspector.mode(AppOpsManager.MODE_DEFAULT));
        assertEquals(Access.UNKNOWN,RcsInspector.mode(12000));
        assertEquals(Access.FOREGROUND,RcsInspector.mode(AppOpsManager.MODE_FOREGROUND));
    }
    @Test public void markersRequireExplicitEvidence(){
        assertFalse(RcsInspector.marker("protocol","1"));assertFalse(RcsInspector.marker("transport","MMS"));
        assertFalse(RcsInspector.marker("rcs_message_id","-1"));assertTrue(RcsInspector.marker("is_rcs","true"));
        assertTrue(RcsInspector.marker("transport","RCS"));assertTrue(RcsInspector.marker("rcs_message_id","A32"));
    }
}
