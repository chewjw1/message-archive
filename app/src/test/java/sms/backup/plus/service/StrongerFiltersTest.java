package sms.backup.plus.service;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static sms.backup.plus.service.FilterRules.Reason;
import static sms.backup.plus.service.FilterRules.Reason.*;

/** Synthetic records only. No account data or messages from an actual phone. */
public class StrongerFiltersTest {
    static final String SHORT="54321", LONG="+1 503 555 0135";
    final FilterRules defaults=rules(FilterRules.DEFAULT);
    final FilterRules strict=rules(FilterRules.ALL);
    static FilterRules rules(int mask){return new FilterRules(mask,"","","");}
    static Reason incoming(FilterRules r,String address,String text){
        return r.decide(Collections.singleton(address),text,false,false,false);
    }
    @Test public void codesWithMissingSplitAndRedactedDigits(){
        for(String s:new String[]{
            "We will never call for this code. To prevent fraud, don't share it. Code: [hidden-otp:6]",
            "Your one time passcode is 4 5 1 9 8 2",
            "Code: ••••••",
            "Use code 45-19-82 to verify your account",
            "Your verification code is １２０４８３",
            "Account code: [REDACTED]\n@example.test #234501",
            "Your temporary code: 41 23 98",
            "Código de verificación: 654789",
            "We sent your login code. @example.test #[hidden]",
            "Your sign\u2011in code: 22\u200b2458"
        }){
            assertEquals(s,LOGIN,incoming(defaults,LONG,s));
            assertTrue(s,FilterRules.sensitive(s));
            assertNull(s,incoming(rules(FilterRules.ALL&~LOGIN.bit()),SHORT,s));
        }
    }
    @Test public void newBulkTemplates(){
        for(String s:new String[]{
            "Text STOP to opt out of service updates. Español? Envíe AYUDA.",
            "Reply STOP to unsubscribe at any time",
            "How was your visit? Take our quick survey. Reply STOP",
            "Rate your experience here https://example.test/x",
            "Welcome to our text club. Msg & data rates may apply.",
            "You have been unsubscribed. No more messages.",
            "Weekly update https://example.test/x Stop2End"
        }){
            assertEquals(s,BULLETIN,incoming(defaults,SHORT,s));
            assertNull(s,incoming(rules(FilterRules.DEFAULT&~BULLETIN.bit()),SHORT,s));
        }
    }
    @Test public void politicalTextsWithShortenedFooters(){
        for(String s:new String[]{
            "Can we count on you this week? Text “STOP”",
            "Will you support us? Stop=End",
            "Our grassroots team is close! Stop2Quit",
            "Election day is close. Respond with STOP",
            "Double your contribution before midnight. STOP to opt-out"
        })assertEquals(s,CAMPAIGN,incoming(defaults,LONG,s));
    }
    @Test public void promotionsWithoutSaleKeyword(){
        for(String s:new String[]{
            "Our new arrivals are here. Reply with STOP",
            "Back in stock. Ends soon. STOP2END",
            "You're pre-approved! Apply today. Reply STOP",
            "Claim your gift card now https://example.test/claim",
            "Are you interested in selling your property? Reply STOP",
            "Members get early access. Reply 'STOP' to quit.",
            "The re\u00adwards are here, text STOP"
        })assertEquals(s,PROMO,incoming(defaults,LONG,s));
    }
    @Test public void transactionalNoticesRequireTheirOwnSwitch(){
        for(String s:new String[]{
            "An electronic bank transfer of $42.20 posted to your account. Reply STOP to cancel.",
            "A buy of $5.50 was made in account ending in 0001. Reply STOP to cancel alerts.",
            "Transaction: $5 deposited into your account by electronic bank transfer. Reply STOP to cancel.",
            "Your sell order was filled in your brokerage account.",
            "An ACH credit of $42 was posted to your account."
        }){
            assertNull(s,incoming(defaults,SHORT,s));
            assertNull(s,incoming(rules(FilterRules.ALL&~FINANCE.bit()),SHORT,s));
            assertEquals(s,FINANCE,incoming(rules(FilterRules.DEFAULT|FINANCE.bit()),SHORT,s));
            assertEquals(s,FINANCE,incoming(strict,SHORT,s));
        }
        assertNull(incoming(strict,LONG,"I made a bank transfer of $59 to the joint account"));
    }
    @Test public void usefulAndCriticalMessagesRemainEligibleWithEveryOption(){
        for(String s:new String[]{
            "Fraud alert. A buy of $10 was posted to your account. Did you make this purchase? Reply STOP",
            "Confirm this $900 electronic bank transfer to your account. Reply STOP",
            "Bank transfer of $45.00 in your account failed. Reply STOP",
            "Your account has an ACH credit of $1000 pending. Text STOP",
            "Unusual activity: A bank transfer of $410 was made from your account. Reply STOP",
            "An electronic bank transfer of $154 was posted to your account. If you did not request it, call us.",
            "Your payment of $50 was received. Reply STOP",
            "Order confirmation. Get a deal on your next order. Text STOP",
            "Your prescription refill is ready. Text STOP",
            "School year starts today. Welcome to the parent list. Text STOP",
            "Routes are combined today. The driver will change the route schedule.",
            "Weather alert. Text STOP to opt out",
            "Emergency: school closes at noon. Reply STOP",
            "Your appt is tomorrow. Reply STOP",
            "Your flight boards at gate 4. Reply STOP",
            "New device alert: Please call us. Reply STOP"
        })assertNull(s,incoming(strict,SHORT,s));
    }
    @Test public void strictIsOptionalAndConservativeAroundMedia(){
        for(String address:new String[]{LONG,SHORT}){
            String s=address.equals(SHORT)?"A generic notice with no footer":"Club starts at 4. STOP to opt out.";
            assertNull(incoming(defaults,address,s));
            assertEquals(STRICT,incoming(strict,address,s));
            assertNull(strict.decide(Collections.singleton(address),s,true,false,false));
            assertNull(strict.decide(Collections.singleton(address),s,false,true,false));
        }
        assertNull(incoming(strict,LONG,"Do you want to stop by after the election?"));
        assertNull(incoming(defaults,LONG,"I'm interested in selling my house after the move"));
        assertNull(incoming(defaults,LONG,"Can you take a survey for my class?"));
        assertNull(incoming(defaults,LONG,"Don't share the gate code 4321"));
        assertNull(incoming(defaults,LONG,"We opted out of soccer camp"));
        assertNull(incoming(defaults,LONG,"Can you text Stop & Shop to ask the hours?"));
        assertNull(incoming(defaults,LONG,"Your building code is 5 8 9 1"));
    }
    @Test public void trustBeatsEveryNewOption(){
        FilterRules keep=new FilterRules(FilterRules.ALL,SHORT,SHORT,"account");
        for(String text:new String[]{"Bank transfer of $400 from your account","Text STOP to opt out","Hello!",
                "New arrivals today. STOP2END","Your OTP is 721441"})
            assertNull(incoming(keep,SHORT,text));
    }
}
