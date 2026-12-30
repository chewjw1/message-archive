// SMS Backup+ Private. Synthetic 2011 archive and paused backfill. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.Intent;
import android.database.DatabaseUtils;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Browser310Test {
    final Design37Test ui=new Design37Test();
    static final long DATE=Instant.parse("2011-09-12T15:07:00Z").toEpochMilli();
    static final String[] CHAT={"Are you still up for a walk?","Yes! Meet by the library?","At the front steps?","Exactly. I have the map.","Great, see you in ten.","I’ll bring coffee."};
    static final String[] NAMES={"Alex Rivera","Jordan Lee","Sam Patel","Charlie Park","Casey Reed","Drew Chen","Robin Clark","Dani Wright","Parker Davis"};
    static String number(int i){return "202555010"+i;}
    static String message(int i){return CHAT[i%CHAT.length];}
    static long date(int i){return DATE+i*60000L;}
    static Letter letter(int i)throws Exception{
        String data="X-smssync-date: "+date(i)+"\r\nX-smssync-datatype: SMS\r\nX-smssync-address: "+number(0)+
            "\r\nX-smssync-type: "+(i%2+1)+"\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Transfer-Encoding: 8bit\r\n\r\n"+message(i);
        return Letter.parse(""+(i+1),data.getBytes(StandardCharsets.UTF_8));
    }
    public static class Browser extends ConversationActivity {
        int reads;
        @Override Letter fetch(LetterReader c,String id)throws Exception{
            assertNotSame(Looper.getMainLooper(),Looper.myLooper());reads++;return letter(Integer.parseInt(id)-1);
        }
    }
    @Before public void setup(){ui.init();ui.p.edit().putString(Backfill.TOKEN,"hold").putLong(Backfill.SLOT,212).putBoolean(Backfill.RUN,false).commit();}
    @After public void after(){ui.reset();}
    void oldData()throws Exception{
        try(Index old=new Index(ui.app,EMAIL)){
            old.page("All Mail",778,990,5,2,Arrays.asList(new Match.Stamp("SMS",DATE,""),new Match.Stamp("CALLLOG",date(1),"")));
            old.db().execSQL("INSERT INTO plan VALUES (212,'SMS',12345,'token')");
            old.db().execSQL("INSERT INTO seen VALUES(214,'MMS',?,'','pending')",new Object[]{date(2)});
        }
    }
    void seed()throws Exception{
        oldData();
        try(Catalog c=new Catalog(ui.app,EMAIL)){
            for(int j=0;j<NAMES.length;j++)for(int i=0;i<(j==0?CHAT.length:1);i++)
                c.db().execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(1,?,0,'SMS',?,'',?,?,?,'')",
                    new Object[]{""+(j*100+i+1),date(i)-j*86400000L,number(j),NAMES[j],(i%2==0?"Received":"Sent")+" · SMS"});
            new InventoryJoin(c,1,ZoneOffset.UTC,()->{}).build(msg->{});
            c.put("active",1);c.put("phone",1);c.put("zone","UTC");c.put("date",System.currentTimeMillis());c.put("draft",2);
            c.db().execSQL("INSERT INTO folder VALUES(2,0,'All Mail',8,1000,900,384,500)");
        }
    }
    void intact(){
        try(Index idx=new Index(ui.app,EMAIL);Catalog c=new Catalog(ui.app,EMAIL)){
            assertEquals(990,idx.check("All Mail",778).uid);
            assertEquals(1,DatabaseUtils.longForQuery(idx.db(),"SELECT count(*) FROM plan WHERE slot=212 AND token='token'",null));
            assertEquals(1,DatabaseUtils.longForQuery(idx.db(),"SELECT count(*) FROM seen WHERE state='pending'",null));
            assertEquals(1,c.number("active"));assertEquals(2,c.number("draft"));
            assertEquals(384,DatabaseUtils.longForQuery(c.db(),"SELECT pos FROM folder WHERE g=2",null));
            assertEquals(14,c.read("All","",0,0,0).total.gmail);
            assertEquals(1,c.db().getVersion());assertEquals(3,idx.db().getVersion());
        }
        assertEquals("hold",ui.p.getString(Backfill.TOKEN,""));assertEquals(212,ui.p.getLong(Backfill.SLOT,0));
        assertFalse(ui.p.getBoolean(Backfill.RUN,true));assertEquals(ui.scope,ui.p.getString("approved",""));
    }
    void settle(ConversationActivity a)throws Exception{
        for(int i=0;i<2;i++){
            shadowOf(Looper.getMainLooper()).idle();
            a.loader.submit(()->{}).get(10,TimeUnit.SECONDS);shadowOf(Looper.getMainLooper()).idle();
            a.io.submit(()->{}).get(10,TimeUnit.SECONDS);shadowOf(Looper.getMainLooper()).idle();
        }
    }
    @Test public void browseOldYearAndFetchOnlySelectedChatPreservesDraftIndexQueue()throws Exception{
        seed();
        Intent intent=new Intent(ui.app,Browser.class).putExtra("year",2011);
        try(ActivityController<Browser> control=Robolectric.buildActivity(Browser.class,intent).setup()){
            Browser a=control.get();settle(a);
            assertEquals(0,a.reads);assertNotNull(ui.find(a,"2011"));assertNotNull(ui.find(a,"Alex Rivera"));
            ui.ui.capture(a,"conversation-list");
            assertEquals(0,a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE);
            assertTrue(((View)ui.find(a,"Alex Rivera").getParent().getParent().getParent()).performClick());
            settle(a);assertEquals(6,a.reads);
            assertNotNull(ui.find(a,message(0)));assertNotNull(ui.find(a,message(5)));
            ui.ui.capture(a,"conversation");
            assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
            a.onBackPressed();settle(a);assertNotNull(ui.find(a,"Jordan Lee"));assertNull(ui.find(a,message(2)));
            assertEquals(0,a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE);
            assertTrue(((View)ui.find(a,"Alex Rivera").getParent().getParent().getParent()).performClick());
            settle(a);assertEquals(6,a.reads);assertNotNull(ui.find(a,message(5)));
            assertNull(shadowOf(a).getNextStartedService());
            ui.p.edit().putString("account","b@example.test").commit();shadowOf(Looper.getMainLooper()).idle();assertTrue(a.isFinishing());
        }
        ui.p.edit().putString("account",EMAIL).commit();intact();
    }
    @Test @Config(qualifiers="w393dp-h852dp-night-xhdpi") public void monthAnchorOpensExactGmailItemWhilePaused()throws Exception{
        seed();String id;
        try(Catalog c=new Catalog(ui.app,EMAIL)){id=c.read("All","",2011,9,0).items.get(0).id;}
        assertEquals("6",id);
        try(ActivityController<Browser> control=Robolectric.buildActivity(Browser.class,new Intent(ui.app,Browser.class)
            .putExtra("scope",Match.sha(EMAIL)).putExtra("anchor",id).putExtra("year",2011)).setup()){
            Browser a=control.get();settle(a);assertNotNull(ui.find(a,"Selected message"));
            assertNotNull(ui.find(a,message(4)));ui.ui.capture(a,"conversation-dark");
            a.onBackPressed();assertTrue(a.isFinishing());
        }
        intact();
    }
    @Test public void olderSavedIndexShowsWhenNoCatalogPublished()throws Exception{
        oldData();SortedMap<Integer,Long> h=SavedYears.read(ui.app,EMAIL);
        assertEquals(Collections.singletonMap(2011,1L),h);
        assertTrue(SavedYears.read(ui.app,"b@example.test").isEmpty());
        try(ActivityController<InventoryActivity> control=Robolectric.buildActivity(InventoryActivity.class).setup()){
            InventoryActivity a=control.get();a.loader.submit(()->{}).get();shadowOf(Looper.getMainLooper()).idle();
            assertNotNull(ui.find(a,"2011"));assertNotNull(ui.find(a,"Saved history"));
            assertNull(shadowOf(a).getNextStartedService());
        }
    }
    @Test public void safePreviewOnlyDecodesImageData()throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();Bitmap b=Bitmap.createBitmap(2800,140,Bitmap.Config.ARGB_8888);
        b.compress(Bitmap.CompressFormat.PNG,100,out);b.recycle();
        Bitmap thumb=AttachmentViewer.decode(new Letter.File("photo","image/png",out.toByteArray()));
        assertNotNull(thumb);assertTrue(thumb.getWidth()<=1600);
        assertNull(AttachmentViewer.decode(new Letter.File("doc","text/html",out.toByteArray())));
        assertNull(AttachmentViewer.decode(new Letter.File("broken","image/png",new byte[4])));
    }
}
