package sms.backup.plus.service;

import java.util.Collections;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;
import static sms.backup.plus.service.FilterRules.Reason.*;
import static sms.backup.plus.service.Private34RulesTest.*;

/** Fictional messages exercise both changes independently and in combination. */
public class Private35RulesTest {
    static final String OFFER="Sample Roasters: Free gift with purchase! A free flight and mug.\nReply YES to save.\nExp 11/18.";
    static final String CTA="Reply YES to save.";
    private static final FilterRules noReply=new FilterRules(FilterRules.DEFAULT&~SAVE_REPLY.bit(),"","","");
    private static final FilterRules onlyReply=new FilterRules(SAVE_REPLY.bit(),"","","");

    @Test public void tastingOfferMatchesWithEitherDefense(){
        assertEquals(SAVE_REPLY,check(usual,LONG,OFFER));
        assertEquals(SAVE_REPLY,check(onlyReply,LONG,OFFER));
        assertNotNull(check(noReply,LONG,OFFER));
        assertNotNull(check(noReply,LONG,OFFER.replace(CTA,"")));
    }
    @Test public void unrelatedFlightOrBoardingDoesNotShieldOffers(){
        for(String s:new String[]{"free flight","a flight of 3 samples","wine flights","beer flight",
            "flight of stairs","pet boarding","snowboarding","flight 25% off","flight for 2","new arrival! free tea flight","pet boarding at our kennels"}){
            String offer="Test shop: "+s+". Save 25% today only.";
            assertFalse(s,NoticeRules.flightNotice(FilterRules.normalize(offer)));
            assertEquals(s,DISCOUNT,check(usual,LONG,offer));
        }
        assertNull(check(usual,LONG,"Have a good flight!"));
        assertNull(check(usual,LONG,"We should try that coffee flight together."));
    }
    @Test public void directReplyWorksWithoutOtherSignals(){
        for(String s:new String[]{CTA,"REPLY yes TO SAVE","Reply ‘YES’ to save!",
            "reply with \"yes\" to save 15%","Reply: YES to save more","Reply YES to save\nExp 12/31","Reply YES to save !","Reply\nYES\u00a0to\tSaVe.",
            "reply y\u200bes to save $10","Reply YES to save on your next visit."}){
            assertEquals(s,SAVE_REPLY,check(onlyReply,LONG,s));
            assertEquals(s,SAVE_REPLY,check(usual,SHORT,s));
        }
        assertNull(check(noReply,LONG,CTA));
    }
    @Test public void confirmationsAndUnrelatedRepliesRemainEligible(){
        for(String s:new String[]{"Reply YES to confirm.","Reply YES to reschedule","Reply YES to save your preferences.",
            "Reply yes to save this file","Reply YES to savings","Reply YES to saved","Reply yesterday to save",
            "Reply NO to save.","Please reply yes","Yes, I want to save.","YES","no-reply: confirm by text",
            "Your appointment is confirmed. Reply YES to save.","Your receipt is ready. Reply YES to save."})
            assertNull(s,check(usual,LONG,s));
    }
    @Test public void replyRuleRespectsContextAndExplicitOverrides(){
        Set<String> sender=Collections.singleton(LONG);
        assertNull(all.decide(sender,CTA,true,false,false));
        assertNull(all.decide(sender,CTA,false,true,false));
        assertNull(all.decide(sender,CTA,false,false,false,true));
        assertNull(check(new FilterRules(FilterRules.ALL,LONG,LONG,CTA),LONG,CTA));
        assertEquals(BLOCK,check(new FilterRules(FilterRules.ALL,"",LONG,""),LONG,CTA));
        assertEquals(WORD,check(new FilterRules(FilterRules.ALL,"","","reply yes"),LONG,CTA));
    }
    @Test public void realFlightDetailsProtectEvenShortCodesAndMixedContent(){
        for(String s:new String[]{"Flight # ZX 321","Flight 72","Flt. AB234","Flight no. 840",
            "Flight #1912A","Airline alert: Gate C12","Your flight has been delayed","Your flight has changed","ZX324 gate change to B12",
            "Your flight boards at gate A4","Now boarding at D10","Final boarding call for zone 3",
            "Flight update: Your gate has changed","Your flight to Boston is on time."}){
            assertTrue(s,NoticeRules.flightNotice(FilterRules.normalize(s)));
            assertNull(s,check(all,SHORT,s+". Reply STOP to opt out."));
            assertNull(s,check(usual,LONG,s+". "+CTA));
        }
    }
    @Test public void routineTravelIsStillOptionalAndChangesAreKept(){
        for(String s:new String[]{FLIGHT,"Time to check in for your flight!","Boarding ends 20 minutes before departure."}){
            assertNull(s,check(usual,SHORT,s));
            assertEquals(s,TRAVEL,check(all,SHORT,s));
        }
        for(String s:new String[]{"Flight 452 delayed.","New gate B1 for your flight.","Your boarding pass is ready."})
            assertNull(s,check(all,SHORT,s+" Boarding ends 25 minutes before departure."));
    }
}
