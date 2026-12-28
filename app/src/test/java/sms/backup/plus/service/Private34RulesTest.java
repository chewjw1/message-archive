package sms.backup.plus.service;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static sms.backup.plus.service.FilterRules.Reason;
import static sms.backup.plus.service.FilterRules.Reason.*;

/** Synthetic texts only. No pilot bodies, addresses or account information. */
public class Private34RulesTest {
    static final String SHORT="61234",LONG="+1 (503) 555-0134";
    static final String DEAL="Example Outfitters: 25% off scarves! Text YES to save. Exp 12/12.";
    static final String CAMP="Sample Play: Need a break over the holidays? Camp is on! https://example.test/play";
    static final String FLIGHT="Air Example: Your flight ZX12 departs at 10 AM. Boarding ends 20 minutes prior to departure.";
    static final FilterRules usual=new FilterRules(FilterRules.DEFAULT,"","","");
    static final FilterRules all=new FilterRules(FilterRules.ALL,"","","");
    static Reason check(FilterRules rules,String address,String body){
        return rules.decide(Collections.singleton(address),body,false,false,false);
    }
    @Test public void offersWithNoLinkOrStopFooter(){
        for(String s:new String[]{DEAL,
            "Example: 10% off hot chocolate. Enjoy the holidays!",
            "30% off all orders this week. Shop now!",
            "Save 25% today only.",
            "$10 off your entire order. Use promo code BLUE.",
            "Grab 20% off lunch. Exp. 12/31.",
            "Flash sale! Get 50% off socks today",
            "BOGO wraps. Reply YES to save.",
            "Members get 20% off. Text DEAL to redeem."})
            assertEquals(s,DISCOUNT,check(new FilterRules(FilterRules.DEFAULT&~SAVE_REPLY.bit(),"","",""),LONG,s));
    }
    @Test public void eventPromotionsNeedMoreThanTheWordCamp(){
        for(String s:new String[]{CAMP,
            "Example Studio: Classes are back! Register today.",
            "Sports Camp: A few spots left. Book now!",
            "Online workshop: registration is open. https://example.test/w",
            "Winter activities are here. Save your spot https://example.test/a",
            "Seats are limited for this event. Register here https://example.test/a",
            "Early bird tickets for the festival https://example.test/a"})
            assertEquals(s,ACTIVITY,check(usual,LONG,s));
    }
    @Test public void importantAndPersonalTextsStayAvailable(){
        for(String s:new String[]{"Camp is on! See you there.", "Just got back from camp.",
            "School fundraiser: Register today for camp at https://example.test",
            "Your tickets are ready! Get 20% off. Shop now!",
            "Class reminder: Bring a water bottle. Register now https://example.test",
            "Reminder from Example Elementary: students return tomorrow.",
            "Registration confirmed for day camp. See https://example.test for the waiver",
            "Want to come to a workshop? Register here https://example.test",
            "I found 20% off at checkout.","You could save $20 on that.",
            "We got 50% off the tickets at checkout!", "Your receipt. Save 15% today only.",
            "Your appointment is confirmed. 30% off today only.",
            "Your receipt can be found here: https://example.test/r/101",
            "Have a good flight and get some rest.", "Your flight departs at 10, right?"})
            assertNull(s,check(all,LONG,s));
    }
    @Test public void travelIsOptionalAndOnlyForRoutineNotices(){
        for(String s:new String[]{FLIGHT,
            "We look forward to welcoming you on flight AB123. Boarding ends 15 minutes before departure.",
            "Time to check in for your flight! https://example.test",
            "Online check-in is now open for flight VX347",
            "Your train departs at 10 AM. https://example.test/status",
            "Hotel check-out time is by 11 AM."}){
            assertNull(s,check(usual,SHORT,s));
            assertNull(s,check(new FilterRules(FilterRules.ALL&~TRAVEL.bit(),"","",""),SHORT,s));
            assertEquals(s,TRAVEL,check(all,SHORT,s));
        }
        assertEquals(TRAVEL,check(all,LONG,FLIGHT));
    }
    @Test public void urgentUpdatesAndTravelDocumentsAreProtected(){
        for(String s:new String[]{"Flight delayed. Boarding ends 30 minutes before takeoff.",
            "Your flight is canceled. Check in now for rebooking.",
            "Train schedule changed. Your train departs now.",
            "Hotel check-in starts at 4. Booking confirmation number ABC.",
            "Your boarding pass for flight 472 is ready. Time to check in.",
            "Flight update: New gate A3. Boarding ends 10 mins before departure.",
            "Baggage alert for your flight. Check-in is now open.",
            "Your itinerary for flight V9. Check-in is now available.",
            "Flight 110 is on time. Payment receipt attached.",
            "Your flight boards at gate 4. Reply STOP"})
            assertNull(s,check(all,SHORT,s));
    }
    @Test public void threeContentControlsAndOverridesAreIndependent(){
        String[] bodies={DEAL,CAMP,FLIGHT};
        Reason[] expected={DISCOUNT,ACTIVITY,TRAVEL};
        for(int i=0;i<3;i++){
            assertEquals(expected[i],check(all,LONG,bodies[i]));
            assertNull(check(new FilterRules(FilterRules.ALL&~expected[i].bit(),"","",""),LONG,bodies[i]));
            assertNull(check(new FilterRules(FilterRules.ALL,"5035550134","",""),LONG,bodies[i]));
            assertNull(all.decide(Collections.singleton(LONG),bodies[i],true,false,false));
            assertNull(all.decide(Collections.singleton(LONG),bodies[i],false,true,false));
            assertNull(all.decide(Collections.singleton(LONG),bodies[i],false,false,false,true));
        }
    }
}
