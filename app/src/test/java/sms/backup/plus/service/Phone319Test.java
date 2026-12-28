// SMS Backup+ Private 3.19. Synthetic Android MMS provider, encrypted thumbnail cache and IMAP.
package sms.backup.plus.service;
import android.app.Application;
import android.graphics.Bitmap;
import android.net.NetworkCapabilities;
import androidx.work.NetworkType;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.*;
import static sms.backup.plus.service.ArchiveSafetyTest.*;
import static sms.backup.plus.service.History.PHOTO;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Phone319Test {
    Media38Test f=new Media38Test();
    PreviewCache cache;
    Application app;
    String scope;
    @Before public void init()throws Exception{
        f.init();app=RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_SMS);
        Vault.prefs(app).edit().clear().putString("account",EMAIL).putString("sealed","test")
            .putInt("browse.photo.network",1).commit();
        scope=GroupWorker.session(Vault.prefs(app));cache=Browse314Test.cache(app,EMAIL);
        try(FileOutputStream out=new FileOutputStream(f.provider.media)){
            assertTrue(Gallery3181Test.picture(9).compress(Bitmap.CompressFormat.JPEG,90,out));
        }
    }
    @After public void clean(){f.phone.temp.delete();PreviewCache.clear(app,EMAIL);}
    Threads.Item row(Device.Prepared p)throws Exception{
        Letter m=Letter.parse("440",Files.readAllBytes(f.phone.temp.toPath()));
        assertTrue(m.issue,m.complete);assertTrue(m.rolesVerified);assertTrue(m.bodyVerified);
        Threads.Item item=new Threads.Item();
        item.kind=m.header.kind;item.id=m.id;item.ms=m.header.ms;item.address=m.header.address;
        item.detail=m.header.detail;item.key=m.header.key;assertEquals(p.stamp.key,item.key);
        return item;
    }
    @Test public void identicalPhonePhotoRequiresNoLoginOrTemporaryFileAndRefusesEdits()throws Exception{
        Device.Prepared upload=f.pass(true);Threads.Item item=row(upload);
        byte[] untouched=Files.readAllBytes(f.phone.temp.toPath());
        try(LetterReader reader=new LetterReader(app,EMAIL)){
            int before=f.provider.opens;
            assertArrayEquals(Files.readAllBytes(f.provider.media.toPath()),reader.photo(item).bytes);
            assertEquals(before+1,f.provider.opens);
            assertNotNull(new LocalScreen.PhotoBatch().read(reader,item));
            assertArrayEquals(Files.readAllBytes(f.provider.media.toPath()),reader.attachment(item,0).bytes);
            assertArrayEquals(untouched,Files.readAllBytes(f.phone.temp.toPath()));
            item.address="different";assertNull(reader.local(item,PHOTO));
            item=row(upload);item.detail="Sent";assertNull(reader.local(item,PHOTO));
            item=row(upload);item.key="";assertNull(reader.local(item,PHOTO));
            item=row(upload);item.ms+=1000;assertNull(reader.local(item,PHOTO));
            item=row(upload);Files.write(f.provider.media.toPath(),new byte[]{7,9});
            assertNull(reader.local(item,PHOTO));assertArrayEquals(untouched,Files.readAllBytes(f.phone.temp.toPath()));
            Vault.prefs(app).edit().putString("nonce","changed-login").commit();
            final Threads.Item changed=item;assertThrows(Match.Stop.class,()->reader.local(changed,PHOTO));
        }
    }
    @Test public void permissionRevocationAndDisabledModeCannotFillCache()throws Exception{
        Device.Prepared upload=f.pass(true);Threads.Item r=row(upload);
        shadowOf(app).denyPermissions(android.Manifest.permission.READ_SMS);
        assertNull(LocalMedia.find(app,EMAIL,r,PHOTO));
        assertTrue(cache.enabled());
        Vault.prefs(app).edit().putInt("browse.photo.network",2).commit();assertFalse(cache.enabled());
        assertNotNull(LocalMedia.staged(f.phone.temp,upload.stamp));
        assertNull(LocalMedia.staged(f.phone.temp,new Match.Stamp("MMS",r.ms,Match.sha("different"))));
        assertThrows(Device.Large.class,()->new Device.Capture().write(new byte[LocalMedia.LIMIT+1]));
    }
    @Test public void stagedPhotoIsPublishedUnderConfirmedGmailIdWithoutAnotherProviderRead()throws Exception{
        Device.Prepared p=f.pass(true);row(p);int reads=f.provider.opens;
        HistoryWire313Test wire=new HistoryWire313Test();
        String reply=WireTest.examine(0,1)+"+ Ready\r\nA1 OK [APPENDUID 5 12125] appended\r\n"+
            WireTest.fetch(2,2,12125,headers("MMS",""+p.stamp.ms,p.stamp.key)).replace("UID 12125 BODY","UID 12125 X-GM-MSGID 440 BODY");
        try(Index index=new Index(app,EMAIL);Mailbox m=new Mailbox(wire.script(reply).p,index,x->{})){
            m.previews=cache;assertNull(cache.get("440",PHOTO));assertTrue(m.write(p.stamp,f.phone.temp));
            assertEquals(0,index.unknown());assertTrue(index.has(p.stamp.slot));
            assertTrue(wire.sent.toString("US-ASCII").contains("] X-GM-MSGID)"));
            assertNotNull(cache.get("440",PHOTO));assertNull(cache.get("12125",PHOTO));
            assertEquals(reads,f.provider.opens);
        }
    }
    @Test public void badReceiptCannotCreateThumbnailOrAuthorizeReplay()throws Exception{
        Device.Prepared p=f.pass(true);HistoryWire313Test wire=new HistoryWire313Test();
        String reply=WireTest.examine(0,1)+"+ Ready\r\nA1 OK [APPENDUID 5 19] appended\r\n"+
            WireTest.fetch(2,2,19,headers("MMS",""+p.stamp.ms,Match.sha("other"))).replace("UID 19 BODY","UID 19 X-GM-MSGID 440 BODY");
        try(Index index=new Index(app,EMAIL);Mailbox m=new Mailbox(wire.script(reply).p,index,x->{})){
            m.previews=cache;assertThrows(Exception.class,()->m.write(p.stamp,f.phone.temp));
            assertEquals(1,index.unknown());assertNull(cache.get("440",PHOTO));assertFalse(index.reserve(p.stamp));
        }
    }
    @Test public void backgroundJobIsOptInAndScopeChargingWifiOnly(){
        var prefs=Vault.prefs(app);assertFalse(WarmWorker.enabled(prefs,scope));
        prefs.edit().putBoolean(WarmWorker.ON,true).commit();assertTrue(WarmWorker.enabled(prefs,scope));
        var spec=WarmWorker.request(scope).getWorkSpec();
        assertTrue(spec.constraints.requiresCharging());assertTrue(spec.constraints.requiresStorageNotLow());
        assertEquals(NetworkType.UNMETERED,spec.constraints.getRequiredNetworkType());
        assertEquals(scope,spec.input.getString("scope"));assertEquals(1,spec.input.getKeyValueMap().size());
        NetworkCapabilities nc=org.robolectric.shadows.ShadowNetworkCapabilities.newInstance();
        shadowOf(nc).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(nc).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        shadowOf(nc).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        assertTrue(WarmWorker.allowed(nc,true));assertFalse(WarmWorker.allowed(nc,false));
        shadowOf(nc).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        assertFalse(WarmWorker.allowed(nc,true));
        shadowOf(nc).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        shadowOf(nc).removeTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        shadowOf(nc).addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR);
        assertFalse(WarmWorker.allowed(nc,true));
        prefs.edit().putInt("browse.photo.network",2).commit();assertFalse(WarmWorker.enabled(prefs,scope));
        prefs.edit().putInt("browse.photo.network",0).putString("nonce","x").commit();assertFalse(WarmWorker.enabled(prefs,scope));
    }
    @Test public void boundedWarmSkipsHitsAndCannotWriteAfterClear()throws Exception{
        assertEquals(256L<<20,PreviewCache.MAX_BYTES);assertEquals(8192,PreviewCache.MAX_FILES);
        List<Threads.Item> rows=new ArrayList<>();for(int i=0;i<9;i++){
            var item=RangeVideo314Test.row();item.id="111"+i;rows.add(item);
        }
        cache.put("1110",PHOTO,Gallery3181Test.picture(9));
        AtomicInteger reads=new AtomicInteger();
        try(LetterReader reader=new LetterReader(app,EMAIL)){
            String through=WarmWorker.populate(rows,cache,()->{},reader,(r,b)->{
                assertNotEquals("1110",r.id);reads.incrementAndGet();assertTrue(b.reserve(6<<20));
                return Gallery3181Test.picture(12);
            });
            assertEquals("1113",through);assertEquals(3,reads.get());assertNotNull(cache.get("1113",PHOTO));assertNull(cache.get("1114",PHOTO));
            WarmWorker.populate(rows,cache,()->{},reader,(r,b)->{PreviewCache.clear(app,EMAIL);return Gallery3181Test.picture(13);});
            assertFalse(cache.current());assertFalse(cache.entry("1114",PHOTO).exists());
        }
    }
}
