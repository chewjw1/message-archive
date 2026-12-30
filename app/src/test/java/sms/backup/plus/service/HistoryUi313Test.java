// Private 3.13. Synthetic archived data, no network or device credentials.
package sms.backup.plus.service;
import android.content.Intent;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;
import static sms.backup.plus.service.HistoryWire313Test.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HistoryUi313Test {
    final Browser310Test f=new Browser310Test();
    final Design37Test ui=f.ui;
    final String who="d/"+Browser310Test.number(0);
    @Before public void setup()throws Exception{f.setup();f.seed();ui.p.edit().putInt("browse.photo.network",0).commit();}
    @After public void teardown(){f.after();}
    public static class Screen extends HistoryActivity {
        @Override boolean autoMedia(){return false;} // exercise the offline and manual path
        int opens,reads;boolean pictures;
        String response="* SEARCH\r\nA0 OK none\r\n";
        @Override HistoryMail browse(int id)throws Exception{
            assertNotSame(Looper.getMainLooper(),Looper.myLooper());
            opens++;return new HistoryWire313Test().script(response);
        }
        @Override android.graphics.Bitmap photo(LetterReader client,Threads.Item row,PhotoBatch batch)throws Exception{
            assertNotSame(Looper.getMainLooper(),Looper.myLooper());
            Letter l=preview(client,row.id);
            assertTrue(ConversationActivity.corresponds(row,l));
            return MediaThumb.frame(l.files.get(0));
        }
        @Override Letter preview(LetterReader client,String id)throws Exception{
            reads++;int n=Integer.parseInt(id)-1;
            if(!pictures)return Browser310Test.letter(n);
            android.graphics.Bitmap picture=android.graphics.Bitmap.createBitmap(610,500,android.graphics.Bitmap.Config.ARGB_8888);
            picture.eraseColor(n==2?0xff476994:0xff225941);
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            picture.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
            String data="X-smssync-date: "+Browser310Test.date(n)+"\r\nX-smssync-datatype: MMS\r\nX-smssync-address: "+Browser310Test.number(0)+
                 "\r\nX-smssync-type: "+(n%2+1)+"\r\nContent-Type: image/png\r\nContent-Transfer-Encoding: base64\r\n\r\n"+
                 java.util.Base64.getEncoder().encodeToString(out.toByteArray());
            return Letter.parse(id,data.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }
    }
    Intent intent(String mode){
        return new Intent(ui.app,Screen.class).putExtra("mode",mode).putExtra("title","Alex Rivera")
                .putExtra("scope",Match.sha(EMAIL)).putExtra("key",who).putExtra("year",2011);
    }
    void waitFor(Screen a)throws Exception{
        if(a.gallery!=null){Media3172Test.settle(a);return;}
        for(int i=0;i<3;i++){
            shadowOf(Looper.getMainLooper()).idle();a.loader.submit(()->{}).get(15,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }
    @Test public void statsNavigateToMonthAndOpenOriginalWithoutChangingQueue()throws Exception{
        try(ActivityController<Screen> ctrl=Robolectric.buildActivity(Screen.class,intent("stats")).setup()){
            Screen a=ctrl.get();waitFor(a);
            assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)==0);
            assertNotNull(ui.find(a,"6 messages"));assertNotNull(ui.find(a,"3 sent   ·   3 received"));
            assertNotNull(ui.find(a,"1 min"));assertEquals(0,a.opens);ui.ui.capture(a,"conversation-stats");
            assertTrue(((View)ui.find(a,"2011").getParent()).performClick());waitFor(a);
            assertTrue(((View)ui.find(a,"Sep").getParent()).performClick());waitFor(a);
            Intent intent=shadowOf(a).getNextStartedActivity();
            assertEquals("1",intent.getStringExtra("anchor"));assertEquals(Match.sha(EMAIL),intent.getStringExtra("scope"));
            assertNull(shadowOf(a).getNextStartedService());
        }
        f.intact();
    }
    @Test @Config(qualifiers="w393dp-h852dp-night-xhdpi")
    public void galleryChecksHeadersOnceThenFiltersPhotosVideoAndText()throws Exception{
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            c.db().execSQL("UPDATE source SET t='MMS' WHERE id IN ('2','3','4','5')");
            c.db().execSQL("UPDATE listing SET t='MMS' WHERE r IN (SELECT r FROM source WHERE t='MMS')");
        }
        try(ActivityController<Screen> ctrl=Robolectric.buildActivity(Screen.class,intent("media")).setup()){
            Screen a=ctrl.get();waitFor(a);assertEquals(0,a.opens);assertNull(ui.find(a,"Load previews"));
            a.response="* SEARCH 2 3 4 5\r\nA0 OK ok\r\n"+fetch(2,"2",shape("TEXT/PLAIN"))+fetch(3,"3",shape("IMAGE/JPEG"))+
                fetch(4,"4",shape("VIDEO/MP4"))+fetch(5,"5",shape("IMAGE/PNG"))+"A1 OK ok\r\n";
            a.pictures=true;ui.click(a,"Check media types");waitFor(a);
            assertEquals(1,a.opens);assertNull(ui.find(a,"Load previews"));assertNull(ui.find(a,"Check media types"));
            assertEquals(2,a.gallery.getChildCount());
            for(int at=0;at<2;at++){
                MediaFeed.Tile box=(MediaFeed.Tile)a.gallery.findViewHolderForAdapterPosition(at);
                assertNotNull(box);
                assertEquals(box.row.id,box.image.getTag());
            }
            ui.ui.capture(a,"conversation-media");
            assertEquals(2,a.reads);assertNull(ui.find(a,"Load remaining photos"));
            ui.click(a,"Videos");waitFor(a);assertNotNull(ui.find(a,"Load video previews"));assertNotNull(ui.find(a,"In chat"));
            ui.click(a,"Text only");waitFor(a);assertNull(ui.find(a,"Load previews"));assertNotNull(ui.find(a,"Alex Rivera"));
            ui.click(a,"Audio");waitFor(a);assertNotNull(ui.find(a,"No matches in this view."));
            assertEquals(1,a.opens);assertEquals(2,a.reads);
        }
        f.intact();
    }
    @Test public void gmailSearchFiltersUnrelatedMailAndOtherConversationsBeforeReadingContent()throws Exception{
        try(ActivityController<Screen> ctrl=Robolectric.buildActivity(Screen.class,intent("search")).setup()){
            Screen a=ctrl.get();waitFor(a);assertEquals(0,a.opens);assertNotNull(ui.find(a,"Offline texts  ·  Off"));
            a.response="* SEARCH 4 6 9\r\nA0 OK ok\r\n* 4 FETCH (UID 4 X-GM-MSGID 999)\r\n"+
                "* 6 FETCH (UID 6 X-GM-MSGID 6)\r\n* 9 FETCH (UID 9 X-GM-MSGID 101)\r\nA1 OK ok\r\n";
            findEdit(a.root).setText("coffee");ui.click(a,"Search Gmail");waitFor(a);
            assertEquals(1,a.opens);assertEquals(1,a.reads);
            View result=ui.find(a,Browser310Test.message(5));assertNotNull(result);
            assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
            ui.ui.capture(a,"conversation-search");assertTrue(((View)result.getParent()).performClick());
            assertEquals("6",shadowOf(a).getNextStartedActivity().getStringExtra("anchor"));
        }
        f.intact();
    }
    EditText findEdit(View v){
        if(v instanceof EditText)return (EditText)v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){
                EditText e=findEdit(g.getChildAt(i));if(e!=null)return e;
            }
        }
        return null;
    }
    @Test public void accountChangedStopsHistoryAndWrongScopeCannotOpen()throws Exception{
        try(ActivityController<Screen> ctrl=Robolectric.buildActivity(Screen.class,intent("stats").putExtra("scope","wrong")).setup()){
            assertTrue(ctrl.get().isFinishing());
        }
        try(ActivityController<Screen> ctrl=Robolectric.buildActivity(Screen.class,intent("search")).setup()){
            Screen a=ctrl.get();waitFor(a);
            ui.p.edit().putString("account","b@example.invalid").commit();shadowOf(Looper.getMainLooper()).idle();assertTrue(a.isFinishing());
        }
        ui.p.edit().putString("account",EMAIL).commit();f.intact();
    }
    @Test public void pagingReusesGmailHitsWithoutReplayingSearch()throws Exception{
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            c.db().execSQL("UPDATE source SET id=cast(r AS text),addr='2025550100',title='Alex Rivera',ms="+Browser310Test.DATE+"+(r-1)*60000,detail=CASE WHEN r%2=1 THEN 'Received' ELSE 'Sent' END");
        }
        try(ActivityController<Screen> ctrl=Robolectric.buildActivity(Screen.class,intent("search")).setup()){
            Screen a=ctrl.get();waitFor(a);
            StringBuilder ids=new StringBuilder("* SEARCH"),rows=new StringBuilder();
            for(int i=1;i<=14;i++){
                ids.append(" ").append(i);rows.append("* "+i+" FETCH (UID "+i+" X-GM-MSGID "+i+")\r\n");
            }
            a.response=ids+"\r\nA0 OK ok\r\n"+rows+"A1 OK ok\r\n";
            findEdit(a.root).setText("coffee");ui.click(a,"Search Gmail");waitFor(a);
            assertEquals(12,a.reads);ui.click(a,"More matches");waitFor(a);
            assertEquals(14,a.reads);assertEquals(1,a.opens);assertNull(ui.find(a,"More matches"));
            ui.click(a,"Previous matches");waitFor(a);assertNotNull(ui.find(a,"More matches"));assertEquals(1,a.opens);
        }
        f.intact();
    }
    @Test public void videoReaderIsBoundedAndStopsAfterClose()throws Exception{
        MediaThumb.Buffer b=new MediaThumb.Buffer(new byte[]{3,7,5,6});byte[] dst=new byte[4];
        assertEquals(2,b.readAt(2,dst,0,4));assertEquals(5,dst[0]);assertEquals(6,dst[1]);
        assertEquals(-1,b.readAt(Long.MAX_VALUE,dst,0,2));
        assertThrows(java.io.IOException.class,()->b.readAt(-1,dst,0,2));b.close();
        assertThrows(java.io.IOException.class,()->b.readAt(1,dst,0,2));
    }
    @Test public void scrollIntoPreviousWindowKeepsVisibleTextAndOnlyReadsTwoNewMessages()throws Exception{
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            c.db().execSQL("UPDATE source SET id=cast(r AS text),addr='2025550100',title='Alex Rivera',ms="+Browser310Test.DATE+"+(r-1)*60000,detail=CASE WHEN r%2=1 THEN 'Received' ELSE 'Sent' END");
        }
        Intent start=new Intent(ui.app,Browser310Test.Browser.class).putExtra("year",2011)
            .putExtra("scope",Match.sha(EMAIL)).putExtra("anchor","14");
        try(ActivityController<Browser310Test.Browser> ctrl=Robolectric.buildActivity(Browser310Test.Browser.class,start).setup()){
            Browser310Test.Browser a=ctrl.get();f.settle(a);assertEquals(12,a.reads);
            a.scroll.measure(View.MeasureSpec.makeMeasureSpec(786,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1260,View.MeasureSpec.EXACTLY));
            a.scroll.layout(0,0,786,1260);a.scroll.scrollTo(0,420);
            MotionEvent event=MotionEvent.obtain(1,1,MotionEvent.ACTION_DOWN,270,600,0);
            try{a.dispatchTouchEvent(event);}finally{event.recycle();}
            a.scroll.scrollTo(0,10);f.settle(a);
            assertEquals(14,a.reads);assertNotNull(ui.find(a,"Selected message"));
            assertNotNull(ui.find(a,"Stats"));assertNotNull(ui.find(a,"Date"));
            ui.click(a,"Stats");Intent child=shadowOf(a).getNextStartedActivity();
            assertEquals("stats",child.getStringExtra("mode"));assertEquals(who,child.getStringExtra("key"));
        }
        f.intact();
    }
}
