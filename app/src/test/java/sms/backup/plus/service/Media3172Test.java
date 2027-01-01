// SMS Backup+ Private 3.17.2. Synthetic data only. Apache-2.0.
package sms.backup.plus.service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.View;
import androidx.recyclerview.widget.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;
import static sms.backup.plus.service.Browser310Test.*;
import static sms.backup.plus.service.HistoryWire313Test.*;
import static sms.backup.plus.service.History.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Media3172Test {
    final Browser310Test f=new Browser310Test();
    final String key="d/"+number(0);
    @Before public void setup(){f.setup();f.ui.p.edit().putInt("browse.photo.network",2).commit();}
    @After public void close(){f.after();}
    void seed(int count,boolean known)throws Exception{
        try(Catalog c=new Catalog(f.ui.app,EMAIL)){
            for(int i=1;i<=count+2;i++){
                int person=i>count?1:0;
                c.db().execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(1,?,0,'MMS',?,'',?,?,?,'')",
                    new Object[]{""+i,date(i/4),c.fields.put("addr",number(person)),c.fields.put("title",NAMES[person]),"Received · One-to-one"});
            }
            new InventoryJoin(c,1,ZoneOffset.UTC,()->{}).build(x->{});
            c.put("active",1);c.put("phone",1);c.put("zone","UTC");c.put("date",122);c.put("draft",2);
            try(History h=new History(c)){
                h.prepare(n->{});
                if(known)h.db.execSQL("INSERT INTO parts SELECT id,CASE WHEN r%5=0 THEN 6 ELSE 2 END,1,r%5=0 FROM routes");
            }
        }
    }
    public static class Screen extends HistoryActivity {
        int reads;
        @Override boolean autoMedia(){return false;}
        @Override Bitmap photo(LetterReader client,Threads.Item item,PhotoBatch batch){
            assertNotSame(Looper.getMainLooper(),Looper.myLooper());reads++;
            Bitmap b=Bitmap.createBitmap(60,60,Bitmap.Config.ARGB_8888);b.eraseColor(0xff436981);return b;
        }
    }
    public static class Unmetered extends Screen {
        int opens;
        @Override boolean autoMedia(){return true;}
        @Override HistoryMail browse(int token)throws Exception{
            opens++;
            return new HistoryWire313Test().script("* SEARCH 1 2 3 4\r\nA0 OK ok\r\n"+
                fetch(1,"1",shape("TEXT/PLAIN"))+fetch(2,"2",shape("IMAGE/JPEG"))+
                fetch(3,"3",shape("VIDEO/MP4"))+fetch(4,"4",shape("IMAGE/PNG"))+"A1 OK ok\r\n");
        }
    }
    Intent intent(Class<?> cl){
        return new Intent(f.ui.app,cl).putExtra("mode","media").putExtra("title",NAMES[0])
            .putExtra("scope",Match.sha(EMAIL)).putExtra("key",key).putExtra("year",2011);
    }
    static void settle(HistoryActivity a)throws Exception{
        for(int i=0;i<8;i++){
            shadowOf(Looper.getMainLooper()).idle();
            View v=a.getWindow().getDecorView();
            v.measure(View.MeasureSpec.makeMeasureSpec(786,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1704,View.MeasureSpec.EXACTLY));
            v.layout(0,0,786,1704);
            for(ExecutorService pool:new ExecutorService[]{a.loader,a.checks,a.frames,a.primary,a.secondary})pool.submit(()->{}).get(15,TimeUnit.SECONDS);
        }
        shadowOf(Looper.getMainLooper()).idle();
    }
    @Test public void equalDatesRemainInStableOrderThroughLastPartialPage()throws Exception{
        seed(139,true);
        try(Catalog c=new Catalog(f.ui.app,EMAIL);History h=new History(c)){
            h.prepare(n->{});
            long[] order=h.mediaRows(key,2011,PHOTO);
            assertEquals(139,order.length);assertEquals(27,h.mediaRows(key,0,VIDEO).length);
            assertEquals(0,h.mediaRows(key,2012,PHOTO).length);
            assertEquals(2,h.mediaRows("d/"+number(1),2011,PHOTO).length);
            int next=139;
            for(int i=0;i<139;i+=18)for(Threads.Item row:h.mediaPage(key,2011,PHOTO,order,i,18))assertEquals(""+next--,row.id);
            assertEquals(0,next);
            try{h.mediaPage("d/"+number(1),2011,PHOTO,order,0,18);fail();}catch(IllegalStateException expected){}
        }
    }
    @Test public void flingForwardBackSwitchFilterAndResumeKeepBoundedRows()throws Exception{
        seed(200,true);
        try(ActivityController<Screen> ctrl=Robolectric.buildActivity(Screen.class,intent(Screen.class)).setup()){
            Screen a=ctrl.get();settle(a);
            MediaFeed feed=(MediaFeed)a.gallery.getAdapter();
            assertEquals(200,feed.getItemCount());
            assertNull(f.ui.find(a,"Older"));assertNull(f.ui.find(a,"Newer"));assertNull(f.ui.find(a,"Load more"));
            GridLayoutManager grid=(GridLayoutManager)a.gallery.getLayoutManager();
            for(int pos:new int[]{0,18,39,72,90,120,174,199,45,0,84}){
                grid.scrollToPositionWithOffset(pos,0);settle(a);
                MediaFeed.Tile tile=(MediaFeed.Tile)a.gallery.findViewHolderForAdapterPosition(pos);
                assertNotNull("missing "+pos,tile);assertNotNull("not loaded "+pos,tile.row);
                assertEquals(""+(200-pos),tile.row.id);assertTrue(feed.held()<=MediaFeed.KEEP);
                assertTrue(a.gallery.getChildCount()<40);
            }
            assertEquals(0,a.reads);
            int saved=grid.findFirstVisibleItemPosition();
            ctrl.pause().resume();settle(a);
            assertEquals(saved,((GridLayoutManager)a.gallery.getLayoutManager()).findFirstVisibleItemPosition());
            f.ui.click(a,"Videos");settle(a);assertEquals(40,a.gallery.getAdapter().getItemCount());
            assertNotNull(f.ui.find(a,"In chat"));assertNotNull(f.ui.find(a,"Load video previews"));
            f.ui.click(a,"Photos");settle(a);
            f.ui.click(a,"Load previews");settle(a);
            assertTrue(a.reads>0&&a.reads<40);
            a.gallery.scrollToPosition(108);settle(a);
            for(int i=0;i<a.gallery.getChildCount();i++){
                MediaFeed.Tile tile=(MediaFeed.Tile)a.gallery.getChildViewHolder(a.gallery.getChildAt(i));
                assertNotNull(tile.row);assertEquals(tile.row.id,tile.image.getTag());
            }
            f.ui.ui.capture(a,"media-infinite");
        }
    }
    @Test public void conversationAutoClassificationLeavesPreviewPermissionIntact()throws Exception{
        seed(4,false);
        try(ActivityController<Unmetered> ctrl=Robolectric.buildActivity(Unmetered.class,intent(Unmetered.class)).setup()){
            Unmetered a=ctrl.get();settle(a);
            assertEquals(1,a.opens);assertEquals(2,a.gallery.getAdapter().getItemCount());assertEquals(0,a.reads);
            assertNull(f.ui.find(a,"Check media types"));
            f.ui.click(a,"Videos");settle(a);assertEquals(1,a.gallery.getAdapter().getItemCount());
            f.ui.click(a,"Text only");settle(a);assertEquals(1,a.gallery.getAdapter().getItemCount());
            assertEquals(1,a.opens);assertEquals(0,a.reads);
        }
    }
    @Test public void receivedAndSentStayScopedWhenPagingSwitchingTypesAndResuming()throws Exception{
        seed(160,true);
        try(Catalog c=new Catalog(f.ui.app,EMAIL);History h=new History(c)){
            h.prepare(n->{});h.db.execSQL("UPDATE routes SET dir=1 WHERE r%2=0");
        }
        for(String scope:new String[]{key,""}){
            try(var ctrl=Robolectric.buildActivity(Screen.class,intent(Screen.class).putExtra("key",scope)).setup()){
                Screen a=ctrl.get();settle(a);
                int total=scope.isEmpty()?162:160;
                assertTrue(f.ui.find(a,"All").isSelected());assertEquals(total,a.gallery.getAdapter().getItemCount());
                f.ui.click(a,"Received");settle(a);
                assertTrue(f.ui.find(a,"Received").isSelected());assertEquals(total/2,a.gallery.getAdapter().getItemCount());
                if(scope.isEmpty())f.ui.ui.capture(a,"media-received");
                a.gallery.scrollToPosition(65);settle(a);
                MediaFeed.Tile tile=(MediaFeed.Tile)a.gallery.findViewHolderForAdapterPosition(65);
                assertNotNull(tile);assertEquals(1,tile.getItemId()%2);
                f.ui.click(a,"Videos");settle(a);assertEquals(16,a.gallery.getAdapter().getItemCount());
                ctrl.pause().resume();settle(a);assertTrue(f.ui.find(a,"Received").isSelected());
                f.ui.click(a,"Sent");settle(a);assertEquals(16,a.gallery.getAdapter().getItemCount());
                f.ui.click(a,"Photos");settle(a);assertTrue(f.ui.find(a,"Sent").isSelected());
                for(long r:((MediaFeed)a.gallery.getAdapter()).order)assertEquals(0,r%2);
                f.ui.click(a,"All");settle(a);assertEquals(total,a.gallery.getAdapter().getItemCount());
                assertEquals(0,a.reads);
            }
        }
    }
}
