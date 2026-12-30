// Private 3.14, Apache-2.0. No real accounts or personal data.
package sms.backup.plus.service;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.crypto.spec.SecretKeySpec;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;
import static sms.backup.plus.service.History.*;
import static sms.backup.plus.service.HistoryWire313Test.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Browse314Test {
    final Browser310Test f=new Browser310Test();
    final Design37Test ui=f.ui;
    static PreviewCache cache(android.content.Context context,String email){
        return new PreviewCache(context,email,new SecretKeySpec(new byte[32],"AES"));
    }
    private static Bitmap picture(){
        Bitmap b=Bitmap.createBitmap(360,300,Bitmap.Config.ARGB_8888);
        b.eraseColor(0xff326982);return b;
    }
    @Before public void setup()throws Exception{f.setup();f.seed();ui.p.edit().putInt("browse.photo.network",0).commit();PreviewCache.clear(ui.app,EMAIL);}
    @After public void cleanup(){PreviewCache.clear(ui.app,EMAIL);f.after();}
    static View icon(Activity a,String name){
        ArrayList<View> views=new ArrayList<>();
        a.getWindow().getDecorView().findViewsWithText(views,name,View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for(View b:views)if(name.contentEquals(b.getContentDescription())&&b.isShown())return b;
        return null;
    }
    @Test public void oneTapBrowseOpensPeopleAcrossYearsAndReturnsToSettings()throws Exception{
        try(ActivityController<ArchiveActivity> home=Robolectric.buildActivity(ArchiveActivity.class).setup()){
            ArchiveActivity screen=home.get();
            assertNotNull(ui.find(screen,"Details"));ui.click(screen,"Browse");
            org.robolectric.shadows.ShadowActivity.IntentForResult req=shadowOf(screen).getNextStartedActivityForResult();
            Intent target=req.intent;
            assertEquals(ConversationActivity.class.getName(),target.getComponent().getClassName());
            assertTrue(target.getBooleanExtra("browseTab",false));assertFalse(target.hasExtra("year"));
            try(ActivityController<ConversationActivity> ctrl=Robolectric.buildActivity(ConversationActivity.class,target).setup()){
                ConversationActivity a=ctrl.get();f.settle(a);
                assertNotNull(ui.find(a,"All years"));assertNotNull(ui.find(a,"Alex Rivera"));
                assertEquals("Search",new HistoryUi313Test().findEdit(a.root).getHint());assertNull(ui.find(a,"Talk"));assertNotNull(icon(a,"Media"));
                assertTrue(ui.find(a,"Browse").isSelected());ui.ui.capture(a,"browse");
                android.graphics.Rect rect=new android.graphics.Rect();
                assertTrue(icon(a,"Media").getGlobalVisibleRect(rect));assertTrue(rect.width()>=96);
                assertNotNull(icon(a,"Refresh"));
                ui.click(a,"Settings");assertTrue(a.isFinishing());
                assertEquals(Activity.RESULT_OK,shadowOf(a).getResultCode());
                screen.onActivityResult(req.requestCode,Activity.RESULT_OK,shadowOf(a).getResultIntent());
                assertNotNull(ui.find(screen,"Offline access & photos"));
            }
            assertNull(shadowOf(screen).getNextStartedService());
        }
        f.intact();
    }
    @Test public void thumbnailsEncryptedAuthenticatedAccountBoundAndClearInvalidatesOldWriters()throws Exception{
        PreviewCache c=cache(ui.app,EMAIL);Bitmap b=picture();c.put("987",PHOTO,b);
        assertNotNull(c.get("987",PHOTO));assertEquals(360,c.get("987",PHOTO).getWidth());
        File f1=c.entry("987",PHOTO);
        byte[] bytes=Files.readAllBytes(f1.toPath());
        assertNull(android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length));
        Files.write(c.entry("998",PHOTO).toPath(),bytes);assertNull(c.get("998",PHOTO));
        Files.write(c.entry("987",VIDEO).toPath(),bytes);assertNull(c.get("987",VIDEO));
        bytes[15]^=4;Files.write(f1.toPath(),bytes);assertNull(c.get("987",PHOTO));
        c.put("987",PHOTO,b);assertNotNull(c.get("987",PHOTO));
        ui.p.edit().putString("account","other@example.org").commit();
        assertNull(c.get("987",PHOTO));assertNull(cache(ui.app,"other@example.org").get("987",PHOTO));
        ui.p.edit().putString("account",EMAIL).commit();assertTrue(PreviewCache.clear(ui.app,EMAIL));
        c.put("987",PHOTO,b);assertFalse(f1.exists());
        assertNull(cache(ui.app,EMAIL).get("987",PHOTO));
        f.intact();
    }
    @Test public void evictionEnforcesBothDiskAndFileLimits()throws Exception{
        File dir=Files.createTempDirectory(ui.app.getCacheDir().toPath(),"limit").toFile();
        for(int i=0;i<7;i++){
            File f=new File(dir,"item"+i);Files.write(f.toPath(),new byte[17]);assertTrue(f.setLastModified(100000L*(i+1)));
        }
        PreviewCache.trim(dir,5,1000);assertEquals(5,dir.list().length);assertFalse(new File(dir,"item1").exists());
        PreviewCache.trim(dir,5,35);assertEquals(2,dir.list().length);assertTrue(new File(dir,"item5").exists());
        PreviewCache.trim(dir,0,0);assertTrue(dir.delete());
    }
    private void layout(View v){
        v.measure(View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(700,View.MeasureSpec.EXACTLY));
        v.layout(0,0,640,700);
    }
    @Test public void growingRowsAndPrependingKeepTheSamePixelInView()throws Exception{
        TimelineScroll list=new TimelineScroll(ui.app);LinearLayout root=new LinearLayout(ui.app);root.setOrientation(LinearLayout.VERTICAL);
        list.addView(root);List<LinearLayout> bubbles=new ArrayList<>();
        for(int i=0;i<10;i++){
            LinearLayout row=new LinearLayout(ui.app);root.addView(row,new LinearLayout.LayoutParams(-1,200));
            LinearLayout bubble=new LinearLayout(ui.app);row.addView(bubble);bubbles.add(bubble);
        }
        View anchor=(View)bubbles.get(3).getParent();
        list.bind(bubbles,null,false);layout(list);list.scrollTo(0,651);
        assertEquals(-51,anchor.getTop()-list.getScrollY());
        root.getChildAt(0).setLayoutParams(new LinearLayout.LayoutParams(-1,690));layout(list);
        assertEquals(-51,anchor.getTop()-list.getScrollY());
        root.addView(new View(ui.app),0,new LinearLayout.LayoutParams(-1,315));layout(list);
        assertEquals(-51,anchor.getTop()-list.getScrollY());
        list.bind(bubbles,anchor,false);list.requestLayout();layout(list);
        assertEquals(175,anchor.getTop()-list.getScrollY());
    }
    public static class Chat extends Browser310Test.Browser {
        int headers,images;
        @Override PreviewCache thumbnails(String email){return cache(this,email);}
        @Override Map<String,MediaInfo> identify(LetterReader client,List<String> ids)throws Exception{
            assertNotSame(Looper.getMainLooper(),Looper.myLooper());headers++;
            assertEquals(new HashSet<>(Arrays.asList("2","3")),new HashSet<>(ids));
            return new HistoryWire313Test().script("* SEARCH 2 3\r\nA0 OK found\r\n"+
                HistoryWire313Test.fetch(2,"2",shape("IMAGE/JPEG"))+HistoryWire313Test.fetch(3,"3",shape("VIDEO/MP4"))+"A1 OK done\r\n").media(ids);
        }
        @Override Bitmap photo(LetterReader client,Threads.Item item,PhotoBatch batch){
            assertNotSame(Looper.getMainLooper(),Looper.myLooper());assertNotNull(batch);assertEquals("2",item.id);
            images++;return picture();
        }
    }
    void media(){
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            c.db().execSQL("UPDATE source SET t='MMS' WHERE id IN ('2','3')");
            c.db().execSQL("UPDATE listing SET t='MMS' WHERE r IN (SELECT r FROM source WHERE t='MMS')");
        }
    }
    void settle(Chat a)throws Exception{
        for(int i=0;i<3;i++){
            f.settle(a);a.photos.submit(()->{}).get(10,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }
    Intent open(){return new Intent(ui.app,Chat.class).putExtra("scope",Match.sha(EMAIL)).putExtra("anchor","2");}
    @Test public void inlinePhotoLoadsWithoutTapVideoWaitsAndReopenUsesLocalThumbnail()throws Exception{
        media();
        try(ActivityController<Chat> ctrl=Robolectric.buildActivity(Chat.class,open()).setup()){
            Chat a=ctrl.get();settle(a);
            assertEquals(1,a.headers);assertEquals(1,a.images);assertEquals(4,a.reads);
            assertNotNull(ui.find(a,"Play video"));assertNotNull(ui.find(a,"Open message"));
            assertNotNull(a.root.findViewWithTag("2"));assertNotNull(cache(ui.app,EMAIL).get("2",PHOTO));
            ui.ui.capture(a,"inline-photo");
        }
        try(ActivityController<Chat> ctrl=Robolectric.buildActivity(Chat.class,open()).setup()){
            Chat a=ctrl.get();settle(a);
            assertEquals(0,a.headers);assertEquals(0,a.images);
            assertNotNull(a.root.findViewWithTag("2"));assertNotNull(ui.find(a,"Play video"));
        }
        f.intact();
    }
    @Test public void tapOnlyDisablesAutomaticPhotoReadsAndStillShowsCachedThumbnails()throws Exception{
        media();ui.p.edit().putInt("browse.photo.network",2).commit();
        assertFalse(PreviewCache.automatic(ui.app));
        try(ActivityController<Chat> ctrl=Robolectric.buildActivity(Chat.class,open()).setup()){
            Chat a=ctrl.get();settle(a);assertEquals(0,a.headers);assertEquals(0,a.images);
            assertNotNull(ui.find(a,"Open message"));assertNull(a.root.findViewWithTag("2"));
        }
        try(Catalog c=new Catalog(ui.app,EMAIL);History h=new History(c)){
            h.prepare(n->{});MediaInfo info=new MediaInfo();info.bits=PHOTO;info.photos=1;h.save(Collections.singletonMap("2",info));
        }
        cache(ui.app,EMAIL).put("2",PHOTO,picture());
        try(ActivityController<Chat> ctrl=Robolectric.buildActivity(Chat.class,open()).setup()){
            Chat a=ctrl.get();settle(a);assertEquals(0,a.headers);assertEquals(0,a.images);
            assertNotNull(a.root.findViewWithTag("2"));
        }
        f.intact();
    }
}
