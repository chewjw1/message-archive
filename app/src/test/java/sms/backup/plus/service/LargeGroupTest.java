// SMS Archive. Synthetic recipient lists only. Apache-2.0.
package sms.backup.plus.service;

import android.database.DatabaseUtils;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static sms.backup.plus.service.Group3171Test.ME;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
public class LargeGroupTest {
    private final InventoryScan39Test fixture=new InventoryScan39Test();
    private History history;
    @Before public void setup(){
        fixture.setup();history=new History(fixture.catalog);
    }
    @After public void tearDown(){
        history.close();fixture.close();
    }
    private static String number(int i){return Long.toString(2025550100L+i);}
    private static String role(String name,String peer){return "[\""+name+"\",\""+peer+"\"]";}
    private static String box(String label,String peer){return label+" <+1"+peer+"@unknown.email>";}
    private static String key(int count){
        List<String> people=new ArrayList<>();
        for(int i=1;i<=count;i++)people.add(number(i));
        return "g/"+String.join(",",people);
    }
    // A different speaker and wire order for each message. The sender does not
    // appear again in CC, a common provider variant missed by the previous rule.
    static byte[] header(int id,int count,int speaker,String me,boolean rcs,boolean toOnly){
        return header(id,count,speaker,me,rcs,toOnly,false);
    }
    private static byte[] header(int id,int count,int speaker,String me,boolean rcs,boolean toOnly,boolean includeSelf){
        boolean sent=speaker==0;
        List<String> roles=new ArrayList<>(),to=new ArrayList<>();
        String from=sent?"Owner <owner@example.test>":box("Member "+speaker,number(speaker));
        roles.add(role("137",sent?"insert-address-token":number(speaker)));
        for(int i=1;i<=count;i++)if(i!=speaker){
            to.add(box("Member "+i,number(i)));
            roles.add(role(sent||toOnly?"151":"130","+1"+number(i)));
        }
        if(!sent||includeSelf){
            to.add(box(me,ME));roles.add(role("151",ME));
        }
        Collections.rotate(to,id);
        String data=Base64.getEncoder().encodeToString(("["+String.join(",",roles)+"]").getBytes(StandardCharsets.UTF_8));
        StringBuilder fields=new StringBuilder();
        for(int n=0;n<data.length();n+=720){
            fields.append("X-Archive-MMS-Roles-B64").append(n==0?"":"-"+(n/720+1)).append(": ")
                .append(data,n,Math.min(data.length(),n+720)).append("\r\n");
        }
        return ("From: "+from+"\r\nTo: "+String.join(",\r\n ",to)+"\r\n"+
            "X-smssync-date: "+(1740000000L+id)+"\r\nX-smssync-datatype: "+(rcs?"RCS":"MMS")+"\r\n"+
            "X-smssync-address: "+(sent?"insert-address-token":number(speaker))+"\r\n"+
            "X-smssync-type: "+(sent?"2":"1")+"\r\nX-Archive-Conversation: GROUP\r\n"+
            "X-smssync-key: "+Match.sha("group-"+id)+"\r\n"+fields+"\r\n").getBytes(StandardCharsets.US_ASCII);
    }
    private void append(int id,byte[] header){
        fixture.wire.data.get(0).add(new InventoryWire.Row(0,fixture.wire.next[0]++,""+id,header));
    }
    private void publish()throws Exception{
        fixture.run();history.prepare(n->{});
    }
    private void self(){
        assertTrue(Privacy315.protect(fixture.ctx,MessageFilter.settings(fixture.ctx).edit(),"self","+1 (202) 555-0100").commit());
    }
    @Test public void sevenPeopleAlternatingMmsAndRcsInOneGroupKeepSpeakersAndNearbyGroupApart()throws Exception{
        for(int i=1;i<=42;i++)append(i,header(i,6,i%7,"Me",i%2==0,false));
        append(43,header(43,7,2,"Me",false,false));
        publish();
        assertEquals(2,history.list("",0,0).rows.size());
        assertEquals(42,history.read(key(6),0,0,"7").total);
        assertEquals(1,history.read(key(7),0,0,"43").total);
        for(int i=1;i<=6;i++)assertEquals(number(i),history.item(""+i,key(6),0).address);
        assertEquals(43,fixture.read().total.gmail);
    }
    @Test public void noOwnerNeededToGroupIdenticalInboundListsAndAddingItJoinsSentOffline()throws Exception{
        for(int i=1;i<=7;i++)append(i,header(i,7,i,"My contact",false,true));
        append(8,header(8,7,0,"",false,true));
        publish();
        assertEquals(2,history.list("",0,0).rows.size());
        Threads.View all=history.read("",0,0,"1");
        assertEquals(7,all.total);assertTrue(all.row.key.startsWith("ga/"));
        assertTrue(all.row.uncertain);
        self();
        history.prepare(n->{});
        assertEquals(1,history.list("",0,0).rows.size());
        assertEquals(8,history.read(key(7),0,0,"1").total);
        assertFalse(history.read(key(7),0,0,"1").row.address.contains(ME));
        history.close();history=new History(fixture.catalog);
        history.prepare(n->fail("local index rebuilt twice"));
        assertEquals(8,history.read(key(7),0,0,"8").total);
        assertEquals(8,fixture.wire.full);
    }
    @Test public void outboundRecipientListsCanContainTheConfiguredOwner()throws Exception{
        self();
        append(1,header(1,6,3,"Owner",false,true));
        append(2,header(2,6,0,"Owner",false,true,true));
        publish();
        assertEquals(2,history.read(key(6),0,0,"2").total);
        // Changes are for display only. Attachment identity still sees the original.
        assertTrue(history.item("2",key(6),0).address.contains(ME));
    }
    @Test public void completeLargeHeadersCrossSegmentBoundariesWithoutSharingATruncatedPrefix()throws Exception{
        self();
        for(int n:new int[]{8,27,28}){
            append(n*10,header(n*10,n,0,"",false,false));
            append(n*10+1,header(n*10+1,n,n,"Owner",false,true));
        }
        publish();
        assertEquals(3,history.list("",0,0).rows.size());
        for(int n:new int[]{8,27,28})assertEquals(2,history.read(key(n),0,0,""+(n*10)).total);
        assertTrue(InventoryWire.FIELDS.contains("X-ARCHIVE-MMS-ROLES-B64-3"));
        assertEquals(0,DatabaseUtils.longForQuery(fixture.catalog.db(),"SELECT count(*) FROM source WHERE base LIKE '%Member%'",null));
    }
    @Test public void completeOlderPassIsRetriedWithoutRecheckingTheMailbox()throws Exception{
        self();
        Map<String,byte[]> originals=new HashMap<>();
        for(int i=1;i<=37;i++){
            byte[] raw=header(i,8,i%9,"Owner",i%2==0,true);
            originals.put(""+i,raw);append(i,raw);
        }
        publish();
        Catalog c=fixture.catalog;
        c.db().execSQL("UPDATE source SET base=''");
        history.db.execSQL("DELETE FROM snapshot");
        history.prepare(n->{});
        assertEquals(1,history.read("",0,0,"11").total);
        String owner=GroupWorker.owner(fixture.ctx);
        String old=Match.sha("groups-1/"+c.number("active")+"/"+c.number("date")+"/"+owner);
        history.db.execSQL("INSERT OR REPLACE INTO sweep3172 VALUES(1,?,0)",new Object[]{old});
        GroupSweep sweep=new GroupSweep(history,Collections.singleton(ME),owner);
        Set<String> read=new HashSet<>();
        while(sweep.step(ids->{
            assertTrue(ids.size()<=HistoryMail.BATCH);
            Map<String,byte[]> out=new LinkedHashMap<>();
            for(String id:ids){assertTrue(read.add(id));out.put(id,originals.get(id));}
            return out;
        },()->{})){}
        assertEquals(37,sweep.moved);assertEquals(37,read.size());
        assertEquals(37,history.read(key(8),0,0,"11").total);
        assertEquals(0,new GroupSweep(history,Collections.singleton(ME),owner).before);
        assertEquals(0,DatabaseUtils.longForQuery(history.db,"SELECT count(*) FROM rosters317 WHERE data LIKE '%Member%'",null));
        assertEquals(37,fixture.read().total.gmail);
    }
    @Test public void repeatedToAndCcMustAlsoAppearTwiceInTheMessage()throws Exception{
        String a=Group3171Test.A,b=Group3171Test.B;
        String roles=Group3171Test.roles(a,b).replace("]]","],"+role("151",b)+"]");
        byte[] incomplete=Group3171Test.header(10,a,b,"Me",roles);
        assertNull(GroupRoster.forBrowse(incomplete,ArchiveHeader.parse(incomplete),Collections.singleton(ME)));
        String value=new String(incomplete,StandardCharsets.US_ASCII);
        byte[] verified=value.replace("To: ","To: Bailey <"+b+"@unknown.email>, ").getBytes(StandardCharsets.US_ASCII);
        ArchiveHeader h=ArchiveHeader.parse(verified);
        assertEquals(Group3171Test.AB,GroupRoster.forBrowse(verified,h,Collections.singleton(ME)).key);
        assertTrue(GroupRoster.forBrowse(verified,h,Collections.emptySet()).key.startsWith("ga/"));
    }
    @Test public void partialConflictingOrOverLimitDataCannotJoinACompleteGroup()throws Exception{
        String source=new String(header(1,28,3,"Me",false,false),StandardCharsets.US_ASCII);
        assertTrue(source.contains("Roles-B64-2:"));
        for(String bad:Arrays.asList(source.replace("Roles-B64-2:","Roles-B64-3:"),
            source.replace(number(2)+"@unknown.email",number(88)+"@unknown.email"),
            source.replace("GROUP","DIRECT"),source.replace("Roles-B64-2:","Roles-B64:"),
            new String(header(2,33,2,"Me",false,true),StandardCharsets.US_ASCII))){
            byte[] bytes=bad.getBytes(StandardCharsets.US_ASCII);
            assertNull(GroupRoster.forBrowse(bytes,ArchiveHeader.parse(bytes),Collections.singleton(ME)));
        }
    }
}
