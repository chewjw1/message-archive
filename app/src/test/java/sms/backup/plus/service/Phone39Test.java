// Private 3.9. Synthetic local phone history. Apache-2.0.
package sms.backup.plus.service;

import android.Manifest;
import android.app.Application;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import sms.backup.plus.mail.DataType;
import sms.backup.plus.preferences.Preferences;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Phone39Test {
    private static final String A="+15035550126",B="+15035550127",ME="+15035550128";
    private static final String CODE="Your verification code is 017381";
    private static final long OLD=1262304000123L;
    private Application app;
    private Private34FlowTest.Provider sms;
    private Media mms;
    public static class Media extends Media38Test.Fixture {
        boolean group;
        @Override public Cursor query(Uri uri,String[] projection,String where,String[] args,String sort){
            if(group&&"addr".equals(uri.getLastPathSegment())){
                MatrixCursor c=new MatrixCursor(new String[]{"address","type"});
                c.addRow(new Object[]{A,137});c.addRow(new Object[]{ME,151});c.addRow(new Object[]{B,151});
                return c;
            }
            return super.query(uri,projection,where,args,sort);
        }
    }
    static class Results implements PhoneInventory.Sink {
        final List<String[]> items=new ArrayList<>();
        String progress="";
        @Override public void check()throws Match.Stop{}
        @Override public void progress(String text){progress=text;}
        @Override public void item(String kind,long ms,String key,String address,String title,String detail,String state)throws Match.Stop{
            items.add(new String[]{kind,""+ms,key,address,title,detail,state});
        }
        String[] row(int pos){return items.get(pos);}
    }
    @Before public void setup()throws Exception{
        app=RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.READ_SMS);
        sms=Robolectric.setupContentProvider(Private34FlowTest.Provider.class,"sms");
        mms=Robolectric.setupContentProvider(Media.class,"mms");
        mms.media=new File(app.getCacheDir(),"fixture.jpg");
        Files.write(mms.media.toPath(),Media38Test.PHOTO);
        MessageFilter.settings(app).edit().clear().commit();
        Vault.prefs(app).edit().clear().putString("account",EMAIL).putString("ready","existing")
            .putInt("mask",4).putLong("from",T).putLong("until",T+1000).commit();
    }
    private Results scan(Results out)throws Exception{
        FutureTask<Results> task=new FutureTask<>(()->{PhoneInventory.scan(app,EMAIL,out);return out;});
        Thread t=new Thread(task,"test-inventory");t.start();
        try{return task.get(20,TimeUnit.SECONDS);}
        catch(ExecutionException e){
            Throwable cause=e.getCause();
            if(cause instanceof Exception)throw (Exception)cause;
            throw (Error)cause;
        }finally{task.cancel(true);}
    }
    @Test public void allDatesAndBothTablesKeepCollisionsWithoutRewritingPreferencesOrStaging()throws Exception{
        sms.add(1,A,OLD,1,"A private sample");
        sms.add(2,B,OLD,2,"A second sample");
        sms.add(3,"12345",T,1,CODE);
        MessageFilter.settings(app).edit().putString("aliases",A+" = Taylor").commit();
        File temp=new File(app.getCacheDir(),"append.tmp");
        byte[] sentinel={51,13,9};Files.write(temp.toPath(),sentinel);
        Map<String,?> vault=Vault.prefs(app).getAll(),filters=MessageFilter.settings(app).getAll();
        String seed=new Preferences(app).getReferenceUid();
        Results out=scan(new Results());
        assertEquals(4,out.items.size());
        assertEquals(""+OLD,out.row(0)[1]);assertEquals(out.row(0)[1],out.row(1)[1]);
        assertEquals("eligible",out.row(0)[6]);assertEquals("eligible",out.row(1)[6]);
        assertEquals(64,out.row(0)[2].length());assertNotEquals(out.row(0)[2],out.row(1)[2]);
        assertEquals("5035550126",out.row(0)[3]);assertEquals("Taylor",out.row(0)[4]);
        assertTrue(out.row(1)[5].contains("Sent"));
        assertEquals("filtered",out.row(2)[6]);assertEquals("",out.row(2)[2]);
        assertEquals("MMS",out.row(3)[0]);assertEquals(""+Media38Test.MS,out.row(3)[1]);
        assertEquals("eligible",out.row(3)[6]);assertEquals(1,mms.opens);
        assertTrue(out.row(3)[5].contains("Received"));assertTrue(out.row(3)[5].contains("MMS or RCS"));
        for(String[] row:out.items)for(String field:row){
            assertFalse(field.contains("017381"));assertFalse(field.contains("sample"));
            assertFalse(field.contains("caption"));assertFalse(field.contains("demo.jpg"));
        }
        assertEquals(vault,Vault.prefs(app).getAll());assertEquals(filters,MessageFilter.settings(app).getAll());
        assertEquals(seed,new Preferences(app).getReferenceUid());
        assertFalse(app.getDatabasePath("archive-"+Match.sha(EMAIL)+".db").exists());
        assertArrayEquals(sentinel,Files.readAllBytes(temp.toPath()));
    }
    @Test public void groupIdentityMatchesUploaderUsingReadOnlyNamesAndSelfExclusion()throws Exception{
        mms.group=true;
        MessageFilter.settings(app).edit().putString("self",ME).putString("aliases",B+" = Finley").commit();
        Device phone=new Device(app,EMAIL);
        String key;
        try(Index idx=new Index(app,EMAIL)){
            idx.db().execSQL("INSERT INTO display_name VALUES(?,?,?,1)",new Object[]{NameBook.digest(NameBook.number(A)),"Rory",OLD});
            assertTrue(idx.reserve(item()));assertTrue(idx.propose(item()));
            phone.names.bind(idx);
            try(Cursor c=phone.rows(DataType.MMS,Match.FIRST,T)){
                assertTrue(c.moveToFirst());
                key=phone.prepare(c,DataType.MMS,Media38Test.MS).stamp.key;
            }
        }
        Results out=scan(new Results());
        assertEquals(1,out.items.size());
        assertEquals(key,out.row(0)[2]);assertTrue(out.row(0)[4].contains("Rory"));assertTrue(out.row(0)[4].contains("Finley"));
        assertTrue(out.row(0)[3].contains("5035550126"));assertTrue(out.row(0)[3].contains("5035550127"));
        assertFalse(out.row(0)[3].contains("5035550128"));assertTrue(out.row(0)[5].contains("Group"));
        try(Index idx=new Index(app,EMAIL)){
            assertEquals(1,idx.unknown());assertEquals(1,idx.total("plan"));assertEquals(1,idx.total("display_name"));
        }
        MessageFilter.settings(app).edit().putBoolean("history",false).commit();
        assertFalse(scan(new Results()).row(0)[4].contains("Rory"));
    }
    @Test public void unreadableRecordsAndInvalidDatesRemainHeld()throws Exception{
        sms.add(1,A,0,1,"Missing date");
        sms.add(2,"",OLD,1,"Missing sender");
        assertTrue(mms.media.delete());
        Results out=scan(new Results());
        assertEquals(3,out.items.size());assertEquals("-1",out.row(0)[1]);
        for(String[] row:out.items){
            assertEquals("held",row[6]);assertEquals("",row[2]);
        }
    }
    @Test public void filteringHappensBeforeOpeningAttachmentsAndHonorsKeepException()throws Exception{
        MessageFilter.settings(app).edit().putString("blocked",A).commit();
        Results out=scan(new Results());assertEquals("filtered",out.row(0)[6]);assertEquals(0,mms.opens);
        Device d=new Device(app,EMAIL);
        try(Cursor c=d.rows(DataType.MMS,Match.FIRST,T)){
            assertTrue(c.moveToFirst());
            String id=MessageFilter.read(d.resolver,c,DataType.MMS,Media38Test.MS).fingerprint();
            MessageFilter.settings(app).edit().putStringSet("exceptions",Collections.singleton(id)).commit();
        }
        assertEquals("eligible",scan(new Results()).row(0)[6]);assertEquals(1,mms.opens);
    }
    @Test public void permissionAndMainThreadChecksPrecedeProviderAccess(){
        assertThrows(IllegalStateException.class,()->PhoneInventory.scan(app,EMAIL,new Results()));
        shadowOf(app).denyPermissions(Manifest.permission.READ_SMS);
        assertThrows(SecurityException.class,()->scan(new Results()));
        assertEquals(0,mms.opens);
    }
    @Test public void cancellationFilterChangeAndSinkErrorsNeverBecomeFakeHolds()throws Exception{
        sms.add(1,A,OLD,1,"Example");
        Results cancelled=new Results(){
            @Override public void check()throws Match.Stop{throw new Match.Stop("Pause");}
        };
        assertEquals("Pause",assertThrows(Match.Stop.class,()->scan(cancelled)).getMessage());
        Results full=new Results(){
            @Override public void item(String k,long ms,String key,String a,String t,String d,String s)throws Match.Stop{
                throw new Match.Stop("Full");
            }
        };
        assertEquals("Full",assertThrows(Match.Stop.class,()->scan(full)).getMessage());
        Results changed=new Results(){
            @Override public void progress(String msg){MessageFilter.settings(app).edit().putString("rev","different").commit();}
        };
        assertTrue(assertThrows(Match.Stop.class,()->scan(changed)).getMessage().contains("filters changed"));
        assertEquals(0,mms.opens);
    }
}
