// SMS Archive. Fictional people, fake Gmail identifiers and an offline IMAP transcript.
package sms.backup.plus.service;

import android.content.Intent;
import android.database.DatabaseUtils;
import android.view.View;
import android.view.WindowManager;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GroupUpgradeTest {
    private static final String[] NAMES={"Owner","Alex Rivera","Jordan Lee","Elise Ford","Morgan Park",
        "Taylor Reed","Casey Kim","Noah Ellis","Maya Bell","Sam Patel","Robin Hill"};
    private static final String REF="References: <abcdefghijklmnopqrstuvwx.1234@sms-backup-plus.local>\r\nX-smssync-thread: 1234\r\n";
    private static final int[] SENDERS={6,6,5,6,5};
    private static final long START=1798394400L;
    private static final long BASE=1888111222333400000L;
    private final InventoryScan39Test f=new InventoryScan39Test();
    private final Browser310Test browser=new Browser310Test();
    private final Design37Test ui=browser.ui;
    private History h;
    private Catalog c;
    static String num(int i){return ""+(2025550100L+i);}
    static String raw(int i){return (i==6?"+1":"")+num(i);}
    static String contact(int i){return NAMES[i]+" <"+raw(i)+"@unknown.email>";}
    static String role(String type,String value){return "[\""+type+"\",\""+value+"\"]";}
    static String id(int n){return Long.toString(BASE+n);}
    static int index(String id){return (int)(Long.parseLong(id)-BASE);}
    static String key(int n){return Match.sha("fictional/"+n);}
    static String peers(){List<String> nums=new ArrayList<>();for(int j=1;j<=9;j++)nums.add(num(j));return String.join(", ",nums);}
    // The first raw address is neither speaker. The nine CC entries include
    // the sender, whose country code can differ from their FROM address.
    static String sample(int n,boolean roles){
        int speaker=SENDERS[n%SENDERS.length];
        List<String> to=new ArrayList<>(),entries=new ArrayList<>();
        for(int j=1;j<=9;j++){
            entries.add(role("130",raw(j)));
            if(j!=speaker)to.add(contact(j));
        }
        to.add(contact(0));
        entries.add(role("137","+1"+num(speaker)));entries.add(role("151",num(0)));
        String encoded=Base64.getEncoder().encodeToString(("["+String.join(",",entries)+"]").getBytes(StandardCharsets.US_ASCII));
        return "From: "+NAMES[speaker]+" <+1"+num(speaker)+"@unknown.email>\r\nTo: "+String.join(",\r\n ",to)+"\r\n"+REF+
            "X-smssync-address: "+num(1)+"\r\nX-smssync-datatype: MMS\r\nX-smssync-type: 132\r\nX-smssync-date: "+(START+n)+
            "\r\nX-Archive-Transport: UNRESOLVED\r\nX-Archive-Conversation: GROUP\r\nX-Archive-Names: local-v3\r\n"+
            (roles?"X-Archive-MMS-Roles-B64: "+encoded+"\r\n":"")+"X-smssync-key: "+key(n)+"\r\n\r\n";
    }
    static byte[] bytes(String s){return s.getBytes(StandardCharsets.US_ASCII);}
    @Before public void setup(){
        ui.init();f.setup();c=f.catalog;h=new History(c);
        assertTrue(Privacy315.protect(f.ctx,MessageFilter.settings(f.ctx).edit(),"self","+1 (202) 555-0100").commit());
    }
    @After public void teardown(){h.close();f.close();ui.reset();}
    private void seed(boolean phone,boolean friends)throws Exception{
        for(int i=0;i<SENDERS.length;i++){
            int speaker=SENDERS[i];
            c.db().execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(1,?,0,'MMS',?,?,?,?,?,'')",
                new Object[]{id(i),(START+i)*1000,key(i),c.fields.put("addr",num(speaker)),c.fields.put("title",NAMES[speaker]),"Received · Group · MMS or RCS"});
            if(phone)c.db().execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(1,?,4,'MMS',?,?,?,?,?,'eligible')",
                new Object[]{"p/"+i,1000*(START+i),key(i),c.fields.put("addr",peers()+", "+num(0)),c.fields.put("title","Five names +4"),"Received · Group · MMS or RCS"});
        }
        if(friends)for(int j=1;j<=9;j++)for(int k=0;k<=j*7;k++){
            c.db().execSQL("INSERT INTO source(g,id,src,t,ms,k,addr,title,detail,base) VALUES(1,?,0,'SMS',?,'',?,?,'Received · One-to-one · SMS','')",
                 new Object[]{""+(j*1000+k),(START-j*86400+k)*1000,c.fields.put("addr",num(j)),c.fields.put("title",NAMES[j])});
        }
        new InventoryJoin(c,1,ZoneOffset.UTC,()->{}).build(msg->{});
        c.put("active",1);c.put("phone",phone?1:0);c.put("date",1000*(START+1000));c.put("zone","UTC");
        h.prepare(n->{});
        assertEquals(1,h.read("",0,0,id(0)).total);
        String old=Match.sha("groups-2/1/"+c.number("date")+"/"+GroupWorker.owner(f.ctx));
        h.db.execSQL("INSERT OR REPLACE INTO sweep3172 VALUES(1,?,0)",new Object[]{old});
    }
    public static class Screen extends ConversationActivity {
        int requests;
        @Override Map<String,byte[]> recipientHeaders(LetterReader reader,List<String> ids){
            Map<String,byte[]> result=new HashMap<>();
            for(String id:ids)result.put(id,bytes(sample(index(id),true)));
            requests+=ids.size();return result;
        }
    }
    private Intent intent(){return new Intent(ui.app,Screen.class).putExtra("browseTab",true);}
    @Test @Config(qualifiers="w349dp-h768dp-night-xhdpi")
    public void upgradeOnNarrowDarkScreenReopensFinishedPassAndKeepsDirectConversations()throws Exception{
        seed(false,true);
        assertEquals(5,groupRepairSize());
        assertTrue(new GroupSweep(h,NameBook.ownNumbers(f.ctx),GroupWorker.owner(f.ctx)).before>0);
        for(int attempt=0;attempt<2;attempt++){
            try(var ctrl=Robolectric.buildActivity(Screen.class,intent()).setup()){
                Screen a=ctrl.get();for(int i=0;i<3;i++)browser.settle(a);
                assertEquals(attempt==0?5:0,a.requests);
                assertNull(ui.find(a,"Group replies split?"));
                assertNotNull(ui.find(a,"Alex, Jordan  +7"));
                assertNotNull(ui.find(a,"5 messages"));assertNotNull(ui.find(a,"Casey Kim"));
                assertNotNull(Browse314Test.icon(a,"Media"));assertNotNull(Browse314Test.icon(a,"Refresh"));
                assertEquals(0,a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE);
                ui.ui.capture(a,"browse-compact-dark",698,1380);
                assertNotNull(ui.find(a,"All years"));
                if(attempt==0){
                    Browse314Test.icon(a,"Media").performClick();
                    assertEquals("media",shadowOf(a).getNextStartedActivityForResult().intent.getStringExtra("mode"));
                }else{
                    Browse314Test.icon(a,"Refresh").performClick();
                    assertEquals(InventoryActivity.class.getName(),shadowOf(a).getNextStartedActivity().getComponent().getClassName());
                }
            }
        }
        h.prepare(n->fail("unexpected rebuild"));
        assertEquals(10,h.list("",0,0).rows.size());
        assertEquals(5,h.read("",0,0,id(1)).total);
        assertEquals(2,h.list("Casey Kim",0,0).rows.size());
        for(int i=0;i<5;i++)assertEquals(num(SENDERS[i]),h.item(id(i),"",0).address);
        assertEquals(43,h.read("d/"+num(6),0,0,"").total);
        assertEquals(0,groupRepairSize());
    }
    private int groupRepairSize(){return new GroupRepair(h).candidates(h.list("",0,0),"",0).size();}
    // RC2 also skipped visible groups while WorkManager owned the global flag.
    @Test public void visibleRepliesRecoverWhileOlderPagesAreBusyEvenAfterCompletedCheckpoint()throws Exception{
        seed(false,false);
        String done=GroupSweep.scope(h,GroupWorker.owner(f.ctx));
        h.db.execSQL("INSERT OR REPLACE INTO sweep3172 VALUES(1,?,0)",new Object[]{done});
        GroupWorker.REPAIRING.set(true);
        try(var ctrl=Robolectric.buildActivity(Screen.class,intent()).setup()){
            Screen a=ctrl.get();for(int i=0;i<3;i++)browser.settle(a);
            assertEquals(5,a.requests);assertNotNull(ui.find(a,"5 messages"));
            assertEquals(1,h.list("",0,0).rows.size());
            assertTrue(GroupWorker.REPAIRING.get());
        }finally{GroupWorker.REPAIRING.set(false);}
    }
    public static class Waiting extends Screen {
        final java.util.concurrent.CountDownLatch started=new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release=new java.util.concurrent.CountDownLatch(1);
        @Override Map<String,byte[]> recipientHeaders(LetterReader reader,List<String> ids){
            started.countDown();
            try{
                if(!release.await(12,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("stalled lookup");
            }catch(InterruptedException e){throw new AssertionError(e);}
            return super.recipientHeaders(reader,ids);
        }
    }
    @Test public void olderWorkerNotificationCannotCancelVisiblePage()throws Exception{
        seed(false,false);
        try(var ctrl=Robolectric.buildActivity(Waiting.class,new Intent(ui.app,Waiting.class).putExtra("browseTab",true)).setup()){
            Waiting a=ctrl.get();
            var main=shadowOf(android.os.Looper.getMainLooper());
            try{
                main.idle();
                a.loader.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
                main.idle();
                assertTrue(a.started.await(10,java.util.concurrent.TimeUnit.SECONDS));
                ui.p.edit().putLong(GroupWorker.CHANGED,87L).commit();
                main.idleFor(java.time.Duration.ofMillis(550));
            }finally{a.release.countDown();}
            for(int i=0;i<3;i++)browser.settle(a);
            assertEquals(5,a.requests);assertNotNull(ui.find(a,"5 messages"));
            assertEquals(1,h.list("",0,0).rows.size());
        }
    }
    @Test public void exactCachedPhoneComparisonWorksOfflineAndKeepsSavedMetadataPrivate()throws Exception{
        seed(true,false);
        GroupSweep sweep=new GroupSweep(h,NameBook.ownNumbers(f.ctx),GroupWorker.owner(f.ctx));
        while(sweep.step(ids->{throw new AssertionError("unexpected network");},()->{})){}
        assertEquals(5,sweep.moved);assertEquals(1,h.list("",0,0).rows.size());
        assertEquals(5,h.read("",0,0,id(0)).total);
        assertEquals(0,DatabaseUtils.longForQuery(h.db,"SELECT count(*) FROM rosters317 WHERE data LIKE '%202555%'",null));
        assertEquals(5,f.read().total.gmail);
    }
    @Test public void directChatOrWeakMatchNeverSuppliesParticipants()throws Exception{
        seed(true,false);
        h.db.execSQL("UPDATE routes SET state='time' WHERE id=?",new Object[]{id(0)});
        c.db().execSQL("UPDATE source SET detail='Received · One-to-one' WHERE id='p/1'");
        c.db().execSQL("UPDATE source SET k='stale' WHERE id='p/2'");
        c.db().execSQL("UPDATE source SET addr=? WHERE id='p/3'",new Object[]{num(7)+", "+num(8)});
        GroupRepair repair=new GroupRepair(h);
        Map<String,GroupRoster> matches=repair.cached(repair.candidates(h.list("",0,0),"",0),NameBook.ownNumbers(f.ctx));
        assertEquals(Collections.singleton(id(4)),matches.keySet());
    }
    private GroupRoster parse(String message,Set<String> owner)throws Exception{
        byte[] b=bytes(message);
        return GroupRoster.forBrowse(b,ArchiveHeader.parse(b),owner);
    }
    @Test public void pairedReferenceRequiresTheSameThreadAndAnActualGroup()throws Exception{
        Set<String> owner=NameBook.ownNumbers(f.ctx);
        String expected="g/"+peers().replace(" ","");
        for(int i=0;i<5;i++){
            String message=sample(i,false);
            assertEquals(expected,parse(message,owner).key);
            assertEquals(expected,parse(sample(i,true),Collections.emptySet()).key);
            assertNull(parse(message.replace(REF,""),owner));
            assertNull(parse(message.replace("thread: 1234","thread: 7890"),owner));
            assertNull(parse(message.replace("GROUP","DIRECT"),owner));
            assertNull(parse(message.replace(contact(0),contact(1)),owner));
            assertNull(parse(message.replace("X-smssync-key:","X-Archive-MMS-Roles-B64: bad\r\nX-smssync-key:"),owner));
        }
    }
    @Test public void rejectedCombinedSearchFallsBackToReadOnlyIdLookups()throws Exception{
        HistoryWire313Test wire=new HistoryWire313Test();
        String transcript="A0 BAD too complex\r\n";
        for(int i=0;i<2;i++){
            int uid=72+i;
            String message=sample(i,true);
            transcript+="* SEARCH "+uid+"\r\nA"+(i*2+1)+" OK found\r\n* 5 FETCH (UID "+uid+" X-GM-MSGID "+id(i)+" BODY[HEADER.FIELDS (FROM TO)] {"+
                message.length()+"}\r\n"+message+")\r\nA"+(i*2+2)+" OK done\r\n";
        }
        assertEquals(2,wire.script(transcript).groupHeaders(Arrays.asList(id(0),id(1))).size());
        String query=wire.sent.toString("US-ASCII");
        assertTrue(query.contains("X-SMSSYNC-THREAD REFERENCES"));
        assertFalse(query.contains("APPEND"));assertFalse(query.contains("BODY.PEEK[]"));
        assertFalse(InventoryWire.FIELDS.contains("REFERENCES"));
    }
}
