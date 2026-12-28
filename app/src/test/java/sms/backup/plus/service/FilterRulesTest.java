package sms.backup.plus.service;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static sms.backup.plus.service.FilterRules.Reason.*;

public class FilterRulesTest {
    final String phone="+1 (503) 555-0100";
    FilterRules normal=new FilterRules(FilterRules.DEFAULT,"","","");
    FilterRules.Reason incoming(String s){
        return normal.decide(Collections.singleton(phone),s,false,false,false);
    }
    @Test public void authentication(){
        for(String s:new String[]{"234892 is your verification code","Your sign-in code is 123-456","Your OTP is 002375",
            "Your Example verification code is A8K232. Don't share it.","Your security code: 073554","Your code is 1234"})
            assertEquals(s,LOGIN,incoming(s));
    }
    @Test public void marketingAndCampaigns(){
        assertEquals(PROMO,incoming("Save 20% on your next purchase. Text STOP to unsubscribe."));
        assertEquals(PROMO,incoming("Exclusive offer: use promo code 3456 https://store.example/buy"));
        String offer="FREE with any purchase, reply YES to save more";
        assertEquals(SAVE_REPLY,incoming(offer));
        assertEquals(PROMO,new FilterRules(FilterRules.DEFAULT&~SAVE_REPLY.bit(),"","","")
            .decide(Collections.singleton(phone),offer,false,false,false));
        assertEquals(CAMPAIGN,incoming("Election day is close. Chip in $5 today! Reply STOP to end."));
        assertEquals(CAMPAIGN,incoming("Donate before our deadline: https://secure.actblue.com/give"));
        assertEquals(CAMPAIGN,incoming("Political survey: your candidate? Vote now https://poll.example/survey"));
    }
    @Test public void routineDelivery(){
        assertEquals(DELIVERY,incoming("Your package was delivered. Track at https://example.test/a"));
        assertEquals(PICKUP,incoming("Package ready for pick-up. Get your code at https://example.test/box"));
        assertEquals(PICKUP,incoming("Your locker code is 395221"));
        assertEquals(DELIVERY,normal.decide(Collections.singleton("45001"),"Order update. Reply STOP to opt out.",false,false,false));
    }
    @Test public void legitimateAndAmbiguous(){
        for(String s:new String[]{"I'm voting today, thoughts on the election?","I'll stop by tonight.","What is the code?",
            "Let's get delivery","Don't forget the doctor","Let's order from there!","Meet me at 1204",
            "Thank you for your purchase. Save 40% on your next order. Reply STOP",
            "Your refund is on the way. Order 319. Reply STOP","Fraud alert: Did you authorize this purchase? Reply STOP",
            "School closed today. Reply STOP to opt out.","Your appointment is tomorrow. Reply STOP",
            "Package delivered to the wrong house","Your receipt. Get 10% off, shop now. Reply STOP",
            "Please vote for the candidate we met","We just got free shipping on our purchase!","Club starts at 4. STOP to opt out."})
            assertNull(s,incoming(s));
    }
    @Test public void stops(){
        assertEquals(REPLY,normal.decide(Collections.singleton("48399")," STOP ",true,false,false));
        assertEquals(REPLY,normal.decide(Collections.singleton(phone),"unsubscribe",true,false,true));
        assertNull(normal.decide(Collections.singleton(phone),"Stop",true,false,false));
        assertNull(normal.decide(Collections.singleton(phone),"Stop by for tea",true,false,true));
        assertNull(normal.decide(Collections.singleton(phone),"A candidate asked for money. Reply stop",true,false,true));
    }
    @Test public void trustBlocksAndWords(){
        FilterRules f=new FilterRules(FilterRules.DEFAULT,"5035550100\n FRIEND ","5035550100\nSALES\n11111","Vote for Me\nraffle\na.b");
        assertNull(f.decide(Collections.singleton(phone),"Your OTP is 012345",false,false,false));
        assertNull(f.decide(Arrays.asList("Friend","11111"),"raffle",true,true,false));
        assertEquals(BLOCK,f.decide(Collections.singleton("sales"),"",false,true,false));
        assertEquals(WORD,f.decide(Collections.singleton("86623"),"RAFFLE!",false,true,false));
        assertEquals(WORD,f.decide(Collections.singleton("86623"),"VOTE   for me!",true,false,false));
        assertNull(f.decide(Collections.singleton("86623"),"raffles",false,false,false));
        assertNull(f.decide(Collections.singleton("86623"),"axb",false,false,false));
        assertNull(f.decide(Arrays.asList("11111","22222"),"",true,true,false));
    }
    @Test public void protectPersonalMedia(){
        assertNull(normal.decide(Collections.singleton(phone),"",false,true,false));
        assertNull(normal.decide(Collections.singleton(phone),"Your security code is 34563",false,true,false));
        assertNull(normal.decide(Collections.singleton(phone),"Package delivered https://example.test!",false,true,false));
        assertEquals(PROMO,normal.decide(Collections.singleton("52261"),"Shop now. 50% off. Reply STOP.",false,true,false));
    }
    @Test public void switchesIndependent(){
        String[] s={"OTP 738993","Election donation. Text STOP","20% off today. Text STOP","STOP","Your order shipped. Reply STOP","Your locker code is 445577"};
        for(int i=0;i<s.length;i++){
            FilterRules r=new FilterRules(FilterRules.ALL & ~(1<<i),"","","");
            assertEquals(values()[i],normal.decide(Collections.singleton("23444"),s[i],i==3,false,false));
            assertNull(s[i],r.decide(Collections.singleton("23444"),s[i],i==3,false,false));
        }
    }

    @Test public void doorCodesAndTransactionDetailsStayAvailable(){
        for(String s:new String[]{"Your building code is 4211","Your gate code is 0493", "Your school code is 1234",
            "Your doctor code is 324513. Reply STOP", "Transaction of $70. New offer. Reply STOP"})
            assertNull(s,incoming(s));
        assertEquals(LOGIN,incoming("Your school sign-in code is 509968"));
        assertEquals(LOGIN,incoming("Your ExampleBank code is 141962"));
    }
    @Test public void bulkFundraisersAndCompactUnsubscribe(){
        assertEquals(CAMPAIGN,incoming("URGENT: chip in $5 before midnight. Stop2End"));
        assertEquals(CAMPAIGN,incoming("Will you donate today? We have a campaign deadline. Reply STOP"));
        assertNull(incoming("Can you chip in $5 for Pat's gift?"));
        assertNull(incoming("Please donate to the school. Reply STOP"));
    }
}
