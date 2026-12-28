// SMS Backup+ Private 3.18. Synthetic search, never real mail. Apache-2.0.
package sms.backup.plus.service;
import android.content.Intent;
import android.os.Looper;
import android.widget.EditText;
import java.time.Duration;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static sms.backup.plus.service.ArchiveSafetyTest.EMAIL;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Browse318Test {
    final Browser310Test f=new Browser310Test();
    final Design37Test ui=f.ui;
    static SavedText cache(History history){return new SavedText(history,new SecretKeySpec(new byte[32],"AES"));}
    public static class Screen extends Browser310Test.Browser {
        @Override SavedText saved(History history){return cache(history);}
        @Override Map<String,byte[]> recipientHeaders(LetterReader l,List<String> ids){throw new AssertionError("Network on local filter");}
    }
    @Before public void start()throws Exception{
        f.setup();f.seed();ui.p.edit().putInt("browse.photo.network",2).commit();
    }
    @After public void stop(){f.after();}
    void input(Screen a,String text)throws Exception{
        EditText field=new HistoryUi313Test().findEdit(a.root);assertFalse(field.isSaveEnabled());
        field.setText(text);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(290));f.settle(a);f.settle(a);
    }
    @Test public void combinedSearchIsLocalUntilTapThenUsesOneShotTicket()throws Exception{
        try(Catalog c=new Catalog(ui.app,EMAIL);History h=new History(c)){
            h.prepare(n->{});SavedText saved=cache(h);saved.enable();saved.put("6","Alex will bring coffee.");
        }
        Intent target;
        try(var ctrl=Robolectric.buildActivity(Screen.class,new Intent(ui.app,Screen.class).putExtra("year",2011)).setup()){
            Screen a=ctrl.get();f.settle(a);input(a,"Alex");
            assertNotNull(ui.find(a,"Alex Rivera"));assertNotNull(ui.find(a,"Alex will bring coffee."));
            ui.ui.capture(a,"one-search");
            input(a,"coffee");
            assertNotNull(ui.find(a,"Alex will bring coffee."));assertNotNull(ui.find(a,"Search Gmail"));
            assertEquals(0,a.reads);assertNull(shadowOf(a).getNextStartedActivity());
            ui.click(a,"Search Gmail");target=shadowOf(a).getNextStartedActivityForResult().intent;
            assertEquals(2011,target.getIntExtra("year",0));assertFalse(target.getExtras().toString().contains("coffee"));
        }
        try(var ctrl=Robolectric.buildActivity(HistoryUi313Test.Screen.class,target).setup()){
            var a=ctrl.get();new HistoryUi313Test().waitFor(a);assertEquals(1,a.opens);
            assertEquals("coffee",new HistoryUi313Test().findEdit(a.root).getText().toString());
        }
        assertNull(BrowseSearch.take(target.getStringExtra("searchTicket"),GroupWorker.session(ui.p),2011));f.intact();
    }
    @Test public void wrongAccountChangedYearExpiryAndReplayCannotSendQuery()throws Exception{
        String token=BrowseSearch.give("coffee",false,"A",2011);
        assertNull(BrowseSearch.take(token,"B",2011));assertNull(BrowseSearch.take(token,"A",2011));
        token=BrowseSearch.give("meeting",true,"A",2011);assertNull(BrowseSearch.take(token,"A",2012));
        token=BrowseSearch.give("gym",false,"A",0);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31));
        assertNull(BrowseSearch.take(token,"A",0));
        try(Catalog c=new Catalog(ui.app,EMAIL);History h=new History(c)){
            h.prepare(n->{});SavedText s=cache(h);s.enable();
            for(int i=1;i<=6;i++)s.put(""+i,"Coffee "+i);
            assertEquals(4,BrowseSearch.saved(h,s,"coffee",2011,()->{}).size());
            assertTrue(BrowseSearch.saved(h,s,"coffee",2025,()->{}).isEmpty());
            s.erase();assertTrue(BrowseSearch.saved(h,s,"coffee",2011,()->{}).isEmpty());
        }
    }
}
