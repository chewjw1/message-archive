// Private 3.18.1. All messages, images and network timing are synthetic.
package sms.backup.plus.service;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.view.View;
import androidx.recyclerview.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;
import static sms.backup.plus.service.History.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Gallery3181Test {
    final Media3172Test f=new Media3172Test();
    final Design37Test ui=f.f.ui;
    @Before public void setup(){f.setup();PreviewCache.clear(ui.app,EMAIL);}
    @After public void cleanup(){PreviewCache.clear(ui.app,EMAIL);f.close();}
    static Bitmap picture(int n){
        Bitmap image=Bitmap.createBitmap(80,60,Bitmap.Config.ARGB_8888);
        image.eraseColor(0xff200000+n);return image;
    }
    public static class Screen extends HistoryActivity {
        final ConcurrentMap<String,Integer> reads=new ConcurrentHashMap<>();
        final AtomicInteger current=new AtomicInteger(),peak=new AtomicInteger();
        volatile CountDownLatch release,entered;
        volatile boolean unmetered;
        @Override public void onCreate(android.os.Bundle state){
            if(getIntent().getBooleanExtra("two",false)){
                unmetered=true;entered=new CountDownLatch(2);release=new CountDownLatch(1);
            }
            super.onCreate(state);
        }
        @Override boolean autoMedia(){return false;}
        @Override PreviewCache thumbnails(String email){return Browse314Test.cache(this,email);}
        @Override boolean canWarmPhotos(){return unmetered&&!Engine.running.get();}
        @Override Bitmap photo(LetterReader client,Threads.Item item,PhotoBatch batch)throws Exception{
            assertNotSame(Looper.getMainLooper(),Looper.myLooper());
            reads.merge(item.id,1,Integer::sum);
            peak.accumulateAndGet(current.incrementAndGet(),Math::max);
            try{
                CountDownLatch start=entered,gate=release;
                if(start!=null)start.countDown();
                if(gate!=null)assertTrue(gate.await(20,TimeUnit.SECONDS));
                return picture(Integer.parseInt(item.id));
            }finally{current.decrementAndGet();}
        }
    }
    ActivityController<Screen> open(){return Robolectric.buildActivity(Screen.class,f.intent(Screen.class)).setup();}
    private void layout(Screen a,boolean disk,boolean network)throws Exception{
        for(int i=0;i<6;i++){
            shadowOf(Looper.getMainLooper()).idle();
            View root=a.getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(786,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1704,View.MeasureSpec.EXACTLY));
            root.layout(0,0,786,1704);
            a.loader.submit(()->{}).get(10,TimeUnit.SECONDS);
            if(disk)a.frames.submit(()->{}).get(10,TimeUnit.SECONDS);
            if(network){
                a.primary.submit(()->{}).get(10,TimeUnit.SECONDS);
                a.secondary.submit(()->{}).get(10,TimeUnit.SECONDS);
            }
        }
        shadowOf(Looper.getMainLooper()).idle();
    }
    void settle(Screen a)throws Exception{layout(a,true,true);}
    void scroll(Screen a,int at){
        ((GridLayoutManager)a.gallery.getLayoutManager()).scrollToPositionWithOffset(at,0);
    }
    MediaFeed.Tile tile(Screen a,int at){
        MediaFeed.Tile tile=(MediaFeed.Tile)a.gallery.findViewHolderForAdapterPosition(at);
        assertNotNull("position "+at,tile);assertNotNull(tile.row);return tile;
    }
    void assertFrames(Screen a){
        for(int i=0;i<a.gallery.getChildCount();i++){
            MediaFeed.Tile t=(MediaFeed.Tile)a.gallery.getChildViewHolder(a.gallery.getChildAt(i));
            assertNotNull(t.row);assertEquals("matching frame at "+t.position,t.row.id,t.image.getTag());
        }
    }
    @Test public void reverseScrollRestoresSameBitmapWithDiskPausedAndNoNewGmailReads()throws Exception{
        f.seed(240,true);
        try(var ctrl=open()){
            Screen a=ctrl.get();settle(a);
            ui.click(a,"Load previews");settle(a);assertFrames(a);
            Bitmap original=((BitmapDrawable)tile(a,0).image.getDrawable()).getBitmap();
            Map<String,Integer> before=new HashMap<>(a.reads);
            CountDownLatch gate=new CountDownLatch(1);
            Future<?> blocked=a.frames.submit(()->{gate.await(20,TimeUnit.SECONDS);return null;});
            try{
                scroll(a,72);layout(a,false,false);
                assertNull(a.gallery.findViewHolderForAdapterPosition(0));
                scroll(a,0);layout(a,false,false);
                assertFrames(a);
                assertSame(original,((BitmapDrawable)tile(a,0).image.getDrawable()).getBitmap());
                assertEquals(before,a.reads);
            }finally{gate.countDown();blocked.get(10,TimeUnit.SECONDS);}
            settle(a);assertEquals(before,a.reads);
            ctrl.pause();assertEquals(0,a.recent.size());
        }
    }
    @Test public void encryptedHitsBypassStalledGmailAfterPageAndMemoryEviction()throws Exception{
        f.seed(340,true);
        try(var ctrl=open()){
            Screen a=ctrl.get();settle(a);ui.click(a,"Load previews");settle(a);assertFrames(a);
            Set<String> first=new HashSet<>(a.reads.keySet());
            assertNotNull(a.thumbnails(EMAIL).get("340",PHOTO));
            a.entered=new CountDownLatch(1);a.release=new CountDownLatch(1);
            try{
                scroll(a,45);layout(a,true,false);
                assertTrue(a.entered.await(6,TimeUnit.SECONDS));
                for(int at=72;at<=306;at+=18){scroll(a,at);layout(a,true,false);}
                assertEquals(MediaFeed.KEEP,((MediaFeed)a.gallery.getAdapter()).held());
                a.recent.evictAll();
                scroll(a,0);layout(a,true,false);
                assertFrames(a);assertEquals(1,a.current.get());
                assertEquals(first.size()+1,a.reads.size());
            }finally{a.release.countDown();}
            settle(a);assertFrames(a);assertEquals(first.size()+1,a.reads.size());
            for(int total:a.reads.values())assertEquals(1,total);
        }
    }
    @Test public void reattachDuringReadCoalescesAndFilterChangeCannotRepaintRecycledTile()throws Exception{
        f.seed(120,true);
        try(var ctrl=open()){
            Screen a=ctrl.get();settle(a);
            a.entered=new CountDownLatch(1);a.release=new CountDownLatch(1);
            try{
                ui.click(a,"Load previews");layout(a,true,false);
                assertTrue(a.entered.await(6,TimeUnit.SECONDS));
                for(int at:new int[]{54,0,90,0}){scroll(a,at);layout(a,true,false);}
                assertEquals(1,a.reads.size());
            }finally{a.release.countDown();}
            settle(a);assertFrames(a);
            for(int count:a.reads.values())assertEquals(1,count);
            a.entered=new CountDownLatch(1);a.release=new CountDownLatch(1);
            try{
                scroll(a,54);layout(a,true,false);
                assertTrue(a.entered.await(6,TimeUnit.SECONDS));
                ui.click(a,"Videos");layout(a,true,false);
            }finally{a.release.countDown();}
            settle(a);
            assertNotNull(ui.find(a,"Load video previews"));
            for(int at=0;at<a.gallery.getChildCount();at++)assertNull(tile(a,at).image.getTag());
        }
    }
    @Test public void unmeteredAutomaticPhotosUseTwoReadersAndAtMostThreeExtraItems()throws Exception{
        f.seed(160,true);ui.p.edit().putInt("browse.photo.network",0).commit();
        try(var ctrl=Robolectric.buildActivity(Screen.class,f.intent(Screen.class).putExtra("two",true)).setup()){
            Screen a=ctrl.get();
            try{
                layout(a,true,false);
                if(!a.entered.await(4,TimeUnit.SECONDS))fail("Reads "+a.reads.size()+" concurrent "+a.peak.get()+" current "+a.current.get()
                        +" tiles "+a.gallery.getChildCount()+" warm "+a.canWarmPhotos()+" automatic "+PreviewCache.automatic(a));
                assertEquals(2,a.peak.get());
            }finally{a.release.countDown();}
            settle(a);assertFrames(a);
            int visible=a.gallery.getChildCount();
            assertEquals(visible+3,a.reads.size());
            assertTrue(a.reads.containsKey(""+(160-visible-2)));
            assertFalse(a.reads.containsKey(""+(160-visible-3)));
            for(int n:a.reads.values())assertEquals(1,n);
            ui.click(a,"Videos");settle(a);assertEquals(visible+3,a.reads.size());
            assertEquals(0,a.current.get());
        }
    }
    @Test public void tapModeAndMeteredConnectionsDoNotSpeculativelyDownload()throws Exception{
        f.seed(115,true);
        try(var ctrl=open()){
            Screen a=ctrl.get();a.unmetered=true;settle(a);
            scroll(a,45);settle(a);assertEquals(0,a.reads.size());
            ui.click(a,"Load previews");settle(a);assertFrames(a);
            assertEquals(a.gallery.getChildCount(),a.reads.size());
        }
        PreviewCache.clear(ui.app,EMAIL);ui.p.edit().putInt("browse.photo.network",0).commit();
        try(var ctrl=open()){
            Screen a=ctrl.get();settle(a);assertFrames(a);
            assertEquals(a.gallery.getChildCount(),a.reads.size());
            assertEquals(1,a.peak.get());
        }
    }
    @Test public void activeBackupUsesOnlyOneReaderAndNoExtraPhotos()throws Exception{
        f.seed(100,true);ui.p.edit().putInt("browse.photo.network",0).commit();
        Engine.running.set(true);
        try(var ctrl=open()){
            Screen a=ctrl.get();a.unmetered=true;settle(a);
            assertFrames(a);assertEquals(a.gallery.getChildCount(),a.reads.size());
            assertEquals(1,a.peak.get());assertEquals("hold",ui.p.getString(Backfill.TOKEN,""));
        }finally{Engine.running.set(false);}
    }
    @Test public void textOnlyRowsRemainLocalAndBoundedAcrossLongReverseScroll()throws Exception{
        f.seed(310,true);
        try(Catalog c=new Catalog(ui.app,EMAIL);History h=new History(c)){
            h.db.execSQL("UPDATE parts SET bits=1,photos=0,videos=0");
        }
        try(var ctrl=open()){
            Screen a=ctrl.get();settle(a);ui.click(a,"Text only");settle(a);
            for(int pos:new int[]{0,28,45,90,160,241,302,111,0}){
                scroll(a,pos);settle(a);
                MediaFeed.Tile t=tile(a,pos);
                assertEquals(""+(310-pos),t.row.id);assertTrue(t.label.length()>0);
                assertTrue(t.date.length()>0);
                assertTrue(((MediaFeed)a.gallery.getAdapter()).held()<=MediaFeed.KEEP);
            }
            assertTrue(a.reads.isEmpty());
        }
    }
    @Test public void clearDuringReadInvalidatesOldMemoryAndBlocksLatePublication()throws Exception{
        f.seed(120,true);
        try(var ctrl=open()){
            Screen a=ctrl.get();settle(a);ui.click(a,"Load previews");settle(a);assertFrames(a);
            a.entered=new CountDownLatch(1);a.release=new CountDownLatch(1);
            String id;
            try{
                scroll(a,54);layout(a,true,false);
                assertTrue(a.entered.await(6,TimeUnit.SECONDS));
                id=tile(a,54).row.id;assertTrue(PreviewCache.clear(ui.app,EMAIL));
            }finally{a.release.countDown();}
            settle(a);assertNull(a.thumbnails(EMAIL).get(id,PHOTO));assertNull(tile(a,54).image.getTag());
            scroll(a,0);settle(a);assertNull(tile(a,0).image.getTag());
        }
    }
    @Test public void byteLimitAndParallelPhotoAllowanceAreEnforced()throws Exception{
        GalleryPreviews.Memory memory=new GalleryPreviews.Memory(40000);
        memory.put("first",picture(1));memory.put("second",picture(2));
        memory.get("first");memory.put("third",picture(3));
        assertTrue(memory.size()<=40000);assertNull(memory.get("second"));assertNotNull(memory.get("first"));
        LocalScreen.PhotoBatch batch=new LocalScreen.PhotoBatch();
        assertFalse(batch.reserve(MailPart.PHOTO_LIMIT+1));
        ExecutorService threads=Executors.newFixedThreadPool(4);
        try{
            List<Future<Boolean>> checks=new ArrayList<>();
            for(int i=0;i<16;i++)checks.add(threads.submit(()->batch.reserve(MailPart.PHOTO_LIMIT)));
            int count=0;for(Future<Boolean> check:checks)if(check.get())count++;
            assertEquals(3,count);assertFalse(batch.reserve(1));
        }finally{threads.shutdownNow();}
    }
    @Test public void fullDirectoryKeepsBoundAndRetainsMostRecentEntries()throws Exception{
        PreviewCache c=Browse314Test.cache(ui.app,EMAIL);
        File dir=c.entry("999",PHOTO).getParentFile();
        assertTrue(dir.mkdirs()||dir.isDirectory());
        for(int i=0;i<PreviewCache.MAX_FILES;i++){
            File f=new File(dir,"old"+i);assertTrue(f.createNewFile());assertTrue(f.setLastModified(1000L*(i+1)));
        }
        for(int i=1;i<=72;i++)c.put(""+i,PHOTO,picture(i));
        assertTrue(dir.list().length<=PreviewCache.MAX_FILES);
        assertFalse(new File(dir,"old0").exists());assertNotNull(c.get("1",PHOTO));assertNotNull(c.get("72",PHOTO));
    }
}
