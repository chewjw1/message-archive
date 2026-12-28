package sms.backup.plus.service;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static sms.backup.plus.service.FilterRules.Reason;
import static sms.backup.plus.service.FilterRules.Reason.*;

/** Synthetic boundary cases. No message or phone number from an actual archive. */
public class Private33RulesTest {
    static final String PHONE="+1 202 555 0186";
    static final String RETURN="It's been a while! Redeem this BOGO on your next visit. Text YES to save.";
    static final String PITCH="What would make a home search useful? Tell me your budget, neighborhoods and timeline.";
    static final String SPACE=" \t\u00a0\u200b\u2060";
    static final FilterRules rules=new FilterRules(FilterRules.DEFAULT,"","","");
    static Reason incoming(FilterRules filters,String text){
        return filters.decide(Collections.singleton(PHONE),text,false,false,false);
    }
    @Test public void returnOffersWithoutUrlsShortCodesOrUnsubscribeLines(){
        for(String body:new String[]{RETURN,
                "Hi, we miss you at Sample Cafe!\nBOGO on your next visit.\nReply YES to save.",
                "Welcome back! Get 15% off lunch with us.",
                "Come back and redeem your special offer.",
                "We’ve missed you. Text 'YES' to claim your discount.",
                "Take $8 off your next purchase on Saturday",
                "Haven't used it? Your next order gets free shipping!",
                "It's been too long. Claim your coupon before Friday.",
                "We want you back. Save 20 percent today!"})
            assertEquals(body,RETURN_OFFER,incoming(new FilterRules(FilterRules.DEFAULT&~SAVE_REPLY.bit(),"","",""),body));
    }
    @Test public void realEstateQualifyingQuestionsAndColdCalls(){
        for(String body:new String[]{PITCH,
                "What would make a future coastal home search worth it for you—preferred areas, a price range, or a new timeline?",
                "Are you still looking for a new house? What is your price range and timeframe?",
                "What’s your budget for a condo search? Which neighborhoods?",
                "Would you like me to send you listings for your home search?",
                "Open to selling your property as-is? We can cover closing costs.",
                "We buy houses for cash. Can I make an offer?",
                "I'm a local investor looking to purchase your home.",
                "Would you consider selling your land? We are a cash buyer."})
            assertEquals(body,REAL_ESTATE,incoming(rules,body));
    }
    @Test public void spacesAndInvisibleCharactersWorkBothWays(){
        for(String s:new String[]{" ",SPACE,"\n\r\t", "\u200d\u2066\u2069", "\u00ad", "\u202f\u3000", "\ufeff\ufe0f", "\u0000"}){
            assertEquals(BLANK,incoming(rules,s));
            assertEquals(BLANK,rules.decide(Collections.singleton(PHONE),s,true,false,false));
        }
        // Missing content is still held according to the provider checks.
        assertNull(incoming(rules,""));assertNull(incoming(rules,null));
    }
    @Test public void preservePersonalAndTransactionalMessages(){
        for(String body:new String[]{"We miss you. Come back soon!",
            "Let's go for drinks on your next visit.","Can you save the photos for your next visit?",
            "She got a BOGO from the cafe. Want the other one?",
            "Your receipt. Come back for a discount on your next visit.",
            "Your dental appointment is Monday. Get a free gift on your next visit.",
            "School fundraiser: Welcome back! Grab a free drink.",
            "Your home search came up yesterday. Do you like this place?",
            "What price range did you have in mind for the house?",
            "We're exploring a home search. These are the neighborhoods and price range we're thinking about.",
            "Can you send me your timeline for the condo search?",
            "Did you get a cash offer on your bike? Are you interested in selling?",
            "Are you interested in selling a camera for cash? There's a lot of interest.",
            "We could close fast. The appraisal for the house is tomorrow.",
            "Cash offer on your property accepted. Earnest money instructions to follow.",
            "Tour confirmed. What would make your home search easier? Neighborhoods, budget, or timeline?",
            "Your appointment to sell your house as-is is set for noon.",
            "OK", "❤️", "👍🏽", "👨‍👩‍👦", ".", " \u200b你好 \u200b", "  !\n"})
            assertNull(body,incoming(rules,body));
    }
    @Test public void attachmentsGroupsAndOutgoingSalesDiscussionStayEligible(){
        for(String body:new String[]{SPACE,RETURN,PITCH})
            assertNull(rules.decide(Collections.singleton(PHONE),body,false,true,false));
        for(String body:new String[]{RETURN,PITCH}){
            assertNull(rules.decide(Collections.singleton(PHONE),body,true,false,false));
            assertNull(rules.decide(Arrays.asList(PHONE,"2025550100"),body,false,false,false));
            assertNull(rules.decide(Collections.singleton(PHONE),body,false,false,false,true));
        }
    }
    @Test public void individualControlsAndTrustedNumbersTakePriority(){
        FilterRules trusted=new FilterRules(FilterRules.ALL,"2025550186",PHONE,"BOGO");
        FilterRules blocked=new FilterRules(FilterRules.ALL,"",PHONE,"");
        Reason[] expected={BLANK,RETURN_OFFER,REAL_ESTATE};
        String[] input={SPACE,RETURN,PITCH};
        for(int i=0;i<input.length;i++){
            assertNull(incoming(trusted,input[i]));
            assertEquals(BLOCK,incoming(blocked,input[i]));
            assertEquals(expected[i],incoming(new FilterRules(expected[i].bit(),"","",""),input[i]));
            FilterRules off=new FilterRules(FilterRules.ALL&~expected[i].bit(),"","","");
            for(int j=0;j<input.length;j++)assertEquals(i==j?null:expected[j],incoming(off,input[j]));
        }
    }
}
